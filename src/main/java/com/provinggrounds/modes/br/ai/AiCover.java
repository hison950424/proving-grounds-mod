package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 檔案: AiCover.java
 * 目的: AI 唯一的掩體判定。三個等級：
 *   FULL（TIER_2）上下兩格都是完整不透明實心方塊，站著蹲著都遮得住；
 *   CROUCH（TIER_1）矮掩體（一格實心方塊，或再疊一塊下半磚），而且照幾何算從威脅眼睛射向受保護高度的線真的被擋住
 *     ——蹲著（眼高約 1.27）在平地需要約 1.5 格高，只有一格高的矮牆會露頭，不算；倒地爬行的身體一格高就夠；
 *   LOS_ONLY（TIER_0）只擋視線（樹葉、高草；煙幕由 AiSenses 另外判定）。
 *   半磚本身、樓梯、柵欄、矮牆方塊、活板門、門、玻璃、鐵欄杆都不是實心掩體。
 *   撤退、打藥、躲避用的掩體另外要過「扇形三射線」（{@link #fanBlocked}：敵人原地與左右橫移一步都看不到），
 *   停靠點往掩體內側縮一點（{@link #inset}，後面沒有空間就留在原格）。
 */
final class AiCover {

    /** 由低到高。 */
    enum CoverTier { NONE, TIER_0_LOS_ONLY, TIER_1_CROUCH, TIER_2_FULL }

    private AiCover() {}

    /** base 這一柱對「躲在後面、要遮到 protect 高度的人」是哪一級掩體。 */
    private static CoverTier evaluate(BlockGetter level, BlockPos base, Vec3 threatEye, double protect) {
        BlockState state = level.getBlockState(base);
        if (state.getBlock() instanceof LeavesBlock || state.getBlock() instanceof DoublePlantBlock) return CoverTier.TIER_0_LOS_ONLY;
        if (!solid(level, base)) return CoverTier.NONE;
        if (solid(level, base.above())) return CoverTier.TIER_2_FULL;
        BlockState top = level.getBlockState(base.above());
        double height = top.getBlock() instanceof SlabBlock && top.getValue(SlabBlock.TYPE) == SlabType.BOTTOM ? 1.5 : 1.0;
        // 人站在方塊後面約一格：從威脅眼睛射向受保護高度的線，經過方塊靠人這一面時要低於方塊頂
        double d = Math.hypot(base.getX() + 0.5 - threatEye.x, base.getZ() + 0.5 - threatEye.z);
        double target = base.getY() + protect;
        double atFace = threatEye.y + (target - threatEye.y) * ((d + 0.5) / (d + 1.0));
        return atFace <= base.getY() + height + 0.01 ? CoverTier.TIER_1_CROUCH : CoverTier.NONE;
    }

    /** 站姿眼高。 */
    static final double STAND_EYE = 1.62;

    /** from 到 to 的直線有沒有被方塊擋住。 */
    static boolean blocked(BlockGetter level, Entity self, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
            .getType() != HitResult.Type.MISS;
    }

    /**
     * 扇形三射線：威脅眼睛原位、往左、往右各偏移一段（模擬敵人橫移探頭），三條射向 stop 上方 height 的線都被擋住才算安全。
     */
    static boolean fanBlocked(BlockGetter level, Entity self, Vec3 stop, Vec3 threatEye, double height) {
        Vec3 to = stop.add(0, height, 0);
        Vec3 line = to.subtract(threatEye).multiply(1, 0, 1);
        if (line.lengthSqr() < 0.01) return false;
        Vec3 side = new Vec3(-line.z, 0, line.x).normalize().scale(AiConfig.coverFanOffset());
        return blocked(level, self, threatEye, to) && blocked(level, self, threatEye.subtract(side), to)
            && blocked(level, self, threatEye.add(side), to);
    }

    /** 從 at 往背離威脅的方向內縮；那裡站不下（牆、懸空）就回傳原本的 at。 */
    static Vec3 inset(Level level, Entity self, Vec3 at, Vec3 threatEye) {
        double depth = AiConfig.coverInsetDepth();
        Vec3 away = at.subtract(threatEye).multiply(1, 0, 1);
        if (depth <= 0 || away.lengthSqr() < 0.01) return at;
        Vec3 deeper = at.add(away.normalize().scale(depth));
        BlockPos feet = BlockPos.containing(deeper.x, at.y + 0.1, deeper.z);
        boolean free = level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
            && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
            && !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()
            && level.noCollision(self, new AABB(deeper.x - 0.3, at.y + 0.05, deeper.z - 0.3,
                deeper.x + 0.3, at.y + 1.5, deeper.z + 0.3));
        return free ? deeper : at;
    }

    private static boolean solid(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (block instanceof SlabBlock || block instanceof StairBlock || block instanceof FenceBlock || block instanceof WallBlock
            || block instanceof TrapDoorBlock || block instanceof DoorBlock || block instanceof LeavesBlock
            || block instanceof AbstractGlassBlock || block instanceof IronBarsBlock) return false;
        return state.isSolidRender(level, pos) && Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    /** 站在 feet、往威脅方向 reach 格內最好的掩體等級。protect = 要保護的高度。 */
    static CoverTier tierAt(BlockGetter level, Vec3 feet, Vec3 threatEye, double reach, double protect) {
        CoverTier best = CoverTier.NONE;
        Vec3 dir = threatEye.subtract(feet).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.01) return best;
        dir = dir.normalize();
        BlockPos own = BlockPos.containing(feet.x, feet.y + 0.2, feet.z);
        for (double d = 0.4; d <= reach + 0.01; d += 0.4) {
            BlockPos p = BlockPos.containing(feet.x + dir.x * d, feet.y + 0.2, feet.z + dir.z * d);
            if (p.equals(own)) continue;
            CoverTier t = evaluate(level, p, threatEye, protect);
            if (t.ordinal() > best.ordinal()) best = t;
        }
        return best;
    }

    /** 站著或蹲著的人在這裡有沒有至少 min 級的掩體。 */
    static boolean has(BlockGetter level, Vec3 feet, Vec3 threatEye, double reach, CoverTier min) {
        return tierAt(level, feet, threatEye, reach, AiConfig.coverCrouchHeight()).ordinal() >= min.ordinal();
    }

    /** 倒地爬行的身體在這裡有沒有至少矮掩體。 */
    static boolean hidesDowned(BlockGetter level, Vec3 feet, Vec3 threatEye, double reach) {
        return tierAt(level, feet, threatEye, reach, AiConfig.coverDownedHeight()).ordinal() >= CoverTier.TIER_1_CROUCH.ordinal();
    }

    /** feet 這一柱是不是兩格高的完整實心方塊（貼牆判斷用）。 */
    static boolean full(BlockGetter level, BlockPos feet) { return solid(level, feet) && solid(level, feet.above()); }

    /** 蹲在矮掩體後的身體取樣高度（腳底往上；打藥時一律蹲著，所以最高取到蹲姿眼高附近）。 */
    private static final double[] BODY = { 0.4, 0.9, 1.2 };

    /** 倒地身體的取樣高度。 */
    private static final double[] DOWNED = { 0.3, 0.9 };

    /** 每個威脅眼睛到身體每個取樣高度的視線都被方塊擋住才算遮住；沒有已知威脅回傳 true。 */
    static boolean shielded(BlockGetter level, Entity self, Vec3 feet, List<Vec3> eyes) { return shielded(level, self, feet, eyes, BODY); }

    /** 同上，對倒地的身體。 */
    static boolean shieldedDowned(BlockGetter level, Entity self, Vec3 feet, List<Vec3> eyes) { return shielded(level, self, feet, eyes, DOWNED); }

    private static boolean shielded(BlockGetter level, Entity self, Vec3 feet, List<Vec3> eyes, double[] heights) {
        for (Vec3 eye : eyes) {
            for (double h : heights) if (!blocked(level, self, eye, feet.add(0, h, 0))) return false;
        }
        return true;
    }
}
