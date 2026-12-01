package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import net.minecraft.world.entity.Pose;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.MeleeGlassPacket;
import net.minecraft.world.InteractionHand;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiBrain.java
 * 目的: 一位 AI 的行為循環。每 tick 決定要看哪裡、往哪走、做什麼，再轉成跟玩家一樣的「按鍵輸入」。
 *   優先順序：跳傘 → 倒地 → 治療中 → 圈外趕路 → 治療 → 救隊友 → 交戰／追擊 → 受擊警戒 →
 *             進圈 → 復活牌與祭壇 → 搜刮 → 巡邏。
 *   敵人的資訊一律來自 {@link AiSenses}（反透視）。
 */
final class AiBrain {

    final AiPlayer self;
    final AiSenses senses;
    final AiNavigator nav;
    final AiCombat combat;
    final AiSupport support;
    final AiLoot loot;
    long now;

    // 本 tick 的輸入
    private boolean hasLook;
    private float wantYaw, wantPitch;
    Vec3 move = Vec3.ZERO;
    boolean jump, sprint;
    @Nullable private Vec3 dropVelocity;

    private long jumpAt = -1;
    /** 落地過了（之後祭壇復活的空降直接往下降，不再飛回開局落點）。 */
    private boolean hasLanded;
    /** 第一次落地的時間。 */
    long landedAt;
    private long nextSwing;
    private long glassUntil;
    private long lastSwitch = -SWITCH_COOLDOWN, grantedTick = -1;
    private Prio granted = Prio.TRAVEL;
    @Nullable private Vec3 wander;
    private boolean wanderFlat;
    private static final float TURN_RATE = 40f;
    /** 這 tick 戰術性蹲下（閃子彈、掩體後換彈）。 */
    boolean wantCrouch;
    private long wanderUntil;

    AiBrain(AiPlayer self) {
        this.self = self;
        this.senses = new AiSenses(self);
        this.nav = new AiNavigator(self);
        this.combat = new AiCombat(this);
        this.support = new AiSupport(this);
        this.loot = new AiLoot(this);
    }

    /** 跳傘或翻爬中（移動由這裡接管，不算摔落傷害）。 */
    boolean overridesMovement() { return dropVelocity != null || nav.climbEnd != null; }

