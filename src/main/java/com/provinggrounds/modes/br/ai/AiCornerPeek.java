package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.AirStrafePhysics;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallMovementMath;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: AiCornerPeek.java
 * 目的: 轉角側移拉出。看不到敵人但知道 25 格內的大概位置、橫移 1.5～3 格就看得到時，
 *       面朝敵人預瞄、橫著切出掩體。五種做法：直接、跳拉、拉出後蹲下、拉出後趴下、跳起飛撲；權重依強度與距離。
 *       看到人的當下交給交戰模組開火（反應時間照舊）。強以上的跳拉有機率在空中折返掩體。
 * 執行者：AiArbitrator 的警戒狀態呼叫 tick；AiBrain 每 tick 呼叫 frame，並把 wantsProne／wantsCrouch 併入姿勢。
 */
final class AiCornerPeek {

    enum Variant {
        NORMAL("直接"), JUMP("跳拉"), CROUCH("蹲下"), PRONE("趴下"), JUMP_DIVE("飛撲");
        final String label;
        Variant(String label) { this.label = label; }
    }

    private static final double RANGE = 25;
    private static final int MAX_TICKS = 40;

    private final AiBrain brain;
    private final AiPlayer self;
    private boolean active, jumped, returns;
    private Variant variant = Variant.NORMAL;
    @Nullable private UUID enemyId;
    private Vec3 enemy = Vec3.ZERO, dest = Vec3.ZERO, dir = Vec3.ZERO, origin = Vec3.ZERO;
    private long startedAt, lastTick, nextAt, proneUntil, crouchUntil, jumpTick, returnUntil;

