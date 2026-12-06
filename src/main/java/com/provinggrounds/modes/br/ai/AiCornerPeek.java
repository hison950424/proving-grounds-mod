package com.provinggrounds.modes.br.ai;

import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.core.AirStrafePhysics;
import com.provinggrounds.core.ProneManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: AiCornerPeek.java（計畫書 AK：新增第五種「拉出後蹲下」與五向權重）
 * 目的: 計畫書 AI：轉角橫向側移拉出（Strafe Peek）與四種進階身法。
 *   AI-01 判定：看不到敵人，但敵人最後已知位置（親眼、隊友分享、聲音）25 格內，AI 主動進攻（不殘血、不在用藥／換彈、有槍），
 *     向左或右 1.5～3.0 格橫移就能取得對敵視線 → 進入拉出。全程面朝敵人預瞄（頭胸高度），橫向側移（垂直視線）切出掩體邊緣；
 *     一旦任一 Hitbox 取得視線，仲裁器自然交給交戰模組開火（沿用 AiReactionHelper／偏好部位 0 tick 轉移）。
 *   AI-02 四種身法：直接拉出／跳拉（距邊緣約 0.6～1.0 格起跳）／拉出後趴下（取得視線或抵達露身點立刻趴）／跳趴拉出（起跳後 1～2 tick 空中趴下，
 *     沿橫移方向獲得 AM 的移動方向飛撲（3.0x、2.0x 重力；前方立足地面查到 3.5 格），落地維持趴地）。趴下一律走 ProneManager（AH-02 冷卻同一套，不繞後門）。
 *   AI-03 權重（依難度與距離 D）與降級：趴下冷卻未過→降級；頭頂不足 1 格→不跳；拉出點與前方 2 格沒立足地→不用進階身法；
 *     每次拉出後 40～60 tick 行為冷卻。
 * 執行者：AiArbitrator（search 階段呼叫 {@link #module}）；趴下姿勢由 AiBrain 套用時額外詢問 {@link #wantsProne}。
 */
final class AiCornerPeek {

    enum Variant { NORMAL_PEEK, JUMP_PEEK, PEEK_THEN_PRONE, JUMP_PRONE_DIVE_PEEK, PEEK_THEN_CROUCH }

    private static final double INTEL_RANGE = 25.0;
    private static final int INTEL_TICKS = 80, SOUND_TICKS = 40, MAX_TICKS = 40;

    private final AiBrain brain;
    private final AiPlayer self;
    final IAiTacticalModule module;

    private boolean active;
    private Variant variant = Variant.NORMAL_PEEK;
    @Nullable private java.util.UUID enemyId;
    private Vec3 enemy = Vec3.ZERO, dest = Vec3.ZERO, dir = Vec3.ZERO, originPos = Vec3.ZERO;
    private long startedAt, cooldownUntil, proneHold, crouchHold, jumpTick = -100, airReturnUntil;
    private boolean jumped, airReturnEnabled;

    AiCornerPeek(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
        this.module = IAiTacticalModule.of(c -> canStart(c.target()), c -> tick(c.target()), c -> abort());
    }

    /** 拉出後趴地壓制中：AiBrain 套用姿勢時併入（冷卻與起身仍由 ProneManager 管）。 */
    boolean wantsProne() { return brain.now < proneHold; }

    /** 計畫書 AK：拉出後蹲下壓制中（30～50 tick，目標消滅或失去視線就提早解除；不受 AH-02 趴下冷卻限制）。 */
    boolean wantsCrouch() {
        if (brain.now >= crouchHold) return false;
        if (!self.isAlive()) { crouchHold = 0; return false; }
        if (enemyId != null) {
            AiSenses.Contact c = brain.senses.contacts.get(enemyId);
            if (c == null || (!c.visible && brain.now - c.seenTick > 5)) { crouchHold = 0; return false; }
        }
        return true;
    }

    // ── 判定 ─────────────────────────────────────────────────────────────────

    private boolean canStart(@Nullable AiSenses.Contact target) {
        if (active) return true;
        long now = brain.now;
        if (now < cooldownUntil) return false;
        // 主動接敵：不殘血、不用藥、不換彈、有槍
        if (self.getHealth() < self.getMaxHealth() * 0.4f || self.isUsingItem() || PgGunOps.isReloading(self)
            || brain.combat.bestGunSlot(INTEL_RANGE) < 0) return false;
        Vec3 pos = null;
        java.util.UUID id = null;
        if (target != null && !target.visible && now - target.seenTick <= INTEL_TICKS) {
            pos = target.pos;
            id = target.id;
        } else if (target == null || !target.visible) {
            for (AiHearing.Heard h : brain.hearing.recent()) {
                AISoundEventBus.Kind k = h.kind();
                if (now - h.tick() > SOUND_TICKS || (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT
                    && k != AISoundEventBus.Kind.RELOAD && k != AISoundEventBus.Kind.GUNFIRE)) continue;
                pos = h.pos();
                break;
            }
        }
        if (pos == null || pos.distanceToSqr(self.position()) > INTEL_RANGE * INTEL_RANGE
            || pos.distanceToSqr(self.position()) < 2.5 * 2.5) return false;
        Vec3 chest = pos.add(0, 1.4, 0);
        if (brain.senses.canSee(self.getEyePosition(), chest)) return false; // 已經看得到：交給交戰
        if (!findPeek(pos)) {
            cooldownUntil = now + 20;
            return false;
        }
        enemy = pos;
        enemyId = id;
        originPos = self.position();
        variant = chooseVariant(pos.distanceTo(self.position()));
        airReturnEnabled = false;
        if (variant == Variant.JUMP_PEEK) {
            AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
            airReturnEnabled = (tier == AiDifficultyResolver.Tier.NIGHTMARE && self.getRandom().nextFloat() < 0.45f)
                || (tier == AiDifficultyResolver.Tier.STRONG && self.getRandom().nextFloat() < 0.25f);
        }
        active = true;
        startedAt = now;
        jumped = false;
        airReturnUntil = 0;
        AiMatchStatsTracker.peekTriggered(self.getUUID(), variant, now);
        return true;
    }

    /** 轉角幾何：向左或右 1.5～3.0 格橫移，是否能取得對敵無遮擋視線，且路上與落點可站。 */
    private boolean findPeek(Vec3 pos) {
        Vec3 flat = new Vec3(pos.x - self.getX(), 0, pos.z - self.getZ());
        if (flat.lengthSqr() < 1.0e-4) return false;
        Vec3 view = flat.normalize();
        Vec3 perp = new Vec3(-view.z, 0, view.x);
        int first = self.getRandom().nextBoolean() ? 1 : -1;
        ServerLevel level = self.serverLevel();
        for (int s : new int[] { first, -first }) {
            for (double off : new double[] { 1.5, 2.25, 3.0 }) {
                Vec3 d = perp.scale(s);
                Vec3 p = self.position().add(d.scale(off));
                if (!sweepClear(level, d, off) || !hasFloor(level, p) || !brain.zoneSafe(p)) continue;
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

    private boolean sweepClear(ServerLevel level, Vec3 d, double len) {
        for (double t = 0.5; t <= len + 1.0e-6; t += 0.5) {
            if (!level.noCollision(self, self.getBoundingBox().move(d.x * t, 0, d.z * t))) return false;
        }
        return true;
    }

    /** 這一點腳下 2 格內有實心立足面，沒有岩漿／水。 */
    private boolean hasFloor(ServerLevel level, Vec3 p) {
        BlockPos at = BlockPos.containing(p.x, p.y, p.z);
        for (int dy = 0; dy <= 2; dy++) {
            BlockPos b = at.below(dy);
            if (level.getFluidState(b).is(FluidTags.LAVA)) return false;
            if (level.getBlockState(b.below()).isFaceSturdy(level, b.below(), Direction.UP) && level.getBlockState(b).getCollisionShape(level, b).isEmpty()) {
                return !level.getFluidState(b).is(FluidTags.LAVA);
            }
        }
        return false;
    }

    // ── AI-03 權重與降級 ─────────────────────────────────────────────────────

    private Variant chooseVariant(double dist) {
        AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
        boolean near = dist <= 15;
        // 順序：直接 / 跳拉 / 拉出後蹲下 / 拉出後趴下 / 跳趴（計畫書 AK 五向權重）
        int[] w;
        switch (tier) {
            case NIGHTMARE, STRONG -> w = near ? new int[] { 20, 20, 20, 20, 20 } : new int[] { 45, 10, 25, 15, 5 };
            case MEDIUM -> w = near ? new int[] { 45, 10, 25, 15, 5 } : new int[] { 65, 5, 20, 10, 0 };
            default -> w = new int[] { 100, 0, 0, 0, 0 };
        }
        Variant[] order = { Variant.NORMAL_PEEK, Variant.JUMP_PEEK, Variant.PEEK_THEN_CROUCH, Variant.PEEK_THEN_PRONE, Variant.JUMP_PRONE_DIVE_PEEK };
        int roll = self.getRandom().nextInt(100), acc = 0, pick = 0;
        for (int i = 0; i < w.length; i++) {
            acc += w[i];
            if (roll < acc) { pick = i; break; }
        }
        Variant v = order[pick];
        ServerLevel level = self.serverLevel();
        boolean floorAhead = hasFloor(level, dest.add(dir.scale(2.0)));
        boolean canJump = floorAhead && level.noCollision(self, self.getBoundingBox().move(0, 1.0, 0)); // 頭頂 1 格＋前方 2 格立足
        boolean canProne = ProneManager.canProneNow(self); // AH-02 冷卻
        // AM-03：飛撲 3.0x，跳趴前方立足地面要檢查到 3.5 格
        boolean diveFloor = floorAhead && hasFloor(level, dest.add(dir.scale(1.0))) && hasFloor(level, dest.add(dir.scale(3.5)));
        // 降級鏈：被擋時優先降成「拉出後蹲下」（不受趴下冷卻與跳躍淨空限制，只要前方有立足地），其次直接拉出
        Variant fallback = floorAhead ? Variant.PEEK_THEN_CROUCH : Variant.NORMAL_PEEK;
        switch (v) {
            case JUMP_PEEK -> { if (!canJump) v = fallback; }
            case PEEK_THEN_PRONE -> { if (!canProne) v = fallback; }
            case JUMP_PRONE_DIVE_PEEK -> { if (!canJump) v = fallback; else if (!canProne || !diveFloor) v = Variant.JUMP_PEEK; }
            case PEEK_THEN_CROUCH -> { if (!floorAhead) v = Variant.NORMAL_PEEK; }
            default -> { }
        }
        return v;
    }

    // ── 執行 ─────────────────────────────────────────────────────────────────

    private boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (!active) return false;
        if (target != null && target.visible) { abort(); return false; } // 取得視線：交戰接手
        if (now - startedAt > MAX_TICKS || !self.onGround() && !jumped) { end(); return false; }
        int gun = brain.combat.bestGunSlot(INTEL_RANGE);
        if (gun < 0) { end(); return false; }
        brain.select(gun, AiBrain.Prio.COMBAT);
        PgGunOps.aim(self, true);
        brain.snapLook(enemy.add(0, 1.4, 0)); // 全程面朝敵方預瞄
        brain.move = dir;                      // 橫向側移（垂直視線）
        brain.sprint = false;
        brain.state = "[戰術: 轉角橫移拉出 " + variant.name() + "]";

        double rem = Math.hypot(dest.x - self.getX(), dest.z - self.getZ());
        boolean jumpVariant = variant == Variant.JUMP_PEEK || variant == Variant.JUMP_PRONE_DIVE_PEEK;
        if (jumpVariant && !jumped && self.onGround() && rem <= 1.0 && rem >= 0.4) {
            brain.jump = true;
            jumped = true;
            jumpTick = now;
            if (variant == Variant.JUMP_PRONE_DIVE_PEEK) ProneManager.setMoveIntent(self, dir); // AM-03：沿轉角開口方向飛撲
        }
        if (variant == Variant.JUMP_PEEK && airReturnEnabled && jumped && !self.onGround() && now - jumpTick >= 4) {
            airReturnUntil = now + 12;
        }
        if (variant == Variant.JUMP_PRONE_DIVE_PEEK && jumped && !self.onGround() && now - jumpTick >= 1 && now - jumpTick <= 3) {
            proneHold = now + 40; // 離地 1～2 tick 後空中趴下 → ProneManager 啟動 AH-01 飛撲
        }
        if (variant == Variant.PEEK_THEN_PRONE && rem < 0.3) proneHold = now + 40;
        if (variant == Variant.PEEK_THEN_CROUCH && rem < 0.3) startCrouch();
        if (rem < 0.3 && !jumped) { end(); return false; } // 到露身點卻沒看到人：收尾（冷卻後再評估）
        return true;
    }

    /** 蹲下壓制 30～50 tick。 */
    private void startCrouch() { crouchHold = brain.now + 30 + self.getRandom().nextInt(21); }

    private void end() {
        active = false;
        cooldownUntil = brain.now + 40 + self.getRandom().nextInt(21);
    }

    /** Phase 1 [P1-01]：高難度 AI 跳拉偵察或誘槍後，於滯空中透過空中急停／弧線折返掩體後方。 */
    void tickAirReturn() {
        if (brain.now > airReturnUntil || self.onGround()) {
            if (self.onGround()) airReturnUntil = 0;
            return;
        }
        AirStrafePhysics.applyAiPeekAirReturn(self, originPos);
    }

    private void abort() {
        if (!active) return;
        if (variant == Variant.JUMP_PEEK && airReturnEnabled && jumped && !self.onGround()) {
            airReturnUntil = brain.now + 12;
        }
        // 被交戰接手：拉出後趴下型在取得視線的當下趴下
        if (variant == Variant.PEEK_THEN_PRONE && enemyId != null) {
            AiSenses.Contact c = brain.senses.contacts.get(enemyId);
            if (c != null && c.visible && ProneManager.canProneNow(self)) proneHold = brain.now + 40;
        }
        if (variant == Variant.PEEK_THEN_CROUCH && enemyId != null) {
            AiSenses.Contact c = brain.senses.contacts.get(enemyId);
            if (c != null && c.visible) startCrouch(); // 露頭取得視線的瞬間蹲下
        }
        end();
    }
}
