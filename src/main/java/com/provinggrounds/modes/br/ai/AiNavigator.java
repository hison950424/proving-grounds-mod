package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 檔案: AiNavigator.java
 * 目的: AI 找路。借用原版怪物的尋路演算法（用一隻不放進世界的殭屍當探針），長距離分段走；
 *       遇到木門自己開、要上一格就跳、卡住就跳開再重新找路。只算出「想往哪走、要不要跳」。
 */
final class AiNavigator {

    private static final double SEGMENT = 28;
    private static final int REGION = 36;

    private final AiPlayer self;
    @Nullable private Zombie probe;
    @Nullable private Path path;
    @Nullable private Vec3 goal;
    private long nextRepath;
    private Vec3 checkPos = Vec3.ZERO;
    private long checkTick;
    private int stuck;
    private int unstickTicks;
    private double unstickSide = 1;

    /** 這 tick 想前進的水平方向（零向量 = 不動）。 */
    Vec3 move = Vec3.ZERO;
    boolean jump;

    AiNavigator(AiPlayer self) { this.self = self; }

    /** 一直走不到目前的目標。 */
    boolean failed() { return stuck >= 5; }

    void stop() {
        goal = null;
        path = null;
        move = Vec3.ZERO;
        jump = false;
        stuck = 0;
    }

    /** 往目標走一步（每 tick 呼叫）。回傳 true = 已到達 near 格以內。 */
    boolean moveTo(Vec3 target, double near, long now) {
        jump = false;
        double dx = target.x - self.getX(), dz = target.z - self.getZ();
        if (dx * dx + dz * dz <= near * near && Math.abs(target.y - self.getY()) < 3) {
            stop();
            return true;
        }
        if (goal == null || goal.distanceToSqr(target) > 4) {
            if (goal == null || goal.distanceToSqr(target) > 36) stuck = 0;
            goal = target;
            if (now >= nextRepath - 15) path = null;
        }
        if ((path == null || path.isDone()) && now >= nextRepath) {
            repath(target);
            nextRepath = now + 20 + self.getRandom().nextInt(10);
        }
        checkStuck(now);

        Vec3 dir = new Vec3(dx, 0, dz).normalize();
        if (path != null && !path.isDone()) {
            BlockPos node = path.getNextNodePos();
            double nx = node.getX() + 0.5 - self.getX(), nz = node.getZ() + 0.5 - self.getZ();
            double h = Math.sqrt(nx * nx + nz * nz);
            if (h < 0.55 && Math.abs(node.getY() - self.getY()) < 1.3) {
                path.advance();
            } else {
                dir = h < 1e-3 ? Vec3.ZERO : new Vec3(nx / h, 0, nz / h);
                openDoor(node);
                openDoor(node.above());
                if (node.getY() - self.getY() > 0.55 && h < 1.5 && self.onGround()) jump = true;
            }
        }
        if (self.horizontalCollision && self.onGround()) jump = true;
        if (self.isInWater()) jump = true;
        if (unstickTicks > 0) {
            unstickTicks--;
            dir = dir.yRot((float) (unstickSide * Math.PI * 0.45));
            if (self.onGround()) jump = true;
        }
        move = dir;
        return false;
    }

    private void checkStuck(long now) {
        if (now - checkTick < 20) return;
        boolean fresh = now - checkTick > 40; // 剛開始走
        if (!fresh && self.position().distanceToSqr(checkPos) < 0.5) {
            stuck++;
            unstickTicks = 12;
            unstickSide = self.getRandom().nextBoolean() ? 1 : -1;
            path = null;
        } else if (!fresh && stuck > 0 && self.position().distanceToSqr(checkPos) > 9) {
            stuck--;
        }
        checkPos = self.position();
        checkTick = now;
    }

    private void repath(Vec3 target) {
        ServerLevel level = self.serverLevel();
        Vec3 from = self.position();
        Vec3 flat = new Vec3(target.x - from.x, 0, target.z - from.z);
        BlockPos dest;
        if (flat.length() > SEGMENT) {
            Vec3 mid = from.add(flat.normalize().scale(SEGMENT));
            BlockPos stand = standPos(level, mid.x, from.y, mid.z);
            dest = stand != null ? stand : BlockPos.containing(mid);
        } else {
            dest = BlockPos.containing(target);
        }
        if (probe == null || probe.level() != level) probe = new Zombie(level);
        probe.setPos(from.x, from.y, from.z);
        probe.setOnGround(true);
        WalkNodeEvaluator eval = new WalkNodeEvaluator();
        eval.setCanPassDoors(true);
        eval.setCanOpenDoors(true);
        eval.setCanFloat(true);
        BlockPos here = self.blockPosition();
        PathNavigationRegion region = new PathNavigationRegion(level, here.offset(-REGION, -REGION, -REGION), here.offset(REGION, REGION, REGION));
        path = new PathFinder(eval, 1500).findPath(region, probe, Set.of(dest), REGION, 1, 1.0f);
    }

    /** 找 (x, z) 附近高度 y 上下可以站的位置。 */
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

    private void openDoor(BlockPos pos) {
        ServerLevel level = self.serverLevel();
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof DoorBlock door && DoorBlock.isWoodenDoor(s) && !s.getValue(DoorBlock.OPEN)
            && self.distanceToSqr(Vec3.atBottomCenterOf(pos)) < 6) {
            door.setOpen(self, level, s, pos, true);
        }
    }
}
