package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AiNavigator.java
 * 目的: 沿著 AiPathfinder 找到的路走：決定這 tick 往哪走、要不要跳、翻爬、蹲下或趴下，順手開門與打玻璃。
 *       走樓梯與矮通道時對準方塊中央直線通過。目標在別的樓層又找不到路時，先找附近的樓梯、梯子或門當中繼點。
 *       連續 1.5 秒幾乎沒移動就清掉路徑、把那一帶標成高成本再重找。
 */
final class AiNavigator {

    /** 每個伺服器 tick 最多幾單位的尋路（跨樓層的大範圍搜尋算 3 單位）。 */
    private static final int SEARCHES_PER_TICK = 3;
    private static final int NODES = 2000, NODES_MULTI_FLOOR = 5000;
    private static final int STUCK_TICKS = 30;
    private static long budgetTick;
    private static int budgetUsed;

    private final AiPlayer self;
    @Nullable private List<AiPathfinder.Step> path;
    private int index;
    private Vec3 stepFrom = Vec3.ZERO;
    @Nullable private Vec3 goal;
    private long nextRepath;
    private long lastSearch;
    private long lastCall;
    private Vec3 checkPos = Vec3.ZERO;
    private long checkTick;
    private int stuck;
    private int unstickTicks;
    private double unstickSide = 1;
    private int climbJumpTicks;
    @Nullable private BlockPos glass;
    private long glassSince;
    /** 卡住過的位置（位置 → 失效時間）。 */
    private final Map<BlockPos, Long> penalties = new HashMap<>();
    /** 跨樓層的中繼點（樓梯、梯子、門）。 */
    @Nullable private Vec3 waypoint;
    private long waypointUntil;
    private final List<Vec3> usedWaypoints = new ArrayList<>();

    /** 這 tick 想前進的水平方向（零向量 = 不動）。 */
    Vec3 move = Vec3.ZERO;
    boolean jump;
    /** 翻爬需要正對牆壁時指定的朝向；不需要時為 null。 */
    @Nullable Float forceYaw;
    /** 正在翻爬的落腳點。 */
    @Nullable Vec3 climbEnd;
    /** 擋在路上、這 tick 要打破的玻璃。 */
    @Nullable BlockPos breaking;
    /** 眼前的路需要的姿勢。 */
    AiPathfinder.Posture posture = AiPathfinder.Posture.STAND;
    /** 正在走樓梯（不衝刺、不亂跳）；descending = 往下走。 */
    boolean onStairs, descending;

    AiNavigator(AiPlayer self) { this.self = self; }

    /** 一直走不到目前的目標。 */
    boolean failed() { return stuck >= 6; }

    /** 每 tick 開始時清掉輸出。 */
    void resetOutputs() {
        move = Vec3.ZERO;
        jump = false;
        forceYaw = null;
        breaking = null;
        posture = AiPathfinder.Posture.STAND;
        onStairs = false;
        descending = false;
    }

    void stop() {
        goal = null;
        path = null;
        waypoint = null;
        usedWaypoints.clear();
        resetOutputs();
        stuck = 0;
        climbJumpTicks = 0;
    }

