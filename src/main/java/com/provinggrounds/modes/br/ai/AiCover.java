package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: AiCover.java
 * 目的: AI 共用的「有效實心掩體」判定。半磚、樓梯、柵欄、矮牆、活板門、門、樹葉、玻璃與鐵欄杆都是假掩體；
 *   要上下兩格都是完整、不透明的實心方塊才算（遮得住蹲爬的身體和站姿胸口以上）。
 *   用在：救援安全檢查、倒地爬行找掩蔽、單人空地判斷、掩體對槍找點位。
 */
final class AiCover {

    private AiCover() {}

    /** basePos（腳的高度）與它上面那格都是完整實心不透明方塊。 */
    static boolean isValidSolidCover(Level level, BlockPos basePos) {
        return solid(level, basePos) && solid(level, basePos.above());
    }

    private static boolean solid(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (block instanceof SlabBlock || block instanceof StairBlock || block instanceof FenceBlock || block instanceof WallBlock
            || block instanceof TrapDoorBlock || block instanceof DoorBlock || block instanceof LeavesBlock
            || block instanceof AbstractGlassBlock || block instanceof IronBarsBlock) return false;
        return state.isSolidRender(level, pos) && Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    /** 站在 feet、往 toward 的水平方向 reach 格內有沒有有效實心掩體。 */
    static boolean coverToward(Level level, Vec3 feet, Vec3 toward, double reach) {
        Vec3 dir = toward.subtract(feet).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.01) return false;
        dir = dir.normalize();
        BlockPos own = BlockPos.containing(feet.x, feet.y + 0.2, feet.z);
        for (double d = 0.4; d <= reach + 0.01; d += 0.4) {
            BlockPos p = BlockPos.containing(feet.x + dir.x * d, feet.y + 0.2, feet.z + dir.z * d);
            if (!p.equals(own) && isValidSolidCover(level, p)) return true;
        }
        return false;
    }
}