    AiCornerPeek(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    void reset() {
        active = false;
        nextAt = proneUntil = crouchUntil = returnUntil = 0;
    }

    boolean wantsProne() { return brain.now < proneUntil && !brain.arbitrator.retreating(); }

    /** 拉出後蹲著壓制；目標消失就提早站起來。 */
    boolean wantsCrouch() {
        if (brain.now >= crouchUntil || brain.arbitrator.retreating()) return false;
        AiSenses.Contact c = enemyId == null ? null : brain.senses.contacts.get(enemyId);
        if (enemyId != null && (c == null || (!c.visible && brain.now - c.seenTick > 5))) crouchUntil = 0;
        return brain.now < crouchUntil;
    }

    /** 各做法的權重（直接、跳拉、蹲下、趴下、飛撲），合計 100。中級不可以進攻飛撲，那一份給「直接」。 */
    static int[] weights(AiDifficultyResolver.Tier tier, boolean near) {
        return switch (tier) {
            case NIGHTMARE, STRONG -> near ? new int[] { 20, 20, 20, 20, 20 } : new int[] { 45, 10, 25, 15, 5 };
            case MEDIUM -> near ? new int[] { 50, 10, 25, 15, 0 } : new int[] { 65, 5, 20, 10, 0 };
            case WEAK -> new int[] { 100, 0, 0, 0, 0 };
        };
    }

    /** 警戒狀態每 tick 呼叫；回傳 true＝這 tick 在拉出。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (!active && !start(target)) return false;
        int gun = brain.combat.bestGunSlot(RANGE);
        double left = (dest.x - self.getX()) * dir.x + (dest.z - self.getZ()) * dir.z;
        boolean landed = jumped && self.onGround() && now - jumpTick > 2;
        if (gun < 0 || now - startedAt > MAX_TICKS || landed || (!self.onGround() && !jumped)) {
            end();
            return false;
        }
        lastTick = now;
        brain.select(gun, AiBrain.Prio.COMBAT);
        TaczBot.aim(self, true);
        brain.snapLook(enemy.add(0, 1.4, 0));
        brain.move = dir;
        brain.precisionStep = true; // 微操不可以改方向
        brain.sprint = false;
        brain.state = "轉角拉出（" + variant.label + "）";
        boolean jumps = variant == Variant.JUMP || variant == Variant.JUMP_DIVE;
        if (jumps && !jumped && self.onGround() && left <= 1.0) {
            brain.jump = true;
            jumped = true;
            jumpTick = now;
        }
        if (jumped && !self.onGround()) {
            if (variant == Variant.JUMP_DIVE && now - jumpTick <= 3 && ProneManager.canProneNow(self)) {
                ProneManager.setMoveIntent(self, dir);
                proneUntil = now + 40;
                brain.movement.used();
            }
            if (returns && now - jumpTick >= 4) returnUntil = now + 12;
        }
        if (!jumped && left < 0.3) { // 到了露身點還沒看到人
            settle();
            end();
        }
        return true;
    }

    /** 每 tick：空中折返；被交戰或其他行為接手時收尾。 */
    void frame() {
        long now = brain.now;
        if (active && lastTick != now) {
            if (returns && jumped && !self.onGround()) returnUntil = now + 12;
            AiSenses.Contact seen = enemyId == null ? brain.target() : brain.senses.contacts.get(enemyId);
            if (seen != null && seen.visible) { // 看到人的當下蹲下或趴下
                enemyId = seen.id;
                settle();
            }
            end();
        }
        if (now > returnUntil) return;
        if (self.onGround()) {
            returnUntil = 0;
            return;
        }
        AirStrafePhysics.applyAiPeekAirReturn(self, origin);
        brain.move = dir.scale(-1);
    }

    private void settle() {
        if (variant == Variant.CROUCH) crouchUntil = brain.now + 30 + self.getRandom().nextInt(21);
        if (variant == Variant.PRONE && ProneManager.canProneNow(self)) proneUntil = brain.now + 40;
    }

    private void end() {
        active = false;
        nextAt = brain.now + 40 + self.getRandom().nextInt(21);
    }

    // ── 判定 ─────────────────────────────────────────────────────────────────

    private boolean start(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (now < nextAt || (target != null && target.visible)) return false;
        if (!self.onGround() || self.getHealth() < self.getMaxHealth() * 0.4f || self.isUsingItem() || brain.combat.throwing()
            || TaczBot.isReloading(self) || brain.nav.stairFooting() || brain.combat.bestGunSlot(RANGE) < 0) return false;
        Vec3 pos = null;
        UUID id = null;
        if (target != null && !target.rough && now - target.seenTick <= 80) {
            pos = target.pos;
            id = target.id;
        } else {
            for (AiHearing.Heard h : brain.hearing.recent()) {
                AISoundEventBus.Kind k = h.kind();
                if (now - h.tick() <= 40 && (k == AISoundEventBus.Kind.WALK || k == AISoundEventBus.Kind.SPRINT
                    || k == AISoundEventBus.Kind.RELOAD || k == AISoundEventBus.Kind.GUNFIRE)) {
                    pos = h.pos();
                    break;
                }
            }
        }
        if (pos == null) return false;
        double dist = pos.distanceTo(self.position());
        if (dist > RANGE || dist < 2.5) return false;
        nextAt = now + 20; // 射線檢查不必每 tick 做
        if (brain.senses.canSee(self.getEyePosition(), pos.add(0, 1.4, 0)) || !findSpot(pos)) return false;
        enemy = pos;
        enemyId = id;
        origin = self.position();
        variant = choose(dist);
        AiDifficultyResolver.Tier tier = brain.movement.tier();
        float back = tier == AiDifficultyResolver.Tier.NIGHTMARE ? 0.45f : tier == AiDifficultyResolver.Tier.STRONG ? 0.25f : 0;
        returns = variant == Variant.JUMP && self.getRandom().nextFloat() < back;
        active = true;
        jumped = false;
        startedAt = now;
        returnUntil = 0;
        return true;
    }

    /** 往左或右橫移 1.5～3 格，路上走得過、落點安全，而且看得到敵人的位置。 */
    private boolean findSpot(Vec3 pos) {
        Vec3 view = pos.subtract(self.position()).multiply(1, 0, 1);
        if (view.lengthSqr() < 1.0e-4) return false;
        view = view.normalize();
        int first = self.getRandom().nextBoolean() ? 1 : -1;
        for (int side : new int[] { first, -first }) {
            Vec3 d = new Vec3(-view.z, 0, view.x).scale(side);
            for (double off : new double[] { 1.5, 2.25, 3.0 }) {
                Vec3 p = self.position().add(d.scale(off));
                if (!walkable(d, off)) break; // 近的都過不去，遠的更不用看
                Vec3 eye = p.add(0, self.getEyeHeight(), 0);
                if (brain.senses.canSee(eye, pos.add(0, 1.4, 0)) || brain.senses.canSee(eye, pos.add(0, 0.9, 0))) {
                    dest = p;
                    dir = d;
                    return true;
                }
            }
        }
        return false;
    }

    private boolean walkable(Vec3 d, double len) {
        for (double t = 0.5; t <= len + 0.01; t += 0.5) {
            Vec3 at = self.position().add(d.scale(t));
            if (!self.serverLevel().noCollision(self, self.getBoundingBox().move(d.x * t, 0.02, d.z * t))
                || !AiMovementTacticsEvaluator.safeGround(self.serverLevel(), at, 1)) return false;
        }
        return brain.zoneSafe(self.position().add(d.scale(len)));
    }

    /** 抽一種做法；條件不足就降級。 */
    private Variant choose(double dist) {
        AiDifficultyResolver.Tier tier = brain.movement.tier();
        int[] w = weights(tier, dist <= 15);
        int roll = self.getRandom().nextInt(100), pick = 0;
        while (pick < w.length - 1 && roll >= w[pick]) roll -= w[pick++];
        Variant v = Variant.values()[pick];
        boolean floor = AiMovementTacticsEvaluator.safeGround(self.serverLevel(), dest.add(dir.scale(2)), 2);
        boolean canJump = floor && self.serverLevel().noCollision(self, self.getBoundingBox().move(0, 1.0, 0));
        Variant fallback = floor ? Variant.CROUCH : Variant.NORMAL;
        return switch (v) {
            case JUMP -> canJump ? v : fallback;
            case CROUCH -> fallback;
            case PRONE -> ProneManager.canProneNow(self) ? v : fallback;
            case JUMP_DIVE -> !canJump ? fallback
                : AiMovementTacticsEvaluator.diveAllowed(tier, false, false) && brain.movement.ready(AiMovementTacticsEvaluator.Skill.DIVE)
                    && ProneManager.canProneNow(self)
                    && brain.movement.safePath(dest, dir, WallMovementMath.DIVE_TARGET_DISTANCE, 2.0, 2) ? v : Variant.JUMP;
            default -> v;
        };
    }
}
