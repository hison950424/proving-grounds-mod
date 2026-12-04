package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.Hitbox;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.GlowManager;
import com.provinggrounds.special.ScannerManager;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.entity.DecoyEntity;
import com.provinggrounds.special.SpecialWorld;
import com.provinggrounds.core.TeamManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiSenses.java
 * 目的: AI 的公平感知（反透視）。**AI 的其他程式不可以直接讀敵人的座標**，只能用這裡產生的情報：
 *   1. 真實目擊：在視野錐與有效視距內、頭／身／腳任一點射線沒有被方塊或煙幕擋住、目標沒有隱身。
 *   2. 受擊感知：被打到時只知道「大約哪個方向」（有小誤差），不知道對方位置。
 *   視野：頭部朝向的前方 180 度（水平）。
 *   脫離視線後只剩下最後目擊位置與當時的移動向量。
 */
final class AiSenses {

    /** 一筆敵人情報。pos／vel 是最後一次看到時的腳底位置與每 tick 移動量。 */
    static final class Contact {
        final UUID id;
        Vec3 pos = Vec3.ZERO;
        Vec3 vel = Vec3.ZERO;
        /** 瞄準點相對腳底的位移：正常是頭部正中心（隨站、蹲、趴改變）；頭被擋住時是看得到的部位。 */
        Vec3 aim = new Vec3(0, 1.6, 0);
        long seenTick;
        /** 這次連續看見是從哪個 tick 開始（反應時間用）。 */
        long since;
        /** 自己現在看得到。 */
        boolean visible;
        /** 隊友分享的情報（自己沒親眼看到）。 */
        boolean shared;
        /** 只知道大概方向（簡略偵測器）：不適合往那裡丟東西。 */
        boolean rough;
        /** 看得到的當下，對方是背對自己的。 */
        boolean facingAway;
        /** 這次發現後多少 tick 才能開火（舉槍反應）。 */
        int react = AiTuning.REACTION_TICKS;
        /** 瞄準點是頭部中心（AB-02：只有頭才依強度抽頭／軀幹／腳；露出別的部位就直接打那個部位）。 */
        boolean aimHead = true;

        Contact(UUID id) { this.id = id; }

        Contact copyShared() {
            Contact c = new Contact(id);
            c.pos = pos;
            c.vel = vel;
            c.aim = aim;
            c.seenTick = seenTick;
            c.since = seenTick;
            c.shared = true;
            return c;
        }

        /** 依最後位置與移動向量推算現在大概在哪（最多往前推 30 tick，只推水平方向）。 */
        Vec3 predicted(long now) {
            double t = Math.min(30, Math.max(0, now - seenTick));
            return pos.add(vel.x * t, 0, vel.z * t);
        }
    }

    /** 受擊警戒：大約的來源方向（水平單位向量）。 */
    record Alert(Vec3 dir, long tick) {}

    private static final int SCAN_EVERY = 3;
    private static final int FORGET_TICKS = 300;

    private final AiPlayer self;
    final Map<UUID, Contact> contacts = new HashMap<>();
    @Nullable Alert alert;
    /** 最近 3 秒打中自己的各個方向（判斷是否被多方夾擊）。 */
    final java.util.List<Alert> hits = new java.util.ArrayList<>();

    AiSenses(AiPlayer self) {
        this.self = self;
        this.vis = new AiVisibilityHelper(this, self);
    }

    /** 一個目標的認知累積：0～1，滿了才算發現。 */
    private static final class Meter {
        float value;
        long tick;
        boolean memory, peripheral;
    }

    private final Map<UUID, Meter> meters = new HashMap<>();
    private boolean alerted;
    /** 這次掃描裡目標在餘光區、遮住一半。 */
    private boolean lastPeripheral;
    /** 最近一次 visibleAim 回傳的瞄準點是不是頭部中心。 */
    private boolean lastAimHead = true;
    final AiVisibilityHelper vis;

    void setAlerted(boolean value) { alerted = value; }

    boolean alerted() { return alerted; }

    /** 現在親眼看著這個人。 */
    boolean sees(UUID id) {
        Contact c = contacts.get(id);
        return c != null && c.visible && !c.shared;
    }

    /** 目前認知累積最高的目標（百分比）。 */
    int recognition() {
        float best = 0;
        for (Meter m : meters.values()) best = Math.max(best, m.value);
        return (int) (best * 100);
    }

