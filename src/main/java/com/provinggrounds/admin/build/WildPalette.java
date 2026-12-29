package com.provinggrounds.admin.build;

import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 檔案: WildPalette.java
 * 目的: 小區域、微據點與小掩體共用的地區建材表；同一種藍圖在不同地區會換成當地材質。
 */
record WildPalette(Block base, Block floor, Block wall, Block trim, Block deck, Block stair,
                   Block cover, Block slab, Block glass, Block light, Block rail, Block ground, Block cloth) {

    static WildPalette of(RegionBiome biome) {
        return switch (biome) {
            case DESERT_SAND -> new WildPalette(Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE, Blocks.SANDSTONE, Blocks.CUT_SANDSTONE,
                Blocks.TERRACOTTA, Blocks.SANDSTONE_STAIRS, Blocks.RED_SANDSTONE, Blocks.SMOOTH_SANDSTONE_SLAB,
                Blocks.ORANGE_STAINED_GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.SANDSTONE_WALL, Blocks.SMOOTH_SANDSTONE, Blocks.ORANGE_WOOL);
            case RED_CANYON -> new WildPalette(Blocks.RED_SANDSTONE, Blocks.SMOOTH_RED_SANDSTONE, Blocks.TERRACOTTA, Blocks.CUT_RED_SANDSTONE,
                Blocks.ORANGE_TERRACOTTA, Blocks.RED_SANDSTONE_STAIRS, Blocks.BROWN_TERRACOTTA, Blocks.RED_SANDSTONE_SLAB,
                Blocks.BROWN_STAINED_GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.RED_SANDSTONE_WALL, Blocks.RED_SANDSTONE, Blocks.RED_WOOL);
            case ARCTIC_SNOW -> new WildPalette(Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_DIORITE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.CYAN_CONCRETE,
                Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.SMOOTH_QUARTZ_SLAB,
                Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, Blocks.SEA_LANTERN, Blocks.DEEPSLATE_BRICK_WALL, Blocks.SNOW_BLOCK, Blocks.CYAN_WOOL);
            case SAKURA_HIGHLAND -> new WildPalette(Blocks.STONE_BRICKS, Blocks.SPRUCE_PLANKS, Blocks.WHITE_TERRACOTTA, Blocks.STRIPPED_DARK_OAK_WOOD,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_PLANKS, Blocks.SPRUCE_SLAB,
                Blocks.WHITE_STAINED_GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.STONE_BRICK_WALL, Blocks.MOSS_BLOCK, Blocks.PINK_WOOL);
            case GOLDEN_HILLS -> new WildPalette(Blocks.STONE_BRICKS, Blocks.SPRUCE_PLANKS, Blocks.WHITE_TERRACOTTA, Blocks.STRIPPED_DARK_OAK_WOOD,
                Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_STAIRS, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB,
                Blocks.WHITE_STAINED_GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.STONE_BRICK_WALL, Blocks.COARSE_DIRT, Blocks.YELLOW_WOOL);
            case MEDIEVAL_VALLEY -> new WildPalette(Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.STRIPPED_SPRUCE_WOOD,
                Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_STAIRS, Blocks.COBBLESTONE, Blocks.STONE_BRICK_SLAB,
                Blocks.GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.COBBLESTONE_WALL, Blocks.COARSE_DIRT, Blocks.RED_WOOL);
            case INDUSTRIAL_YARD -> new WildPalette(Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_ANDESITE, Blocks.GRAY_CONCRETE, Blocks.ORANGE_CONCRETE,
                Blocks.DEEPSLATE_TILES, Blocks.STONE_BRICK_STAIRS, Blocks.IRON_BLOCK, Blocks.SMOOTH_STONE_SLAB,
                Blocks.LIGHT_GRAY_STAINED_GLASS_PANE, Blocks.SEA_LANTERN, Blocks.DEEPSLATE_TILE_WALL, Blocks.GRAVEL, Blocks.YELLOW_WOOL);
            case HARBOR_COAST -> new WildPalette(Blocks.STONE_BRICKS, Blocks.SPRUCE_PLANKS, Blocks.CYAN_TERRACOTTA, Blocks.WHITE_CONCRETE,
                Blocks.OAK_PLANKS, Blocks.SPRUCE_STAIRS, Blocks.STRIPPED_OAK_WOOD, Blocks.SPRUCE_SLAB,
                Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, Blocks.SEA_LANTERN, Blocks.STONE_BRICK_WALL, Blocks.GRAVEL, Blocks.BLUE_WOOL);
            case NEON_CITY, NEON_SLUM -> new WildPalette(Blocks.GRAY_CONCRETE, Blocks.POLISHED_BLACKSTONE, Blocks.BLACK_CONCRETE, Blocks.GRAY_CONCRETE,
                Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.GRAY_CONCRETE, Blocks.POLISHED_BLACKSTONE_SLAB,
                Blocks.MAGENTA_STAINED_GLASS_PANE, Blocks.PEARLESCENT_FROGLIGHT, Blocks.IRON_BARS, Blocks.BLACKSTONE, Blocks.PURPLE_WOOL);
            case ASH_WASTE, SCORCHED_RUINS -> new WildPalette(Blocks.COBBLESTONE, Blocks.STONE, Blocks.GRAY_CONCRETE, Blocks.BLACKSTONE,
                Blocks.COARSE_DIRT, Blocks.STONE_BRICK_STAIRS, Blocks.ANDESITE, Blocks.STONE_SLAB,
                Blocks.GRAY_STAINED_GLASS_PANE, Blocks.SHROOMLIGHT, Blocks.COBBLESTONE_WALL, Blocks.COARSE_DIRT, Blocks.GRAY_WOOL);
            default -> new WildPalette(Blocks.COBBLESTONE, Blocks.SMOOTH_STONE, Blocks.BRICKS, Blocks.WHITE_CONCRETE,
                Blocks.OAK_PLANKS, Blocks.OAK_STAIRS, Blocks.SPRUCE_PLANKS, Blocks.OAK_SLAB,
                Blocks.GLASS_PANE, Blocks.SEA_LANTERN, Blocks.STONE_BRICK_WALL, Blocks.COARSE_DIRT, Blocks.GREEN_WOOL);
        };
    }
}
