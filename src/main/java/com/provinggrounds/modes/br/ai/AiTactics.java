package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.Circle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: AiTactics.java
 * 目的: 強難度 AI 的戰術分析：推測敵人的撤退方向（最後移動向量＋下一圈方向），
 *       找出目標附近的建築出口與窄口，排出最可能被拿來撤退的幾個。只用情報裡的最後目擊資料與地形。
 */
final class AiTactics {

    private AiTactics() {}

    /** 敵人最可能往哪個水平方向撤。 */
    static Vec3 escapeDir(Vec3 lastPos, Vec3 lastVel, Vec3 from, @Nullable Circle circle) {
        Vec3 move = new Vec3(lastVel.x, 0, lastVel.z);
        Vec3 dir = move.lengthSqr() > 0.0004 ? move.normalize()
            : new Vec3(lastPos.x - from.x, 0, lastPos.z - from.z).normalize(); // 沒在動：多半往遠離我方的方向
        if (circle != null && circle.nextRadius() >= 0) {
            Vec3 zone = new Vec3(circle.nextX() - lastPos.x, 0, circle.nextZ() - lastPos.z);
            if (zone.lengthSqr() > circle.nextRadius() * circle.nextRadius() * 0.5) dir = dir.add(zone.normalize().scale(0.8));
        }
        return dir.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : dir.normalize();
    }

    /** 目標 12 格內的出口（門、兩側是牆的窄口），最符合撤退方向的排最前面。 */
    static List<Vec3> exits(ServerLevel level, Vec3 around, Vec3 escape) {
        BlockPos base = BlockPos.containing(around);
        List<Vec3> found = new ArrayList<>();
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                for (int y = -1; y <= 1; y++) {
                    BlockPos p = base.offset(x, y, z);
                    if (isDoor(level, p) || isNarrow(level, p)) {
                        Vec3 at = Vec3.atBottomCenterOf(p);
                        boolean near = false;
                        for (Vec3 f : found) if (f.distanceToSqr(at) < 6) near = true;
                        if (!near) found.add(at);
                    }
                }
            }
        }
        found.sort(Comparator.comparingDouble((Vec3 e) -> {
            Vec3 to = new Vec3(e.x - around.x, 0, e.z - around.z);
            double align = to.lengthSqr() < 1e-4 ? 0 : to.normalize().dot(escape);
            return -(align * 2 - to.length() * 0.08);
        }));
        return found;
    }

    private static boolean isDoor(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
    }

    /** 一格寬的通道口：腳下有地、身體高度是空的、左右（或前後）兩側是牆而另一軸通行。 */
    private static boolean isNarrow(ServerLevel level, BlockPos p) {
        if (!open(level, p) || !solid(level, p.below())) return false;
        boolean xWalls = wall(level, p.west()) && wall(level, p.east()), zWalls = wall(level, p.north()) && wall(level, p.south());
        return (xWalls && open(level, p.north()) && open(level, p.south())) || (zWalls && open(level, p.west()) && open(level, p.east()));
    }

    private static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static boolean open(ServerLevel level, BlockPos p) {
        return !solid(level, p) && !solid(level, p.above());
    }

    private static boolean wall(ServerLevel level, BlockPos p) {
        return solid(level, p) && solid(level, p.above());
    }
}