    void tick() {
        now = self.server.getTickCount();
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        dropVelocity = null;
        wantCrouch = false;
        nav.resetOutputs();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID()) || self.isSpectator()) {
            senses.clear();
            apply();
            return;
        }
        if (br.isOnPlane(self.getUUID())) {
            tickPlane(br);
            return;
        }
        if (br.isAirborne(self.getUUID())) {
            tickDrop(br);
            return;
        }
        if (br.isDowned(self.getUUID())) {
            loot.interrupt();
            if (WallClimb.isClimbing(self)) WallClimb.cancelServer(self);
            senses.update(now);
            support.tickDowned();
            apply();
            return;
        }
        if (!hasLanded) {
            hasLanded = true;
            landedAt = now;
        }
        if (WallClimb.isClimbing(self)) { // 翻爬中雙手騰不出來
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            return;
        }
        nav.watchFall(now);
        senses.update(now);
        nav.allowEscape = senses.contacts.values().stream().noneMatch(c -> c.visible);
        if ((now + self.getId()) % 10 == 0) {
            AiSquad squad = AiSquad.of(self.getUUID());
            for (AiSenses.Contact c : senses.contacts.values()) if (c.visible && !c.shared) squad.report(self, c);
            squad.receive(self, senses.contacts, now);
        }
        think(br);
        apply();
    }

    private void think(BattleRoyaleMode br) {
        if (support.tickReviveLock()) return; // 扶人中：原地不動、不轉向、不做別的事
        if (combat.tickThrow()) return;
        AiSenses.Contact target = combat.chooseTarget();
        if (support.tickHealing(target)) return;

        Circle circle = br.circle();
        boolean outside = circle != null && circle.started() && circle.isOutside(self.getX(), self.getZ());
        if (outside && (target == null || !target.visible)) {
            loot.interrupt();
            support.zoneSpecials();
            travelFlat(zoneGoal(circle), 3);
            return;
        }
        if (support.startHealing(target)) { loot.interrupt(); return; }
        if (support.tickRevive(target)) { loot.interrupt(); return; }
        if (target != null && combat.engage(target)) { loot.interrupt(); return; }
        TaczBot.aim(self, false);
        if (senses.alert != null && now - senses.alert.tick() < 80) {
            loot.interrupt();
            combat.investigateAlert(senses.alert);
            return;
        }
        if (circle != null && shouldMoveIn(circle)) {
            loot.interrupt();
            travelFlat(zoneGoal(circle), 4);
            return;
        }
        if (support.tickCards()) { loot.interrupt(); return; }
        support.idle(target);
        if (loot.tick()) return;
        Vec3 squadAlert = AiSquad.of(self.getUUID()).alertFor(self, now);
        if (squadAlert != null) {
            travelFlat(squadAlert, 4);
            return;
        }
        patrol(br, circle);
    }

    void onHurt(DamageSource source) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID())) return;
        long t = self.server.getTickCount();
        if (br.reviveTargetOf(self.getUUID()) != null) { // 扶人時受傷：中斷救援、先應戰
            br.interruptProgress(self);
            support.delayRevive(t + 40);
        }
        AiSenses.Alert before = senses.alert;
        senses.onHurt(source, t);
        if (senses.alert != null && senses.alert != before) {
            AiSquad.of(self.getUUID()).alert(self, self.position().add(senses.alert.dir().scale(16)), t);
        }
    }

    // ── 移動與視角 ───────────────────────────────────────────────────────────

    /** 這 tick 想看向某個點（有轉身速度限制）。 */
    void lookAt(Vec3 target) {
        Vec3 d = target.subtract(self.getEyePosition());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        look((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f, (float) -(Mth.atan2(d.y, h) * Mth.RAD_TO_DEG));
    }

    void look(float yaw, float pitch) {
        hasLook = true;
        wantYaw = yaw;
        wantPitch = Mth.clamp(pitch, -89, 89);
    }

    /** 目前準心跟目標點差幾度。 */
    double angleTo(Vec3 target) {
        Vec3 to = target.subtract(self.getEyePosition()).normalize();
        double dot = Mth.clamp(to.dot(Vec3.directionFromRotation(self.getXRot(), self.getYRot())), -1, 1);
        return Math.acos(dot) * Mth.RAD_TO_DEG;
    }

    /** 走向目標（用找路）。回傳 true = 已到。 */
    boolean walkTo(Vec3 goal, double near) {
        return walk(goal, near, false);
    }

    private boolean walk(Vec3 goal, double near, boolean anyHeight) {
        boolean arrived = nav.moveTo(goal, near, anyHeight, now);
        move = nav.move;
        jump = nav.jump;
        sprint = true;
        return arrived;
    }

    /** 非交戰的長距離移動：切近戰武器拿移速，接近了再換回槍。目標高度是確定的（會找路到那一層）。 */
    void travel(Vec3 goal, double near) {
        equipForTravel(goal);
        walk(goal, near, false);
    }

    /** 同上，但目標只有水平位置（高度不重要）。 */
    void travelFlat(Vec3 goal, double near) {
        Vec3 flat = new Vec3(goal.x, self.getY(), goal.z);
        equipForTravel(flat);
        walk(flat, near, true);
    }

    private void equipForTravel(Vec3 goal) {
        double dist = goal.distanceTo(self.position());
        boolean calm = senses.alert == null && senses.contacts.values().stream().noneMatch(c -> now - c.seenTick < 100);
        if (calm && dist > 8 && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) {
            select(HotbarRules.PISTOL, Prio.TRAVEL);
        } else {
            int gun = combat.bestGunSlot(20);
            if (gun >= 0) select(gun, Prio.TRAVEL);
        }
    }

    /** 立刻把準心對到某一點（開槍瞄準用，沒有轉身速度限制）。 */
    void snapLook(Vec3 target) {
        lookAt(target);
        self.setYRot(wantYaw);
        self.setXRot(wantPitch);
        self.setYHeadRot(wantYaw);
        self.setYBodyRot(wantYaw);
    }

    /** 下樓梯時貼著斜坡走（上樓時不做，避免被往下拉）。 */
    void stickToStairs(boolean wasOnGround) {
        if (!nav.descending || !wasOnGround || self.onGround() || jump || self.getDeltaMovement().y > 0.01) return;
        if (self.serverLevel().noCollision(self, self.getBoundingBox().move(0, -0.62, 0))) return;
        self.move(MoverType.SELF, new Vec3(0, -0.62, 0));
        self.setOnGround(true);
    }

    /** 手持欄位的優先級（後面的比較高）：跑圖 → 打玻璃 → 交戰 → 使用醫療品／投擲物。 */
    enum Prio { TRAVEL, GLASS, COMBAT, USE }

    /** 一般情況兩次切換之間至少隔 1 秒。 */
    private static final int SWITCH_COOLDOWN = 20;

    /**
     * 全部子系統唯一的切換手持格子入口（仲裁器）。切到槍會照玩家流程拔槍。回傳現在手上是不是那一格。
     *   同一 tick 低優先級不能蓋掉高優先級；切換後 1 秒內不再切換，
     *   只有「使用醫療品／投擲物」或「突然要開火但手上不是槍」可以打破冷卻。
     */
    boolean select(int slot, Prio prio) {
        Inventory inv = self.getInventory();
        if (grantedTick != now) {
            grantedTick = now;
            granted = prio;
        } else if (prio.compareTo(granted) < 0) {
            return inv.selected == slot;
        } else {
            granted = prio;
        }
        if (inv.selected == slot) return true;
        if (prio.compareTo(Prio.GLASS) < 0 && now < glassUntil) return false; // 打玻璃中
        if (self.isUsingItem() && prio != Prio.USE) return false; // 吃藥、投擲中不能被切走
        boolean urgent = prio == Prio.USE || (prio == Prio.COMBAT && !AiItems.isGun(inv.getSelected()));
        if (!urgent && now - lastSwitch < SWITCH_COOLDOWN) return false;
        self.stopUsingItem();
        TaczBot.aim(self, false);
        inv.selected = slot;
        lastSwitch = now;
        if (AiItems.isGun(inv.getItem(slot))) TaczBot.draw(self);
        return true;
    }

    /** 拿近戰武器打破擋路的玻璃（跟玩家用刀打玻璃同一個判定）。 */
    private void breakGlass(BlockPos pos) {
        glassUntil = now + 10;
        if (self.getInventory().selected != HotbarRules.PISTOL) {
            if (!select(HotbarRules.PISTOL, Prio.GLASS)) { // 切換冷卻中：先站著等
                move = Vec3.ZERO;
                jump = false;
                return;
            }
            nextSwing = now + 8; // 拔刀時間
        }
        Vec3 d = Vec3.atCenterOf(pos).subtract(self.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        if (now >= nextSwing) {
            nextSwing = now + 14;
            self.swing(InteractionHand.MAIN_HAND, true);
            MeleeGlassPacket.tryBreakGlassAtAim(self);
        }
    }

    private void apply() {
        if (nav.breaking != null) breakGlass(nav.breaking);
        if (nav.forceYaw != null) { // 翻爬要正對牆壁
            float yaw = nav.forceYaw;
            self.setYRot(yaw);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
            hasLook = false;
        }
        // 樓梯上不做戰鬥橫移；找路走的方向再過一次邊緣防踩空
        if (move != nav.move && self.onGround() && nav.stairFooting()) {
            move = Vec3.ZERO;
            jump = false;
        } else {
            move = nav.guardLedge(move, now);
        }
        if (nav.forceYaw == null && !hasLook && move.lengthSqr() > 0.01) {
            look((float) (Mth.atan2(move.z, move.x) * Mth.RAD_TO_DEG) - 90f, 0);
        }
        if (hasLook) {
            float yaw = Mth.approachDegrees(self.getYRot(), wantYaw, TURN_RATE);
            float pitch = Mth.approachDegrees(self.getXRot(), wantPitch, TURN_RATE);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
        }
        float rad = self.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(rad), cos = Mth.cos(rad);
        boolean crouch = wantCrouch || nav.posture == AiPathfinder.Posture.CROUCH;
        boolean prone = nav.posture == AiPathfinder.Posture.PRONE;
        if (!BattleRoyaleMode.get().isDowned(self.getUUID()) && prone != ProneManager.isProne(self.getUUID())) {
            ProneManager.toggle(self); // 跟玩家同一個趴下鍵（冷卻、頭頂空間檢查照舊）
        }
        boolean crawling = self.getPose() == Pose.SWIMMING;
        if (crawling) crouch = false;
        self.setShiftKeyDown(crouch);
        // 使用物品、蹲下、趴下時跟玩家一樣變慢
        float slow = self.isUsingItem() ? 0.2f : crouch || crawling ? 0.3f : 1f;
        self.zza = (float) (move.x * -sin + move.z * cos) * slow;
        self.xxa = (float) (move.x * cos + move.z * sin) * slow;
        self.setSprinting(sprint && self.zza > 0.7f && !self.isUsingItem() && !crouch && !crawling && !nav.onStairs && !nav.walkOnly);
        // 門口、低天花板下一律不跳（會撞頭原地蹦）
        if (jump && nav.forceYaw == null && nav.jumpForbidden(move)) jump = false;
        self.setJumping(jump);
    }

    // ── 圈與巡邏 ─────────────────────────────────────────────────────────────

    private boolean shouldMoveIn(Circle c) {
        double r = c.nextRadius();
        if (r < 0) return c.isOutside(self.getX(), self.getZ());
        double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
        boolean outsideNext = dx * dx + dz * dz > (r * 0.85) * (r * 0.85);
        return outsideNext && (c.isShrinking() || c.secondsLeft() < 45);
    }

    /** 下一圈裡的集合點（同隊同一側）。 */
    private Vec3 zoneGoal(Circle c) {
        double r = Math.max(0, c.nextRadius());
        double angle = (AiSquad.of(self.getUUID()).hashCode() & 0xFFFF) / 65535.0 * Math.PI * 2;
        return new Vec3(c.nextX() + Math.cos(angle) * r * 0.45, self.getY(), c.nextZ() + Math.sin(angle) * r * 0.45);
    }

    private void patrol(BattleRoyaleMode br, @Nullable Circle circle) {
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return;
        if (wander == null || now > wanderUntil || nav.failed()) {
            List<BlockPos> near = new ArrayList<>();
            for (BlockPos p : map.lootPoints) {
                if (circle != null && circle.isOutside(p.getX(), p.getZ())) continue;
                double d = p.distSqr(self.blockPosition());
                if (d > 20 * 20 && d < 140 * 140) near.add(p);
            }
            wander = near.isEmpty()
                ? new Vec3(circle != null ? circle.nextX() : map.centerX, self.getY(), circle != null ? circle.nextZ() : map.centerZ)
                : Vec3.atBottomCenterOf(near.get(self.getRandom().nextInt(near.size())));
            wanderFlat = near.isEmpty();
            wanderUntil = now + 600;
            nav.stop();
        }
        Vec3 goal = wander;
        if (wanderFlat) travelFlat(goal, 3);
        else travel(goal, 3);
        if (new Vec3(goal.x, self.getY(), goal.z).distanceToSqr(self.position()) < 16 && Math.abs(goal.y - self.getY()) < 4) wander = null;
    }

    // ── 登機與跳傘 ───────────────────────────────────────────────────────────

    private Vec3 landing(BattleRoyaleMode br) {
        AiSquad squad = AiSquad.of(self.getUUID());
        if (squad.landing != null) return squad.landing;
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return self.position();
        Vec3 from = br.planePosition(), dir = br.planeDirection();
        double remaining = br.planeRemaining();
        List<BlockPos> reachable = new ArrayList<>();
        for (BlockPos p : map.lootPoints) {
            double dx = p.getX() - from.x, dz = p.getZ() - from.z;
            double along = dx * dir.x + dz * dir.z, side = Math.abs(dx * dir.z - dz * dir.x);
            if (along > 0 && along < remaining && side < Math.min(160, map.radius * 0.7)) reachable.add(p);
        }
        squad.landing = reachable.isEmpty() ? new Vec3(map.centerX, 0, map.centerZ)
            : Vec3.atBottomCenterOf(reachable.get(self.getRandom().nextInt(reachable.size())));
        return squad.landing;
    }

    private void tickPlane(BattleRoyaleMode br) {
        Vec3 target = landing(br);
        Vec3 from = br.planePosition(), dir = br.planeDirection();
        double along = (target.x - from.x) * dir.x + (target.z - from.z) * dir.z;
        if (along > 25 && br.planeRemaining() > 15) {
            jumpAt = -1;
            return;
        }
        if (jumpAt < 0) jumpAt = now + self.getRandom().nextInt(10); // 隊友前後幾乎同時跳
        if (now >= jumpAt) br.onSkydiveKey(self);
    }

    private void tickDrop(BattleRoyaleMode br) {
        Vec3 target = hasLanded ? self.position() : landing(br);
        List<AiPlayer> mates = AiSquad.mates(self);
        double a = Math.max(0, mates.indexOf(self)) * Math.PI / 2;
        double spread = hasLanded ? 0 : 3; // 同隊落點稍微散開
        double dx = target.x + Math.cos(a) * spread - self.getX(), dz = target.z + Math.sin(a) * spread - self.getZ();
        double h = Math.sqrt(dx * dx + dz * dz);
        boolean chute = br.isChuteOpen(self.getUUID());
        double speed = Math.min(chute ? 0.35 : 1.1, h / (chute ? 10 : 6));
        double vy = chute ? -0.32 : (h < 25 ? -1.0 : -0.45);
        dropVelocity = h < 0.2 ? new Vec3(0, vy, 0) : new Vec3(dx / h * speed, vy, dz / h * speed);
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        self.zza = 0;
        self.xxa = 0;
        self.setJumping(false);
    }

    /** 物理跑完後：翻爬照軌跡移動；跳傘中用自己算的速度覆蓋這 tick 的移動。 */
    void afterPhysics(Vec3 before) {
        if (nav.climbEnd != null) {
            Vec3 at = WallClimb.serverClimbPos(self);
            boolean finished = at == null;
            if (finished && self.position().distanceToSqr(nav.climbEnd) < 4
                && !BattleRoyaleMode.get().isDowned(self.getUUID())) at = nav.climbEnd; // 最後一步站上平台
            if (at != null) {
                self.setPos(at.x, at.y, at.z);
                self.setDeltaMovement(Vec3.ZERO);
                self.fallDistance = 0;
            }
            if (finished) {
                self.setOnGround(true);
                nav.climbEnd = null;
            }
            return;
        }
        if (dropVelocity == null || !BattleRoyaleMode.get().isAirborne(self.getUUID())) return;
        self.setPos(before.x, before.y, before.z);
        self.move(MoverType.SELF, dropVelocity);
        self.setDeltaMovement(Vec3.ZERO);
        self.fallDistance = 0;
    }
}
