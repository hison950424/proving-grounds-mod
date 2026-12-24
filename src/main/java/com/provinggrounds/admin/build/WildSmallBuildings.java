package com.provinggrounds.admin.build;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 檔案: WildSmallBuildings.java
 * 目的: 小區域的新增建築（7×7 小棚到 25×15 兩層校舍，共 18 種），材質依地區建材表決定。
 *       出入口至少 3 格寬、樓梯兩格寬、屋內有掩體與照明，不放木箱木桶。
 */
final class WildSmallBuildings {
    private WildSmallBuildings() {}

    /** 方正樓房的外殼：每層 5 格高，前後各一個門，兩側與正背面開窗；樓梯靠牆一左一右交錯往上。 */
    private static void shell(BuildingCanvas c, WildPalette p, int hw, int d, int floors, boolean roofAccess) {
        int back = d - 1, top = floors * 5;
        c.foundation(p.base());
        c.clear(-hw, 0, 0, hw, top + 3, back);
        c.floor(-hw, 0, 0, hw, back, p.floor());
        for (int f = 0; f < floors; f++) {
            int y = f * 5;
            c.walls(-hw, y + 1, 0, hw, y + 4, back, p.wall());
            c.box(-hw, y + 5, 0, hw, y + 5, back, f == floors - 1 ? p.trim() : p.deck());
            for (int x = -hw + 2; x + 1 <= hw - 2; x += 4) {
                if (f == 0 && x + 1 >= -2 && x <= 2) continue; // 門的位置
                c.windowX(x, y + 2, 0, x + 1, y + 3, p.glass());
                c.windowX(x, y + 2, back, x + 1, y + 3, p.glass());
            }
            for (int z = 2; z + 1 <= back - 2; z += 4) {
                c.windowZ(-hw, y + 2, z, z + 1, y + 3, p.glass());
                c.windowZ(hw, y + 2, z, z + 1, y + 3, p.glass());
            }
        }
        c.cornerPillars(-hw, 1, 0, hw, top, back, p.trim());
        c.parapet(-hw, top + 1, 0, hw, back, p.rail(), false);
        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, back, 3);
        int flights = roofAccess ? floors : floors - 1;
        for (int f = 0; f < flights; f++) {
            int x0 = f % 2 == 0 ? hw - 2 : -hw + 1;
            Block deck = f == floors - 1 ? p.trim() : p.deck();
            c.staircaseZ(x0, x0 + 1, f * 5, f * 5 + 5, 4, 1, p.stair(), deck, p.base());
        }
        for (int f = 0; f < floors; f++) c.ceilingLights(-hw + 4, hw - 4, f * 5 + 5, 2, back - 2, 5, 4, p.light());
    }

    /** 7×7 工具棚。 */
    static void shed(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-3, 0, 0, 3, 6, 6);
        c.floor(-3, 0, 0, 3, 6, p.floor());
        c.walls(-3, 1, 0, 3, 3, 6, p.deck());
        c.box(-3, 4, 0, 3, 4, 6, p.trim());
        c.doorway(-1, 1, 0, 3);
        c.doorwaySide(3, 1, 2, 3);
        c.windowZ(-3, 2, 2, 4, 2, p.glass());
        c.tallCover(-2, 4, -1, 4, 1, p.cover(), p.slab());
        c.set(0, 4, 3, p.light());
        c.loot(-2, 1, 5); c.loot(2, 1, 5); c.loot(-2, 1, 2);
    }

    /** 7×7 崗哨：四面大窗，直梯上屋頂。 */
    static void guardPost(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-3, 0, 0, 3, 7, 6);
        c.floor(-3, 0, 0, 3, 6, p.floor());
        c.walls(-3, 1, 0, 3, 4, 6, p.wall());
        c.box(-3, 5, 0, 3, 5, 6, p.trim());
        c.parapet(-3, 6, 0, 3, 6, p.rail(), true);
        c.doorway(-1, 1, 0, 3);
        c.windowX(-1, 2, 6, 1, 3, p.glass());
        c.windowZ(-3, 2, 2, 4, 3, p.glass());
        c.windowZ(3, 2, 2, 4, 3, p.glass());
        c.ladder(2, 1, 5, 5, Direction.SOUTH);
        c.counter(-2, 3, -2, 4, 1, p.cover());
        c.set(0, 5, 3, p.light());
        c.loot(-2, 1, 5); c.loot(-2, 1, 1); c.loot(2, 1, 2);
    }

    /** 9×7 路邊小店：正面開放櫃檯。 */
    static void kiosk(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-4, 0, 0, 4, 6, 6);
        c.floor(-4, 0, 0, 4, 6, p.floor());
        c.walls(-4, 1, 1, 4, 3, 6, p.wall());
        c.box(-4, 4, 0, 4, 4, 6, p.cloth());
        c.clear(-3, 2, 1, 0, 3, 1);
        c.doorway(1, 1, 1, 3);
        c.doorway(-1, 1, 6, 3);
        c.tallCover(-3, 4, -2, 4, 1, p.cover(), p.slab());
        c.set(3, 1, 4, p.cover());
        c.set(0, 4, 3, p.light());
        c.loot(-3, 1, 2); c.loot(-3, 1, 5); c.loot(3, 1, 5); c.loot(3, 1, 3);
    }

    /** 9×9 斜頂木屋。 */
    static void cabin(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-4, 0, 0, 4, 9, 8);
        c.floor(-4, 0, 0, 4, 8, p.deck());
        c.walls(-4, 1, 0, 4, 3, 8, p.wall());
        c.cornerPillars(-4, 1, 0, 4, 3, 8, p.trim());
        c.box(-4, 4, 0, 4, 4, 8, p.deck());
        c.gableRoofZ(-4, 5, 0, 4, 8, p.stair(), p.trim());
        c.doorway(-1, 1, 0, 3);
        c.doorwaySide(-4, 1, 3, 3);
        c.windowZ(4, 2, 3, 5, 3, p.glass());
        c.windowX(-1, 2, 8, 1, 3, p.glass());
        c.tallCover(1, 4, 2, 4, 1, p.cover(), p.slab());
        c.bedUnit(-3, 6, -3, 7, 1, p.cloth(), Blocks.WHITE_WOOL);
        c.set(0, 4, 4, p.light());
        c.loot(3, 1, 1); c.loot(3, 1, 7); c.loot(-2, 1, 7); c.loot(1, 1, 5);
    }

    /** 11×9 大帳篷：兩端與側面都能進出。 */
    static void tent(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-5, 0, 0, 5, 7, 8);
        c.floor(-5, 0, 0, 5, 8, p.ground());
        for (int z = 1; z <= 7; z++) {
            c.box(-5, 1, z, -5, 2, z, p.cloth());
            c.box(5, 1, z, 5, 2, z, p.cloth());
            c.box(-4, 3, z, -3, 3, z, Blocks.WHITE_WOOL);
            c.box(3, 3, z, 4, 3, z, Blocks.WHITE_WOOL);
            c.box(-2, 4, z, 2, 4, z, p.cloth());
        }
        c.doorwaySide(5, 1, 3, 3);
        c.pillar(-2, 1, 3, 4, Blocks.OAK_FENCE);
        c.pillar(2, 1, 3, 4, Blocks.OAK_FENCE);
        c.tallCover(-4, 5, -3, 5, 1, p.cover(), p.slab());
        c.counter(1, 6, 2, 6, 1, p.cover());
        c.set(0, 4, 4, p.light());
        c.loot(-4, 1, 2); c.loot(-4, 1, 6); c.loot(4, 1, 7); c.loot(2, 1, 5);
    }

    /** 9×9 雪磚圓頂屋。 */
    static void igloo(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-4, 0, 0, 4, 6, 8);
        c.floor(-4, 0, 0, 4, 8, Blocks.SNOW_BLOCK);
        for (int y = 1; y <= 5; y++) {
            double r = y <= 2 ? 4.4 : (y == 3 ? 3.9 : (y == 4 ? 3.0 : 1.8));
            double in = y <= 2 ? 3.4 : (y == 3 ? 2.9 : (y == 4 ? 1.8 : -1));
            for (int x = -4; x <= 4; x++) {
                for (int z = 0; z <= 8; z++) {
                    double dist = Math.hypot(x, z - 4);
                    if (dist <= r && dist > in) c.set(x, y, z, (x + z + y) % 4 == 0 ? Blocks.PACKED_ICE : Blocks.SNOW_BLOCK);
                }
            }
        }
        c.clear(-1, 1, 0, 1, 3, 1);
        c.clear(-1, 1, 7, 1, 3, 8);
        c.set(0, 5, 4, Blocks.SEA_LANTERN);
        c.tallCover(-2, 4, -1, 4, 1, p.cover(), p.slab());
        c.set(2, 1, 5, p.cover());
        c.loot(-3, 1, 4); c.loot(3, 1, 4); c.loot(-2, 1, 6); c.loot(2, 1, 3);
    }

    /** 9×9 漁具小屋：前方有遮棚平台。 */
    static void fishHut(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-4, 0, 0, 4, 7, 8);
        c.floor(-4, 0, 0, 4, 8, p.deck());
        c.walls(-4, 1, 3, 4, 3, 8, p.wall());
        c.box(-4, 4, 0, 4, 4, 8, p.trim());
        c.pillar(-4, 1, 3, 0, Blocks.SPRUCE_LOG);
        c.pillar(4, 1, 3, 0, Blocks.SPRUCE_LOG);
        c.doorway(-1, 1, 3, 3);
        c.doorwaySide(4, 1, 5, 2);
        c.windowX(-1, 2, 8, 1, 2, p.glass());
        c.tallCover(-3, 1, -2, 1, 1, p.cover(), p.slab());
        c.tallCover(-3, 6, -2, 6, 1, p.cover(), p.slab());
        c.set(0, 4, 5, p.light());
        c.loot(-3, 1, 2); c.loot(-3, 1, 7); c.loot(3, 1, 7); c.loot(3, 1, 4);
    }

    /** 11×9 茶屋：四面通透、和風屋頂。 */
    static void teahouse(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-5, 0, 0, 5, 8, 8);
        c.floor(-5, 0, 0, 5, 8, Blocks.SPRUCE_PLANKS);
        c.walls(-5, 1, 0, 5, 3, 8, Blocks.WHITE_TERRACOTTA);
        c.cornerPillars(-5, 1, 0, 5, 3, 8, Blocks.STRIPPED_DARK_OAK_WOOD);
        c.box(-5, 4, 0, 5, 4, 8, Blocks.DARK_OAK_PLANKS);
        c.pagodaRoof(-5, 5, 0, 5, 8, 3, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILES);
        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 8, 3);
        c.doorwaySide(-5, 1, 3, 3);
        c.doorwaySide(5, 1, 3, 3);
        c.counter(-1, 4, 1, 4, 1, Blocks.DARK_OAK_PLANKS);
        c.tallCover(-4, 6, -3, 6, 1, Blocks.STRIPPED_SPRUCE_WOOD, Blocks.SPRUCE_SLAB);
        c.tallCover(3, 2, 4, 2, 1, Blocks.STRIPPED_SPRUCE_WOOD, Blocks.SPRUCE_SLAB);
        c.ceilingLights(-3, 3, 4, 4, 4, 3, 1, Blocks.SHROOMLIGHT);
        c.loot(-4, 1, 7); c.loot(4, 1, 1); c.loot(4, 1, 7); c.loot(-4, 1, 1); c.loot(0, 1, 5);
    }

    /** 13×9 車庫：正面兩個大開口，停一輛車。 */
    static void garage(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-6, 0, 0, 6, 7, 8);
        c.floor(-6, 0, 0, 6, 8, p.floor());
        c.walls(-6, 1, 0, 6, 4, 8, p.wall());
        c.box(-6, 5, 0, 6, 5, 8, p.trim());
        c.parapet(-6, 6, 0, 6, 8, p.rail(), false);
        c.doorway(-5, 1, 0, 5);
        c.doorway(1, 1, 0, 5);
        c.doorwaySide(6, 1, 5, 2);
        c.windowX(-4, 2, 8, 4, 3, p.glass());
        c.parkedCar(-3, 1, 4, Blocks.RED_CONCRETE, true);
        c.tallCover(1, 5, 3, 5, 1, p.cover(), p.slab());
        c.ceilingLights(-3, 3, 5, 4, 4, 6, 1, p.light());
        c.loot(-5, 1, 7); c.loot(0, 1, 7); c.loot(5, 1, 7); c.loot(0, 1, 1); c.loot(2, 1, 6); c.loot(5, 1, 1);
    }

    /** 9×17 長型馬廄：中央走道、兩側隔間。 */
    static void stable(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-4, 0, 0, 4, 9, 16);
        c.floor(-4, 0, 0, 4, 16, Blocks.COARSE_DIRT);
        c.walls(-4, 1, 0, 4, 3, 16, p.deck());
        c.box(-4, 4, 0, 4, 4, 16, p.trim());
        c.gableRoofZ(-4, 5, 0, 4, 16, p.stair(), p.trim());
        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 16, 3);
        for (int z = 4; z <= 12; z += 4) {
            c.box(-3, 1, z, -2, 1, z, p.trim());
            c.box(2, 1, z, 3, 1, z, p.trim());
            c.windowZ(-4, 2, z - 2, z - 1, 2, Blocks.OAK_FENCE);
            c.windowZ(4, 2, z - 2, z - 1, 2, Blocks.OAK_FENCE);
        }
        c.doorwaySide(4, 1, 6, 2);
        c.box(-3, 1, 14, -3, 2, 15, Blocks.HAY_BLOCK);
        c.box(3, 1, 2, 3, 1, 2, Blocks.HAY_BLOCK);
        c.ceilingLights(0, 0, 4, 3, 13, 1, 5, p.light());
        c.loot(-3, 1, 1); c.loot(3, 1, 3); c.loot(-3, 1, 5); c.loot(-3, 1, 9); c.loot(3, 1, 11); c.loot(-2, 1, 13); c.loot(3, 1, 15);
    }

    /** 11×17 玻璃溫室。 */
    static void greenhouse(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-5, 0, 0, 5, 7, 16);
        c.floor(-5, 0, 0, 5, 16, p.floor());
        c.walls(-5, 1, 0, 5, 1, 16, p.wall());
        c.walls(-5, 2, 0, 5, 4, 16, Blocks.GLASS);
        c.box(-5, 5, 0, 5, 5, 16, Blocks.GLASS);
        for (int z = 0; z <= 16; z += 4) {
            c.pillar(-5, 1, 5, z, p.trim());
            c.pillar(5, 1, 5, z, p.trim());
            c.box(-5, 5, z, 5, 5, z, p.trim());
        }
        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 16, 3);
        c.doorwaySide(-5, 1, 9, 3);
        for (int z = 3; z <= 12; z += 5) {
            c.box(-4, 1, z, -3, 1, z + 2, Blocks.MOSS_BLOCK);
            c.box(-4, 2, z, -3, 2, z + 2, Blocks.FLOWERING_AZALEA);
            c.box(3, 1, z, 4, 1, z + 2, Blocks.MOSS_BLOCK);
            c.box(3, 2, z, 4, 2, z + 2, Blocks.AZALEA);
        }
        c.ceilingLights(0, 0, 5, 4, 12, 1, 4, p.light());
        c.loot(-3, 1, 1); c.loot(3, 1, 1); c.loot(-3, 1, 7); c.loot(3, 1, 7); c.loot(3, 1, 11); c.loot(-3, 1, 15); c.loot(3, 1, 15);
    }

    /** 17×11 露天市集：六個攤位，沒有外牆。 */
    static void market(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-8, 0, 0, 8, 6, 10);
        c.floor(-8, 0, 0, 8, 10, p.floor());
        Block[] cloth = { p.cloth(), Blocks.WHITE_WOOL, Blocks.YELLOW_WOOL };
        for (int i = 0; i < 3; i++) {
            int x = -7 + i * 6;
            for (int z : new int[] { 1, 7 }) {
                int in = z == 1 ? z + 2 : z;
                c.cornerPillars(x, 1, z, x + 2, 2, z + 2, Blocks.OAK_FENCE);
                c.box(x, 3, z, x + 2, 3, z + 2, cloth[(i + z) % 3]);
                c.tallCover(x, in, x + 2, in, 1, p.cover(), p.slab());
                c.set(x + 1, 3, z + 1, p.light());
            }
        }
        c.loot(-6, 1, 2); c.loot(0, 1, 2); c.loot(6, 1, 2); c.loot(-6, 1, 8); c.loot(0, 1, 8); c.loot(6, 1, 8); c.loot(3, 1, 9);
    }

    /** 21×11 雙拼連棟屋：兩戶各有樓梯，二樓中間相通。 */
    static void rowhouse(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-10, 0, 0, 10, 13, 10);
        c.floor(-10, 0, 0, 10, 10, p.floor());
        for (int y = 0; y <= 5; y += 5) {
            c.walls(-10, y + 1, 0, 0, y + 4, 10, y == 0 ? p.wall() : p.trim());
            c.walls(0, y + 1, 0, 10, y + 4, 10, y == 0 ? p.trim() : p.wall());
            c.box(-10, y + 5, 0, 10, y + 5, 10, p.deck());
            for (int x : new int[] { -9, -3, 2, 8 }) {
                c.windowX(x, y + 2, 0, x + 1, y + 3, p.glass());
                c.windowX(x, y + 2, 10, x + 1, y + 3, p.glass());
            }
        }
        c.windowX(-6, 7, 0, -5, 8, p.glass());
        c.windowX(5, 7, 0, 6, 8, p.glass());
        c.parapet(-10, 11, 0, 10, 10, p.rail(), false);
        for (int x : new int[] { -6, 4 }) {
            c.doorway(x, 1, 0, 3);
            c.doorway(x, 1, 10, 3);
        }
        c.doorwaySide(0, 6, 4, 3);
        c.staircaseZ(-9, -8, 0, 5, 4, 1, p.stair(), p.deck(), p.base());
        c.staircaseZ(8, 9, 0, 5, 4, 1, p.stair(), p.deck(), p.base());
        c.tallCover(-3, 5, -2, 5, 1, p.cover(), p.slab());
        c.tallCover(2, 5, 3, 5, 1, p.cover(), p.slab());
        c.tallCover(-5, 7, -4, 7, 6, p.cover(), p.slab());
        c.tallCover(4, 3, 5, 3, 6, p.cover(), p.slab());
        c.bedUnit(-3, 8, -3, 9, 6, p.cloth(), Blocks.WHITE_WOOL);
        c.bedUnit(3, 8, 3, 9, 6, p.cloth(), Blocks.WHITE_WOOL);
        c.ceilingLights(-5, 5, 5, 3, 7, 10, 4, p.light());
        c.ceilingLights(-5, 5, 10, 3, 7, 10, 4, p.light());
        c.loot(-1, 1, 1); c.loot(-1, 1, 9); c.loot(-3, 1, 6); c.loot(1, 1, 1); c.loot(1, 1, 9); c.loot(3, 1, 6);
        c.loot(-9, 6, 1); c.loot(-5, 6, 8); c.loot(-1, 6, 9); c.loot(9, 6, 1); c.loot(5, 6, 4); c.loot(1, 6, 9); c.loot(1, 6, 1);
    }

    /** 17×15 兩層旅店：一樓大廳與吧檯，二樓走廊接四間客房。 */
    static void inn(BuildingCanvas c, WildPalette p) {
        shell(c, p, 8, 15, 2, true);
        c.tallCover(-6, 4, -3, 4, 1, p.cover(), p.slab());
        c.counter(-6, 9, -3, 9, 1, p.trim());
        c.tallCover(3, 11, 4, 11, 1, p.cover(), p.slab());
        c.tallCover(2, 3, 3, 3, 1, p.cover(), p.slab());
        c.box(-3, 6, 1, -3, 8, 4, p.wall());
        c.box(3, 6, 1, 3, 8, 4, p.wall());
        c.box(-3, 6, 10, -3, 8, 13, p.wall());
        c.box(3, 6, 10, 3, 8, 13, p.wall());
        c.bedUnit(-1, 12, -1, 13, 6, p.cloth(), Blocks.WHITE_WOOL);
        c.bedUnit(5, 12, 5, 13, 6, p.cloth(), Blocks.WHITE_WOOL);
        c.bedUnit(-5, 12, -5, 13, 6, p.cloth(), Blocks.WHITE_WOOL);
        c.tallCover(-1, 7, 1, 7, 6, p.cover(), p.slab());
        c.loot(-7, 1, 1); c.loot(-5, 1, 5); c.loot(-5, 1, 10); c.loot(4, 1, 12); c.loot(7, 1, 13); c.loot(2, 1, 4);
        c.loot(-7, 6, 13); c.loot(-2, 6, 2); c.loot(4, 6, 2); c.loot(2, 6, 12); c.loot(7, 6, 13); c.loot(0, 6, 8);
        c.loot(5, 11, 3);
    }

    /** 25×15 兩層校舍：中央穿堂、左右教室。 */
    static void school(BuildingCanvas c, WildPalette p) {
        shell(c, p, 12, 15, 2, true);
        for (int y = 1; y <= 6; y += 5) {
            c.box(-4, y, 1, -4, y + 3, 13, p.wall());
            c.box(4, y, 1, 4, y + 3, 13, p.wall());
            c.doorwaySide(-4, y, 2, 3);
            c.doorwaySide(4, y, 2, 3);
            c.doorwaySide(-4, y, 10, 3);
            c.doorwaySide(4, y, 10, 3);
            c.tallCover(-8, 4, -6, 4, y, p.cover(), p.slab());
            c.tallCover(-8, 9, -6, 9, y, p.cover(), p.slab());
            c.tallCover(6, 4, 8, 4, y, p.cover(), p.slab());
            c.tallCover(6, 9, 8, 9, y, p.cover(), p.slab());
            c.tallCover(-3, 7, -2, 7, y, p.cover(), p.slab());
        }
        c.loot(-11, 1, 1); c.loot(-7, 1, 5); c.loot(-7, 1, 10); c.loot(-11, 1, 13); c.loot(-3, 1, 8); c.loot(3, 1, 6);
        c.loot(7, 1, 5); c.loot(7, 1, 10); c.loot(11, 1, 13);
        c.loot(-7, 6, 5); c.loot(-7, 6, 10); c.loot(-3, 6, 8); c.loot(7, 6, 5); c.loot(7, 6, 10); c.loot(11, 6, 1);
        c.loot(8, 11, 2);
    }

    /** 21×17 挑高物流站：右側樓梯通往後方夾層。 */
    static void depot(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-10, 0, 0, 10, 12, 16);
        c.floor(-10, 0, 0, 10, 16, p.floor());
        c.walls(-10, 1, 0, 10, 8, 16, p.wall());
        c.cornerPillars(-10, 1, 0, 10, 8, 16, p.trim());
        c.box(-10, 9, 0, 10, 9, 16, p.deck());
        c.parapet(-10, 10, 0, 10, 16, p.rail(), false);
        c.box(5, 5, 9, 9, 5, 15, p.deck());
        c.box(-9, 5, 12, 5, 5, 15, p.deck());
        c.doorway(-7, 1, 0, 5);
        c.doorway(3, 1, 0, 5);
        c.doorway(-2, 1, 16, 5);
        c.doorwaySide(-10, 1, 6, 3);
        for (int z : new int[] { 3, 11 }) {
            c.windowZ(-10, 6, z, z + 2, 7, p.glass());
            c.windowZ(10, 6, z, z + 2, 7, p.glass());
        }
        c.staircaseZ(8, 9, 0, 5, 4, 1, p.stair(), p.deck(), p.base());
        c.pillar(-4, 1, 4, 12, p.trim());
        c.pillar(4, 1, 4, 12, p.trim());
        c.box(-8, 1, 4, -6, 2, 4, Blocks.BLUE_CONCRETE);
        c.tallCover(-3, 6, 0, 6, 1, p.cover(), p.slab());
        c.box(3, 1, 7, 4, 2, 9, Blocks.ORANGE_CONCRETE);
        c.tallCover(-8, 11, -7, 11, 1, p.cover(), p.slab());
        c.tallCover(-6, 13, -5, 13, 6, p.cover(), p.slab());
        c.tallCover(2, 14, 3, 14, 6, p.cover(), p.slab());
        c.ceilingLights(-6, 6, 9, 4, 12, 6, 4, p.light());
        c.ceilingLights(-6, 6, 5, 14, 14, 6, 1, p.light());
        c.loot(-9, 1, 1); c.loot(-7, 1, 5); c.loot(-2, 1, 7); c.loot(1, 1, 1); c.loot(5, 1, 8); c.loot(-8, 1, 12); c.loot(-9, 1, 15);
        c.loot(9, 1, 14); c.loot(-9, 6, 14); c.loot(-5, 6, 14); c.loot(2, 6, 13); c.loot(9, 6, 15); c.loot(6, 6, 10);
    }

    /** 19×19 小堡壘：露天中庭，四周迴廊上方可以站人。 */
    static void fortlet(BuildingCanvas c, WildPalette p) {
        c.foundation(p.base());
        c.clear(-9, 0, 0, 9, 9, 18);
        c.floor(-9, 0, 0, 9, 18, p.floor());
        c.box(-9, 4, 0, 9, 4, 2, p.deck());
        c.box(-9, 4, 16, 9, 4, 18, p.deck());
        c.box(-9, 4, 3, -7, 4, 15, p.deck());
        c.box(7, 4, 3, 9, 4, 15, p.deck());
        c.walls(-9, 1, 0, 9, 5, 18, p.wall());
        for (int i = -9; i <= 9; i += 2) {
            c.set(i, 6, 0, p.trim());
            c.set(i, 6, 18, p.trim());
            c.set(-9, 6, i + 9, p.trim());
            c.set(9, 6, i + 9, p.trim());
        }
        for (int x : new int[] { -6, 6 }) for (int z : new int[] { 3, 15 }) c.pillar(x, 1, 3, z, p.trim());
        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 18, 3);
        c.doorwaySide(9, 1, 8, 3);
        c.staircaseZ(-6, -5, 0, 4, 6, 1, p.stair(), p.deck(), p.base());
        c.tallCover(-1, 9, 1, 9, 1, p.cover(), p.slab());
        c.bunkerCoverL(3, 1, 5, 2, 2, p.cover(), p.slab());
        c.bunkerCoverL(-3, 1, 13, -2, 2, p.cover(), p.slab());
        c.tallCover(3, 13, 4, 13, 1, p.cover(), p.slab());
        c.ceilingLights(-4, 4, 4, 1, 1, 8, 1, p.light());
        c.ceilingLights(-4, 4, 4, 17, 17, 8, 1, p.light());
        c.loot(-8, 1, 1); c.loot(8, 1, 1); c.loot(-8, 1, 17); c.loot(8, 1, 17); c.loot(0, 1, 10); c.loot(4, 1, 6); c.loot(-4, 1, 14); c.loot(4, 1, 14);
        c.loot(-8, 5, 1); c.loot(8, 5, 1); c.loot(8, 5, 17); c.loot(-8, 5, 17);
    }

    /** 17×13 單層研究站：可上屋頂。 */
    static void lab(BuildingCanvas c, WildPalette p) {
        shell(c, p, 8, 13, 1, true);
        c.box(-4, 1, 1, -4, 3, 4, p.wall());
        c.box(-4, 1, 8, -4, 3, 11, p.wall());
        c.counter(-2, 6, 2, 6, 1, p.cover());
        c.serverRack(-7, 1, 6, 3, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.OBSERVER);
        c.serverRack(3, 1, 10, 3, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.OBSERVER);
        c.tallCover(2, 3, 3, 3, 1, p.cover(), p.slab());
        c.bunkerCoverL(-5, 6, 3, 2, 2, p.cover(), p.slab());
        c.tallCover(1, 9, 3, 9, 6, p.cover(), p.slab());
        c.loot(-7, 1, 1); c.loot(-7, 1, 7); c.loot(-5, 1, 11); c.loot(0, 1, 7); c.loot(-3, 1, 1); c.loot(3, 1, 4); c.loot(4, 1, 10);
        c.loot(-4, 6, 4); c.loot(2, 6, 10); c.loot(-7, 6, 11);
    }
}
