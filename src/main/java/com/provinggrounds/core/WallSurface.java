package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: WallSurface.java
 * 目的: 身法用的「非完整方塊」幾何判定（雙端共用，只讀方塊，不碰玩家狀態）：
 *   1. 薄片附著物：貼在方塊側面的開啟地板門、門板。視為牆面的一部分，不是地面也不是另一道牆。
 *   2. 樓梯與方塊之間的半格空間：碰撞箱是 45° 斜坡，要改看樓梯真正的台階形狀才找得到。
 *   3. 夾在牆裡的柵欄層：不是牆緣，與上下方塊算同一面牆。
 */
public final class WallSurface {

    /** 薄片最大厚度（地板門與門為 3/16 格）。 */
    public static final double MAX_ATTACHMENT_DEPTH = 0.25;
    /** 樓梯半格空間可掛住的淨高範圍；1 格以上且碰撞箱也容得下的由一般牆緣判定處理。 */
    public static final double MIN_STAIR_GAP = 0.5, MAX_STAIR_GAP = 1.0;
    private static final double EPS = 1.0e-4;
    private static final double EDGE = 0.02;

    private WallSurface() {}

    /** 形狀是否為貼齊方格某一側的直立薄片；回傳它貼著的那一側，不是則回傳 null。 */
    public static Direction thinSide(VoxelShape shape) {
        if (shape.isEmpty()) return null;
        AABB b = shape.bounds();
        if (b.maxY - b.minY < 0.5) return null;
        if (b.getXsize() <= MAX_ATTACHMENT_DEPTH && b.getXsize() < b.getZsize()) {
            if (b.minX <= EDGE) return Direction.WEST;
            if (b.maxX >= 1.0 - EDGE) return Direction.EAST;
        } else if (b.getZsize() <= MAX_ATTACHMENT_DEPTH && b.getZsize() < b.getXsize()) {
            if (b.minZ <= EDGE) return Direction.NORTH;
            if (b.maxZ >= 1.0 - EDGE) return Direction.SOUTH;
        }
        return null;
    }

    /** 身法用的無實體碰撞形狀：原版樹葉對生物沒有碰撞（BlockCollisionMixin），身法也當空氣；迷宮樹葉不在標籤內，維持實心。 */
    public static VoxelShape collision(BlockState st, BlockGetter level, BlockPos pos) {
        return st.is(BlockTags.LEAVES) ? net.minecraft.world.phys.shapes.Shapes.empty() : st.getCollisionShape(level, pos);
    }

    public static VoxelShape collision(BlockGetter level, BlockPos pos) {
        return collision(level.getBlockState(pos), level, pos);
    }

