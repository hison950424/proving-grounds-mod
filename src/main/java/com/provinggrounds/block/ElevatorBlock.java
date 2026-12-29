package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 檔案: ElevatorBlock.java（第 28 批）
 * 目的: 電梯底座：放在電梯井最底下，四向相連的底座合成一片平台；樓層由旁邊的呼叫按鈕決定。
 *   底座本身是一般的整格方塊、不會動；會動的平台由 lift/Lifts 計算、ui/LiftRenderer 畫出來。
 */
public class ElevatorBlock extends BaseEntityBlock {

    public ElevatorBlock(Properties props) { super(props); }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ElevatorBlockEntity(pos, state); }
}
