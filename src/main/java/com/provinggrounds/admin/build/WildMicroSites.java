package com.provinggrounds.admin.build;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;

/**
 * 檔案: WildMicroSites.java
 * 目的: 野區微據點的新增樣式（7×7 到 25×17，共 14 種）。座標以據點中心為原點，物資點都貼著掩體。
 */
final class WildMicroSites {
    private WildMicroSites() {}

    private static void pad(BuildingCanvas c, int hx, int hz, int height, Block ground) {
        c.floor(-hx, 0, -hz, hx, hz, ground);
        c.clear(-hx, 1, -hz, hx, height, hz);
    }

    /** 7×7 狙擊巢：沙包圍半圈加一根燈柱。 */
    static void sniperNest(BuildingCanvas c, WildPalette p) {
        pad(c, 3, 3, 5, p.ground());
        c.tallCover(-2, 2, 2, 2, 1, p.cover(), p.slab());
        c.tallCover(-2, -1, -2, 1, 1, p.cover(), p.slab());
        c.tallCover(2, 0, 2, 1, 1, p.cover(), p.slab());
        c.pillar(3, 1, 2, 3, p.rail());
        c.set(3, 3, 3, p.light());
        c.loot(-1, 1, 1); c.loot(1, 1, 1);
    }

    /** 7×7 墜落的補給堆，上面蓋著降落傘布。 */
    static void supplyDrop(BuildingCanvas c, WildPalette p) {
        pad(c, 3, 3, 6, p.ground());
        c.box(-1, 1, -1, 1, 2, 1, Blocks.STRIPPED_OAK_WOOD);
        c.box(-1, 3, -1, 1, 3, 0, p.cloth());
        c.box(-2, 1, 2, 0, 1, 2, p.cloth());
        c.set(2, 1, -2, p.cover());
        c.set(1, 2, 1, p.light());
        c.loot(2, 1, 0); c.loot(-2, 1, 0);
    }

    /** 7×7 古井：四柱小頂棚。 */
    static void well(BuildingCanvas c, WildPalette p) {
        pad(c, 3, 3, 6, p.ground());
        c.box(-1, 1, -1, 1, 1, 1, p.cover());
        c.set(0, 1, 0, Blocks.WATER_CAULDRON);
        for (int x : new int[] { -1, 1 }) for (int z : new int[] { -1, 1 }) c.pillar(x, 2, 3, z, Blocks.OAK_FENCE);
        c.box(-1, 4, -1, 1, 4, 1, p.trim());
        c.set(0, 4, 0, p.light());
        c.tallCover(-2, 3, 1, 3, 1, p.cover(), p.slab());
        c.loot(2, 1, 0); c.loot(-1, 1, 2);
    }

    /** 11×11 立石圈：八根高低不一的石柱。 */
    static void stoneCircle(BuildingCanvas c, WildPalette p) {
        pad(c, 5, 5, 6, p.ground());
        int[][] at = { {0, 4, 4}, {3, 3, 3}, {4, 0, 5}, {3, -3, 2}, {0, -4, 4}, {-3, -3, 3}, {-4, 0, 2}, {-3, 3, 5} };
        for (int[] a : at) {
            c.pillar(a[0], 1, a[2], a[1], p.cover());
            if (a[2] <= 3) c.set(a[0] + 1, 1, a[1], p.cover());
        }
        c.counter(-1, 0, 1, 0, 1, p.trim());
        c.set(0, 2, 0, p.light());
        c.loot(0, 1, 1); c.loot(3, 1, 0); c.loot(-3, 1, -2);
    }

    /** 17×9 擱淺的漁船。 */
    static void boatWreck(BuildingCanvas c, WildPalette p) {
        pad(c, 8, 4, 8, p.ground());
        for (int x = -7; x <= 7; x++) {
            int half = x >= 5 ? 7 - x : (x == -7 ? 2 : 3);
            c.set(x, 1, -half, Blocks.DARK_OAK_PLANKS);
            c.set(x, 1, half, Blocks.DARK_OAK_PLANKS);
            if (Math.floorMod(x, 5) != 0) {
                c.set(x, 2, -half, Blocks.SPRUCE_PLANKS);
                c.set(x, 2, half, Blocks.SPRUCE_PLANKS);
            }
        }
        // 船身兩側破口，走得進去
        c.clear(-2, 1, -3, 0, 3, -3);
        c.clear(1, 1, 3, 3, 3, 3);
        c.box(-6, 1, -2, -5, 2, 2, Blocks.DARK_OAK_PLANKS);
        c.box(-6, 3, -2, -5, 3, 2, Blocks.WHITE_WOOL);
        c.clear(-5, 1, 0, -5, 2, 0);
        c.pillar(2, 1, 6, 0, Blocks.STRIPPED_SPRUCE_WOOD);
        c.box(2, 5, -2, 2, 6, -1, p.cloth());
        c.counter(4, -1, 4, 1, 1, Blocks.SPRUCE_PLANKS);
        c.set(2, 7, 0, p.light());
        c.loot(-4, 1, -2); c.loot(3, 1, 0); c.loot(5, 1, 0); c.loot(-4, 1, 2);
    }