    /** 該格的薄片附著物貼在哪一側；可攀爬方塊（梯子、藤蔓）照原本規則處理，一律回傳 null。 */
    public static Direction attachmentSide(BlockGetter level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || st.is(BlockTags.CLIMBABLE)) return null;
        return thinSide(WallSurface.collision(st, level, pos));
    }

    /** 牆前這一格是否擋成地面（薄片附著物不算）。 */
    public static boolean isFrontFloor(BlockGetter level, BlockPos front) {
        VoxelShape sh = WallSurface.collision(level, front);
        return !sh.isEmpty() && sh.max(Direction.Axis.Y) >= 0.95 && attachmentSide(level, front) == null;
    }

    /** 掃到的是貼在牆上的薄片時，改以後面撐著它的方塊當牆；玩家在牆的另一側、或後面沒有同高的方塊則維持原樣。 */
    public static BlockPos backingWall(BlockGetter level, BlockPos pos, double px, double pz) {
        Direction side = attachmentSide(level, pos);
        if (side == null) return pos;
        double out = side.getAxis() == Direction.Axis.X
            ? (pos.getX() + 0.5 - px) * side.getStepX() : (pos.getZ() + 0.5 - pz) * side.getStepZ();
        if (out < -0.5) return pos;
        BlockPos back = pos.relative(side);
        BlockState st = level.getBlockState(back);
        if (st.isAir() || st.is(BlockTags.CLIMBABLE) || com.provinggrounds.block.RopeLadderBlock.is(st)) return pos;
        VoxelShape sh = WallSurface.collision(st, level, back);
        if (sh.isEmpty() || attachmentSide(level, back) != null) return pos;
        double top = WallSurface.collision(level, pos).max(Direction.Axis.Y);
        if (sh.max(Direction.Axis.Y) < top - 0.01) return pos;
        Direction.Axis axis = side.getAxis();
        boolean touches = side.getAxisDirection() == Direction.AxisDirection.POSITIVE
            ? sh.min(axis) <= EDGE : sh.max(axis) >= 1.0 - EDGE;
        return touches ? back : pos;
    }

    /**
     * 牆面前方、身體高度範圍內的薄片凸出多少格（沒有則為 0）。
     * @param face 牆面座標；nx/nz 為牆面外法線；tang 為玩家沿牆面方向的座標
     */
    public static double attachmentDepth(BlockGetter level, double face, int nx, int nz, double tang,
                                         double minY, double maxY) {
        boolean onX = nx != 0;
        int sign = onX ? nx : nz;
        int n = Mth.floor(face + sign * 0.01);
        double half = WallMovementMath.PLAYER_HALF_WIDTH;
        double depth = 0.0;
        for (int y = Mth.floor(minY); y <= Mth.floor(maxY); y++) {
            for (int t = Mth.floor(tang - half); t <= Mth.floor(tang + half); t++) {
                BlockPos pos = onX ? new BlockPos(n, y, t) : new BlockPos(t, y, n);
                Direction side = attachmentSide(level, pos);
                if (side == null || (onX ? side.getStepX() : side.getStepZ()) != -sign) continue;
                AABB b = WallSurface.collision(level, pos).bounds().move(pos);
                if (b.maxY <= minY + EPS || b.minY >= maxY - EPS) continue;
                if ((onX ? b.maxZ : b.maxX) <= tang - half + EPS || (onX ? b.minZ : b.minX) >= tang + half - EPS) continue;
                double outer = onX ? (sign > 0 ? b.maxX : b.minX) : (sign > 0 ? b.maxZ : b.minZ);
                double out = (outer - face) * sign;
                if (out <= MAX_ATTACHMENT_DEPTH + EPS) depth = Math.max(depth, out);
            }
        }
        return depth;
    }

    /** 內縮層最多凹進多少格仍視為同一面牆（柵欄 0.375、石牆 0.25、鐵欄杆 0.44）。 */
    private static final double MAX_INSET = 0.5;

    /**
     * 這一格是不是夾在牆裡的柵欄（下面、上面都是方塊）：凹槽太淺人進不去，所以不是牆緣，整道牆連同柵欄算同一面。
     * 玻璃片不算（打破後就是窗戶）。
     * @param nx/nz 牆面外法線
     */
    public static boolean isFenceLayer(BlockGetter level, BlockPos pos, int nx, int nz) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof FenceBlock || st.getBlock() instanceof WallBlock
            || st.getBlock() instanceof FenceGateBlock || st.is(Blocks.IRON_BARS))) return false;
        VoxelShape mid = WallSurface.collision(st, level, pos);
        VoxelShape low = WallSurface.collision(level, pos.below());
        VoxelShape up = WallSurface.collision(level, pos.above());
        if (mid.isEmpty() || low.isEmpty() || up.isEmpty()) return false;
        if (low.max(Direction.Axis.Y) < 0.95 || mid.max(Direction.Axis.Y) < 0.95 || up.min(Direction.Axis.Y) > 0.05) return false;
        double wall = outerFace(low.bounds(), nx, nz);
        double inset = wall - outerFace(mid.bounds(), nx, nz);
        return inset >= WallMovementMath.UPPER_ATTACHMENT_RECESS_THRESHOLD - EPS && inset <= MAX_INSET
            && wall - outerFace(up.bounds(), nx, nz) < WallMovementMath.UPPER_ATTACHMENT_RECESS_THRESHOLD - EPS;
    }

    /** 沿外法線方向最外側的位置（越大越靠近玩家）。 */
    private static double outerFace(AABB b, int nx, int nz) {
        if (nx != 0) return nx > 0 ? b.maxX : -b.minX;
        return nz > 0 ? b.maxZ : -b.minZ;
    }

    /** 正放樓梯。 */
    /** 下半磚（單片、下半）：上面再放方塊時，中間會有半格空間。 */
    public static boolean isBottomSlab(BlockState st) {
        return st.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
            && st.getValue(net.minecraft.world.level.block.SlabBlock.TYPE) == net.minecraft.world.level.block.state.properties.SlabType.BOTTOM;
    }

    public static boolean isUprightStair(BlockState st) {
        return st.getBlock() instanceof StairBlock && st.getValue(StairBlock.HALF) == Half.BOTTOM;
    }

    /**
     * 樓梯與方塊之間的空間：以 (x, z) 為中心、top 為底面的探頭範圍，用樓梯真正的台階形狀量淨高。
     * 底面要踩得到、上方要有頂、而且底面或上方至少一個是樓梯，否則回傳 0。
     */
    public static double stairGapHeight(BlockGetter level, double x, double top, double z, double halfWidth) {
        AABB probe = new AABB(x - halfWidth, top - 0.05, z - halfWidth, x + halfWidth, top + MAX_STAIR_GAP + 0.1, z + halfWidth);
        List<AABB> boxes = new ArrayList<>();
        boolean stair = false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(probe.minX, probe.minY, probe.minZ),
                BlockPos.containing(probe.maxX, probe.maxY, probe.maxZ))) {
            BlockState st = level.getBlockState(pos);
            if (st.is(net.minecraft.tags.BlockTags.LEAVES)) continue; // 0.88.43：縫裡的樹葉當空氣（玩家本來就穿得過；迷宮樹葉不在標籤內，維持實心）
            boolean isStair = st.getBlock() instanceof StairBlock || st.getBlock() instanceof net.minecraft.world.level.block.SlabBlock; // 0.88.43：半磚與方塊之間的縫也算
            VoxelShape sh = isStair ? st.getShape(level, pos) : WallSurface.collision(st, level, pos);
            for (AABB b : sh.toAabbs()) {
                AABB w = b.move(pos);
                if (!w.intersects(probe)) continue;
                boxes.add(w);
                stair |= isStair;
            }
        }
        return stair ? gapAbove(boxes, top) : 0.0;
    }

    /** 底面 top 到上方最低一塊的距離；沒有底、沒有頂或有東西直接穿過底面都是 0。 */
    public static double gapAbove(List<AABB> boxes, double top) {
        boolean supported = false;
        double ceiling = Double.POSITIVE_INFINITY;
        for (AABB b : boxes) {
            if (Math.abs(b.maxY - top) <= EDGE) {
                supported = true;
            } else if (b.maxY > top) {
                if (b.minY < top + EDGE) return 0.0;
                ceiling = Math.min(ceiling, b.minY);
            }
        }
        return supported && ceiling < Double.POSITIVE_INFINITY ? ceiling - top : 0.0;
    }

    public static boolean isStairGap(double height) {
        return height >= MIN_STAIR_GAP - EPS && height <= MAX_STAIR_GAP + EPS;
    }
}
