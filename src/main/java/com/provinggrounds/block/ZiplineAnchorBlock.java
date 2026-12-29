package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 檔案: ZiplineAnchorBlock.java（第 26 批）
 * 目的: 滑索馬達座：滑索兩端各一個，方塊實體記著另一端的位置（ZiplineAnchorBlockEntity）；
 *   纜線由 ui/ZiplineRenderer 畫，沒有碰撞；上索、騎乘邏輯在 core/Zipline。只由霓虹深城生成器放置（沒有物品）。
 */
public class ZiplineAnchorBlock extends BaseEntityBlock {

    /** 馬達箱 10×10×10，貼底的接座 6×3×6（纜線掛在方塊正中心）。 */
    private static final VoxelShape SHAPE = Shapes.or(
        net.minecraft.world.level.block.Block.box(3, 3, 3, 13, 13, 13),
        net.minecraft.world.level.block.Block.box(5, 0, 5, 11, 3, 11));

    public ZiplineAnchorBlock(Properties props) { super(props); }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) { return SHAPE; }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ZiplineAnchorBlockEntity(pos, state); }
}