    /** 往目標走一步（每 tick 呼叫）。anyHeight = 目標高度不重要。回傳 true = 已到達 near 格以內。 */
    boolean moveTo(Vec3 target, double near, boolean anyHeight, long now) {
        resetOutputs();
        double dx = target.x - self.getX(), dz = target.z - self.getZ();
        if (dx * dx + dz * dz <= near * near && (anyHeight || Math.abs(target.y - self.getY()) < 1.8)) {
            stop();
            return true;
        }
        double changed = goal == null ? Double.MAX_VALUE
            : Math.pow(goal.x - target.x, 2) + Math.pow(goal.z - target.z, 2) + (anyHeight ? 0 : Math.pow(goal.y - target.y, 2) * 4);
        if (changed > 9) {
            if (changed > 36) {
                stuck = 0;
                path = null;
                waypoint = null;
                usedWaypoints.clear();
            }
            goal = target;
            nextRepath = Math.min(nextRepath, now + 5);
        }
        if (now - lastCall > 2) { // 剛開始（或重新開始）走
            checkPos = self.position();
            checkTick = now;
        }
        lastCall = now;
        if (waypoint != null) {
            double wx = waypoint.x - self.getX(), wz = waypoint.z - self.getZ();
            if ((wx * wx + wz * wz < 2.0 && Math.abs(waypoint.y - self.getY()) < 1.5) || now > waypointUntil) {
                usedWaypoints.add(waypoint);
                waypoint = null;
                path = null;
            }
        }

        boolean used = path == null || (index >= path.size() && now - lastSearch >= 8);
        if (climbJumpTicks == 0 && (used || now >= nextRepath)) search(target, near, anyHeight, now);
        checkStuck(now);

        Vec3 dir = Vec3.ZERO;
        boolean careful = false;
        if (path != null && index < path.size()) {
            AiPathfinder.Step step = path.get(index);
            if (reached(step)) {
                stepFrom = step.pos();
                index++;
                climbJumpTicks = 0;
                if (index < path.size()) step = path.get(index);
            }
            double nx = step.pos().x - self.getX(), nz = step.pos().z - self.getZ(), ny = step.pos().y - self.getY();
            double h = Math.sqrt(nx * nx + nz * nz);
            // 下一步的位置被玻璃擋著：停下來打破它
            BlockPos cell = BlockPos.containing(step.pos().x, step.pos().y + 0.01, step.pos().z);
            for (BlockPos pos : new BlockPos[] { cell.above(), cell }) {
                if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) < 12
                    && AiPathfinder.breakable(self.serverLevel(), pos)) {
                    if (!pos.equals(glass)) {
                        glass = pos;
                        glassSince = now;
                    } else if (now - glassSince > 60) { // 一直打不到：放棄這條路
                        glass = null;
                        penalties.put(pos, now + 200);
                        path = null;
                        stuck++;
                        return false;
                    }
                    breaking = pos;
                    checkTick = now; // 打玻璃時站著不算卡住
                    return false;
                }
            }
            lookAheadPosture();
            onStairs = step.stair() || AiPathfinder.isStair(self.serverLevel().getBlockState(self.blockPosition()))
                || AiPathfinder.isStair(self.serverLevel().getBlockState(self.blockPosition().below()));
            descending = onStairs && ny < -0.1;
            careful = onStairs || posture != AiPathfinder.Posture.STAND;
            dir = h < 0.05 ? Vec3.ZERO : new Vec3(nx / h, 0, nz / h);
            if (careful) dir = centerLine(step.pos(), dir);
            openAhead(BlockPos.containing(step.pos()));
            switch (step.move()) {
                case JUMP -> { if (ny > 0.55 && h < 1.6 && self.onGround()) jump = true; }
                case CLIMB -> climb(step.pos(), nx, nz, ny, h);
                case LADDER -> { if (ny > 0.2) jump = true; }
                default -> {}
            }
            if (h > 4 || ny < -6) path = null; // 偏離路線太遠：重找
        } else if (path == null) {
            dir = new Vec3(dx, 0, dz).normalize(); // 還沒輪到找路：先直走
        }
        // 樓梯與矮通道不亂跳（跳起來會從斜坡側邊滑下去、撞到門框）
        if (!careful && self.horizontalCollision && self.onGround()) jump = true;
        if (self.isInWater()) jump = true;
        if (unstickTicks > 0 && climbJumpTicks == 0) {
            unstickTicks--;
            if (!careful) {
                dir = dir.yRot((float) (unstickSide * Math.PI * 0.45));
                if (self.onGround()) jump = true;
            }
        }
        move = dir;
        return false;
    }

    private boolean reached(AiPathfinder.Step step) {
        double nx = step.pos().x - self.getX(), nz = step.pos().z - self.getZ();
        double need = step.stair() || step.posture() != AiPathfinder.Posture.STAND ? 0.28 : 0.45;
        return nx * nx + nz * nz < need * need && Math.abs(step.pos().y - self.getY()) < 1.0;
    }

    /** 偏離「上一步到下一步」的中心線時，往中心線修正。 */
    private Vec3 centerLine(Vec3 to, Vec3 straight) {
        Vec3 axis = new Vec3(to.x - stepFrom.x, 0, to.z - stepFrom.z);
        if (axis.lengthSqr() < 0.25 || axis.lengthSqr() > 5) return straight;
        axis = axis.normalize();
        Vec3 off = new Vec3(self.getX() - to.x, 0, self.getZ() - to.z);
        Vec3 side = off.subtract(axis.scale(off.dot(axis)));
        if (side.lengthSqr() < 0.12 * 0.12) return straight;
        return straight.subtract(side.scale(3)).normalize();
    }

    /** 前方 1.5 格內有矮通道就提前蹲下／趴下。 */
    private void lookAheadPosture() {
        if (path == null) return;
        for (int i = Math.max(0, index - 1); i < path.size(); i++) {
            AiPathfinder.Step s = path.get(i);
            double dx = s.pos().x - self.getX(), dz = s.pos().z - self.getZ();
            if (i > index && dx * dx + dz * dz > 2.0 * 2.0) break; // 方塊中心 2 格內 ≈ 入口前 1.5 格
            if (s.posture().ordinal() > posture.ordinal()) posture = s.posture();
        }
    }

    private void search(Vec3 target, double near, boolean anyHeight, long now) {
        boolean multiFloor = waypoint == null && !anyHeight && Math.abs(target.y - self.getY()) > 2.5;
        if (!takeBudget(now, multiFloor ? 3 : 1)) return;
        penalties.values().removeIf(t -> t < now);
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        Vec3 to = waypoint != null ? waypoint : target;
        AiPathfinder.Result r = AiPathfinder.find(self.serverLevel(), self.position(), to, waypoint != null ? 1.0 : near,
            waypoint == null && anyHeight, hasMelee, proneAllowed(), penalties, multiFloor ? NODES_MULTI_FLOOR : NODES);
        path = r.steps();
        index = 0;
        stepFrom = self.position();
        lastSearch = now;
        nextRepath = now + 30 + self.getRandom().nextInt(20);
        if (multiFloor && !r.reached()) {
            double endY = r.steps().isEmpty() ? self.getY() : r.steps().get(r.steps().size() - 1).pos().y;
            if (Math.abs(target.y - endY) > 2.5) { // 這次搜尋到不了那一層：先去找樓梯或入口
                waypoint = findConnector(target);
                if (waypoint != null) {
                    waypointUntil = now + 300;
                    path = null;
                    nextRepath = now;
                }
            }
        }
    }

    private static boolean proneAllowed() {
        try {
            return PGConfig.SERVER.proneEnabled.get();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** 附近通往別層的地方：樓梯、梯子，其次是門（建築入口）。 */
    @Nullable
    private Vec3 findConnector(Vec3 target) {
        ServerLevel level = self.serverLevel();
        BlockPos base = self.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        for (int x = -24; x <= 24; x++) {
            for (int z = -24; z <= 24; z++) {
                for (int y = -3; y <= 3; y++) {
                    p.set(base.getX() + x, base.getY() + y, base.getZ() + z);
                    BlockState s = level.getBlockState(p);
                    boolean stair = AiPathfinder.isStair(s), ladder = s.is(BlockTags.CLIMBABLE);
                    boolean door = s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
                    if (!stair && !ladder && !door) continue;
                    Vec3 at = new Vec3(p.getX() + 0.5, p.getY() + (stair ? 0.5 : 0), p.getZ() + 0.5);
                    double tx = at.x - target.x, tz = at.z - target.z;
                    double score = Math.sqrt(x * x + z * z) + Math.sqrt(tx * tx + tz * tz) * 0.5
                        + Math.abs(at.y - target.y) * 3 + (door ? 14 : 0);
                    if (score >= bestScore || at.distanceToSqr(self.position()) < 4 || used(at)) continue;
                    bestScore = score;
                    best = at;
                }
            }
        }
        return best;
    }

    private boolean used(Vec3 at) {
        for (Vec3 u : usedWaypoints) {
            if (u.distanceToSqr(at) < 9) return true;
        }
        return false;
    }

    /** 面向牆、起跳、在空中抓住牆頂翻上去。 */
    private void climb(Vec3 end, double nx, double nz, double ny, double h) {
        if (ny < 0.5 || h > 1.7) return;
        float yaw = (float) (Mth.atan2(nz, nx) * Mth.RAD_TO_DEG) - 90f;
        forceYaw = yaw;
        if (self.onGround()) {
            jump = true;
            climbJumpTicks = 1;
            return;
        }
        if (climbJumpTicks == 0) return;
        if (++climbJumpTicks < 3) return;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        WallClimb.ClimbTarget target = WallClimb.findClimbTarget(self);
        if (target != null) {
            WallClimb.startServer(self, target.wallPos(), target.yaw());
            if (WallClimb.isClimbing(self)) {
                climbEnd = target.targetPos();
                climbJumpTicks = 0;
                path = null;
            }
        }
        if (climbJumpTicks > 15) {
            climbJumpTicks = 0;
            stuck++;
        }
    }

    private static boolean takeBudget(long now, int units) {
        if (now != budgetTick) {
            budgetTick = now;
            budgetUsed = 0;
        }
        if (budgetUsed >= SEARCHES_PER_TICK) return false;
        budgetUsed += units;
        return true;
    }

    /** 連續 1.5 秒水平幾乎沒動：清路徑、把附近標成高成本、跳開。 */
    private void checkStuck(long now) {
        if (now - checkTick < STUCK_TICKS) return;
        double dx = self.getX() - checkPos.x, dz = self.getZ() - checkPos.z;
        if (dx * dx + dz * dz < 0.25) {
            stuck++;
            unstickTicks = 10;
            unstickSide = self.getRandom().nextBoolean() ? 1 : -1;
            BlockPos at = path != null && index < path.size() ? BlockPos.containing(path.get(index).pos()) : self.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 1, 1))) {
                penalties.put(p.immutable(), now + 200);
            }
            path = null;
            waypoint = null;
        } else if (stuck > 0 && dx * dx + dz * dz > 9) {
            stuck--;
        }
        checkPos = self.position();
        checkTick = now;
    }

    /** 找附近高度 y 上下可以站的位置（掩體用）。 */
    @Nullable
    static BlockPos standPos(ServerLevel level, double x, double y, double z) {
        BlockPos base = BlockPos.containing(x, y, z);
        for (int i = 0; i <= 16; i++) {
            for (int s = 0; s < 2; s++) {
                BlockPos p = base.above(s == 0 ? i : -i);
                if (!level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                    && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
                    return p;
                }
            }
        }
        return null;
    }

    /** 前面是關著的木門或柵欄門就打開。 */
    private void openAhead(BlockPos node) {
        ServerLevel level = self.serverLevel();
        for (BlockPos pos : new BlockPos[] { node, node.above() }) {
            BlockState s = level.getBlockState(pos);
            if (!AiPathfinder.openable(s) || self.distanceToSqr(Vec3.atBottomCenterOf(pos)) > 6) continue;
            if (s.getBlock() instanceof DoorBlock door && !s.getValue(DoorBlock.OPEN)) {
                door.setOpen(self, level, s, pos, true);
            } else if (s.getBlock() instanceof FenceGateBlock && !s.getValue(FenceGateBlock.OPEN)) {
                level.setBlock(pos, s.setValue(FenceGateBlock.OPEN, true), 10);
            }
        }
    }
}
