package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: AiNavigator.java
 * 目的: 沿著 AiPathfinder 找到的路走：決定這 tick 往哪走、要不要跳、要不要翻爬，順手開門，卡住就跳開重找。
 *       翻爬跟玩家同一套（跳起後對著牆翻爬，WallClimb 播動畫與判定）。
 */
final class AiNavigator {

    /** 每個伺服器 tick 最多幾位 AI 同時重新找路（避免人多時卡頓）。 */
    private static final int SEARCHES_PER_TICK = 3;
    private static long budgetTick;
    private static int budgetUsed;

    private final AiPlayer self;
    @Nullable private List<AiPathfinder.Step> path;
    private int index;
    @Nullable private Vec3 goal;
    private long nextRepath;
    private long lastSearch;
    private Vec3 checkPos = Vec3.ZERO;
    private long checkTick;
    private int stuck;
    private int unstickTicks;
    private double unstickSide = 1;
    private int climbJumpTicks;
    @Nullable private BlockPos glass;
    private long glassSince;

    /** 這 tick 想前進的水平方向（零向量 = 不動）。 */
    Vec3 move = Vec3.ZERO;
    boolean jump;
    /** 翻爬需要正對牆壁時指定的朝向；不需要時為 null。 */
    @Nullable Float forceYaw;
    /** 正在翻爬的落腳點。 */
    @Nullable Vec3 climbEnd;
    /** 擋在路上、這 tick 要打破的玻璃。 */
    @Nullable BlockPos breaking;

    AiNavigator(AiPlayer self) { this.self = self; }

    /** 一直走不到目前的目標。 */
    boolean failed() { return stuck >= 5; }

    void stop() {
        goal = null;
        path = null;
        move = Vec3.ZERO;
        jump = false;
        forceYaw = null;
        breaking = null;
        stuck = 0;
        climbJumpTicks = 0;
    }

    /** 往目標走一步（每 tick 呼叫）。anyHeight = 目標高度不重要。回傳 true = 已到達 near 格以內。 */
    boolean moveTo(Vec3 target, double near, boolean anyHeight, long now) {
        jump = false;
        forceYaw = null;
        breaking = null;
        double dx = target.x - self.getX(), dz = target.z - self.getZ();
        if (dx * dx + dz * dz <= near * near && (anyHeight || Math.abs(target.y - self.getY()) < 2)) {
            stop();
            return true;
        }
        double changed = goal == null ? Double.MAX_VALUE
            : Math.pow(goal.x - target.x, 2) + Math.pow(goal.z - target.z, 2) + (anyHeight ? 0 : Math.pow(goal.y - target.y, 2));
        if (changed > 9) {
            if (changed > 36) {
                stuck = 0;
                path = null;
            }
            goal = target;
            nextRepath = Math.min(nextRepath, now + 5);
        }
        boolean used = path == null || (index >= path.size() && now - lastSearch >= 8);
        if (climbJumpTicks == 0 && (used || now >= nextRepath) && takeBudget(now)) {
            boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
            path = AiPathfinder.find(self.serverLevel(), self.position(), target, near, anyHeight, true, hasMelee);
            index = 0;
            lastSearch = now;
            nextRepath = now + 30 + self.getRandom().nextInt(20);
        }
        checkStuck(now);

        Vec3 dir = Vec3.ZERO;
        if (path != null && index < path.size()) {
            AiPathfinder.Step step = path.get(index);
            double nx = step.pos().x - self.getX(), nz = step.pos().z - self.getZ(), ny = step.pos().y - self.getY();
            double h = Math.sqrt(nx * nx + nz * nz);
            if (h < 0.45 && Math.abs(ny) < 1.0) {
                index++;
                climbJumpTicks = 0;
                if (index < path.size()) {
                    step = path.get(index);
                    nx = step.pos().x - self.getX();
                    nz = step.pos().z - self.getZ();
                    ny = step.pos().y - self.getY();
                    h = Math.sqrt(nx * nx + nz * nz);
                }
            }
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
                        path = null;
                        stuck++;
                        return false;
                    }
                    breaking = pos;
                    checkTick = now; // 打玻璃時站著不算卡住
                    move = Vec3.ZERO;
                    return false;
                }
            }
            dir = h < 0.08 ? Vec3.ZERO : new Vec3(nx / h, 0, nz / h);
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
        if (self.horizontalCollision && self.onGround()) jump = true;
        if (self.isInWater()) jump = true;
        if (unstickTicks > 0 && climbJumpTicks == 0) {
            unstickTicks--;
            dir = dir.yRot((float) (unstickSide * Math.PI * 0.45));
            if (self.onGround()) jump = true;
        }
        move = dir;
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

    private static boolean takeBudget(long now) {
        if (now != budgetTick) {
            budgetTick = now;
            budgetUsed = 0;
        }
        if (budgetUsed >= SEARCHES_PER_TICK) return false;
        budgetUsed++;
        return true;
    }

    private void checkStuck(long now) {
        if (now - checkTick < 20) return;
        boolean fresh = now - checkTick > 40; // 剛開始走
        if (!fresh && self.position().distanceToSqr(checkPos) < 0.5) {
            stuck++;
            unstickTicks = 10;
            unstickSide = self.getRandom().nextBoolean() ? 1 : -1;
            path = null;
        } else if (!fresh && stuck > 0 && self.position().distanceToSqr(checkPos) > 9) {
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
