package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.core.WallMovementMath;
import com.provinggrounds.special.ActionLock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiMovementTacticsEvaluator.java
 * 目的: AI 身法的分級權限（弱／中／強／惡夢）與執行。
 *       弱只會攀爬 2 格以下的牆；中加上牆緣窺探與撤退飛撲；強全部會、最多連 2 段；惡夢最多連 3 段。
 *       強以上滑牆時，目的地在上方就面牆連續蹬跳（最多 5 次、一次比一次矮）攀上牆頂或開口。
 *       冷卻 6／4／2.5／1.5 秒。中以上平常趕路的翻牆不受冷卻限制（否則會卡在牆邊），交戰中才受限。
 * 執行者：決策由 AiArbitrator 呼叫 try… 系列；每 tick 由 AiBrain 呼叫 tickFrame（在微操之後，所以起跳方向不會被改掉）
 *       與 tickHanging（掛在牆上時）；AiNavigator 翻牆前問 climbLimit。
 */
final class AiMovementTacticsEvaluator {

    enum Skill { CLIMB, PEEK, WALL_JUMP, WALL_SLIDE, DIVE }

    /** 窺探要有這個距離內的敵情線索。 */
    static final double CLUE_RANGE = 25;
    /** 飛撲實際會飛約 4.5 格：掩體太近會衝過頭，太遠撲不到。 */
    static final double COVER_DIVE_MIN = WallMovementMath.DIVE_TARGET_DISTANCE - 0.5;
    static final double COVER_DIVE_MAX = WallMovementMath.DIVE_TARGET_DISTANCE + 2.5;
    /** 弱級翻得過的牆高上限、一般上限。 */
    static final double WEAK_CLIMB = 2.05, FULL_CLIMB = 3.0;
    private static final double DOOR_MIN = 3.5, DOOR_MAX = 4.5;
    private static final int SCAN_MIN = 12, SCAN_MAX = 25;

    private final AiBrain brain;
    private final AiPlayer self;
    private long lastSkill = -10000;
    // 起跳飛撲：launch 是這 tick 要起跳的方向，diveAt 是空中趴下的時間
    @Nullable private Vec3 launch;
    private Vec3 diveDir = Vec3.ZERO;
    private long diveAt = -1;
    // 牆緣窺探
    @Nullable private Direction peekWall;
    @Nullable private Vec3 peekClue;
    private long peekJump = -1, nextPeek, nextDoor;
    private boolean scanning, wantsWallJump;
    private int scanTicks = SCAN_MIN;
    /** 這次撤退已經擲過飛撲骰子（值＝撤退開始時間）。 */
    private long rolledRetreat = -1;
    private long nextSmoke, freeClimbUntil;
    /** 面牆連續蹬跳往上：牆的朝向與開始時間（-1＝沒在做）。 */
    private float chainYaw;
    private long chainSince = -1;

    AiMovementTacticsEvaluator(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 分級權限（純函式） ───────────────────────────────────────────────────

    static int cooldownTicks(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK -> 120;
            case MEDIUM -> 80;
            case STRONG -> 50;
            case NIGHTMARE -> 30;
        };
    }

    static boolean unlocked(AiDifficultyResolver.Tier tier, Skill skill) {
        return switch (tier) {
            case WEAK -> skill == Skill.CLIMB;
            case MEDIUM -> skill == Skill.CLIMB || skill == Skill.PEEK || skill == Skill.DIVE;
            case STRONG, NIGHTMARE -> true;
        };
    }

