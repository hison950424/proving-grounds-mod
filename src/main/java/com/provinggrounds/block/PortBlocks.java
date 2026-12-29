package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.RegistryObject;

/**
 * 檔案: PortBlocks.java
 * 目的: 鐵灣港城碼頭、龍門吊與貨輪的專用方塊（第 29 批）：都打不壞、炸不壞（貨輪離港時要整艘收回），可以攀爬。
 *   單元測試沒有註冊本模組方塊時退回相近的原版方塊。
 */
public final class PortBlocks {

    private PortBlocks() {}

    /** 碼頭與貨輪方塊的共同類別（用來判斷「這格是不是還是船」）。 */
    public static class PortBlock extends Block {
        public PortBlock(Properties props) { super(props); }
    }

    public enum Part {
        CONCRETE("port_concrete", MapColor.STONE, Blocks.SMOOTH_STONE),
        STEEL("port_steel", MapColor.COLOR_YELLOW, Blocks.YELLOW_CONCRETE),
        LAMP("port_lamp", MapColor.SAND, Blocks.SEA_LANTERN),
        HULL_RED("ship_hull_red", MapColor.COLOR_RED, Blocks.RED_CONCRETE),
        HULL_DARK("ship_hull_dark", MapColor.COLOR_BLUE, Blocks.BLUE_CONCRETE),
        DECK("ship_deck", MapColor.COLOR_GRAY, Blocks.GRAY_CONCRETE),
        WHITE("ship_white", MapColor.SNOW, Blocks.WHITE_CONCRETE),
        WINDOW("ship_window", MapColor.SNOW, Blocks.LIGHT_GRAY_CONCRETE),
        CARGO_RED("cargo_red", MapColor.COLOR_RED, Blocks.RED_TERRACOTTA),
        CARGO_BLUE("cargo_blue", MapColor.COLOR_BLUE, Blocks.BLUE_TERRACOTTA),
        CARGO_GREEN("cargo_green", MapColor.COLOR_GREEN, Blocks.GREEN_TERRACOTTA),
        /** 還在船上、等吊臂吊走的物資貨櫃。 */
        SUPPLY("cargo_supply", MapColor.COLOR_ORANGE, Blocks.ORANGE_TERRACOTTA);

        public final String id;
        public final MapColor color;
        private final Block fallback;

        Part(String id, MapColor color, Block fallback) {
            this.id = id;
            this.color = color;
            this.fallback = fallback;
        }

        public BlockState state() {
            RegistryObject<Block> b = PGBlocks.PORT.get(this);
            return (b != null && b.isPresent() ? b.get() : fallback).defaultBlockState();
        }
    }
}
