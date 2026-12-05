package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.core.WallMovementMath;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.ActionLock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiMovementTacticsEvaluator.java
 * 目的: 計畫書 AV-02／AV-03 統一 AI 身法戰術決策與分級權限控制器（純伺服器端／無任何客戶端依賴）：
 *   - 集中管控 [弱]／[中]／[強]／[惡夢] 四階難度的五項身法權限、單次冷卻（120／80／50／30 ticks）、
 *     連段上限（1／1／2／3 段）、視角預轉精度（45° ～ 65°）與觸發機率；
 *   - 將 攀爬、窺探、貼牆滑行、蹬牆跳、飛撲 精準綁定至四大戰術情境：
 *     1. 轉角與掩體偵察拉槍（窺探 + 蹬牆跳，線索 &lt; 25 格、掃描 12 ～ 25 ticks）；
 *     2. 房區突擊與矮縫滲透（1.0 趴下 / 1.5 蹲下淨空滲透 + [惡夢] 門框 3.5 ～ 4.5 格破點飛撲）；
 *     3. 殘血（&lt; 40%）撤退與遠距防狙擊（3.5 ～ 6.0 格飛撲入掩體 + 斜後方蹬牆跳接飛撲 6.0 格逃生）；
 *     4. 高樓迫降與制高點轉移（>= 3.5 格跳落貼牆滑行 + 空中變向蹬牆跳）。
 */
public final class AiMovementTacticsEvaluator {

    /** 五項核心身法動作。 */
    public enum Skill {
        CLIMB,
        PEEK,
        WALL_JUMP,
        WALL_SLIDE,
        DIVE
    }

    /** 四大戰術情境（AV-03）。 */
    public enum Scenario {
        CORNER_PEEK_WALL_JUMP,
        BREACH_INFILTRATION,
        RETREAT_ANTI_SNIPER,
        HIGH_DROP_SLIDE
    }

    public static final double CORNER_CLUE_RANGE = 25.0;
    public static final int PEEK_SCAN_MIN_TICKS = 12;
    public static final int PEEK_SCAN_MAX_TICKS = 25;
    public static final double DOORWAY_BREACH_MIN_DIST = 3.5;
    public static final double DOORWAY_BREACH_MAX_DIST = 4.5;
    public static final double RETREAT_COVER_MIN_DIST = 3.5;
    public static final double RETREAT_COVER_MAX_DIST = 6.0;
    public static final float STRONG_PRETURN_MIN_DEG = 45.0f;
    public static final float STRONG_PRETURN_MAX_DEG = 65.0f;

    private final AiBrain brain;
    private final AiPlayer self;

    private long lastSkillTick = -10000L;
    private long nextCornerEvalTick = -1000L;
    private long nextBreachEvalTick = -1000L;

    private int currentPeekTargetTicks = PEEK_SCAN_MIN_TICKS;
    private boolean currentPeekWantsWallJump;
    @Nullable private Vec3 currentPeekClue;

    private long pendingDiveAt = -1L;
    private Vec3 pendingDiveDir = Vec3.ZERO;

    AiMovementTacticsEvaluator(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── AV-02 純邏輯權限與數值矩陣（供單元測試與執行期共用） ──────────────

    /** 單次身法冷卻（ticks）：[弱] 120 (6.0s) / [中] 80 (4.0s) / [強] 50 (2.5s) / [惡夢] 30 (1.5s)。 */
    public static int cooldownTicks(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK -> 120;
            case MEDIUM -> 80;
            case STRONG -> 50;
            case NIGHTMARE -> 30;
        };
    }

    /** 該難度是否解鎖指定身法。 */
    public static boolean isSkillUnlocked(AiDifficultyResolver.Tier tier, Skill skill) {
        return switch (tier) {
            case WEAK -> skill == Skill.CLIMB;
            case MEDIUM -> skill == Skill.CLIMB || skill == Skill.PEEK || skill == Skill.DIVE;
            case STRONG, NIGHTMARE -> true;
        };
    }

