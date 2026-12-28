package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.br.ai.AISoundEventBus.Kind;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiHearing.java
 * 目的: 一位 AI 聽到的聲音與對應反應。聲音只有「種類＋大概位置」，不會產生敵人鎖定。
 *   投擲預備聲 → 立刻離開原地拉開距離；補血聲 → 前壓收割；近處槍聲、爆炸、破窗開門、腳步 → 轉向聲源架槍警戒。
 *   遠處（30～64 格）的交火聲交給勸架判斷（AiThirdParty）。
 */
final class AiHearing {

    record Heard(Kind kind, Vec3 pos, long tick) {}

    private static final int KEEP = 200;

    private final AiBrain brain;
    private final AiPlayer self;
    private final List<Heard> sounds = new ArrayList<>();
    // 投擲規避
    @Nullable private Vec3 evadeSpot;
    private long evadeUntil, evadedTick;
    // 目前在處理的聲音
    @Nullable private Heard focus;
    private long focusUntil;
    /** 剛處理過的位置，短時間內同一處的聲音不再理（避免一直停在原地）。 */
    @Nullable private Vec3 handled;
    private long handledUntil;

    AiHearing(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    void add(Kind kind, Vec3 pos) {
        if (brain.status.deaf || brain.status.blind) return; // 耳鳴聽不清
        long now = self.server.getTickCount();
        sounds.removeIf(h -> now - h.tick() > KEEP);
        if (sounds.size() > 80) sounds.remove(0);
        sounds.add(new Heard(kind, pos, now));
    }

    /** 最近 KEEP tick 內聽到的聲音（舊的在前）。 */
    List<Heard> recent() {
        sounds.removeIf(h -> brain.now - h.tick() > KEEP);
        return sounds;
    }

    int count() { return sounds.size(); }

    /** 最近 ticks 內是否聽到槍聲、爆炸或倒地聲（用來判斷附近是不是交火區）。 */
    boolean recentCombat(int ticks) {
        for (Heard h : sounds) {
            if (brain.now - h.tick() <= ticks && (h.kind() == Kind.GUNFIRE || h.kind() == Kind.EXPLOSION || h.kind() == Kind.DOWNED)) return true;
        }
        return false;
    }

    /** 有還沒處理的投擲預備聲（緊急中斷）。 */
    boolean newThrow() {
        for (Heard h : sounds) {
            if (h.kind() == Kind.THROW && h.tick() > evadedTick && brain.now - h.tick() <= 1) return true;
        }
        return false;
    }

    // ── 轉角提前開火 ─────────────────────────────────────────────────────────

    @Nullable private Vec3 prefireAt;
    private long prefireUntil, fireUntil, prefireUsed;

    /**
     * 10 格內牆後／門後的敵人正在換彈或打藥：壓上去，繞出轉角、推開門看得到聲源位置的瞬間先開火 0.5 秒。
     */
    boolean tickPrefire(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (target != null && target.visible) { // 看到人了：交給正常交戰
            prefireAt = null;
            return false;
        }
        if (prefireAt == null) {
            if (self.getHealth() < self.getMaxHealth() * 0.4f || brain.combat.bestGunSlot(6) < 0) return false;
            for (Heard h : recent()) {
                if ((h.kind() != Kind.HEAL && h.kind() != Kind.RELOAD) || h.tick() <= prefireUsed || now - h.tick() > 20
                    || h.pos().distanceToSqr(self.position()) > 10 * 10) continue;
                if (brain.senses.canSee(self.getEyePosition(), h.pos().add(0, 1.2, 0))) continue; // 沒隔牆不用預射
                prefireAt = h.pos();
                prefireUntil = now + 60;
                fireUntil = 0;
            }
            if (prefireAt == null) return false;
        }
        Vec3 point = prefireAt.add(0, 1.2, 0);
        if (now > prefireUntil || (fireUntil > 0 && now > fireUntil) || (fireUntil == 0 && brain.nav.failed())) {
            prefireAt = null;
            prefireUsed = now + 40;
            return false;
        }
        if (fireUntil == 0) {
            if (brain.senses.canSee(self.getEyePosition(), point)) {
                fireUntil = now + 10;
            } else {
                int gun = brain.combat.bestGunSlot(6);
                if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
                brain.walkTo(prefireAt, 1.0);
                brain.sprint = false;
                brain.lookAt(point);
                return true;
            }
        }
        brain.combat.fireAtPoint(point);
        return true;
    }

    /** 每 tick 由 AiBrain.think 呼叫：每 2 tick（依實體 ID 錯開）掃一次，看到會傷到自己的投擲物就回傳 true（緊急中斷戰術重評）。 */
    boolean pollThrown() {
        if (brain.now >= evadedTick && (brain.now + self.getId()) % 2 == 0) seenLanding = scanThrown();
        return seenLanding != null && brain.now >= evadedTick;
    }

    /** 被爆炸傷到：朝爆點（帶誤差的方向）的反方向移動約 30 tick，並換離目前位置。 */
    void evadeBlast(Vec3 towardBurst) {
        blastDir = towardBurst; // 依強度的保命反應時間到了才動（tickEvade 處理）
    }

    /** 等反應時間的爆炸方向；null＝沒有待處理。 */
    @Nullable private Vec3 blastDir;

    private void startBlastEvade(Vec3 towardBurst) {
        Vec3 away = new Vec3(-towardBurst.x, 0, -towardBurst.z);
        away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
        evadeSpot = brain.zoneClamp(self.position().add(away.scale(8)));
        evadeUntil = brain.now + 30;
        brain.combat.dropCover();
        brain.nav.stop();
    }

    /** 聽到拉插銷：馬上離開掩體死角、拉開距離。 */
    boolean tickEvade() {
        boolean pending = false;
        if (blastDir != null) { // 被爆炸傷到：保命反應時間到了才離開（弱慢、惡夢幾乎立刻）
            pending = true;
            if (AiReactionHelper.check(self, AiReactionHelper.Channel.GRENADE_DODGE, true, brain.now)) {
                AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
                Vec3 dir = blastDir;
                blastDir = null;
                startBlastEvade(dir);
            }
        }
        // 親眼看到、會落在身邊的投擲物：由 pollThrown（每 2 tick、依實體 ID 錯開）掃描，這裡只讀同一份結果
        if (seenLanding != null && brain.now >= evadedTick) {
            pending = true;
            if (AiReactionHelper.check(self, AiReactionHelper.Channel.GRENADE_DODGE, true, brain.now)) {
                AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
                evadedTick = brain.now + 60;
                evadeSpot = brain.zoneClamp(dodgeSpot(seenLanding, self.position(), 9));
                evadeUntil = brain.now + 50;
                seenLanding = null;
                brain.combat.dropCover();
                brain.nav.stop();
            }
        }
        for (Heard h : recent()) {
            // 聲音備援：依保命反應時間到了才閃；有效期加上最長反應時間，弱 AI 才來得及動作
            if (h.kind() != Kind.THROW || h.tick() <= evadedTick || brain.now - h.tick() > 20 + AiReactionHelper.MAX_DELAY) continue;
            pending = true;
            if (!AiReactionHelper.check(self, AiReactionHelper.Channel.GRENADE_DODGE, true, brain.now)) continue;
            AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
            evadedTick = brain.now + 60;
            Vec3 away = new Vec3(self.getX() - h.pos().x, 0, self.getZ() - h.pos().z);
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            evadeSpot = brain.zoneClamp(self.position().add(away.scale(9)));
            evadeUntil = brain.now + 50;
            brain.combat.dropCover();
            brain.nav.stop();
        }
        if (!pending) AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
        if (evadeSpot == null) return false;
        if (brain.now > evadeUntil || brain.nav.failed() || brain.walkTo(evadeSpot, 1.5)) {
            evadeSpot = null;
            return false;
        }
        return true;
    }

    /** 有看得到、會落在身邊的投擲物（扶人中止用）。 */
    boolean grenadeThreat() { return scanThrown() != null; }

    private static final int OPEN_HOLD = 30;
    @Nullable private Vec3 seenLanding;
    /** 手榴彈的殺傷半徑估計（格）；落點在這範圍內才需要躲。 */
    static final double BLAST_RADIUS = 8;

    /** 純規則：以落點為中心，把自己往外推 dist 格（水平）；剛好在落點上就往東。 */
    static Vec3 dodgeSpot(Vec3 landing, Vec3 me, double dist) {
        Vec3 away = new Vec3(me.x - landing.x, 0, me.z - landing.z);
        away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
        return me.add(away.scale(dist));
    }

    /** 純規則：落點在殺傷半徑內才算威脅。 */
    static boolean threatens(Vec3 landing, Vec3 me) {
        return landing.distanceToSqr(me) <= BLAST_RADIUS * BLAST_RADIUS;
    }

    /** 掃描附近親眼看得到、不是煙幕、不是隊友丟的投擲物，回傳會傷到自己的預估落點。 */
    @Nullable
    private Vec3 scanThrown() {
        var box = self.getBoundingBox().inflate(28);
        for (net.minecraft.world.entity.Entity e : self.serverLevel().getEntities(self, box, AiBallistics::isThrowable)) {
            var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            if (com.provinggrounds.compat.SmokeTweaks.isSmoke(e)) continue; // 煙幕不躲
            var owner = e instanceof net.minecraft.world.entity.projectile.Projectile pr ? pr.getOwner() : null;
            if (owner != null && (owner == self || brain.senses.mate(owner.getUUID()))) continue;
            Vec3 at = e.position();
            if (!brain.senses.inView(at) || !brain.senses.canSee(self.getEyePosition(), at)) continue;
            Vec3 land = predictLanding(e);
            if (threatens(land, self.position())) return land;
        }
        return null;
    }

    /** 沿目前速度、重力與阻力模擬飛行，遇到方塊就是落點；最多 80 tick。 */
    private Vec3 predictLanding(net.minecraft.world.entity.Entity e) {
        Vec3 pos = e.position(), v = e.getDeltaMovement();
        for (int i = 0; i < 80; i++) {
            Vec3 next = pos.add(v);
            var hit = self.serverLevel().clip(new net.minecraft.world.level.ClipContext(pos, next,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, e));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) return hit.getLocation();
            pos = next;
            v = new Vec3(v.x * 0.99, (v.y - 0.03) * 0.99, v.z * 0.99);
        }
        return pos;
    }