    /** 25×17 墜毀的運輸機：機身可穿行，斷翼與引擎當掩體。 */
    static void planeWreck(BuildingCanvas c, WildPalette p) {
        pad(c, 12, 8, 8, p.ground());
        Block hull = Blocks.LIGHT_GRAY_CONCRETE;
        for (int x = -10; x <= 6; x++) {
            if (x == -3 || x == -2) continue; // 機身斷開處
            c.box(x, 1, -2, x, 3, -2, hull);
            c.box(x, 1, 2, x, 3, 2, hull);
            c.box(x, 4, -1, x, 4, 1, hull);
            if (Math.floorMod(x, 3) == 0) {
                c.set(x, 2, -2, Blocks.LIGHT_BLUE_STAINED_GLASS);
                c.set(x, 2, 2, Blocks.LIGHT_BLUE_STAINED_GLASS);
            }
        }
        c.box(7, 1, -1, 8, 3, 1, Blocks.GRAY_CONCRETE);
        c.box(-11, 1, 0, -10, 6, 0, p.cloth());
        c.clear(-10, 1, 1, -10, 3, 1);
        c.box(1, 1, 3, 3, 1, 7, hull);
        c.box(1, 1, -7, 3, 1, -5, hull);
        c.clear(3, 1, -2, 4, 3, -2);
        c.box(-7, 1, 5, -5, 2, 6, Blocks.GRAY_CONCRETE);
        c.tallCover(7, 5, 9, 5, 1, p.cover(), p.slab());
        c.tallCover(-9, -6, -7, -6, 1, p.cover(), p.slab());
        c.sofaZ(-6, 1, -1, 0, Blocks.STONE_BRICK_STAIRS, Direction.EAST);
        c.ceilingLights(-7, 5, 4, 0, 0, 6, 1, p.light());
        c.loot(-8, 1, -1); c.loot(-4, 1, 1); c.loot(5, 1, 1); c.loot(4, 1, 5); c.loot(-6, 1, 4); c.loot(-8, 1, -5); c.loot(8, 1, 4);
    }

    /** 13×13 通訊桅杆：鐵塔、機櫃與圍欄。 */
    static void radioMast(BuildingCanvas c, WildPalette p) {
        pad(c, 6, 6, 16, Blocks.GRAVEL);
        c.box(-1, 1, -1, 1, 1, 1, Blocks.POLISHED_ANDESITE);
        c.pillar(0, 2, 13, 0, Blocks.IRON_BLOCK);
        for (int y = 4; y <= 12; y += 4) {
            c.box(-1, y, 0, 1, y, 0, Blocks.IRON_BARS);
            c.box(0, y, -1, 0, y, -1, Blocks.IRON_BARS);
            c.box(0, y, 1, 0, y, 1, Blocks.IRON_BARS);
        }
        c.set(0, 14, 0, Blocks.SEA_LANTERN);
        c.box(-5, 1, 3, -3, 2, 4, Blocks.GRAY_CONCRETE);
        c.tallCover(3, -4, 5, -4, 1, p.cover(), p.slab());
        c.box(-6, 1, -6, -3, 2, -6, Blocks.IRON_BARS);
        c.box(-6, 1, -5, -6, 2, -3, Blocks.IRON_BARS);
        c.box(3, 1, 6, 6, 2, 6, Blocks.IRON_BARS);
        c.box(6, 1, 3, 6, 2, 5, Blocks.IRON_BARS);
        c.loot(-4, 1, 2); c.loot(4, 1, -3); c.loot(2, 1, 0); c.loot(-5, 1, -5);
    }