    /** 監控器：正在累積認知的目標。 */
    String label() {
        for (Meter m : meters.values()) {
            if (m.value > 0 && m.value < 1) return " [視野認知: 累積中 " + (int) (m.value * 100) + "%]";
        }
        for (Meter m : meters.values()) {
            if (m.memory && m.value >= 1 && self.server.getTickCount() - m.tick < 20) return " [視野認知: 記憶豁免鎖定]";
        }
        return "";
    }

    /** 受創鎖敵：直接知道攻擊者在哪，認知累積推滿。 */
    Contact lock(ServerPlayer t, long now) {
        Contact c = contacts.computeIfAbsent(t.getUUID(), Contact::new);
        if (!c.visible) {
            c.pos = t.position();
            c.vel = Vec3.ZERO;
            c.aim = new Vec3(0, 1.3, 0);
            c.since = now;
            c.react = 2;
        }
        c.seenTick = now;
        c.shared = false;
        c.rough = false;
        Meter m = meters.computeIfAbsent(t.getUUID(), k -> new Meter());
        m.value = 1;
        m.tick = now;
        m.memory = true;
        return c;
    }

    /** 大概知道威脅在某個方向（帶 error 度誤差）。 */
    void alertFrom(Vec3 toward, double error, long now) {
        Vec3 dir = new Vec3(toward.x, 0, toward.z);
        if (dir.lengthSqr() < 1.0e-4) return;
        double err = (self.getRandom().nextDouble() * 2 - 1) * error * Mth.DEG_TO_RAD;
        alert = new Alert(dir.normalize().yRot((float) err), now);
    }

    /** 認知累積：回傳 true = 已經發現。 */
    private boolean aware(ServerPlayer t, Contact known, long now) {
        double dist = self.distanceTo(t);
        Meter m = meters.computeIfAbsent(t.getUUID(), k -> new Meter());
        long dt = Math.max(1, Math.min(3, now - m.tick));
        if (now - m.tick > 3 && m.value < 1) m.value = Math.max(0, m.value - 0.03f * (now - m.tick));
        else if (m.value >= 1 && now - m.tick > 34) m.value = Math.max(0, 1 - 0.03f * (now - m.tick - 34));
        m.tick = now;
        if (m.value >= 1) return true;
        boolean flash = BulletWatch.muzzleFlash(t.getUUID(), now);
        if (dist <= 8 || flash) { // 貼臉或看到槍口火光：瞬間發現
            m.value = 1;
            m.peripheral = false;
            return true;
        }
        m.memory = known != null && now - known.seenTick < 200; // 交過火或隊友報過：10 秒內加速
        m.peripheral = lastPeripheral;
        boolean running = t.isSprinting();
        if (lastPeripheral && dist > 20 && !running) return false;
        double ticks = dist <= 12 ? 4 : dist <= 25 ? 4 + (dist - 12) / 13 * 5 : dist <= 50 ? 9 + (dist - 25) / 25 * 6 : 15 + Math.min(1, (dist - 50) / 40) * 9;
        double rate = dt / ticks;
        if (running) rate *= 1.3;
        else if (t.isCrouching() || t.getPose() == Pose.SWIMMING) rate *= 0.5;
        if (lastPeripheral) rate *= 0.35;
        if (m.memory) rate *= 2.5;
        m.value = (float) Math.min(1, m.value + rate);
        return m.value >= 1;
    }

    /** 舉槍反應時間（tick）。 */
    private int reaction(UUID id, double dist) {
        Meter m = meters.get(id);
        int react = dist <= 8 || (m != null && m.memory) ? 2 : alerted ? 2 + self.getRandom().nextInt(2) : 5 + self.getRandom().nextInt(4);
        if (self.confusedSides()) react += 8; // 敵我不分：先猶豫是誰
        if (m != null && m.peripheral && dist > 8) react += 3; // 餘光發現要先轉頭對準
        return react;
    }

    void clear() {
        contacts.clear();
        alert = null;
        hits.clear();
        meters.clear();
        vis.clear();
    }