    private static int priority(Kind kind) {
        return switch (kind) {
            case HEAL -> 5;
            case GUNFIRE, EXPLOSION, DOWNED -> 4;
            case BREAK, RELOAD -> 3;
            case SPRINT -> 2;
            case WALK -> 1;
            case THROW -> 0;
        };
    }

    /** 依聽到的聲音行動。回傳狀態名稱（除錯顯示）；沒有要處理的聲音回傳 null。 */
    @Nullable
    String react() {
        long now = brain.now;
        if (focus != null && now > focusUntil) {
            handled = focus.pos();
            handledUntil = now + 100;
            focus = null;
        }
        for (Heard h : recent()) {
            int p = priority(h.kind());
            if (p == 0 || now - h.tick() > 30) continue;
            double dist = h.pos().distanceTo(self.position());
            if (p == 4 && dist >= 30) continue; // 遠處交火：由勸架判斷
            if (focus != null && p <= priority(focus.kind())) {
                // 同一個聲源持續發聲：更新位置
                if (p == priority(focus.kind()) && h.tick() > focus.tick() && h.pos().distanceToSqr(focus.pos()) < 36) focus = h;
                continue;
            }
            if (p < 5 && handled != null && now < handledUntil && handled.distanceToSqr(h.pos()) < 100) continue;
            focus = h;
            int hold = h.kind() == Kind.HEAL ? 100 : h.kind() == Kind.WALK ? 40 : 60;
            focusUntil = now + (brain.covered() ? hold : Math.min(hold, OPEN_HOLD)); // 露天最多原地架 30 tick
        }
        if (focus == null) return null;
        Vec3 at = focus.pos().add(0, 1.3, 0);
        double dist = focus.pos().distanceTo(self.position());
        int gun = brain.combat.bestGunSlot(dist);
        if (gun < 0) return null;
        brain.select(gun, AiBrain.Prio.COMBAT);
        brain.holdStill();
        if (focus.kind() == Kind.HEAL && self.getHealth() > self.getMaxHealth() * 0.5f) {
            brain.moving();
            boolean arrived = brain.walkTo(focus.pos(), 1.5);
            brain.lookAt(at);
            if (arrived || brain.nav.failed()) focusUntil = now;
            return "聽到補血聲前壓";
        }
        if (brain.arenaListenCrouch()) brain.wantCrouch = true; // 團隊模式：聽到聲音沒看到人就蹲著架槍
        TaczBot.aim(self, dist > 8);
        brain.lookAt(at);
        // 近處交火聲：架一下槍後，全隊狀態好就摸過去
        if (priority(focus.kind()) >= 3 && focusUntil - now < 25 && self.getHealth() > self.getMaxHealth() * 0.7f
            && brain.mode() != SquadMode.SOLO) {
            brain.walkTo(focus.pos(), 6);
            brain.moving();
            if (!self.serverLevel().canSeeSky(self.blockPosition().above())) brain.sprint = false; // 露天照常跑
            if (brain.arenaListenCrouch()) { brain.sprint = false; brain.wantStealthCrouch = true; } // 團隊模式：露天也靜走摸過去
            brain.lookAt(at);
            return "朝聲源摸點";
        }
        return "聽聲架槍";
    }
}