    /** 15×13 燒毀的農舍：只剩殘牆與煙囪。 */
    static void burntHouse(BuildingCanvas c, WildPalette p) {
        pad(c, 7, 6, 8, Blocks.COARSE_DIRT);
        c.floor(-5, 0, -4, 5, 4, Blocks.COBBLESTONE);
        for (int x = -5; x <= 5; x++) {
            c.pillar(x, 1, 1 + Math.floorMod(x * 7, 4), -4, p.wall());
            c.pillar(x, 1, 1 + Math.floorMod(x * 5 + 2, 3), 4, p.wall());
        }
        for (int z = -3; z <= 3; z++) {
            c.pillar(-5, 1, 1 + Math.floorMod(z * 5, 4), z, p.wall());
            c.pillar(5, 1, 1 + Math.floorMod(z * 3 + 1, 3), z, p.wall());
        }
        c.doorway(-1, 1, -4, 3);
        c.doorway(1, 1, 4, 3);
        c.doorwaySide(-5, 1, -1, 3);
        c.clear(-5, 4, -1, -5, 6, 1);
        c.clear(-1, 4, -4, 1, 6, -4);
        c.box(3, 1, 0, 4, 6, 1, Blocks.BRICKS);
        c.box(0, 1, -2, 0, 2, 1, p.wall());
        c.counter(-3, 2, -2, 2, 1, Blocks.COAL_BLOCK);
        c.set(0, 3, 0, p.light());
        c.loot(-4, 1, -3); c.loot(-3, 1, 3); c.loot(4, 1, -3); c.loot(1, 1, 0); c.loot(4, 1, 2);
    }

    /** 17×17 砲兵陣地：三處炮位與中央彈藥堆。 */
    static void artillery(BuildingCanvas c, WildPalette p) {
        pad(c, 8, 8, 6, p.ground());
        int[][] guns = { {-5, 5}, {5, 5}, {0, -5} };
        for (int[] g : guns) {
            c.tallCover(g[0] - 2, g[1] + 2, g[0] + 2, g[1] + 2, 1, p.cover(), p.slab());
            c.tallCover(g[0] - 2, g[1], g[0] - 2, g[1] + 1, 1, p.cover(), p.slab());
            c.set(g[0] + 1, 1, g[1], Blocks.IRON_BLOCK);
            c.set(g[0] + 1, 2, g[1], Blocks.POLISHED_BLACKSTONE);
            c.loot(g[0], 1, g[1] + 1);
        }
        c.box(-1, 1, 0, 1, 2, 1, Blocks.STRIPPED_OAK_WOOD);
        c.set(0, 3, 0, p.light());
        c.tallCover(-6, -3, -4, -3, 1, p.cover(), p.slab());
        c.tallCover(5, -2, 6, -2, 1, p.cover(), p.slab());
        c.loot(0, 1, 2); c.loot(-5, 1, -2);
    }

    /** 21×21 廢車場：報廢車、壓扁的車堆與鐵皮牆。 */
    static void scrapyard(BuildingCanvas c, WildPalette p) {
        pad(c, 10, 10, 8, Blocks.GRAVEL);
        c.parkedCar(-6, 1, -5, Blocks.RED_TERRACOTTA, true);
        c.parkedCar(5, 1, -6, Blocks.YELLOW_TERRACOTTA, false);
        c.parkedCar(6, 1, 4, Blocks.BLUE_TERRACOTTA, true);
        c.box(-7, 1, 3, -5, 1, 5, Blocks.RED_CONCRETE);
        c.box(-7, 2, 3, -5, 2, 5, Blocks.CYAN_TERRACOTTA);
        c.box(-7, 3, 3, -5, 3, 4, Blocks.ORANGE_TERRACOTTA);
        c.box(-1, 1, -1, 1, 2, 0, Blocks.GRAY_CONCRETE);
        c.pillar(0, 3, 5, 0, Blocks.IRON_BLOCK);
        c.set(0, 6, 0, p.light());
        for (int i = -10; i <= 10; i++) {
            if (Math.abs(i) <= 2) continue;
            int h = 1 + Math.floorMod(i * 3, 3);
            c.pillar(i, 1, h, 10, Blocks.CUT_COPPER);
            if (i < 0) c.pillar(-10, 1, h, i, Blocks.CUT_COPPER);
            else c.pillar(10, 1, h, i, Blocks.CUT_COPPER);
        }
        c.tallCover(-2, 6, 1, 6, 1, p.cover(), p.slab());
        c.loot(-4, 1, -5); c.loot(5, 1, -4); c.loot(4, 1, 4); c.loot(-4, 1, 4); c.loot(0, 1, 1); c.loot(0, 1, 7); c.loot(-9, 1, -4);
    }

    /** 19×19 交通壕：土牆圍成曲折通道。 */
    static void trenchMaze(BuildingCanvas c, WildPalette p) {
        pad(c, 9, 9, 6, p.ground());
        int[][] walls = {
            {-9, -9, -3, -9}, {2, -9, 9, -9}, {-9, -8, -9, -2}, {9, -8, 9, -4}, {-9, 3, -9, 9}, {9, 1, 9, 9}, {-8, 9, -2, 9}, {3, 9, 8, 9},
            {-5, -5, 0, -5}, {4, -5, 5, -1}, {-5, -4, -5, 1}, {-1, -1, 1, 0}, {-4, 5, 2, 5}, {6, 3, 6, 6}, {-5, 5, -5, 6}
        };
        for (int[] w : walls) c.box(w[0], 1, w[1], w[2], 2, w[3], p.base());
        c.clear(5, 1, -4, 5, 2, -2);
        c.box(-4, 3, -5, -1, 3, -5, p.slab());
        c.set(0, 3, 0, p.light());
        c.set(-5, 3, 5, p.light());
        c.loot(-8, 1, -8); c.loot(8, 1, -8); c.loot(-4, 1, -4); c.loot(1, 1, 1); c.loot(8, 1, 8); c.loot(-3, 1, 6);
    }

