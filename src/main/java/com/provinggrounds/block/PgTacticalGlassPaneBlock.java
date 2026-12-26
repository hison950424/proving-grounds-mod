package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;

/**
 * 檔案: PgTacticalGlassPaneBlock.java
 * 目的: 計畫書 v0.51.0 原生水平／垂直雙向無縫連接戰術玻璃片：
 *   1. 繼承 IronBarsBlock 提供細片碰撞箱與含水屬性（NORTH/SOUTH/EAST/WEST/WATERLOGGED），
 *      並擴充 UP/DOWN 連接屬性，同色系玻璃片上下疊加時自動隱藏中間橫向接縫。
 *   2. 支援子彈無損穿透擊碎、近戰擊碎、BlockLedger 15 秒自動復原與 /pg migrate_glass 轉換（含外部 connectedglass 的玻璃片）。
 */
public class PgTacticalGlassPaneBlock extends IronBarsBlock {

    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    private final TacticalGlassVariant variant;

    public PgTacticalGlassPaneBlock(TacticalGlassVariant variant) {
        this(variant, createProperties(variant));
    }

    public PgTacticalGlassPaneBlock(TacticalGlassVariant variant, BlockBehaviour.Properties props) {
        super(props);
        this.variant = variant;
        this.registerDefaultState(this.defaultBlockState()
            .setValue(UP, false)
            .setValue(DOWN, false));
    }

    public static BlockBehaviour.Properties createProperties(TacticalGlassVariant variant) {
        return BlockBehaviour.Properties.of()
            .mapColor(PgTacticalGlassBlock.mapColorOf(variant))
            .instrument(NoteBlockInstrument.HAT)
            .strength(0.3f)
            .sound(SoundType.GLASS)
            .noOcclusion()
            .isValidSpawn((state, level, pos, entityType) -> false)
            .isRedstoneConductor((state, level, pos) -> false)
            .isSuffocating((state, level, pos) -> false)
            .isViewBlocking((state, level, pos) -> false);
    }

    public TacticalGlassVariant variant() {
        return variant;
    }

    private boolean connectsVerticallyTo(BlockState adjacentState) {
        return adjacentState.getBlock() instanceof PgTacticalGlassPaneBlock other && other.variant == this.variant && other.getClass() == this.getClass();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState base = super.getStateForPlacement(context);
        if (base == null) base = this.defaultBlockState();
        var level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        return base
            .setValue(UP, connectsVerticallyTo(level.getBlockState(pos.above())))
            .setValue(DOWN, connectsVerticallyTo(level.getBlockState(pos.below())));
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BlockState updated = super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        if (direction == Direction.UP) return updated.setValue(UP, connectsVerticallyTo(neighborState));
        if (direction == Direction.DOWN) return updated.setValue(DOWN, connectsVerticallyTo(neighborState));
        return updated;
    }

    @Override
    public boolean skipRendering(BlockState state, BlockState adjacentState, Direction side) {
        if (side.getAxis().isVertical() && connectsVerticallyTo(adjacentState)) {
            return true;
        }
        return super.skipRendering(state, adjacentState, side);
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !variant.tinted;
    }

    @Override
    public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return variant.tinted ? level.getMaxLightLevel() : super.getLightBlock(state, level, pos);
    }
}
