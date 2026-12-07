package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

import java.util.Map;

/**
 * 檔案: PgTacticalGlassBlock.java
 * 目的: 計畫書 AZ-01 《Proving Grounds》原創無縫連接戰術玻璃方塊：
 *   1. 六向鄰接連接屬性（NORTH/SOUTH/EAST/WEST/UP/DOWN）搭配 multipart blockstate，
 *      同色系戰術玻璃相鄰擺放時自動隱藏接觸面邊框並剔除內部面，呈現無縫大面積落地窗。
 *   2. 具備完整對戰物理屬性：noOcclusion、不阻擋視線與紅石、不窒息、不生成實體與玻璃碎裂音效（SoundType.GLASS）。
 *   3. 深灰防眩光玻璃（TINTED）額外阻擋天空直射光照，兼顧遮光與單向視覺對比。
 */
public class PgTacticalGlassBlock extends TransparentBlock {

    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;
    private static final Map<Direction, BooleanProperty> PROP_BY_DIR = PipeBlock.PROPERTY_BY_DIRECTION;

    private final TacticalGlassVariant variant;

    public PgTacticalGlassBlock(TacticalGlassVariant variant) {
        this(variant, createProperties(variant));
    }

    public PgTacticalGlassBlock(TacticalGlassVariant variant, BlockBehaviour.Properties props) {
        super(props);
        this.variant = variant;
        this.registerDefaultState(this.stateDefinition.any()
            .setValue(NORTH, false)
            .setValue(SOUTH, false)
            .setValue(EAST, false)
            .setValue(WEST, false)
            .setValue(UP, false)
            .setValue(DOWN, false));
    }

    public static BlockBehaviour.Properties createProperties(TacticalGlassVariant variant) {
        return BlockBehaviour.Properties.of()
            .mapColor(mapColorOf(variant))
            .instrument(NoteBlockInstrument.HAT)
            .strength(0.3f)
            .sound(SoundType.GLASS)
            .noOcclusion()
            .isValidSpawn((state, level, pos, entityType) -> false)
            .isRedstoneConductor((state, level, pos) -> false)
            .isSuffocating((state, level, pos) -> false)
            .isViewBlocking((state, level, pos, box) -> false);
    }

    private static MapColor mapColorOf(TacticalGlassVariant variant) {
        return switch (variant) {
            case CLEAR -> MapColor.NONE;
            case TINTED, GRAY -> MapColor.COLOR_GRAY;
            case WHITE -> MapColor.SNOW;
            case LIGHT_GRAY -> MapColor.COLOR_LIGHT_GRAY;
            case BLACK -> MapColor.COLOR_BLACK;
            case BLUE -> MapColor.COLOR_BLUE;
            case LIGHT_BLUE -> MapColor.COLOR_LIGHT_BLUE;
            case CYAN -> MapColor.COLOR_CYAN;
            case RED -> MapColor.COLOR_RED;
            case ORANGE -> MapColor.COLOR_ORANGE;
            case YELLOW -> MapColor.COLOR_YELLOW;
            case LIME -> MapColor.COLOR_LIGHT_GREEN;
            case GREEN -> MapColor.COLOR_GREEN;
            case PURPLE -> MapColor.COLOR_PURPLE;
            case MAGENTA -> MapColor.COLOR_MAGENTA;
            case PINK -> MapColor.COLOR_PINK;
            case BROWN -> MapColor.COLOR_BROWN;
        };
    }

    public TacticalGlassVariant variant() {
        return variant;
    }

    private boolean connectsTo(BlockState adjacentState) {
        return adjacentState.getBlock() instanceof PgTacticalGlassBlock other && other.variant == this.variant;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, SOUTH, EAST, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = this.defaultBlockState();
        for (Direction dir : Direction.values()) {
            state = state.setValue(PROP_BY_DIR.get(dir), connectsTo(level.getBlockState(pos.relative(dir))));
        }
        return state;
    }

    @Override
    protected BlockState updateShape(
        BlockState state,
        LevelReader level,
        ScheduledTickAccess ticks,
        BlockPos pos,
        Direction directionToNeighbour,
        BlockPos neighbourPos,
        BlockState neighbourState,
        RandomSource random
    ) {
        BooleanProperty prop = PROP_BY_DIR.get(directionToNeighbour);
        if (prop != null) {
            return state.setValue(prop, connectsTo(neighbourState));
        }
        return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
    }

    @Override
    public boolean skipRendering(BlockState state, BlockState adjacentState, Direction side) {
        if (connectsTo(adjacentState)) {
            return true;
        }
        return super.skipRendering(state, adjacentState, side);
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return !variant.tinted && super.propagatesSkylightDown(state);
    }

    @Override
    protected int getLightDampening(BlockState state) {
        return variant.tinted ? 15 : super.getLightDampening(state);
    }
}