    /** 15×15 廢棄遊樂場：溜滑梯、攀爬架與矮牆。 */
    static void playground(BuildingCanvas c, WildPalette p) {
        pad(c, 7, 7, 7, Blocks.COARSE_DIRT);
        c.box(-6, 3, 2, -3, 3, 5, Blocks.YELLOW_CONCRETE);
        c.cornerPillars(-6, 1, 2, -3, 2, 5, Blocks.RED_CONCRETE);
        c.stairsAlongX(1, 1, 3, 3, -1, Blocks.QUARTZ_STAIRS);
        c.stairsAlongX(1, 1, 4, 3, -1, Blocks.QUARTZ_STAIRS);
        c.box(-1, 1, 3, -1, 1, 4, Blocks.RED_CONCRETE);
        c.box(-2, 1, 3, -2, 2, 4, Blocks.RED_CONCRETE);
        c.parapet(-6, 4, 5, -3, 5, p.rail(), false);
        c.columnGrid(3, 6, 1, 2, -5, -2, 3, 3, Blocks.IRON_BARS);
        c.box(3, 3, -5, 6, 3, -2, Blocks.IRON_BARS);
        c.tallCover(-5, -4, -3, -4, 1, p.cover(), p.slab());
        c.tallCover(4, 5, 6, 5, 1, p.cover(), p.slab());
        c.pillar(0, 1, 3, -6, p.rail());
        c.set(0, 4, -6, p.light());
        c.loot(-4, 1, 2); c.loot(-4, 1, -3); c.loot(5, 1, 4); c.loot(5, 1, -2); c.loot(-5, 4, 4);
    }

    /** 25×7 斷裂的引水橋：拱柱可穿行，中段塌落。 */
    static void aqueduct(BuildingCanvas c, WildPalette p) {
        pad(c, 12, 3, 9, p.ground());
        for (int x : new int[] { -11, -6, 3, 8 }) {
            c.box(x, 1, -1, x + 1, 5, 1, p.base());
        }
        c.box(-11, 6, -1, -3, 6, 1, p.trim());
        c.box(3, 6, -1, 11, 6, 1, p.trim());
        c.parapet(-11, 7, -1, -4, 1, p.rail(), false);
        c.box(-2, 1, -1, 0, 1, 1, p.base());
        c.box(-1, 2, 0, 0, 2, 1, p.base());
        c.tallCover(1, -3, 2, -3, 1, p.cover(), p.slab());
        c.tallCover(-4, 3, -3, 3, 1, p.cover(), p.slab());
        c.set(-8, 6, 0, p.light());
        c.set(6, 6, 0, p.light());
        c.loot(-7, 1, 0); c.loot(5, 1, 0); c.loot(1, 1, 0); c.loot(10, 1, 0);
    }

    /** 23×17 農田：田埂、稻草捆與灌木叢。 */
    static void farmField(BuildingCanvas c, WildPalette p) {
        pad(c, 11, 8, 6, Blocks.COARSE_DIRT);
        for (int z = -6; z <= 6; z += 4) {
            c.box(-9, 1, z, -2, 1, z, Blocks.MOSS_BLOCK);
            c.box(3, 1, z, 9, 1, z, Blocks.MOSS_BLOCK);
            for (int x = -9; x <= 9; x += 2) {
                if (x > -2 && x < 3) continue;
                c.set(x, 2, z, Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
            }
        }
        c.box(-1, 1, 3, 1, 2, 4, Blocks.HAY_BLOCK);
        c.set(0, 3, 3, Blocks.HAY_BLOCK);
        c.box(-1, 1, -4, 0, 1, -3, Blocks.HAY_BLOCK);
        for (int x : new int[] { -11, 11 }) for (int z : new int[] { -8, 8 }) c.pillar(x, 1, 2, z, Blocks.OAK_FENCE);
        c.set(-11, 3, -8, p.light());
        c.set(11, 3, 8, p.light());
        c.loot(-5, 1, -1); c.loot(5, 1, -1); c.loot(0, 1, 5); c.loot(-7, 1, 3); c.loot(7, 1, 3);
    }
}
