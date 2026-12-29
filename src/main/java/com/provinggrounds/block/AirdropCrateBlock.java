package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 檔案: AirdropCrateBlock.java
 * 目的: 空投箱的中心方塊（第 24 批，3×3×3）：有方塊實體與戰利品，模型畫整個 3×3×3（-1～+2 格），
 *       周圍 26 格由 {@link AirdropPartBlock} 填滿。中心被移除時一併清掉填充方塊。
 *       不遮光（noOcclusion）、天光可穿過，避免被填充方塊包住後模型一片漆黑。
 */
public class AirdropCrateBlock extends CrateBlock {

    /** 鐵灣港城貨輪的物資貨櫃外觀（第 29 批）。 */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty CARGO =
        net.minecraft.world.level.block.state.properties.BooleanProperty.create("cargo");

    public AirdropCrateBlock(Properties props) {
        super(props);
        registerDefaultState(defaultBlockState().setValue(CARGO, false));
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(CARGO);
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!level.isClientSide && !state.is(newState.getBlock())) AirdropPartBlock.removeParts(level, pos);
        super.onRemove(state, level, pos, newState, moved);
    }
}
