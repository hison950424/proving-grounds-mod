package com.provinggrounds.admin.build;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

import java.util.function.Consumer;

import static com.provinggrounds.admin.build.BuildingStyle.CASTLE;

/**
 * 檔案: CastleBuildings.java
 * 目的: 山吹城（機關城，第 27 批）的城下建築：河邊町屋、水車小屋、碼頭倉庫、武家屋敷。
 *   主城與大型和風建築沿用 JapaneseBuildings。
 */
final class CastleBuildings {

    private CastleBuildings() {}

    static void register(Consumer<BuildingBlueprint> out) {
        out.accept(new BuildingBlueprint("cs_machiya", CASTLE, "河岸町屋",
            "2 層臨街町屋：格子窗店面、櫃檯與土間、直梯上 2 樓座敷（14 個物資點）",
            15, 17, 14, 14, CastleBuildings::machiya));
        out.accept(new BuildingBlueprint("cs_watermill", CASTLE, "水車小屋",
            "單層磨坊：側面大水車、石臼與糧袋掩體、前後雙門（10 個物資點）",
            17, 15, 12, 10, CastleBuildings::watermill));
        out.accept(new BuildingBlueprint("cs_wharf_store", CASTLE, "碼頭倉庫",
            "開放式木造倉庫：四面大開口、成排貨堆與短牆掩體（14 個物資點）",
            19, 15, 11, 14, CastleBuildings::wharfStore));
        out.accept(new BuildingBlueprint("cs_buke_yashiki", CASTLE, "武家屋敷",
            "白牆圍院的武家宅邸：正門與側門、前庭石燈與植栽、主屋四間座敷（22 個物資點）",
            27, 23, 11, 22, CastleBuildings::bukeYashiki));
    }