    void update(long now) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        contacts.values().removeIf(c -> now - c.seenTick > FORGET_TICKS || !br.isAliveParticipant(c.id)
            || (TeamManager.get().isSameTeam(c.id, self.getUUID()) && !self.confusedSides())); // 效果結束：忘掉認錯的隊友
        if (alert != null && now - alert.tick() > 100) alert = null;
        hits.removeIf(h -> now - h.tick() > 60);
        // 每 3 tick 全面掃描；已經看著的敵人每 tick 追蹤（瞄準才跟得上）
        boolean full = (now + self.getId()) % SCAN_EVERY == 0;
        if (full && !self.hudJammed()) readScanners(br, now);
        for (ServerPlayer t : self.serverLevel().players()) {
            if (t == self || !br.isAliveParticipant(t.getUUID())
                || (TeamManager.get().isSameTeam(t.getUUID(), self.getUUID()) && !self.mistakes(t))) continue;
            Contact c = contacts.get(t.getUUID());
            Meter pending = meters.get(t.getUUID());
            boolean building = pending != null && pending.value > 0 && pending.value < 1;
            if (!full && !building && (c == null || !c.visible || c.shared)) continue;
            Vec3 aim = visibleAim(t);
            if (aim != null && !(c != null && c.visible && !c.shared) && !aware(t, c, now)) aim = null; // 還沒認出來
            else if (aim != null) {
                Meter seen = meters.computeIfAbsent(t.getUUID(), k -> new Meter());
                seen.value = 1;
                seen.tick = now;
            }
            if (aim == null) {
                if (c != null) c.visible = false;
                continue;
            }
            c = contacts.get(t.getUUID()); // 看的過程中可能剛建立線索
            if (c == null) {
                c = new Contact(t.getUUID());
                contacts.put(t.getUUID(), c);
            }
            Vec3 p = t.position();
            if (c.visible && !c.shared && now > c.seenTick && now - c.seenTick <= SCAN_EVERY * 2L) {
                // 移動向量稍微平滑（網路造成的位置抖動）
                c.vel = c.vel.scale(0.4).add(p.subtract(c.pos).scale(0.6 / (now - c.seenTick)));
            } else {
                c.vel = Vec3.ZERO;
                c.since = now;
                c.react = reaction(t.getUUID(), self.distanceTo(t));
            }
            c.pos = p;
            c.aim = aim;
            c.aimHead = lastAimHead;
            Vec3 look = Vec3.directionFromRotation(0, t.getYHeadRot());
            Vec3 toMe = new Vec3(self.getX() - p.x, 0, self.getZ() - p.z).normalize();
            c.facingAway = look.dot(toMe) < -0.2;
            c.seenTick = now;
            c.visible = true;
            c.shared = false;
            c.rough = false;
        }
        seeDecoys(br, now);
    }

    /** 偵測器（自己用的，或全場可見的爆破系列）與發光地圖紅點：跟玩家 HUD 拿到的資訊一樣多。 */
    private void readScanners(BattleRoyaleMode br, long now) {
        // 「你的褲子脫線鉤到我的鞋子了」：15 秒內知道被鉤住的敵人在哪（道具允許的穿牆情報）
        var hooked = com.provinggrounds.special.Plan15Specials.traced(self);
        if (hooked != null && br.isAliveParticipant(hooked.getUUID())) clue(hooked.getUUID(), hooked.position(), false, now);
        for (ScannerManager.Reading r : ScannerManager.readings(self)) {
            if (!br.isAliveParticipant(r.target()) || TeamManager.get().isSameTeam(r.target(), self.getUUID())) continue;
            double dist = Double.isNaN(r.horizontal()) ? 24 : r.horizontal();
            double dy = Double.isNaN(r.dy()) ? 0 : r.dy();
            clue(r.target(), self.position().add(r.dirX() * dist, dy, r.dirZ() * dist), Double.isNaN(r.horizontal()), now);
        }
        for (ServerPlayer t : self.serverLevel().players()) {
            if (t == self || !br.isAliveParticipant(t.getUUID()) || TeamManager.get().isSameTeam(t.getUUID(), self.getUUID())) continue;
            if (GlowManager.glowFor(self, t) == 2) clue(t.getUUID(), new Vec3(t.getX(), self.getY(), t.getZ()), false, now); // 地圖只有平面位置
        }
    }

    /** 隊友倒地報點給的兇手位置。 */
    void report(UUID id, Vec3 pos, long seen) {
        clue(id, pos, false, seen);
    }

    private void clue(UUID id, Vec3 estimate, boolean rough, long now) {
        Contact c = contacts.computeIfAbsent(id, Contact::new);
        if (c.visible && now - c.seenTick <= SCAN_EVERY) return; // 親眼看著的比較準
        c.pos = estimate;
        c.vel = Vec3.ZERO;
        c.aim = new Vec3(0, 1.6, 0);
        c.aimHead = true;
        c.seenTick = now;
        c.since = now;
        c.visible = false;
        c.shared = true;
        c.rough = rough;
    }

    /** 頭部判定框正中心相對腳底的位移。趴下時子彈判定用貼地小框，改瞄眼睛高度（在框內）。 */
    static Vec3 headCenter(ServerPlayer t) {
        if (t.getPose() != Pose.SWIMMING && !t.isPassenger() && com.provinggrounds.special.SpecialHooks.scaleOf(t) == 1f) {
            for (Hitbox.PartBox part : Hitbox.computeParts(t, 1f)) {
                if (part.kind() != 5) continue;
                double[] w = Hitbox.partToWorld(0, 0, 0, part, (part.minX() + part.maxX()) / 2,
                    (part.minY() + part.maxY()) / 2, (part.minZ() + part.maxZ()) / 2);
                return new Vec3(w[0], w[1], w[2]);
            }
        }
        return new Vec3(0, t.getEyeHeight(), 0);
    }

    private static final double CLOSE_AWARE = 8;
    /** 中毒氣時最遠看得清楚幾格。 */
    private static final double GAS_VIEW = 12;
    /** 暴雪中最遠看得清楚幾格（跟玩家的白霧一樣）。 */
    private static final double SNOW_VIEW = 24;

    /** 殘影分身：本人沒被看到時，把看得到的敵方分身當成他本人（會朝分身開火）。 */
    private void seeDecoys(BattleRoyaleMode br, long now) {
        if (self.blinded() || self.lookingUp()) return;
        double range = self.hasEffect(SpecialRegistry.GASSED.get()) ? GAS_VIEW : AiTuning.VIEW_RANGE;
        if (self.hasEffect(SpecialRegistry.BLIZZARD.get())) range = Math.min(range, SNOW_VIEW);
        for (DecoyEntity decoy : AiFrameCache.decoys(self.serverLevel())) {
            UUID owner = decoy.owner();
            if (decoy.isRemoved() || owner == null || !br.isAliveParticipant(owner)
                || TeamManager.get().isSameTeam(owner, self.getUUID())) continue;
            Contact c = contacts.get(owner);
            if (c != null && c.visible && !c.shared) continue; // 本人（或另一個分身）正看著
            Vec3 at = decoy.position();
            if (self.distanceTo(decoy) > range || (self.distanceTo(decoy) > CLOSE_AWARE && offAngle(at) > AiConfig.viewTotal() / 2)
                || !canSee(self.getEyePosition(), at.add(0, 1.6, 0))) continue;
            if (c == null) {
                c = new Contact(owner);
                contacts.put(owner, c);
            }
            if (now - c.seenTick > 3) {
                c.since = now;
                c.react = reaction(owner, self.distanceTo(decoy));
            }
            c.pos = at;
            c.vel = decoy.getDeltaMovement().multiply(1, 0, 1);
            c.aim = new Vec3(0, 1.6, 0);
            c.seenTick = now;
            c.visible = true;
            c.shared = false;
            c.rough = false;
            c.facingAway = false;
        }
    }

    /** 目標偏離頭部朝向幾度（水平）。 */
    private double offAngle(Vec3 point) {
        Vec3 forward = Vec3.directionFromRotation(0, self.getYHeadRot());
        Vec3 to = new Vec3(point.x - self.getX(), 0, point.z - self.getZ());
        if (to.lengthSqr() < 1.0e-4) return 0;
        return Math.acos(Mth.clamp(to.normalize().dot(forward), -1, 1)) * Mth.RAD_TO_DEG;
    }

    /** 看得到目標時回傳瞄準點位移（優先頭部中心）；看不到回傳 null。 */
    @Nullable
    private Vec3 visibleAim(ServerPlayer t) {
        if (self.blinded() || self.lookingUp() || t.isSpectator() || t.isInvisible() || BattleRoyaleMode.get().isProtected(t.getUUID())
            || t.hasEffect(SpecialRegistry.MIMIC.get())) return null; // 擬態：看起來就是一個箱子
        double range = AiTuning.VIEW_RANGE;
        if (t.getPose() == Pose.SWIMMING) range *= 0.55;
        else if (t.isCrouching()) range *= 0.75;
        if (self.hasEffect(MobEffects.BLINDNESS)) range = 4;
        if (com.provinggrounds.modes.br.MatchTime.night()) range *= 0.75; // 晚上：看不遠
        if (self.hasEffect(SpecialRegistry.GASSED.get())) range = Math.min(range, GAS_VIEW); // 毒氣：視野模糊
        if (self.hasEffect(SpecialRegistry.BLIZZARD.get())) range = Math.min(range, SNOW_VIEW); // 暴雪：跟玩家一樣看不遠
        if (self.hasEffect(SpecialRegistry.SLEEPY.get())) range *= 0.4; // GO TO SLEEP：視距大幅衰減
        double dist = self.distanceTo(t);
        boolean glowing = GlowManager.glowFor(self, t) > 0; // 發光外框可以穿牆看到
        if (glowing) range = Math.max(range, AiTuning.VIEW_RANGE);
        if (dist > range) return null;
        // 雙層視錐：主視錐全距離；兩側餘光；總視野以外看不到（8 格內貼身一定察覺）
        double off = offAngle(t.position());
        double total = AiConfig.viewTotal() / 2, core = (alerted ? AiConfig.viewAlertCore() : AiConfig.viewCore()) / 2;
        if (dist > CLOSE_AWARE && !glowing && off > total) return null;
        lastPeripheral = off > core;
        // AB-02：9 點 Hitbox 採樣，任何部位露出就鎖定那個部位（頭優先；不必等頭露出）
        AiVisibilityHelper.Spot spot = vis.findFirstVisibleHitboxPoint(t);
        if (spot != null) {
            lastAimHead = spot.head();
            return spot.offset();
        }
        if (glowing) { // 隔著牆看到外框：知道位置，但標記為看不到身體部位（不開槍）
            clue(t.getUUID(), t.position(), false, self.server.getTickCount());
        }
        return null;
    }

    /** 這個點在不在水平視野內（頭部朝向前方 180 度）。 */
    boolean inView(Vec3 point) {
        Vec3 forward = Vec3.directionFromRotation(0, self.getYHeadRot());
        double dx = point.x - self.getX(), dz = point.z - self.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        return len < 1.0e-3 || (dx * forward.x + dz * forward.z) / len >= Math.cos(AiTuning.FOV * 0.5 * Mth.DEG_TO_RAD) - 1.0e-4;
    }

    /** 兩點之間有沒有視線（玻璃看得穿；煙幕看不穿）。 */
    boolean canSee(Vec3 from, Vec3 to) {
        ServerLevel level = self.serverLevel();
        Vec3 start = from;
        Vec3 step = to.subtract(from);
        step = step.lengthSqr() < 1.0e-6 ? Vec3.ZERO : step.normalize().scale(0.05);
        boolean clear = false;
        for (int i = 0; i < 6; i++) { // AB-02：可打破的玻璃（BlockLedger.isMeleeBreakable）看得穿，實心方塊擋住
            HitResult hit = level.clip(new ClipContext(start, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, self));
            if (hit.getType() == HitResult.Type.MISS) {
                clear = true;
                break;
            }
            if (!(hit instanceof net.minecraft.world.phys.BlockHitResult bhr)) return false;
            net.minecraft.world.level.block.state.BlockState bs = level.getBlockState(bhr.getBlockPos());
            if (!com.provinggrounds.data.BlockLedger.isMeleeBreakable(bs) && !com.provinggrounds.data.BlockLedger.isBulletPassable(bs)) return false;
            start = hit.getLocation().add(step);
        }
        if (!clear) return false;
        if (SpecialWorld.smokeBlocks(level, from, to)) return false;
        double radius = com.provinggrounds.compat.SmokeTweaks.radius();
        for (Entity smoke : AiFrameCache.smokes(level)) { // 每 tick 快取一次的全場煙幕清單
            if (smoke.isRemoved() || smoke.tickCount < com.provinggrounds.compat.SmokeTweaks.RELEASE_TICK) continue;
            if (segmentDistanceSqr(from, to, smoke.position().add(0, 1.5, 0)) < radius * radius) return false;
        }
        return true;
    }


    /**
     * 救援用：from 到 to 的視線是否「安全地」斷掉——被方塊擋住，或穿過已完全展開且剩餘時間足夠的煙。
     * 剛丟出、還在飛、快散掉的煙都不算。
     */
    /** 同上，但煙只要還能維持 minRemaining tick 就算（讀條中監看用）。 */
    boolean stillBlocked(Vec3 from, Vec3 to, int minRemaining) {
        if (self.serverLevel().clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, self))
            .getType() != HitResult.Type.MISS) return true;
        return smokeScreens(from, to, minRemaining);
    }

    boolean safelyBlocked(Vec3 from, Vec3 to) {
        ServerLevel level = self.serverLevel();
        if (level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, self)).getType() != HitResult.Type.MISS) {
            return true;
        }
        return smokeScreens(from, to);
    }

    /** from 到 to 的視線穿過可靠的煙（已展開、剩餘時間足夠）。跟有沒有方塊無關。 */
    boolean smokeScreens(Vec3 from, Vec3 to) { return smokeScreens(from, to, AiConfig.reviveSmokeMinTicks()); }

    private boolean smokeScreens(Vec3 from, Vec3 to, int left) {
        ServerLevel level = self.serverLevel();
        double ratio = AiConfig.reviveSmokeRadiusRatio();
        int expand = AiConfig.reviveSmokeExpandTicks();
        if (SpecialWorld.smokeOccludes(level, from, to, ratio, expand, left)) return true;
        double radius = com.provinggrounds.compat.SmokeTweaks.radius() * ratio;
        for (Entity smoke : AiFrameCache.smokes(level)) {
            if (smoke.isRemoved() || smoke.tickCount < com.provinggrounds.compat.SmokeTweaks.RELEASE_TICK + expand
                || com.provinggrounds.compat.SmokeTweaks.remainingTicks(smoke) < left) continue;
            if (segmentDistanceSqr(from, to, smoke.position().add(0, 1.5, 0)) < radius * radius) return true;
        }
        return false;
    }

    /** 這個點是不是真的被可靠的煙罩住（水平距離在煙半徑的一定比例內），不是只擦到邊緣。 */
    boolean smokeCovers(Vec3 pos) {
        ServerLevel level = self.serverLevel();
        double ratio = AiConfig.reviveSmokeCenterRatio();
        int expand = AiConfig.reviveSmokeExpandTicks(), left = AiConfig.reviveSmokeMinTicks();
        if (SpecialWorld.smokeCovers(level, pos, ratio, expand, left)) return true;
        double radius = com.provinggrounds.compat.SmokeTweaks.radius() * ratio;
        for (Entity smoke : AiFrameCache.smokes(level)) {
            if (smoke.isRemoved() || Math.abs(smoke.getY() - pos.y) > 4
                || smoke.tickCount < com.provinggrounds.compat.SmokeTweaks.RELEASE_TICK + expand
                || com.provinggrounds.compat.SmokeTweaks.remainingTicks(smoke) < left) continue;
            double dx = smoke.getX() - pos.x, dz = smoke.getZ() - pos.z;
            if (dx * dx + dz * dz <= radius * radius) return true;
        }
        return false;
    }

    private static double segmentDistanceSqr(Vec3 a, Vec3 b, Vec3 p) {
        Vec3 ab = b.subtract(a);
        double len = ab.lengthSqr();
        double t = len < 1e-6 ? 0 : Mth.clamp(p.subtract(a).dot(ab) / len, 0, 1);
        return a.add(ab.scale(t)).distanceToSqr(p);
    }

    /** 受到傷害（AiManager 轉來）。來源是自己、隊友或沒有來源位置時不處理。 */
    void onHurt(DamageSource source, long now) {
        Entity attacker = source.getEntity();
        if (attacker == self) return;
        if (attacker != null && TeamManager.get().isSameTeam(attacker.getUUID(), self.getUUID())) return;
        Vec3 from = source.getSourcePosition();
        if (from == null) return;
        Vec3 dir = new Vec3(from.x - self.getX(), 0, from.z - self.getZ());
        if (dir.lengthSqr() < 0.01) return;
        double err = (self.getRandom().nextDouble() * 2 - 1) * AiTuning.HURT_DIR_ERROR * Mth.DEG_TO_RAD;
        alert = new Alert(dir.normalize().yRot((float) err), now);
        if (hits.size() >= 12) hits.remove(0);
        hits.add(alert);
    }
}