    /** 一次最多連幾段身法。 */
    static int maxCombo(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK, MEDIUM -> 1;
            case STRONG -> 2;
            case NIGHTMARE -> 3;
        };
    }

    /** 撤退時飛撲的機率（%）。 */
    static int retreatDiveChance(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK -> 0;
            case MEDIUM -> 35;
            case STRONG -> 65;
            case NIGHTMARE -> 90;
        };
    }

    /** 窺探後接蹬牆跳拉出去的機率（%）。 */
    static int peekWallJumpChance(AiDifficultyResolver.Tier tier) {
        return switch (tier) {
            case WEAK, MEDIUM -> 0;
            case STRONG -> 40;
            case NIGHTMARE -> 75;
        };
    }

    /** 會不會這招，而且冷卻好了（連段中的後續動作不看冷卻）。 */
    static boolean canUse(AiDifficultyResolver.Tier tier, Skill skill, long since, boolean chained) {
        return unlocked(tier, skill) && (chained || since >= cooldownTicks(tier));
    }

    /** 飛撲用途：中級只能拿來撤退，破門限惡夢。 */
    static boolean diveAllowed(AiDifficultyResolver.Tier tier, boolean retreating, boolean doorway) {
        if (!unlocked(tier, Skill.DIVE)) return false;
        if (doorway) return tier == AiDifficultyResolver.Tier.NIGHTMARE;
        return retreating || tier != AiDifficultyResolver.Tier.MEDIUM;
    }

    /**
     * 現在翻得過多高的牆（格）；0＝不能翻。
     * 弱級：交戰中不翻、最多 2 格、有冷卻；被困住時放寬。其他：只有交戰中才看冷卻。
     */
    static double climbLimit(AiDifficultyResolver.Tier tier, long since, boolean inCombat, boolean trapped) {
        if (trapped) return FULL_CLIMB;
        boolean weak = tier == AiDifficultyResolver.Tier.WEAK;
        if (weak && inCombat) return 0;
        if ((weak || inCombat) && since < cooldownTicks(tier)) return 0;
        return weak ? WEAK_CLIMB : FULL_CLIMB;
    }

    /** 蹬牆跳的視角：從面牆方向往側邊轉 45～65 度。 */
    static float sideYaw(float wallYaw, int side, double roll) {
        float turn = 45f + 20f * (float) Mth.clamp(roll, 0, 1);
        return Mth.wrapDegrees(wallYaw + (side >= 0 ? turn : -turn));
    }

    /** 每次蹬完到再貼上牆會掉的高度、最後一次蹬完伸手抓得到腳底上方幾格的牆緣。 */
    private static final double CHAIN_LOSS = 0.15, CHAIN_GRAB = 1.8;

    /** 已經蹬了 used 次，剩下的次數（高度遞減）全部面牆往上蹬，最高還抓得到腳底上方幾格的牆緣。 */
    static double chainReach(int used) {
        double reach = CHAIN_GRAB;
        for (int i = Math.max(0, used); i < WallMovementMath.WALL_JUMP_MAX_CHAIN; i++) {
            reach += WallMovementMath.WALL_JUMP_DECAY_SCALES[i] - CHAIN_LOSS;
        }
        return reach;
    }

    /** 值不值得連蹬上去：目的地在上方、還有次數、牆頂構得到，而且不會爬到比目的地高太多的地方。 */
    static boolean chainWorth(int used, double feetY, double topY, double goalY) {
        return used < WallMovementMath.WALL_JUMP_MAX_CHAIN && goalY > feetY + 1.5 && topY <= goalY + 2.5
            && topY > feetY && topY - feetY <= chainReach(used);
    }

    // ── 狀態 ─────────────────────────────────────────────────────────────────

    AiDifficultyResolver.Tier tier() { return AiDifficultyResolver.getEffectiveTier(self); }

    private long since() { return brain.now - lastSkill; }

    void used() { lastSkill = brain.now; }

    boolean ready(Skill skill) { return canUse(tier(), skill, since(), false); }

    void reset() {
        launch = null;
        diveAt = -1;
        peekJump = -1;
        peekWall = null;
        peekClue = null;
        scanning = false;
        rolledRetreat = -1;
        chainSince = -1;
        lastSkill = -10000;
        nextPeek = nextDoor = nextSmoke = freeClimbUntil = 0;
    }

    /** 尋路與翻牆用：現在最多翻多高。 */
    double climbLimit(long trappedFor) {
        boolean combat = (brain.target() != null && brain.target().visible) || self.hitWithin(80) || self.retreating();
        if (trappedFor > 200) freeClimbUntil = brain.now + 200; // 被圍住 10 秒：放寬一陣子讓它翻出來
        return climbLimit(tier(), since(), combat, brain.now < freeClimbUntil);
    }

    // ── 每 tick ──────────────────────────────────────────────────────────────

    /** 起跳、空中趴下、抓牆緣、滑牆（放在微操之後，蓋過這 tick 原本的移動）。 */
    void tickFrame(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (ActionLock.rooted(self) || brain.status.stunned || brain.status.blind) {
            launch = null;
            diveAt = -1;
            peekJump = -1;
            chainSince = -1;
            return;
        }
        if (chainSince >= 0) {
            tickChain();
            return;
        }
        if (launch != null) {
            diveDir = launch;
            launch = null;
            if (self.onGround()) {
                brain.move = diveDir;
                brain.jump = true;
                brain.wantCrouch = brain.forceCrouch = brain.wantStealthCrouch = brain.wantCombatDodgeCrouch = false;
                diveAt = now + 1;
                used();
            }
            return;
        }
        if (diveAt >= 0) {
            if (now > diveAt + 4 || (now >= diveAt && self.onGround()) || self.isInWater() || WallClimb.isClimbing(self)) {
                diveAt = -1; // 沒跳起來或已經落地：取消
            } else if (now >= diveAt && ProneManager.canProneNow(self)) {
                ProneManager.setMoveIntent(self, diveDir);
                brain.wantProne = true;
                diveAt = -1;
                used();
            }
            return;
        }
        if (peekJump >= 0) {
            if (target != null && target.visible) peekJump = -1; // 已經看到人：不用探了
            else tickPeekJump(now);
            return;
        }
        if (!self.onGround() && !self.isInWater()) trySlide();
    }

    /** 掛在牆上（窺探或滑牆）時由 AiBrain 每 tick 呼叫；不會這招的立刻放手。 */
    void tickHanging() {
        AiDifficultyResolver.Tier t = tier();
        boolean peeking = WallClimb.isPeeking(self);
        if (!unlocked(t, peeking ? Skill.PEEK : Skill.WALL_SLIDE)) {
            WallClimb.cancelServer(self);
            return;
        }
        if (peeking) tickPeek(t);
        else tickSlide(t);
    }

    // ── 牆緣窺探 ─────────────────────────────────────────────────────────────

    /** 警戒中：25 格內有線索、正前方有 2～3 格高的牆擋著，跳起來抓住牆緣探頭看。 */
    boolean tryStartPeek(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (peekJump >= 0) return true;
        if (now < nextPeek || !self.onGround() || !ready(Skill.PEEK)) return false;
        nextPeek = now + 10;
        if (self.getHealth() < self.getMaxHealth() * 0.4f || self.isUsingItem() || brain.combat.throwing()
            || brain.combat.bestGunSlot(CLUE_RANGE) < 0) return false;
        Vec3 clue = clue(target);
        if (clue == null || clue.distanceToSqr(self.position()) < 5 * 5) return false;
        Vec3 chest = clue.add(0, 1.4, 0);
        if (brain.senses.canSee(self.getEyePosition(), chest)) return false;
        Direction wall = peekableWall(chest);
        if (wall == null) return false;
        peekWall = wall;
        peekClue = clue;
        peekJump = now;
        return true;
    }

    private void tickPeekJump(long now) {
        Direction wall = peekWall;
        if (wall == null || now - peekJump > 14 || (now - peekJump > 2 && self.onGround())) {
            peekJump = -1;
            nextPeek = now + 100; // 沒抓到：換別的做法
            return;
        }
        float yaw = wall.toYRot();
        brain.nav.forceYaw = yaw;
        brain.move = new Vec3(wall.getStepX(), 0, wall.getStepZ());
        brain.wantCrouch = brain.wantStealthCrouch = brain.forceCrouch = brain.wantCombatDodgeCrouch = false;
        brain.jump = self.onGround();
        brain.state = "牆緣窺探準備";
        if (self.onGround()) return;
        self.setYRot(yaw);
        WallClimb.ClimbTarget edge = WallClimb.findAiPeekTarget(self, false);
        if (edge == null || !WallClimb.startAiPeek(self, edge)) return;
        peekJump = -1;
        beginScan();
        used();
    }

    private void beginScan() {
        scanning = true;
        scanTicks = SCAN_MIN + self.getRandom().nextInt(SCAN_MAX - SCAN_MIN + 1);
        wantsWallJump = self.getRandom().nextInt(100) < peekWallJumpChance(tier());
    }

    private void tickPeek(AiDifficultyResolver.Tier t) {
        if (!scanning) { // 滑牆滑到開口自動轉成窺探
            peekClue = clue(brain.target());
            beginScan();
        }
        brain.state = "牆緣窺探";
        AiSenses.Contact seen = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.visible && !c.shared && (seen == null || c.pos.distanceToSqr(self.position()) < seen.pos.distanceToSqr(self.position()))) seen = c;
        }
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (seen != null) {
            peekClue = seen.pos;
            if (brain.now % 5 == 0) squad.report(self, seen);
            squad.alert(self, seen.pos, brain.now);
        }
        float wallYaw = WallClimb.serverWallYaw(self);
        if (peekClue != null) look(peekClue.add(0, 1.4, 0), wallYaw);
        int ticks = WallClimb.serverActiveTick(self);
        // 看到人就不用再掃；掛著不能開槍，也不多停
        if (ticks < (seen != null ? 8 : scanTicks) && !self.hitWithin(5)) return;
        scanning = false;
        nextPeek = brain.now + 100;
        if (wantsWallJump && canUse(t, Skill.WALL_JUMP, since(), true) && wallJump(wallYaw, true, false)) return;
        WallClimb.dropWithFreeFallLock(self);
        used();
    }

    /** 看向一點，最多轉離牆面 90 度（跟玩家的限制一樣）。 */
    private void look(Vec3 at, float wallYaw) {
        double dx = at.x - self.getX(), dz = at.z - self.getZ();
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        yaw = wallYaw + Mth.clamp(Mth.wrapDegrees(yaw - wallYaw), -90f, 90f);
        yaw = Mth.approachDegrees(self.getYRot(), yaw, 40f);
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setXRot((float) -(Mth.atan2(at.y - self.getEyeY(), Math.hypot(dx, dz)) * Mth.RAD_TO_DEG));
    }

    /** 緊貼著、朝向線索、高 2～3 格、爬上去探頭看得到線索的牆。 */
    @Nullable
    private Direction peekableWall(Vec3 chest) {
        ServerLevel level = self.serverLevel();
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.1, self.getZ());
        Vec3 to = chest.subtract(self.position()).multiply(1, 0, 1).normalize();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d.getStepX() * to.x + d.getStepZ() * to.z < 0.4) continue;
            BlockPos wall = feet.relative(d);
            if (!AiCover.full(level, wall)) continue;
            int height = AiPathfinder.shape(level.getBlockState(wall.above(2)), level, wall.above(2)).isEmpty() ? 2 : 3;
            if (!AiPathfinder.shape(level.getBlockState(wall.above(height)), level, wall.above(height)).isEmpty()) continue;
            if (!level.noCollision(self, self.getBoundingBox().move(0, height - 1.0, 0))) continue;
            Vec3 eye = new Vec3(self.getX(), feet.getY() + height + WallClimb.PEEK_EYE_ABOVE, self.getZ());
            if (brain.senses.canSee(eye, chest)) return d;
        }
        return null;
    }

    @Nullable
    private Vec3 clue(@Nullable AiSenses.Contact target) {
        double max = CLUE_RANGE * CLUE_RANGE;
        if (target != null && !target.rough && brain.now - target.seenTick <= 80
            && target.pos.distanceToSqr(self.position()) <= max) return target.pos;
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (brain.now - h.tick() <= 45 && h.pos().distanceToSqr(self.position()) <= max) return h.pos();
        }
        return null;
    }

    // ── 蹬牆跳與連段 ─────────────────────────────────────────────────────────

    /** 挑一個落點安全的方向蹬出去；diveAfter＝空中接飛撲。 */
    private boolean wallJump(float wallYaw, boolean fromPeek, boolean diveAfter) {
        int first = self.getRandom().nextBoolean() ? 1 : -1;
        double roll = self.getRandom().nextDouble();
        WallMovementMath.WallNormal n = WallMovementMath.wallOutwardNormalFromInwardYaw(wallYaw);
        for (float yaw : new float[] { sideYaw(wallYaw, first, roll), sideYaw(wallYaw, -first, roll),
            Mth.wrapDegrees(wallYaw + 115f * first), Mth.wrapDegrees(wallYaw + 180f) }) {
            // 先用同一套公式算出實際會往哪飛，再檢查那個方向
            WallMovementMath.HorizontalDir v = fromPeek
                ? WallMovementMath.resolvePeekWallJumpVelocity(yaw, 0, 1, n.normalX(), n.normalZ())
                : WallMovementMath.resolveWallJumpVelocity(yaw, 0, 1, n.normalX(), n.normalZ());
            if (v.x() * n.normalX() + v.z() * n.normalZ() < 0) continue; // 往牆裡蹬：沒有意義
            Vec3 dir = new Vec3(v.x(), 0, v.z());
            double far = WallMovementMath.WALL_JUMP_TARGET_DISTANCE + (diveAfter ? WallMovementMath.DIVE_TARGET_DISTANCE : 0);
            if (!safePath(self.position(), dir, far, 2.0, maxDrop())) continue;
            Vec3 flown = WallClimb.triggerAiWallJump(self, yaw, 0f, 1f);
            if (flown == null) return false; // 連續次數用完
            brain.nav.climbEnd = null;
            if (diveAfter) {
                diveDir = flown;
                diveAt = brain.now + 2;
            }
            used();
            brain.state = diveAfter ? "蹬牆飛撲" : "蹬牆跳";
            return true;
        }
        return false;
    }

    /** 翻牆途中被打（或殘血時被看著）：強以上蹬牆脫離，惡夢再接飛撲。 */
    boolean tryClimbEscape() {
        int ticks = WallClimb.serverActiveTick(self);
        AiDifficultyResolver.Tier t = tier();
        if (ticks < 3 || ticks > 9 || !canUse(t, Skill.WALL_JUMP, since(), true)) return false;
        boolean hurt = self.getHealth() < self.getMaxHealth() * 0.5f;
        boolean watched = brain.senses.contacts.values().stream()
            .anyMatch(c -> c.visible && brain.now - c.seenTick < 20 && c.pos.distanceToSqr(self.position()) <= 22 * 22);
        return (self.hitWithin(20) || (hurt && watched)) && wallJump(WallClimb.serverWallYaw(self), false, maxCombo(t) >= 3);
    }

    // ── 高處落下滑牆 ─────────────────────────────────────────────────────────

    private void trySlide() {
        if (self.getDeltaMovement().y > -0.15 || !ready(Skill.WALL_SLIDE) || WallClimb.isClimbing(self)
            || WallClimb.isWallJumping(self) || DiveLock.locked(self)) return;
        // 快到地面就不用滑
        if (!self.serverLevel().noCollision(self, self.getBoundingBox().expandTowards(0, -WallMovementMath.MIN_WALL_SLIDE_HEIGHT, 0))) return;
        WallClimb.ClimbTarget wall = WallClimb.findWallSlideTarget(self);
        if (wall == null) return;
        WallClimb.startSlideServer(self, wall.wallPos(), wall.yaw());
        if (WallClimb.isSliding(self)) used();
    }

    private void tickSlide(AiDifficultyResolver.Tier t) {
        brain.state = "貼牆滑行";
        if (WallClimb.serverActiveTick(self) >= 2 && chainUp(t)) return;
        if (WallClimb.serverActiveTick(self) < 6 || !canUse(t, Skill.WALL_JUMP, since(), true)) return;
        boolean enemy = brain.senses.contacts.values().stream()
            .anyMatch(c -> c.visible && c.pos.distanceToSqr(self.position()) <= 20 * 20);
        boolean landing = !self.serverLevel().noCollision(self, self.getBoundingBox().move(0, -1.6, 0));
        if (enemy || landing) wallJump(WallClimb.serverWallYaw(self), false, enemy && maxCombo(t) >= 3);
    }

    /** 滑牆中，目的地在上方、牆頂構得到、附近沒有敵人看著：面牆往上蹬一次。 */
    private boolean chainUp(AiDifficultyResolver.Tier t) {
        Vec3 goal = brain.nav.goal();
        if (goal == null || !canUse(t, Skill.WALL_JUMP, since(), true) || self.hitWithin(20)
            || brain.senses.contacts.values().stream().anyMatch(c -> c.visible)) {
            chainSince = -1;
            return false;
        }
        float yaw = WallClimb.serverWallYaw(self);
        double top = wallTop(yaw);
        if (Double.isNaN(top) || !chainWorth(WallClimb.serverWallJumps(self), self.getY(), top, goal.y)
            || WallClimb.triggerAiWallJump(self, yaw, 0f, 1f) == null) {
            chainSince = -1;
            return false;
        }
        brain.nav.climbEnd = null;
        chainYaw = yaw;
        if (chainSince < 0) chainSince = brain.now;
        used();
        brain.state = "連續蹬牆";
        return true;
    }

    /** 蹬起來之後：面向牆，抓得到牆緣就翻上去，抓不到就再貼牆，由 tickSlide 接著蹬。 */
    private void tickChain() {
        if (self.onGround() || self.isInWater() || brain.now - chainSince > 160) {
            chainSince = -1;
            return;
        }
        WallMovementMath.WallNormal n = WallMovementMath.wallOutwardNormalFromInwardYaw(chainYaw);
        brain.nav.forceYaw = chainYaw;
        brain.move = new Vec3(-n.normalX(), 0, -n.normalZ());
        brain.jump = false;
        brain.wantCrouch = brain.wantStealthCrouch = brain.forceCrouch = brain.wantCombatDodgeCrouch = false;
        brain.state = "連續蹬牆";
        self.setYRot(chainYaw);
        self.setYHeadRot(chainYaw);
        WallClimb.ClimbTarget edge = WallClimb.findClimbTarget(self);
        if (edge != null && edge.kind() <= WallClimb.KIND_HIGH) {
            WallClimb.startServer(self, edge.wallPos(), edge.yaw());
            if (WallClimb.isClimbing(self)) {
                chainSince = -1;
                brain.nav.stop(); // 舊路線從牆下出發，已經不能用
                brain.nav.climbEnd = edge.targetPos();
                used();
                return;
            }
        }
        WallClimb.ClimbTarget wall = WallClimb.findWallSlideTarget(self);
        if (wall != null) WallClimb.startSlideServer(self, wall.wallPos(), wall.yaw());
    }

    /** 面前這道牆往上第一個鑽得進去（至少 1 格淨空）的牆緣高度；自己這一側被擋住或 7 格內沒有回傳 NaN。 */
    private double wallTop(float wallYaw) {
        ServerLevel level = self.serverLevel();
        WallMovementMath.WallNormal n = WallMovementMath.wallOutwardNormalFromInwardYaw(wallYaw);
        BlockPos base = BlockPos.containing(self.getX() - n.normalX() * 0.8, self.getY() + 0.5, self.getZ() - n.normalZ() * 0.8);
        for (int i = 0; i <= 7; i++) {
            BlockPos p = base.above(i);
            if (!solid(level, p) || solid(level, p.above())) continue;
            double top = p.getY() + AiPathfinder.shape(level.getBlockState(p), level, p).max(Direction.Axis.Y);
            if (top <= self.getY() + 0.5) continue;
            AABB column = new AABB(self.getX() - 0.25, self.getY() + 0.5, self.getZ() - 0.25, self.getX() + 0.25, top + 0.9, self.getZ() + 0.25);
            return level.noCollision(self, column) ? top : Double.NaN;
        }
        return Double.NaN;
    }

    // ── 飛撲 ─────────────────────────────────────────────────────────────────

    private boolean canLaunch() {
        return self.onGround() && launch == null && diveAt < 0 && !self.isUsingItem() && !brain.combat.throwing()
            && !ActionLock.rooted(self) && !DiveLock.maneuvering(self) && ProneManager.canProneNow(self)
            && self.serverLevel().noCollision(self, self.getBoundingBox().move(0, 1.0, 0));
    }

    /** 進入撤退狀態：有煙先在面前封煙。回傳 true＝開始丟煙。 */
    boolean retreatSmoke(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (target == null || !target.visible || now < nextSmoke || self.isUsingItem() || !self.onGround()) return false;
        Vec3 from = target.predicted(now);
        if (from.distanceToSqr(self.position()) < 6 * 6) return false; // 太近：站著丟煙只會被打
        if (!brain.combat.throwSmoke(brain.combat.selfScreen(from))) return false;
        nextSmoke = now + 80;
        return true;
    }

    /** 撤退途中被盯上：撲進掩體；附近沒有掩體就往反方向撲。每次撤退只擲一次骰子。 */
    boolean tryRetreatDive(@Nullable AiSenses.Contact target, Vec3 from, @Nullable Vec3 cover, long retreatSince) {
        boolean pressed = (target != null && target.visible) || self.hitWithin(40);
        if (!pressed || from.distanceToSqr(self.position()) > CLUE_RANGE * CLUE_RANGE) return false;
        return rollDive(from, cover, retreatSince);
    }

    /** 被遠距狙擊、快跑到掩體時撲進去（機率同撤退，每次應變只抽一次）。 */
    boolean trySniperDive(Vec3 cover, long since) { return rollDive(cover, cover, since); }

    /** 往這個方向踩一步半會不會踩空或摔下去。 */
    boolean safeStep(Vec3 dir) { return safePath(self.position(), dir, 1.5, 0.9, 3); }

    private boolean rollDive(Vec3 from, @Nullable Vec3 cover, long retreatSince) {
        AiDifficultyResolver.Tier t = tier();
        if (rolledRetreat == retreatSince || !diveAllowed(t, true, false) || !ready(Skill.DIVE) || !canLaunch()) return false;
        Vec3 dir = (cover != null ? cover.subtract(self.position()) : self.position().subtract(from)).multiply(1, 0, 1);
        double dist = dir.length();
        if (dist < 0.1 || (cover != null && (dist < COVER_DIVE_MIN || dist > COVER_DIVE_MAX))) return false;
        dir = dir.normalize();
        if (!safePath(self.position(), dir, WallMovementMath.DIVE_TARGET_DISTANCE, 3.0, 3)) return false;
        rolledRetreat = retreatSince;
        if (self.getRandom().nextInt(100) >= retreatDiveChance(t)) return false;
        launch = dir;
        brain.state = "飛撲撤退";
        return true;
    }

    /** 惡夢：敵人躲在門後、自己離門口 3.5～4.5 格時撲進去。 */
    boolean tryDoorwayDive(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (now < nextDoor || !diveAllowed(tier(), false, true) || !ready(Skill.DIVE)) return false;
        nextDoor = now + 5;
        if (target == null || target.visible || target.rough || now - target.seenTick > 80 || !canLaunch()) return false;
        Vec3 to = target.predicted(now).subtract(self.position());
        if (Math.abs(to.y) > 2) return false;
        to = to.multiply(1, 0, 1);
        double dist = to.length();
        if (dist < DOOR_MIN || dist > 14) return false;
        Vec3 dir = to.normalize();
        for (double d = DOOR_MIN; d <= DOOR_MAX && d < dist; d += 0.5) {
            Vec3 at = self.position().add(dir.scale(d));
            if (!doorway(self.serverLevel(), BlockPos.containing(at.x, at.y + 0.1, at.z))) continue;
            if (!safePath(self.position(), dir, WallMovementMath.DIVE_TARGET_DISTANCE, d + 0.5, 2)) return false;
            launch = dir;
            brain.state = "破門飛撲";
            return true;
        }
        return false;
    }

    /** 門，或左右都是牆的兩格高缺口。 */
    static boolean doorway(BlockGetter level, BlockPos p) {
        if (AiPathfinder.openable(level.getBlockState(p))) return true;
        if (solid(level, p) || solid(level, p.above())) return false;
        return (solid(level, p.north()) && solid(level, p.south()) && solid(level, p.north().above()) && solid(level, p.south().above()))
            || (solid(level, p.east()) && solid(level, p.west()) && solid(level, p.east().above()) && solid(level, p.west().above()));
    }

    // ── 落點安全 ─────────────────────────────────────────────────────────────

    /** 從高處蹬出去最多可以往下掉幾格。 */
    private int maxDrop() {
        return self.serverLevel().getGameRules().getBoolean(GameRules.RULE_FALL_DAMAGE) ? 4 : 16;
    }

    /**
     * 朝 dir 飛 distance 格安不安全：至少前 clear 格沒有東西擋，撞到牆或飛完之前每一段下面都有能站的地面，
     * 沒有岩漿、火，而且都在安全區裡。
     */
    boolean safePath(Vec3 from, Vec3 dir, double distance, double clear, int drop) {
        if (dir.lengthSqr() < 1.0e-6) return false;
        ServerLevel level = self.serverLevel();
        Vec3 step = new Vec3(dir.x, 0, dir.z).normalize();
        for (double d = 0.5; d <= distance + 0.5; d += 0.5) {
            Vec3 at = from.add(step.scale(d));
            if (!level.noCollision(self, new AABB(at.x - 0.25, at.y + 0.5, at.z - 0.25, at.x + 0.25, at.y + 1.3, at.z + 0.25))) return d > clear;
            if (!brain.zoneSafe(at) || !safeGround(level, at, drop)) return false;
        }
        return true;
    }

    /** 這一點往下 drop 格內有安全的地面。 */
    static boolean safeGround(BlockGetter level, Vec3 at, int drop) {
        BlockPos top = BlockPos.containing(at.x, at.y + 0.1, at.z);
        for (int i = 0; i <= drop + 1; i++) {
            BlockPos p = top.below(i);
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.LAVA) || s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.MAGMA_BLOCK)) return false;
            if (solid(level, p)) return true;
        }
        return false;
    }

    private static boolean solid(BlockGetter level, BlockPos p) {
        return !AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty();
    }
}