    private static void machiya(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-7, 1, 0, 7, 13, 16);
        c.floor(-7, 0, 0, 7, 16, Blocks.STONE_BRICKS);
        c.floor(-5, 0, 3, 5, 14, Blocks.SPRUCE_PLANKS);
        // 1 樓
        c.walls(-6, 1, 2, 6, 5, 15, Blocks.WHITE_TERRACOTTA);
        c.walls(-6, 1, 2, 6, 1, 15, Blocks.DARK_OAK_PLANKS);
        c.cornerPillars(-6, 1, 2, 6, 10, 15, Blocks.DARK_OAK_LOG);
        c.doorway(-1, 1, 2, 3);
        c.doorway(-3, 1, 15, 2);
        c.windowX(-5, 2, 2, -3, 3, Blocks.DARK_OAK_FENCE);
        c.windowX(3, 2, 2, 5, 3, Blocks.DARK_OAK_FENCE);
        // 2 樓樓板與牆
        c.floor(-6, 6, 2, 6, 15, Blocks.SPRUCE_PLANKS);
        c.walls(-6, 7, 2, 6, 10, 15, Blocks.WHITE_TERRACOTTA);
        c.cornerPillars(-6, 6, 2, 6, 10, 15, Blocks.DARK_OAK_LOG);
        c.windowX(-3, 8, 2, 3, 9, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(-3, 8, 15, 3, 9, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowZ(-6, 8, 7, 10, 9, Blocks.WHITE_STAINED_GLASS_PANE);
        c.pagodaRoof(-6, 11, 2, 6, 15, 3, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILES);
        // 內裝
        c.counter(-4, 6, -1, 6, 1, Blocks.STRIPPED_SPRUCE_LOG);
        c.tallCover(-5, 11, -3, 11, 1, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB);
        c.box(0, 1, 14, 2, 3, 14, Blocks.BOOKSHELF);
        c.staircaseZ(4, 5, 0, 6, 6, 1, Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS);
        c.box(-5, 7, 9, -2, 9, 9, Blocks.WHITE_STAINED_GLASS_PANE);
        c.counter(-3, 5, -1, 5, 7, Blocks.DARK_OAK_PLANKS);
        c.windowZ(3, 7, 6, 11, 7, Blocks.DARK_OAK_FENCE);
        c.lantern(0, 5, 9, true);
        c.lantern(0, 10, 9, true);
        for (int[] p : new int[][] { { -5, 4 }, { -4, 7 }, { -1, 7 }, { -5, 10 }, { -5, 14 }, { -1, 14 }, { 3, 14 }, { 2, 3 } }) c.loot(p[0], 1, p[1]);
        for (int[] p : new int[][] { { -5, 3 }, { -2, 4 }, { -5, 8 }, { -5, 14 }, { 1, 14 }, { 5, 14 } }) c.loot(p[0], 7, p[1]);
    }

    private static void watermill(BuildingCanvas c) {
        c.foundation(Blocks.COBBLESTONE);
        c.clear(-8, 1, 0, 8, 11, 14);
        c.floor(-8, 0, 0, 8, 14, Blocks.COBBLESTONE);
        c.floor(-6, 0, 3, 2, 12, Blocks.SPRUCE_PLANKS);
        c.walls(-7, 1, 2, 3, 5, 13, Blocks.SPRUCE_PLANKS);
        c.walls(-7, 1, 2, 3, 1, 13, Blocks.MOSSY_COBBLESTONE);
        c.cornerPillars(-7, 1, 2, 3, 5, 13, Blocks.STRIPPED_DARK_OAK_LOG);
        c.doorway(-3, 1, 2, 2);
        c.doorway(-3, 1, 13, 2);
        c.windowZ(-7, 2, 6, 9, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.pagodaRoof(-7, 6, 2, 3, 13, 4, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_PLANKS);
        // 大水車：半徑 4 的輪圈與輻條，軸穿進屋裡
        for (int dy = -4; dy <= 4; dy++) {
            for (int dz = -4; dz <= 4; dz++) {
                double r = Math.hypot(dy, dz);
                if (r > 4.4 || r < 3.5 && dy != 0 && dz != 0) continue;
                c.set(6, 5 + dy, 7 + dz, r >= 3.5 ? Blocks.SPRUCE_PLANKS : Blocks.STRIPPED_DARK_OAK_LOG);
            }
        }
        c.set(5, 5, 7, Blocks.STRIPPED_DARK_OAK_LOG);
        c.set(4, 5, 7, Blocks.STRIPPED_DARK_OAK_LOG);
        // 石臼與糧袋
        c.box(-1, 1, 7, 0, 1, 8, Blocks.SMOOTH_STONE);
        c.set(0, 2, 7, Blocks.STONE_BRICK_WALL);
        c.box(-6, 1, 11, -5, 2, 12, Blocks.HAY_BLOCK);
        c.box(1, 1, 4, 2, 2, 4, Blocks.HAY_BLOCK);
        c.lantern(-2, 5, 7, true);
        for (int[] p : new int[][] { { -6, 3 }, { -6, 7 }, { -6, 10 }, { -2, 7 }, { 1, 8 }, { 2, 3 }, { 2, 5 }, { 2, 12 }, { 0, 12 }, { -4, 12 } }) c.loot(p[0], 1, p[1]);
    }

    private static void wharfStore(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-9, 1, 0, 9, 10, 14);
        c.floor(-9, 0, 0, 9, 14, Blocks.SPRUCE_PLANKS);
        c.walls(-8, 1, 1, 8, 5, 13, Blocks.SPRUCE_PLANKS);
        c.walls(-8, 1, 1, 8, 1, 13, Blocks.STONE_BRICKS);
        c.cornerPillars(-8, 1, 1, 8, 5, 13, Blocks.DARK_OAK_LOG);
        c.doorway(-2, 1, 1, 5);
        c.doorway(-2, 1, 13, 5);
        c.doorwaySide(-8, 1, 6, 3);
        c.doorwaySide(8, 1, 6, 3);
        c.windowX(-6, 3, 1, -4, 4, Blocks.DARK_OAK_FENCE);
        c.windowX(4, 3, 1, 6, 4, Blocks.DARK_OAK_FENCE);
        c.pagodaRoof(-8, 6, 1, 8, 13, 5, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILES);
        for (int x : new int[] { -5, 5 }) {
            c.pillar(x, 1, 5, 7, Blocks.DARK_OAK_LOG);
            c.box(x - 1, 1, 3, x + 1, 2, 4, Blocks.STRIPPED_OAK_LOG);
            c.box(x - 1, 1, 10, x, 2, 11, Blocks.STRIPPED_SPRUCE_LOG);
        }
        c.tallCover(-1, 7, 1, 7, 1, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_SLAB);
        c.lantern(-2, 5, 4, true);
        c.lantern(2, 5, 10, true);
        for (int[] p : new int[][] { { -7, 2 }, { -5, 5 }, { -7, 4 }, { 5, 5 }, { 7, 2 }, { 7, 4 }, { -7, 12 }, { -4, 10 }, { -5, 9 }, { 7, 12 }, { 6, 10 }, { 4, 9 }, { 0, 6 }, { 0, 8 } }) c.loot(p[0], 1, p[1]);
    }

    private static void bukeYashiki(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-13, 1, 0, 13, 10, 22);
        c.floor(-13, 0, 0, 13, 22, Blocks.GRAVEL);
        // 圍牆：石垣底、白牆、瓦頂
        c.walls(-13, 0, 0, 13, 1, 22, Blocks.STONE_BRICKS);
        c.walls(-13, 2, 0, 13, 2, 22, Blocks.WHITE_CONCRETE);
        c.walls(-13, 3, 0, 13, 3, 22, Blocks.DEEPSLATE_TILE_SLAB);
        c.doorway(-1, 1, 0, 3);
        c.doorwaySide(-13, 1, 11, 2);
        c.doorwaySide(13, 1, 11, 2);
        c.doorway(4, 1, 22, 2);
        for (int x : new int[] { -2, 2 }) c.pillar(x, 1, 4, 0, Blocks.DARK_OAK_LOG);
        c.box(-3, 5, 0, 3, 5, 0, Blocks.DEEPSLATE_TILES);
        // 前庭：石板路、石燈、植栽
        c.box(-1, 0, 0, 1, 0, 8, Blocks.SMOOTH_STONE);
        c.planter(-10, 3, -6, 5, 1, Blocks.STONE_BRICKS, Blocks.MOSS_BLOCK, Blocks.AZALEA);
        c.planter(6, 3, 10, 5, 1, Blocks.STONE_BRICKS, Blocks.MOSS_BLOCK, Blocks.FLOWERING_AZALEA);
        for (int x : new int[] { -4, 4 }) {
            c.set(x, 1, 4, Blocks.STONE_BRICK_WALL);
            c.set(x, 2, 4, Blocks.SHROOMLIGHT);
        }
        // 主屋
        c.floor(-10, 0, 8, 10, 20, Blocks.SPRUCE_PLANKS);
        c.floor(-8, 0, 10, 8, 18, Blocks.BAMBOO_MOSAIC);
        c.walls(-9, 1, 9, 9, 5, 19, Blocks.WHITE_TERRACOTTA);
        c.cornerPillars(-9, 1, 9, 9, 5, 19, Blocks.DARK_OAK_LOG);
        c.doorway(-1, 1, 9, 3);
        c.doorway(-1, 1, 19, 3);
        c.doorwaySide(-9, 1, 13, 2);
        c.doorwaySide(9, 1, 13, 2);
        c.windowX(-7, 2, 9, -4, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(4, 2, 9, 7, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(-7, 2, 19, -4, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(4, 2, 19, 7, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        for (int x : new int[] { -3, 3 }) {
            c.box(x, 1, 10, x, 4, 11, Blocks.SPRUCE_PLANKS);
            c.box(x, 1, 15, x, 4, 18, Blocks.SPRUCE_PLANKS);
        }
        c.pagodaRoof(-9, 6, 9, 9, 19, 5, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILES);
        c.counter(-6, 16, -5, 16, 1, Blocks.DARK_OAK_PLANKS);
        c.counter(5, 16, 6, 16, 1, Blocks.DARK_OAK_PLANKS);
        c.box(-8, 1, 11, -8, 2, 12, Blocks.BOOKSHELF);
        c.box(8, 1, 16, 8, 2, 17, Blocks.BOOKSHELF);
        c.tallCover(-1, 15, 1, 15, 1, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB);
        c.lantern(0, 5, 13, true);
        c.lantern(-6, 5, 14, true);
        c.lantern(6, 5, 14, true);
        for (int[] p : new int[][] { { -8, 10 }, { -4, 10 }, { -8, 18 }, { -4, 18 }, { -5, 15 }, { -7, 16 }, { 4, 10 }, { 8, 10 }, { 4, 18 }, { 8, 18 },
            { 5, 15 }, { 7, 16 }, { -2, 18 }, { 2, 18 }, { 0, 16 }, { 0, 14 }, { -12, 1 }, { 12, 1 }, { -12, 21 }, { 12, 21 }, { -8, 6 }, { 8, 6 } }) c.loot(p[0], 1, p[1]);
    }
}