    /** 最大連段段數：[弱]/[中] 1 段（無連鎖）、[強] 2 段、[惡夢] 3 段極限連鎖。 */
    public static int maxComboSteps(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK, MEDIUM -> 1;
            case STRONG -> 2;
            case NIGHTMARE -> 3;
        };
    }

    /** 殘血撤退／防狙擊觸發飛撲機率（%）：[弱] 0% / [中] 35% / [強] 65% / [惡夢] 90%。 */
    public static int retreatDiveChancePct(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK -> 0;
            case MEDIUM -> 35;
            case STRONG -> 65;
            case NIGHTMARE -> 90;
        };
    }

    /** 轉角窺探後銜接蹬牆跳橫向拉槍機率（%）：[弱] 0% / [中] 0% / [強] 40% / [惡夢] 75%。 */
    public static int cornerPeekWallJumpChancePct(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK, MEDIUM -> 0;
            case STRONG -> 40;
            case NIGHTMARE -> 75;
        };
    }

    /** 是否懂得利用 1.0（趴下）／1.5（蹲下）矮縫淨空主動滲透與偷襲。 */
    public static boolean shouldSeekLowClearanceInfiltration(AiDifficultyResolver.Tier tier) {
        return tier == AiDifficultyResolver.Tier.STRONG || tier == AiDifficultyResolver.Tier.NIGHTMARE;
    }

    public static boolean isCooldownReady(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill) {
        return ticksSinceLastSkill < 0 || ticksSinceLastSkill >= cooldownTicks(tier);
    }

    /** 檢查攀爬權限：僅限大逃殺；[弱] AI 僅允許非戰鬥時攀爬 1.5 ～ 2.0 格矮牆。 */
    public static boolean canUseClimb(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill,
                                      boolean inCombat, double wallHeight, boolean brInPlay) {
        if (!brInPlay || !isSkillUnlocked(tier, Skill.CLIMB) || !isCooldownReady(tier, ticksSinceLastSkill)) {
            return false;
        }
        if (tier == AiDifficultyResolver.Tier.WEAK) {
            return !inCombat && wallHeight >= 1.45 && wallHeight <= 2.05;
        }
        return wallHeight >= WallMovementMath.MIN_LEDGE_HEIGHT - 0.15
            && wallHeight <= WallMovementMath.MAX_LEDGE_HEIGHT + 0.15;
    }

    /** 檢查窺探權限：[中] 限非大逃殺或 0.5 格矮縫；[強]/[惡夢] 允許轉角偵察拉槍與牆體窺探。 */
    public static boolean canUsePeek(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill,
                                     boolean brInPlay, double wallTopClearance, boolean tacticalCornerWithEnemy) {
        if (!isSkillUnlocked(tier, Skill.PEEK) || !isCooldownReady(tier, ticksSinceLastSkill)) {
            return false;
        }
        if (wallTopClearance < WallMovementMath.CLEARANCE_PEEK - 0.05) {
            return false;
        }
        if (tier == AiDifficultyResolver.Tier.MEDIUM) {
            return !brInPlay || wallTopClearance < WallMovementMath.CLEARANCE_PRONE;
        }
        return !brInPlay || wallTopClearance < WallMovementMath.CLEARANCE_PRONE || tacticalCornerWithEnemy;
    }

    /** 檢查蹬牆跳權限：僅 [強]/[惡夢]；連段第二段可由外部傳入 bypassCooldown=true。 */
    public static boolean canUseWallJump(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill, boolean inComboChain) {
        if (!isSkillUnlocked(tier, Skill.WALL_JUMP)) return false;
        return inComboChain || isCooldownReady(tier, ticksSinceLastSkill);
    }

    /** 檢查貼牆滑行權限：僅 [強]/[惡夢]，且牆高 >= 3.5 格。 */
    public static boolean canUseWallSlide(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill, double exposedWallHeight) {
        if (!isSkillUnlocked(tier, Skill.WALL_SLIDE) || !isCooldownReady(tier, ticksSinceLastSkill)) {
            return false;
        }
        return exposedWallHeight >= WallMovementMath.MIN_WALL_SLIDE_HEIGHT;
    }

    /**
     * 檢查飛撲權限：
     * - [中] 僅限殘血撤退／防狙擊逃生，禁止門框／轉角進攻；
     * - [強] 支援撤退與複合連段，門框 3.5 ～ 4.5 格預撲破點專屬 [惡夢]。
     */
    public static boolean canUseDive(AiDifficultyResolver.Tier tier, long ticksSinceLastSkill,
                                     boolean retreatingOrAntiSniper, boolean doorwayBreach, boolean inComboChain) {
        if (!isSkillUnlocked(tier, Skill.DIVE)) return false;
        if (!inComboChain && !isCooldownReady(tier, ticksSinceLastSkill)) return false;
        if (doorwayBreach) {
            return tier == AiDifficultyResolver.Tier.NIGHTMARE;
        }
        if (tier == AiDifficultyResolver.Tier.MEDIUM) {
            return retreatingOrAntiSniper;
        }
        return true;
    }

    /** [強]/[惡夢] 蹬牆跳預轉視角：朝目標側向預轉 45° ～ 65°。 */
    public static float resolveStrongPreTurnYaw(float wallInwardYaw, int lateralSign, double unitRoll) {
        double clamped = Mth.clamp(unitRoll, 0.0, 1.0);
        float offset = (float) (STRONG_PRETURN_MIN_DEG + (STRONG_PRETURN_MAX_DEG - STRONG_PRETURN_MIN_DEG) * clamped);
        return Mth.wrapDegrees(wallInwardYaw + (lateralSign >= 0 ? offset : -offset));
    }

    // ── 執行期狀態查詢與安全檢查 ────────────────────────────────────────────

    AiDifficultyResolver.Tier tier() {
        return AiDifficultyResolver.getEffectiveTier(self);
    }

    boolean isPendingComboDive() {
        return pendingDiveAt > 0;
    }

    void reset() {
        lastSkillTick = -10000L;
        pendingDiveAt = -1L;
        pendingDiveDir = Vec3.ZERO;
        currentPeekClue = null;
    }

    /** 由 AiNavigator 查詢：目前這名 AI 是否被允許執行翻爬（以及該牆高與戰鬥狀態限制）。 */
    boolean allowNavigatorClimb(double wallHeight, long now) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        boolean inCombat = (brain.target() != null && brain.target().visible)
            || now - brain.lastEnemyHit < 80
            || brain.arbitrator.retreating();
        return canUseClimb(tier(), now - lastSkillTick, inCombat, wallHeight, br.isInPlay());
    }

    void recordSkillUsed(long now) {
        lastSkillTick = now;
    }

    /** 每 tick 物理／移動前置處理：執行排程中的空中二段／三段飛撲與高樓滑行／窺探推進。 */
    void tickFrame(long now, @Nullable AiSenses.Contact target) {
        if (ActionLock.rooted(self) || DiveLock.locked(self)) {
            pendingDiveAt = -1L;
            return;
        }
        // 執行排程的蹬牆跳後／門框破點空中飛撲
        if (pendingDiveAt > 0) {
            if (now >= pendingDiveAt + 5 || self.onGround() || self.isInWater() || WallClimb.isClimbing(self)) {
                pendingDiveAt = -1L;
            } else if (now >= pendingDiveAt && !self.onGround() && ProneManager.canProneNow(self)) {
                ProneManager.setMoveIntent(self, pendingDiveDir);
                brain.wantProne = true;
                pendingDiveAt = -1L;
                recordSkillUsed(now);
            }
        }
        // 情境 1：窺探期間持續掃視並判斷是否轉為蹬牆跳拉槍或下落
        if (WallClimb.isPeeking(self)) {
            tickActiveCornerPeek(now, target);
            return;
        }
        // 情境 4：高樓降落中自動貼牆滑行 + 遇陽台或敵情時空中蹬牆跳
        if (!self.onGround() && !self.isInWater()) {
            tickHighDropSlide(now, target);
        }
    }

    // ── 情境 1：轉角與掩體偵察拉槍（窺探 + 蹬牆跳） ────────────────────────

    /** 由 AiArbitrator.search 呼叫：掩體後方有 <25 格敵情線索時嘗試啟動牆緣窺探偵察。 */
    boolean tryStartCornerPeekRecon(long now, @Nullable AiSenses.Contact target) {
        AiDifficultyResolver.Tier t = tier();
        if (t == AiDifficultyResolver.Tier.WEAK) return false;
        if (WallClimb.isPeeking(self) || WallClimb.isSliding(self)) return true;
        if (now < nextCornerEvalTick) return false;
        nextCornerEvalTick = now + 8;

        if (self.getHealth() < self.getMaxHealth() * 0.40f || self.isUsingItem()) return false;
        if (brain.combat.bestGunSlot(CORNER_CLUE_RANGE) < 0) return false;

        Vec3 clue = resolveClueWithin(now, target, CORNER_CLUE_RANGE);
        if (clue == null || brain.senses.canSee(self.getEyePosition(), clue.add(0, 1.35, 0))) return false;

        boolean brInPlay = BattleRoyaleMode.get().isInPlay();
        boolean slitOnly = (t == AiDifficultyResolver.Tier.MEDIUM) && brInPlay;
        if (!canUsePeek(t, now - lastSkillTick, brInPlay, WallMovementMath.CLEARANCE_PEEK, true)) {
            return false;
        }

        // 若已在牆邊起跳滯空，直接檢查是否能扣住牆緣進入窺探
        if (!self.onGround()) {
            WallClimb.ClimbTarget peekTarget = WallClimb.findAiPeekTarget(self, slitOnly);
            if (peekTarget != null && WallClimb.startAiPeek(self, peekTarget)) {
                initPeekScanState(t, clue, now);
                return true;
            }
            return false;
        }

        // 在地面尋找緊鄰面向線索的 1.5 ～ 3.0 格牆體並起跳貼牆
        BlockPos wall = findNearbyCoverWall(clue);
        if (wall == null) return false;
        Vec3 wallDir = new Vec3(wall.getX() + 0.5 - self.getX(), 0, wall.getZ() + 0.5 - self.getZ());
        if (wallDir.lengthSqr() < 0.04) return false;
        brain.snapLook(Vec3.atCenterOf(wall).add(0, 0.8, 0));
        brain.move = wallDir.normalize();
        brain.jump = true;
        brain.state = "[戰術: 牆緣窺探準備]";
        return true;
    }

    private void initPeekScanState(AiDifficultyResolver.Tier t, Vec3 clue, long now) {
        currentPeekTargetTicks = PEEK_SCAN_MIN_TICKS + self.getRandom().nextInt(PEEK_SCAN_MAX_TICKS - PEEK_SCAN_MIN_TICKS + 1);
        int chance = cornerPeekWallJumpChancePct(t);
        currentPeekWantsWallJump = chance > 0 && self.getRandom().nextInt(100) < chance;
        currentPeekClue = clue;
        recordSkillUsed(now);
    }

    private void tickActiveCornerPeek(long now, @Nullable AiSenses.Contact target) {
        AiDifficultyResolver.Tier t = tier();
        int activeTicks = WallClimb.serverActiveTick(self);
        if (currentPeekClue != null) {
            brain.lookAt(currentPeekClue.add(0, 1.4, 0));
            // 窺探期間取得直視線索：即時寫入小隊敵情表通報隊友
            if (brain.senses.canSee(self.getEyePosition(), currentPeekClue.add(0, 1.4, 0))) {
                TeamBlackboard.of(self.getUUID()).alert(self, currentPeekClue, now);
            }
        }
        brain.state = WallClimb.NAME_LEDGE_PEEK + "中";
        if (activeTicks < currentPeekTargetTicks) return;

        // 掃描結束：[強]/[惡夢] 轉向側方掩體外緣觸發蹬牆跳（2.5 格）；[中] 垂直下落
        if (currentPeekWantsWallJump && canUseWallJump(t, now - lastSkillTick, true)) {
            int gun = brain.combat.bestGunSlot(CORNER_CLUE_RANGE);
            if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
            for (int side : new int[] { 1, -1 }) {
                float preTurn = resolveStrongPreTurnYaw(self.getYRot(), side, self.getRandom().nextDouble());
                Vec3 dir = directionFromYaw(preTurn);
                if (!hasSafeLanding(self.serverLevel(), self.position(), dir, WallMovementMath.WALL_JUMP_TARGET_DISTANCE)) continue;
                Vec3 launched = WallClimb.triggerAiWallJump(self, preTurn, 0.0f, 1.0f);
                if (launched != null) {
                    recordSkillUsed(now);
                    brain.state = WallClimb.NAME_WALL_JUMP + "中";
                    return;
                }
            }
        }
        WallClimb.dropWithFreeFallLock(self);
        recordSkillUsed(now);
    }

    // ── 情境 2：[惡夢] AI 門框破點飛撲（3.5 ～ 4.5 格） ───────────────────

    /** 由 AiArbitrator.push 呼叫：[惡夢] AI 衝入架槍房門前 3.5 ～ 4.5 格起跳接飛撲（3.5 格）。 */
    boolean tryDoorwayBreachDive(long now, @Nullable AiSenses.Contact target) {
        AiDifficultyResolver.Tier t = tier();
        if (!canUseDive(t, now - lastSkillTick, false, true, false)) return false;
        if (now < nextBreachEvalTick || !self.onGround() || !ProneManager.canProneNow(self)) return false;
        nextBreachEvalTick = now + 10;

        Vec3 enemy = target != null ? target.predicted(now) : resolveClueWithin(now, target, 18.0);
        if (enemy == null) return false;
        Vec3 flatTo = enemy.subtract(self.position()).multiply(1, 0, 1);
        double dist = flatTo.length();
        if (dist < DOORWAY_BREACH_MIN_DIST || dist > 14.0) return false;
        Vec3 dir = flatTo.normalize();

        ServerLevel level = self.serverLevel();
        BlockPos doorFound = null;
        for (double probe = DOORWAY_BREACH_MIN_DIST; probe <= DOORWAY_BREACH_MAX_DIST; probe += 0.5) {
            BlockPos bp = BlockPos.containing(self.getX() + dir.x * probe, self.getY() + 0.1, self.getZ() + dir.z * probe);
            if (AiPathfinder.openable(level.getBlockState(bp))
                || (!level.noCollision(self, new AABB(bp.above(2)).deflate(0.1)) && level.noCollision(self, new AABB(bp).deflate(0.15)))) {
                doorFound = bp;
                break;
            }
        }
        if (doorFound == null) return false;

        // 稍微側偏避開門正中架槍預瞄線，且確認門內落地安全
        Vec3 lateral = new Vec3(-dir.z, 0, dir.x).scale(self.getRandom().nextBoolean() ? 0.25 : -0.25);
        Vec3 diveDir = dir.add(lateral).normalize();
        if (!hasSafeLanding(level, self.position(), diveDir, WallMovementMath.DIVE_TARGET_DISTANCE)) return false;

        ProneManager.setMoveIntent(self, diveDir);
        brain.move = diveDir;
        brain.jump = true;
        pendingDiveDir = diveDir;
        pendingDiveAt = now + 1;
        recordSkillUsed(now);
        brain.state = "[戰術: 破門飛撲突擊]";
        return true;
    }

    // ── 情境 3：殘血撤退／防狙擊飛撲與斜後方蹬牆跳接飛撲（6.0 格逃生） ───

    /**
     * 撤退或遠距防狙擊觸發跳撲進掩體（[中] 35% / [強] 65% / [惡夢] 90%），
     * 以及貼牆被追擊時 [強]/[惡夢] 觸發斜後方蹬牆跳（2.5 格）+ 頂點飛撲（3.5 格）。
     */
    boolean tryRetreatEscape(long now, @Nullable Vec3 threatPos, @Nullable Vec3 coverPos, boolean closelyPursued) {
        AiDifficultyResolver.Tier t = tier();
        if (t == AiDifficultyResolver.Tier.WEAK) return false;
        if (ActionLock.rooted(self) || DiveLock.locked(self) || ProneManager.isMidairDiving(self)) return false;

        // 若貼近牆面／攀爬中／滑行中且遭貼臉追擊（或強危機），[強]/[惡夢] 執行斜後方蹬牆跳 → 空中飛撲（6.0 格極限逃生）
        if (closelyPursued && (WallClimb.isClimbing(self) || WallClimb.isSliding(self))
            && canUseWallJump(t, now - lastSkillTick, true) && ProneManager.canProneNow(self)) {
            Vec3 away = threatPos != null
                ? self.position().subtract(threatPos).multiply(1, 0, 1)
                : Vec3.directionFromRotation(0, self.getYRot()).scale(-1);
            Vec3 baseAway = away.lengthSqr() > 0.01 ? away.normalize() : new Vec3(0, 0, 1);
            for (float turn : new float[] { 35.0f, -35.0f, 55.0f, -55.0f }) {
                Vec3 testDir = baseAway.yRot((float) Math.toRadians(turn));
                if (!hasSafeLanding(self.serverLevel(), self.position(), testDir, 6.0)) continue;
                float yaw = yawFromDir(testDir);
                Vec3 launched = WallClimb.triggerAiWallJump(self, yaw, 0.0f, 1.0f);
                if (launched != null) {
                    ProneManager.setMoveIntent(self, launched);
                    if (maxComboSteps(t) >= 2 && canUseDive(t, now - lastSkillTick, true, false, true)) {
                        pendingDiveDir = launched;
                        pendingDiveAt = now + 2;
                    }
                    recordSkillUsed(now);
                    brain.state = "[戰術: 蹬牆飛撲脫逃]";
                    return true;
                }
            }
        }

        // 一般撤退或防狙擊：距掩體 3.5 ～ 6.0 格時依機率撲入掩體（>= 1 tick 後進入飛撲）
        if (!self.onGround() || !ProneManager.canProneNow(self)) return false;
        if (!canUseDive(t, now - lastSkillTick, true, false, false)) return false;
        Vec3 destDir = null;
        if (coverPos != null) {
            Vec3 toCover = coverPos.subtract(self.position()).multiply(1, 0, 1);
            double d = toCover.length();
            if (d >= RETREAT_COVER_MIN_DIST && d <= RETREAT_COVER_MAX_DIST) {
                destDir = toCover.normalize();
            }
        } else if (threatPos != null) {
            Vec3 away = self.position().subtract(threatPos).multiply(1, 0, 1);
            if (away.lengthSqr() > 0.04) destDir = away.normalize();
        }
        if (destDir == null) return false;
        if (self.getRandom().nextInt(100) >= retreatDiveChancePct(t)) return false;
        if (!hasSafeLanding(self.serverLevel(), self.position(), destDir, WallMovementMath.DIVE_TARGET_DISTANCE)) return false;

        ProneManager.setMoveIntent(self, destDir);
        brain.move = destDir;
        brain.jump = true;
        pendingDiveDir = destDir;
        pendingDiveAt = now + 2;
        recordSkillUsed(now);
        brain.state = "[戰術: 飛撲撤退]";
        return true;
    }

    // ── 情境 4：高樓迫降貼牆滑行 + 空中變向蹬牆跳 ─────────────────────────

    private void tickHighDropSlide(long now, @Nullable AiSenses.Contact target) {
        AiDifficultyResolver.Tier t = tier();
        if (WallClimb.isSliding(self)) {
            if (!canUseWallJump(t, now - lastSkillTick, true)) return;
            int slideTick = WallClimb.serverActiveTick(self);
            if (slideTick < 6) return;
            boolean enemyBelow = target != null && target.visible
                && target.pos.distanceToSqr(self.position()) <= 20.0 * 20.0;
            boolean closeToLanding = !self.serverLevel().noCollision(self, self.getBoundingBox().move(0, -1.6, 0));
            if (!enemyBelow && !closeToLanding) return;

            for (int side : new int[] { 1, -1 }) {
                float turnYaw = resolveStrongPreTurnYaw(self.getYRot(), side, self.getRandom().nextDouble());
                Vec3 dir = directionFromYaw(turnYaw);
                if (!hasSafeLanding(self.serverLevel(), self.position(), dir, WallMovementMath.WALL_JUMP_TARGET_DISTANCE)) continue;
                Vec3 launched = WallClimb.triggerAiWallJump(self, turnYaw, 0.0f, 1.0f);
                if (launched != null) {
                    if (t == AiDifficultyResolver.Tier.NIGHTMARE && maxComboSteps(t) >= 3
                        && ProneManager.canProneNow(self)
                        && hasSafeLanding(self.serverLevel(), self.position(), launched, 5.5)) {
                        pendingDiveDir = launched;
                        pendingDiveAt = now + 2;
                    }
                    recordSkillUsed(now);
                    brain.state = WallClimb.NAME_WALL_JUMP + "中";
                    return;
                }
            }
            return;
        }

        if (WallClimb.isClimbing(self) || WallClimb.isWallJumping(self)) return;
        if (self.getDeltaMovement().y > -0.15) return;
        if (!canUseWallSlide(t, now - lastSkillTick, WallMovementMath.MIN_WALL_SLIDE_HEIGHT)) return;

        WallClimb.ClimbTarget slideTarget = WallClimb.findWallSlideTarget(self);
        if (slideTarget == null) return;
        WallClimb.startSlideServer(self, slideTarget.wallPos(), slideTarget.yaw());
        if (WallClimb.isSliding(self)) {
            recordSkillUsed(now);
            brain.state = WallClimb.NAME_WALL_SLIDE + "中";
        }
    }

    // ── 安全著陸與空間搜尋輔助 ──────────────────────────────────────────────

    /** 驗證從 origin 朝 dir 方向推進 distance 格沿途具備安全立足地面且絕非岩漿或深淵虛空。 */
    public boolean hasSafeLanding(ServerLevel level, Vec3 origin, Vec3 dir, double distance) {
        if (dir.lengthSqr() < 1.0e-4) return false;
        Vec3 norm = new Vec3(dir.x, 0, dir.z).normalize();
        for (double dist = 1.5; dist <= distance + 0.5; dist += 1.0) {
            Vec3 probe = origin.add(norm.scale(dist));
            if (!brain.zoneSafe(probe)) return false;
            if (isSafeGroundBelow(level, probe.x, origin.y, probe.z)) return true;
        }
        return false;
    }

    public static boolean isSafeGroundBelow(ServerLevel level, double x, double refY, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int startY = Mth.floor(refY);
        int minY = Math.max(level.getMinBuildHeight() + 1, startY - 4);
        for (int by = startY; by >= minY; by--) {
            BlockPos bp = new BlockPos(bx, by, bz);
            BlockState st = level.getBlockState(bp);
            if (st.getFluidState().is(FluidTags.LAVA)) return false;
            if (st.getCollisionShape(level, bp).isEmpty()) continue;
            BlockPos above = bp.above();
            if (!level.getBlockState(above).getFluidState().isEmpty()) return false;
            return level.getBlockState(above).getCollisionShape(level, above).isEmpty();
        }
        return false;
    }

    @Nullable
    private Vec3 resolveClueWithin(long now, @Nullable AiSenses.Contact target, double maxDist) {
        double maxSqr = maxDist * maxDist;
        if (target != null && now - target.seenTick <= 80 && target.pos.distanceToSqr(self.position()) <= maxSqr) {
            return target.pos;
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (now - h.tick() <= 45 && h.pos().distanceToSqr(self.position()) <= maxSqr) {
                return h.pos();
            }
        }
        return null;
    }

    @Nullable
    private BlockPos findNearbyCoverWall(Vec3 clue) {
        ServerLevel level = self.serverLevel();
        BlockPos base = self.blockPosition();
        Vec3 toClue = clue.subtract(self.position()).multiply(1, 0, 1);
        Vec3 clueDir = toClue.lengthSqr() > 0.01 ? toClue.normalize() : new Vec3(0, 0, 1);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d.getStepX() * clueDir.x + d.getStepZ() * clueDir.z < 0.15) continue;
            BlockPos foot = base.relative(d);
            BlockPos mid = foot.above();
            if (level.getBlockState(foot).getCollisionShape(level, foot).isEmpty()) continue;
            if (level.getBlockState(mid).getCollisionShape(level, mid).isEmpty()) continue;
            // 牆高須落於 1.5 ～ 3.0 格之間，上方無實心頂封死 0.5 格窺探縫
            BlockPos top = mid.above(2);
            if (!level.getBlockState(mid.above()).getCollisionShape(level, mid.above()).isEmpty()
                && !level.getBlockState(top).getCollisionShape(level, top).isEmpty()) continue;
            return mid;
        }
        return null;
    }

    private static Vec3 directionFromYaw(float yawDeg) {
        double rad = Math.toRadians(yawDeg);
        return new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
    }

    private static float yawFromDir(Vec3 dir) {
        return (float) (Mth.atan2(dir.z, dir.x) * Mth.RAD_TO_DEG) - 90.0f;
    }
}
