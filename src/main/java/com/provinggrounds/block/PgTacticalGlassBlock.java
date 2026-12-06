package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

/**
 * 檔案: PgTacticalGlassBlock.java
 * 目的: 計畫書 AZ-01 《Proving Grounds》原創無縫連接戰術玻璃方塊：
 *   1. 覆寫 skipRendering：相鄰方塊同為 PgTacticalGlassBlock 且同色系時剔除內部接觸面，零外部模組依賴呈現無縫落地窗效果。
 *   2. 具備完整對戰物理屬性：noOcclusion、不阻擋視線與紅石、不窒息、不生成實體與玻璃碎裂音效（SoundType.GLASS）。
 *   3. 深灰防眩光玻璃（TINTED）額外阻擋天空直射光照，兼顧遮光與單向視覺對比。
 */
public class PgTacticalGlassBlock extends TransparentBlock {

    private final TacticalGlassVariant variant;

    public PgTacticalGlassBlock(TacticalGlassVariant variant) {
        this(variant, createProperties(variant));
    }

    public PgTacticalGlassBlock(TacticalGlassVariant variant, BlockBehaviour.Properties props) {
        super(props);
        this.variant = variant;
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

    @Override
    public boolean skipRendering(BlockState state, BlockState adjacentState, Direction side) {
        if (adjacentState.getBlock() instanceof PgTacticalGlassBlock other && other.variant == this.variant) {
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
