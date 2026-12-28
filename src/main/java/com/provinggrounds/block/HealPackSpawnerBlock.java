package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import javax.annotation.Nullable;

/**
 * 檔案: HealPackSpawnerBlock.java
 * 目的: 補血包生成器。放下就有一個補血包浮在上面，被吃掉後 60 秒再長出來。
 *   READY = 上面有沒有補血包：用方塊狀態同步給客戶端，外觀由 ui/HealPackSpawnerRenderer 畫，
 *   不生成掉落物實體，所以存檔、區塊卸載都不會留下多餘的補血包。冷卻記在 HealPackSpawnerBlockEntity。
 */
public class HealPackSpawnerBlock extends BaseEntityBlock {

    public static final BooleanProperty READY = BooleanProperty.create("ready");

    public HealPackSpawnerBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(READY, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(READY); }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new HealPackSpawnerBlockEntity(pos, state); }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, PGBlocks.HEAL_PACK_SPAWNER_BE.get(), HealPackSpawnerBlockEntity::serverTick);
    }
}
