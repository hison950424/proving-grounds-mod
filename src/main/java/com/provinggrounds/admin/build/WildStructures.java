package com.provinggrounds.admin.build;

import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 檔案: WildStructures.java
 * 目的: 提供給大逃殺程序化地圖使用的小區域建築（32 種）與野區微據點（22 種）的種類、尺寸與各地區選用表：
 *   - 全數遵守無木頭儲物箱／木桶、無電梯、寬出入口、樓梯底部至少預留 2 格順暢上梯空間、完整室內掩體與照明規範；
 *   - 小區域建築 7×7～25×15（新增樣式在 WildSmallBuildings）；微據點 7×7～25×17（新增樣式在 WildMicroSites）；
 *   - 材質依 WildPalette 換成當地建材。
 */
public final class WildStructures {

    public enum SmallKind {
        HOUSE(13, 11, 8),
        GAS_STATION(15, 13, 9),
        BUNKER(13, 11, 8),
        WAREHOUSE(15, 13, 9),
        MINKA(13, 11, 8),
        COTTAGE(13, 11, 8),
        ADOBE(13, 11, 8),
        ARCTIC_POD(13, 11, 8),
        WATCHTOWER(11, 11, 8),
        CLINIC(13, 11, 8),
        BARN(15, 13, 9),
        WORKSHOP(13, 11, 8),
        SHRINE_HALL(13, 11, 8),
        RADAR_SHACK(13, 11, 8),
        SHED(7, 7, 3),
        GUARD_POST(7, 7, 3),
        KIOSK(9, 7, 4),
        CABIN(9, 9, 4),
        TENT(11, 9, 4),
        IGLOO(9, 9, 4),
        FISH_HUT(9, 9, 4),
        TEAHOUSE(11, 9, 5),
        GARAGE(13, 9, 6),
        STABLE(9, 17, 7),
        GREENHOUSE(11, 17, 7),
        MARKET(17, 11, 7),
        ROWHOUSE(21, 11, 13),
        INN(17, 15, 13),
        SCHOOL(25, 15, 16),
        DEPOT(21, 17, 13),
        FORTLET(19, 19, 12),
        LAB(17, 13, 10);

        public final int width;
        public final int depth;
        public final int lootCount;

        SmallKind(int width, int depth, int lootCount) {
            this.width = width;
            this.depth = depth;
            this.lootCount = lootCount;
        }
    }

    public enum MicroKind {
        CHECKPOINT(11, 11, 3),
        FIELD_CAMP(11, 11, 3),
        CONTAINER_YARD(11, 11, 3),
        RUIN_WALLS(11, 11, 3),
        CRASHED_CONVOY(11, 11, 3),
        WATER_TOWER(11, 11, 3),
        TRENCH_POST(11, 11, 3),
        LUMBER_CAMP(11, 11, 3),
        SNIPER_NEST(7, 7, 2),
        SUPPLY_DROP(7, 7, 2),
        WELL(7, 7, 2),
        STONE_CIRCLE(11, 11, 3),
        BOAT_WRECK(17, 9, 4),
        PLANE_WRECK(25, 17, 7),
        RADIO_MAST(13, 13, 4),
        BURNT_HOUSE(15, 13, 5),
        ARTILLERY(17, 17, 5),
        SCRAPYARD(21, 21, 7),
        TRENCH_MAZE(19, 19, 6),
        PLAYGROUND(15, 15, 5),
        AQUEDUCT(25, 7, 4),
        FARM_FIELD(23, 17, 5);

        public final int width;
        public final int depth;
        public final int lootCount;

        MicroKind(int width, int depth, int lootCount) {
            this.width = width;
            this.depth = depth;
            this.lootCount = lootCount;
        }
    }

    private WildStructures() {}

    /** 一個地區可用的小區域建築，分小、中、大三級。 */
    public record SmallPalette(SmallKind[] small, SmallKind[] medium, SmallKind[] large) {}

    private static SmallKind[] k(SmallKind... kinds) { return kinds; }

    public static SmallPalette smallKindsFor(RegionBiome biome) {
        return switch (biome) {
            case DESERT_SAND -> new SmallPalette(
                k(SmallKind.TENT, SmallKind.SHED, SmallKind.KIOSK, SmallKind.GUARD_POST),
                k(SmallKind.ADOBE, SmallKind.WATCHTOWER, SmallKind.GARAGE, SmallKind.MARKET, SmallKind.GAS_STATION),
                k(SmallKind.FORTLET, SmallKind.INN, SmallKind.ROWHOUSE));
            case RED_CANYON -> new SmallPalette(
                k(SmallKind.TENT, SmallKind.CABIN, SmallKind.SHED, SmallKind.GUARD_POST),
                k(SmallKind.ADOBE, SmallKind.BUNKER, SmallKind.WORKSHOP, SmallKind.STABLE, SmallKind.WATCHTOWER),
                k(SmallKind.DEPOT, SmallKind.FORTLET, SmallKind.LAB));
            case ARCTIC_SNOW -> new SmallPalette(
                k(SmallKind.IGLOO, SmallKind.CABIN, SmallKind.GUARD_POST, SmallKind.TENT),
                k(SmallKind.ARCTIC_POD, SmallKind.RADAR_SHACK, SmallKind.BUNKER, SmallKind.GARAGE, SmallKind.GREENHOUSE),
                k(SmallKind.LAB, SmallKind.DEPOT, SmallKind.INN));
            case SAKURA_HIGHLAND -> new SmallPalette(
                k(SmallKind.TEAHOUSE, SmallKind.CABIN, SmallKind.KIOSK, SmallKind.SHED),
                k(SmallKind.MINKA, SmallKind.SHRINE_HALL, SmallKind.STABLE, SmallKind.MARKET, SmallKind.GREENHOUSE),
                k(SmallKind.INN, SmallKind.ROWHOUSE, SmallKind.SCHOOL));
            case GOLDEN_HILLS -> new SmallPalette(
                k(SmallKind.TEAHOUSE, SmallKind.CABIN, SmallKind.SHED, SmallKind.KIOSK),
                k(SmallKind.MINKA, SmallKind.SHRINE_HALL, SmallKind.STABLE, SmallKind.MARKET, SmallKind.BARN),
                k(SmallKind.INN, SmallKind.ROWHOUSE));
            case MEDIEVAL_VALLEY -> new SmallPalette(
                k(SmallKind.CABIN, SmallKind.SHED, SmallKind.TENT, SmallKind.KIOSK),
                k(SmallKind.COTTAGE, SmallKind.BARN, SmallKind.WATCHTOWER, SmallKind.STABLE, SmallKind.MARKET),
                k(SmallKind.FORTLET, SmallKind.INN, SmallKind.ROWHOUSE));
            case INDUSTRIAL_YARD -> new SmallPalette(
                k(SmallKind.SHED, SmallKind.GUARD_POST, SmallKind.KIOSK),
                k(SmallKind.WAREHOUSE, SmallKind.WORKSHOP, SmallKind.GARAGE, SmallKind.RADAR_SHACK, SmallKind.GAS_STATION),
                k(SmallKind.DEPOT, SmallKind.LAB, SmallKind.ROWHOUSE));
            case HARBOR_COAST -> new SmallPalette(
                k(SmallKind.FISH_HUT, SmallKind.SHED, SmallKind.KIOSK, SmallKind.GUARD_POST),
                k(SmallKind.WAREHOUSE, SmallKind.WORKSHOP, SmallKind.MARKET, SmallKind.GARAGE, SmallKind.HOUSE),
                k(SmallKind.DEPOT, SmallKind.INN, SmallKind.ROWHOUSE));
            case NEON_CITY, NEON_SLUM -> new SmallPalette(
                k(SmallKind.KIOSK, SmallKind.GUARD_POST, SmallKind.SHED, SmallKind.KIOSK),
                k(SmallKind.GARAGE, SmallKind.MARKET, SmallKind.GARAGE, SmallKind.MARKET),
                k(SmallKind.ROWHOUSE, SmallKind.INN, SmallKind.DEPOT));
            case ASH_WASTE, SCORCHED_RUINS -> new SmallPalette(
                k(SmallKind.SHED, SmallKind.GUARD_POST, SmallKind.TENT, SmallKind.KIOSK),
                k(SmallKind.GARAGE, SmallKind.BUNKER, SmallKind.WAREHOUSE, SmallKind.WATCHTOWER),
                k(SmallKind.DEPOT, SmallKind.FORTLET, SmallKind.ROWHOUSE));
            default -> new SmallPalette(
                k(SmallKind.CABIN, SmallKind.SHED, SmallKind.KIOSK, SmallKind.TENT),
                k(SmallKind.HOUSE, SmallKind.CLINIC, SmallKind.GAS_STATION, SmallKind.GARAGE, SmallKind.BARN, SmallKind.GREENHOUSE),
                k(SmallKind.SCHOOL, SmallKind.ROWHOUSE, SmallKind.INN));
        };
    }

    private static final MicroKind[] ROADSIDE = {
        MicroKind.CHECKPOINT, MicroKind.CRASHED_CONVOY, MicroKind.WATER_TOWER, MicroKind.SUPPLY_DROP, MicroKind.RADIO_MAST
    };
    private static final MicroKind[] WILD = {
        MicroKind.FIELD_CAMP, MicroKind.RUIN_WALLS, MicroKind.TRENCH_POST, MicroKind.SNIPER_NEST, MicroKind.PLANE_WRECK,
        MicroKind.ARTILLERY, MicroKind.TRENCH_MAZE
    };

    /** 路旁／荒野的共用樣式，再加上當地特色（特色放兩次，出現機率較高）。 */
    public static MicroKind[] microKindsFor(RegionBiome biome, boolean roadside) {
        MicroKind[] local = switch (biome) {
            case DESERT_SAND, RED_CANYON -> new MicroKind[] { MicroKind.WELL, MicroKind.STONE_CIRCLE, MicroKind.AQUEDUCT, MicroKind.PLANE_WRECK };
            case ARCTIC_SNOW -> new MicroKind[] { MicroKind.RADIO_MAST, MicroKind.PLANE_WRECK, MicroKind.LUMBER_CAMP, MicroKind.SUPPLY_DROP };
            case SAKURA_HIGHLAND -> new MicroKind[] { MicroKind.STONE_CIRCLE, MicroKind.WELL, MicroKind.FARM_FIELD, MicroKind.LUMBER_CAMP };
            case GOLDEN_HILLS -> new MicroKind[] { MicroKind.WELL, MicroKind.FARM_FIELD, MicroKind.LUMBER_CAMP, MicroKind.STONE_CIRCLE };
            case MEDIEVAL_VALLEY -> new MicroKind[] { MicroKind.AQUEDUCT, MicroKind.BURNT_HOUSE, MicroKind.FARM_FIELD, MicroKind.WELL };
            case INDUSTRIAL_YARD -> new MicroKind[] { MicroKind.SCRAPYARD, MicroKind.CONTAINER_YARD, MicroKind.RADIO_MAST, MicroKind.ARTILLERY };
            case HARBOR_COAST -> new MicroKind[] { MicroKind.BOAT_WRECK, MicroKind.CONTAINER_YARD, MicroKind.SCRAPYARD, MicroKind.BOAT_WRECK };
            case NEON_CITY, NEON_SLUM -> new MicroKind[] { MicroKind.SCRAPYARD, MicroKind.CONTAINER_YARD, MicroKind.RADIO_MAST, MicroKind.CRASHED_CONVOY };
            case ASH_WASTE, SCORCHED_RUINS -> new MicroKind[] { MicroKind.BURNT_HOUSE, MicroKind.SCRAPYARD, MicroKind.PLANE_WRECK, MicroKind.CRASHED_CONVOY };
            default -> new MicroKind[] { MicroKind.BURNT_HOUSE, MicroKind.PLAYGROUND, MicroKind.FARM_FIELD, MicroKind.LUMBER_CAMP };
        };
        MicroKind[] common = roadside ? ROADSIDE : WILD;
        MicroKind[] out = java.util.Arrays.copyOf(common, common.length + local.length * 2);
        System.arraycopy(local, 0, out, common.length, local.length);
        System.arraycopy(local, 0, out, common.length + local.length, local.length);
        return out;
    }

    public static void buildSmall(SmallKind kind, BuildingCanvas c, RegionBiome biome) {
        WildPalette p = WildPalette.of(biome);
        switch (kind) {
            case HOUSE -> buildHouse(c);
            case GAS_STATION -> buildGasStation(c);
            case BUNKER -> buildBunker(c);
            case WAREHOUSE -> buildWarehouse(c);
            case MINKA -> buildMinka(c);
            case COTTAGE -> buildCottage(c);
            case ADOBE -> buildAdobe(c);
            case ARCTIC_POD -> buildArcticPod(c);
            case WATCHTOWER -> buildWatchtower(c);
            case CLINIC -> buildClinic(c);
            case BARN -> buildBarn(c);
            case WORKSHOP -> buildWorkshop(c);
            case SHRINE_HALL -> buildShrineHall(c);
            case RADAR_SHACK -> buildRadarShack(c);
            case SHED -> WildSmallBuildings.shed(c, p);
            case GUARD_POST -> WildSmallBuildings.guardPost(c, p);
            case KIOSK -> WildSmallBuildings.kiosk(c, p);
            case CABIN -> WildSmallBuildings.cabin(c, p);
            case TENT -> WildSmallBuildings.tent(c, p);
            case IGLOO -> WildSmallBuildings.igloo(c, p);
            case FISH_HUT -> WildSmallBuildings.fishHut(c, p);
            case TEAHOUSE -> WildSmallBuildings.teahouse(c, p);
            case GARAGE -> WildSmallBuildings.garage(c, p);
            case STABLE -> WildSmallBuildings.stable(c, p);
            case GREENHOUSE -> WildSmallBuildings.greenhouse(c, p);
            case MARKET -> WildSmallBuildings.market(c, p);
            case ROWHOUSE -> WildSmallBuildings.rowhouse(c, p);
            case INN -> WildSmallBuildings.inn(c, p);
            case SCHOOL -> WildSmallBuildings.school(c, p);
            case DEPOT -> WildSmallBuildings.depot(c, p);
            case FORTLET -> WildSmallBuildings.fortlet(c, p);
            case LAB -> WildSmallBuildings.lab(c, p);
        }
    }

    public static void buildMicroPoi(MicroKind kind, BuildingCanvas c, RegionBiome biome) {
        WildPalette p = WildPalette.of(biome);
        switch (kind) {
            case CHECKPOINT -> buildCheckpoint(c, biome);
            case FIELD_CAMP -> buildFieldCamp(c, biome);
            case CONTAINER_YARD -> buildContainerYard(c, biome);
            case RUIN_WALLS -> buildRuinWalls(c, biome);
            case CRASHED_CONVOY -> buildCrashedConvoy(c, biome);
            case WATER_TOWER -> buildWaterTower(c, biome);
            case TRENCH_POST -> buildTrenchPost(c, biome);
            case LUMBER_CAMP -> buildLumberCamp(c, biome);
            case SNIPER_NEST -> WildMicroSites.sniperNest(c, p);
            case SUPPLY_DROP -> WildMicroSites.supplyDrop(c, p);
            case WELL -> WildMicroSites.well(c, p);
            case STONE_CIRCLE -> WildMicroSites.stoneCircle(c, p);
            case BOAT_WRECK -> WildMicroSites.boatWreck(c, p);
            case PLANE_WRECK -> WildMicroSites.planeWreck(c, p);
            case RADIO_MAST -> WildMicroSites.radioMast(c, p);
            case BURNT_HOUSE -> WildMicroSites.burntHouse(c, p);
            case ARTILLERY -> WildMicroSites.artillery(c, p);
            case SCRAPYARD -> WildMicroSites.scrapyard(c, p);
            case TRENCH_MAZE -> WildMicroSites.trenchMaze(c, p);
            case PLAYGROUND -> WildMicroSites.playground(c, p);
            case AQUEDUCT -> WildMicroSites.aqueduct(c, p);
            case FARM_FIELD -> WildMicroSites.farmField(c, p);
        }
    }

    // ── 第二層：小型房區（14 種，無木頭箱桶／寬門寬梯／不吃樓梯／完整窗框高度）──

    private static void buildHouse(BuildingCanvas c) {
        c.foundation(Blocks.COBBLESTONE);
        c.clear(-6, 0, 0, 6, 11, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.SMOOTH_STONE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.WHITE_CONCRETE);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.GRAY_CONCRETE);
        c.walls(-6, 6, 0, 6, 9, 10, Blocks.WHITE_CONCRETE);
        c.box(-6, 10, 0, 6, 10, 10, Blocks.DEEPSLATE_TILES);
        c.parapet(-6, 11, 0, 6, 10, Blocks.STONE_BRICK_WALL, false);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.GLASS_PANE);
        c.windowX(-5, 7, 0, -3, 8, Blocks.GLASS_PANE);
        c.windowX(3, 7, 0, 5, 8, Blocks.GLASS_PANE);
        c.windowZ(-6, 2, 3, 7, 3, Blocks.GLASS_PANE);
        c.windowZ(6, 2, 3, 7, 3, Blocks.GLASS_PANE);

        c.sofaX(-5, -2, 1, 5, Blocks.OAK_STAIRS, Direction.SOUTH);
        c.counter(1, 5, 1, 8, 1, Blocks.DARK_OAK_PLANKS);
        c.set(-4, 6, 7, Blocks.OAK_FENCE);
        c.set(-4, 7, 7, Blocks.OAK_PRESSURE_PLATE);
        c.tallCover(1, 6, 2, 6, 6, Blocks.BOOKSHELF, Blocks.OAK_SLAB);

        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.OAK_STAIRS, Blocks.GRAY_CONCRETE, Blocks.OAK_PLANKS);
        c.staircaseZ(-5, -4, 5, 10, 4, 1, Blocks.OAK_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.OAK_PLANKS);

        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);
        c.ceilingLights(-2, 4, 9, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 3); c.loot(-2, 1, 9); c.loot(2, 1, 7); c.loot(5, 1, 1);
        c.loot(-5, 6, 8); c.loot(2, 6, 4); c.loot(0, 6, 9);
        c.loot(0, 11, 5);
    }

    private static void buildGasStation(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-7, 0, 0, 7, 10, 12);
        c.floor(-7, 0, 0, 7, 12, Blocks.GRAY_CONCRETE);
        c.box(-7, 5, 0, 7, 5, 4, Blocks.RED_CONCRETE);
        c.box(-7, 6, 0, 7, 6, 4, Blocks.WHITE_CONCRETE);
        c.pillar(-6, 1, 4, 1, Blocks.WHITE_CONCRETE);
        c.pillar(6, 1, 4, 1, Blocks.WHITE_CONCRETE);
        c.box(-2, 1, 2, -1, 2, 2, Blocks.RED_CONCRETE);
        c.box(2, 1, 2, 3, 2, 2, Blocks.RED_CONCRETE);

        c.walls(-7, 1, 5, 7, 4, 12, Blocks.LIGHT_GRAY_CONCRETE);
        c.box(-7, 5, 5, 7, 5, 12, Blocks.DEEPSLATE_TILES);
        c.parapet(-7, 6, 5, 7, 12, Blocks.IRON_BARS, false);
        c.doorway(-1, 1, 5, 3);
        c.doorwaySide(7, 1, 8, 3);
        c.windowX(-6, 2, 5, -3, 3, Blocks.GLASS_PANE);
        c.windowX(3, 2, 5, 6, 3, Blocks.GLASS_PANE);

        c.counter(-6, 10, -2, 11, 1, Blocks.POLISHED_ANDESITE);
        c.tallCover(1, 9, 4, 9, 1, Blocks.IRON_BLOCK, Blocks.SMOOTH_STONE_SLAB);
        c.staircaseX(8, 9, 0, 5, -4, 1, Blocks.STONE_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.STONE_BRICKS);

        c.ceilingLights(-3, 5, 4, 2, 10, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-3, 1, 2); c.loot(1, 1, 2);
        c.loot(-5, 1, 9); c.loot(-2, 1, 9); c.loot(2, 1, 8); c.loot(5, 1, 11);
        c.loot(-4, 6, 11); c.loot(5, 6, 6); c.loot(0, 6, 9);
    }

    private static void buildBunker(BuildingCanvas c) {
        c.foundation(Blocks.DEEPSLATE_BRICKS);
        c.clear(-6, 0, 0, 6, 9, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.DEEPSLATE_TILES);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.DEEPSLATE_BRICKS);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.GRAY_CONCRETE);
        c.parapet(-6, 6, 0, 6, 10, Blocks.STONE_BRICK_WALL, true);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 2, Blocks.IRON_BARS);
        c.windowX(3, 2, 0, 5, 2, Blocks.IRON_BARS);
        c.windowZ(-6, 2, 3, 7, 2, Blocks.IRON_BARS);
        c.windowZ(6, 2, 3, 7, 2, Blocks.IRON_BARS);

        c.bunkerCoverL(-4, 1, 4, 2, 2, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB);
        c.bunkerCoverL(2, 1, 4, -2, 2, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB);
        c.tallCover(-3, 4, 2, 4, 6, Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILE_SLAB);

        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.GRAY_CONCRETE, Blocks.DEEPSLATE_BRICKS);
        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 2); c.loot(5, 1, 1); c.loot(-3, 1, 6); c.loot(2, 1, 6);
        c.loot(0, 1, 9);
        c.loot(-4, 6, 2); c.loot(3, 6, 8); c.loot(0, 6, 5);
    }

    private static void buildWarehouse(BuildingCanvas c) {
        c.foundation(Blocks.DEEPSLATE_BRICKS);
        c.clear(-7, 0, 0, 7, 10, 12);
        c.floor(-7, 0, 0, 7, 12, Blocks.POLISHED_ANDESITE);
        c.walls(-7, 1, 0, 7, 7, 12, Blocks.CYAN_TERRACOTTA);
        c.box(-7, 8, 0, 7, 8, 12, Blocks.DEEPSLATE_TILES);
        c.parapet(-7, 9, 0, 7, 12, Blocks.IRON_BARS, false);
        c.box(-6, 4, 2, -2, 4, 11, Blocks.IRON_BLOCK);
        c.box(2, 4, 2, 6, 4, 11, Blocks.IRON_BLOCK);
        c.box(-2, 4, 9, 2, 4, 11, Blocks.IRON_BLOCK);

        c.doorway(-2, 1, 0, 5);
        c.doorway(-2, 1, 12, 5);
        c.windowZ(-7, 2, 4, 8, 3, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE);
        c.windowZ(7, 2, 4, 8, 3, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE);

        c.tallCover(-4, 4, -3, 6, 1, Blocks.ORANGE_CONCRETE, Blocks.SMOOTH_STONE_SLAB);
        c.tallCover(3, 4, 5, 8, 1, Blocks.BLUE_CONCRETE, Blocks.SMOOTH_STONE_SLAB);

        c.staircaseZ(-6, -5, 0, 4, 6, 1, Blocks.STONE_BRICK_STAIRS, Blocks.IRON_BLOCK, Blocks.DEEPSLATE_BRICKS);
        c.staircaseZ(5, 6, 4, 8, 6, 1, Blocks.STONE_BRICK_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.DEEPSLATE_BRICKS);
        c.ceilingLights(-3, 3, 7, 2, 10, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-6, 1, 2); c.loot(6, 1, 3); c.loot(-3, 1, 9); c.loot(4, 1, 9);
        c.loot(-5, 5, 11); c.loot(4, 5, 4); c.loot(0, 5, 10);
        c.loot(-5, 9, 5); c.loot(3, 9, 9);
    }

    private static void buildMinka(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-6, 0, 0, 6, 12, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.DARK_OAK_PLANKS);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.WHITE_TERRACOTTA);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.OAK_PLANKS);
        c.walls(-6, 6, 0, 6, 9, 10, Blocks.WHITE_TERRACOTTA);
        c.pagodaRoof(-6, 10, 0, 6, 10, 4, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILES);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(-5, 7, 0, -3, 8, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(3, 7, 0, 5, 8, Blocks.WHITE_STAINED_GLASS_PANE);

        c.set(0, 1, 5, Blocks.DARK_OAK_FENCE);
        c.set(0, 2, 5, Blocks.OAK_PRESSURE_PLATE);
        c.tallCover(-4, 6, -2, 6, 1, Blocks.DARK_OAK_PLANKS, Blocks.OAK_SLAB);
        c.tallCover(-3, 6, 2, 6, 6, Blocks.STRIPPED_SPRUCE_WOOD, Blocks.SPRUCE_SLAB);
        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.SPRUCE_STAIRS, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS);

        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SHROOMLIGHT);
        c.ceilingLights(-4, 4, 9, 2, 8, 4, 4, Blocks.SHROOMLIGHT);

        c.loot(-5, 1, 2); c.loot(-3, 1, 7); c.loot(2, 1, 9); c.loot(5, 1, 1);
        c.loot(-5, 6, 8); c.loot(0, 6, 7); c.loot(5, 6, 8); c.loot(-2, 6, 2);
    }

    private static void buildCottage(BuildingCanvas c) {
        c.foundation(Blocks.COBBLESTONE);
        c.clear(-6, 0, 0, 6, 12, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.COBBLESTONE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.STONE_BRICKS);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.OAK_PLANKS);
        c.walls(-6, 6, 0, 6, 8, 10, Blocks.WHITE_TERRACOTTA);
        c.gableRoofZ(-6, 9, 0, 6, 10, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_PLANKS);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.doorwaySide(-6, 1, 5, 2);
        c.doorwaySide(6, 1, 5, 2);
        c.windowX(-5, 2, 0, -3, 3, Blocks.GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.GLASS_PANE);
        c.windowX(-5, 7, 0, -3, 7, Blocks.GLASS_PANE);
        c.windowX(3, 7, 0, 5, 7, Blocks.GLASS_PANE);

        c.tallCover(-4, 4, -2, 4, 1, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB);
        c.tallCover(1, 6, 2, 6, 6, Blocks.BOOKSHELF, Blocks.OAK_SLAB);
        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.OAK_STAIRS, Blocks.OAK_PLANKS, Blocks.COBBLESTONE);

        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SHROOMLIGHT);
        c.ceilingLights(-4, 4, 8, 2, 8, 4, 4, Blocks.SHROOMLIGHT);

        c.loot(-5, 1, 2); c.loot(5, 1, 1); c.loot(-3, 1, 6); c.loot(2, 1, 9);
        c.loot(-5, 6, 8); c.loot(0, 6, 8); c.loot(3, 6, 7); c.loot(-2, 6, 2);
    }

    private static void buildAdobe(BuildingCanvas c) {
        c.foundation(Blocks.SANDSTONE);
        c.clear(-6, 0, 0, 6, 10, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.SMOOTH_SANDSTONE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.SANDSTONE);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.TERRACOTTA);
        c.walls(-6, 6, 0, 6, 8, 10, Blocks.SMOOTH_SANDSTONE);
        c.box(-6, 9, 0, 6, 9, 10, Blocks.RED_SANDSTONE);
        c.parapet(-6, 10, 0, 6, 10, Blocks.SANDSTONE_WALL, true);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.ACACIA_FENCE);
        c.windowX(3, 2, 0, 5, 3, Blocks.ACACIA_FENCE);
        c.windowZ(-6, 2, 3, 7, 3, Blocks.ACACIA_FENCE);
        c.windowZ(6, 2, 3, 7, 3, Blocks.ACACIA_FENCE);

        c.bunkerCoverL(-4, 1, 4, 2, 2, Blocks.RED_SANDSTONE, Blocks.SANDSTONE_SLAB);
        c.tallCover(1, 6, 2, 6, 6, Blocks.TERRACOTTA, Blocks.SMOOTH_SANDSTONE_SLAB);
        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.SANDSTONE_STAIRS, Blocks.TERRACOTTA, Blocks.SANDSTONE);
        c.staircaseZ(-5, -4, 5, 9, 4, 1, Blocks.SANDSTONE_STAIRS, Blocks.RED_SANDSTONE, Blocks.SANDSTONE);

        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SHROOMLIGHT);
        c.ceilingLights(-2, 4, 8, 2, 8, 4, 4, Blocks.SHROOMLIGHT);

        c.loot(-5, 1, 2); c.loot(-2, 1, 5); c.loot(2, 1, 8);
        c.loot(-5, 6, 2); c.loot(2, 6, 7); c.loot(5, 6, 9);
        c.loot(-4, 10, 9); c.loot(4, 10, 3);
    }

    private static void buildArcticPod(BuildingCanvas c) {
        c.foundation(Blocks.DEEPSLATE_BRICKS);
        c.clear(-6, 0, 0, 6, 10, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.POLISHED_DIORITE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.QUARTZ_BLOCK);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.CYAN_CONCRETE);
        c.walls(-6, 6, 0, 6, 8, 10, Blocks.SNOW_BLOCK);
        c.box(-6, 9, 0, 6, 9, 10, Blocks.IRON_BLOCK);
        c.parapet(-6, 10, 0, 6, 10, Blocks.IRON_BARS, false);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.CYAN_STAINED_GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.CYAN_STAINED_GLASS_PANE);
        c.windowX(-5, 7, 0, -3, 7, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE);
        c.windowX(3, 7, 0, 5, 7, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE);

        c.tallCover(-4, 4, -2, 4, 1, Blocks.DEEPSLATE_TILES, Blocks.SMOOTH_QUARTZ_SLAB);
        c.deskUnit(0, 6, 7, Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_STAIRS, Direction.NORTH);
        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.QUARTZ_STAIRS, Blocks.CYAN_CONCRETE, Blocks.SMOOTH_QUARTZ);
        c.staircaseZ(-5, -4, 5, 9, 4, 1, Blocks.QUARTZ_STAIRS, Blocks.IRON_BLOCK, Blocks.SMOOTH_QUARTZ);

        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);
        c.ceilingLights(-2, 4, 8, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 8); c.loot(-3, 1, 5); c.loot(5, 1, 1);
        c.loot(-2, 6, 2); c.loot(1, 6, 8); c.loot(5, 6, 4);
        c.loot(-3, 10, 4); c.loot(4, 10, 8);
    }

    private static void buildWatchtower(BuildingCanvas c) {
        c.foundation(Blocks.DEEPSLATE_BRICKS);
        c.clear(-5, 0, 0, 5, 13, 10);
        c.floor(-5, 0, 0, 5, 10, Blocks.COBBLESTONE);
        c.walls(-5, 1, 0, 5, 4, 10, Blocks.STONE_BRICKS);
        c.box(-5, 5, 0, 5, 5, 10, Blocks.DEEPSLATE_TILES);
        c.walls(-5, 6, 0, 5, 10, 10, Blocks.STONE_BRICKS);
        c.box(-5, 11, 0, 5, 11, 10, Blocks.DEEPSLATE_BRICKS);
        c.parapet(-5, 12, 0, 5, 10, Blocks.STONE_BRICK_WALL, true);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-4, 2, 0, -3, 3, Blocks.IRON_BARS);
        c.windowX(3, 2, 0, 4, 3, Blocks.IRON_BARS);
        c.windowX(-3, 7, 0, 3, 8, Blocks.IRON_BARS);
        c.windowZ(-5, 7, 3, 7, 8, Blocks.IRON_BARS);
        c.windowZ(5, 7, 3, 7, 8, Blocks.IRON_BARS);

        c.bunkerCoverL(-3, 1, 4, 2, 2, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB);
        c.tallCover(-3, 7, -1, 7, 6, Blocks.DEEPSLATE_BRICKS, Blocks.STONE_BRICK_SLAB);
        c.staircaseZ(3, 4, 0, 5, 4, 1, Blocks.STONE_BRICK_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.STONE_BRICKS);
        c.staircaseZ(-4, -3, 5, 11, 3, 1, Blocks.STONE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICKS, Blocks.STONE_BRICKS);
        c.ceilingLights(-2, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);
        c.ceilingLights(-2, 2, 10, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-4, 1, 2); c.loot(-2, 1, 8); c.loot(1, 1, 2);
        c.loot(-4, 6, 2); c.loot(3, 6, 8); c.loot(0, 6, 5);
        c.loot(-4, 12, 9); c.loot(4, 12, 2);
    }

    private static void buildClinic(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-6, 0, 0, 6, 10, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.SMOOTH_QUARTZ);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.WHITE_CONCRETE);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.LIGHT_GRAY_CONCRETE);
        c.walls(-6, 6, 0, 6, 9, 10, Blocks.WHITE_CONCRETE);
        c.box(-6, 10, 0, 6, 10, 10, Blocks.SMOOTH_QUARTZ);
        c.parapet(-6, 11, 0, 6, 10, Blocks.QUARTZ_SLAB, false);
        c.set(0, 8, 0, Blocks.RED_CONCRETE);
        c.set(0, 7, 0, Blocks.RED_CONCRETE);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE);
        c.windowZ(-6, 7, 3, 7, 8, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE);

        c.bedUnit(-5, 4, -4, 5, 1, Blocks.WHITE_WOOL, Blocks.LIGHT_BLUE_WOOL);
        c.bedUnit(-5, 7, -4, 8, 1, Blocks.WHITE_WOOL, Blocks.LIGHT_BLUE_WOOL);
        c.counter(0, 5, 1, 6, 1, Blocks.SMOOTH_STONE);
        c.bedUnit(-2, 7, -1, 8, 6, Blocks.RED_WOOL, Blocks.WHITE_WOOL);
        c.deskUnit(2, 6, 7, Blocks.IRON_BLOCK, Blocks.QUARTZ_STAIRS, Direction.NORTH);

        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.QUARTZ_STAIRS, Blocks.LIGHT_GRAY_CONCRETE, Blocks.WHITE_CONCRETE);
        c.staircaseZ(-5, -4, 5, 10, 4, 1, Blocks.QUARTZ_STAIRS, Blocks.SMOOTH_QUARTZ, Blocks.WHITE_CONCRETE);
        c.ceilingLights(-3, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);
        c.ceilingLights(-4, 4, 9, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 2); c.loot(-2, 1, 8); c.loot(2, 1, 8); c.loot(5, 1, 2);
        c.loot(-2, 6, 2); c.loot(0, 6, 8); c.loot(4, 6, 8); c.loot(0, 11, 5);
    }

    private static void buildBarn(BuildingCanvas c) {
        c.foundation(Blocks.COBBLESTONE);
        c.clear(-7, 0, 0, 7, 12, 12);
        c.floor(-7, 0, 0, 7, 12, Blocks.COARSE_DIRT);
        c.walls(-7, 1, 0, 7, 4, 12, Blocks.RED_TERRACOTTA);
        c.box(-7, 5, 0, -3, 5, 12, Blocks.OAK_PLANKS);
        c.box(3, 5, 0, 7, 5, 12, Blocks.OAK_PLANKS);
        c.box(-3, 5, 8, 3, 5, 12, Blocks.OAK_PLANKS);
        c.walls(-7, 6, 0, 7, 8, 12, Blocks.OAK_PLANKS);
        c.gableRoofZ(-7, 9, 0, 7, 12, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_PLANKS);

        c.doorway(-2, 1, 0, 5);
        c.doorway(-2, 1, 12, 5);
        c.windowZ(-7, 2, 3, 9, 3, Blocks.OAK_FENCE);
        c.windowZ(7, 2, 3, 9, 3, Blocks.OAK_FENCE);
        c.windowX(-5, 7, 0, -4, 7, Blocks.OAK_FENCE);
        c.windowX(4, 7, 0, 5, 7, Blocks.OAK_FENCE);

        c.box(-5, 1, 4, -4, 2, 5, Blocks.HAY_BLOCK);
        c.box(4, 1, 7, 5, 2, 8, Blocks.HAY_BLOCK);
        c.tallCover(-2, 5, 2, 5, 1, Blocks.SPRUCE_PLANKS, Blocks.OAK_SLAB);

        c.staircaseZ(5, 6, 0, 5, 5, 1, Blocks.OAK_STAIRS, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS);
        c.ceilingLights(-5, 3, 4, 2, 10, 4, 4, Blocks.SHROOMLIGHT);
        c.ceilingLights(-5, 5, 8, 2, 10, 5, 4, Blocks.SHROOMLIGHT);

        c.loot(-6, 1, 2); c.loot(6, 1, 2); c.loot(-3, 1, 8); c.loot(3, 1, 9); c.loot(0, 1, 10);
        c.loot(-5, 6, 4); c.loot(-5, 6, 9); c.loot(4, 6, 11); c.loot(0, 6, 10);
    }

    private static void buildWorkshop(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-6, 0, 0, 6, 10, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.POLISHED_ANDESITE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.BRICKS);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.DEEPSLATE_TILES);
        c.parapet(-6, 6, 0, 6, 10, Blocks.IRON_BARS, false);

        c.doorway(-1, 1, 0, 3);
        c.doorwaySide(6, 1, 4, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.GLASS_PANE);
        c.windowZ(-6, 2, 3, 7, 3, Blocks.IRON_BARS);

        c.set(-4, 1, 5, Blocks.ANVIL);
        c.set(-4, 1, 6, Blocks.SMITHING_TABLE);
        c.tallCover(-2, 4, 1, 4, 1, Blocks.IRON_BLOCK, Blocks.SMOOTH_STONE_SLAB);
        c.tallCover(-3, 3, 2, 3, 6, Blocks.DEEPSLATE_BRICKS, Blocks.STONE_BRICK_SLAB);

        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.STONE_BRICK_STAIRS, Blocks.DEEPSLATE_TILES, Blocks.BRICKS);
        c.ceilingLights(-4, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 2); c.loot(-3, 1, 8); c.loot(1, 1, 8); c.loot(5, 1, 2);
        c.loot(-4, 6, 2); c.loot(0, 6, 7); c.loot(5, 6, 2); c.loot(3, 6, 8);
    }

    private static void buildShrineHall(BuildingCanvas c) {
        c.foundation(Blocks.STONE_BRICKS);
        c.clear(-6, 0, 0, 6, 12, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.SMOOTH_STONE);
        c.walls(-6, 1, 0, 6, 5, 10, Blocks.RED_TERRACOTTA);
        c.box(-6, 6, 0, 6, 6, 10, Blocks.DARK_OAK_PLANKS);
        c.pagodaRoof(-6, 7, 0, 6, 10, 4, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.RED_CONCRETE);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.doorwaySide(-6, 1, 4, 3);
        c.doorwaySide(6, 1, 4, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.WHITE_STAINED_GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.WHITE_STAINED_GLASS_PANE);

        c.columnGrid(-3, 3, 1, 5, 3, 7, 6, 4, Blocks.RED_CONCRETE);
        c.tallCover(-1, 5, 1, 5, 1, Blocks.CHISELED_STONE_BRICKS, Blocks.STONE_BRICK_SLAB);
        c.counter(-5, 9, -4, 9, 1, Blocks.DARK_OAK_PLANKS);
        c.counter(4, 9, 5, 9, 1, Blocks.DARK_OAK_PLANKS);
        c.ceilingLights(-3, 2, 5, 2, 8, 3, 3, Blocks.SHROOMLIGHT);

        c.loot(-5, 1, 2); c.loot(5, 1, 2); c.loot(-4, 1, 8); c.loot(2, 1, 8);
        c.loot(0, 1, 4); c.loot(-2, 1, 1); c.loot(5, 1, 8); c.loot(0, 1, 6);
    }

    private static void buildRadarShack(BuildingCanvas c) {
        c.foundation(Blocks.DEEPSLATE_TILES);
        c.clear(-6, 0, 0, 6, 13, 10);
        c.floor(-6, 0, 0, 6, 10, Blocks.GRAY_CONCRETE);
        c.walls(-6, 1, 0, 6, 4, 10, Blocks.LIGHT_GRAY_CONCRETE);
        c.box(-6, 5, 0, 6, 5, 10, Blocks.IRON_BLOCK);
        c.parapet(-6, 6, 0, 6, 10, Blocks.IRON_BARS, false);
        // 屋頂雷達碟塔
        c.pillar(0, 6, 9, 7, Blocks.IRON_BLOCK);
        c.box(-2, 10, 6, 2, 10, 8, Blocks.WHITE_CONCRETE);
        c.box(-1, 11, 7, 1, 12, 7, Blocks.IRON_BARS);

        c.doorway(-1, 1, 0, 3);
        c.doorway(-1, 1, 10, 3);
        c.windowX(-5, 2, 0, -3, 3, Blocks.CYAN_STAINED_GLASS_PANE);
        c.windowX(3, 2, 0, 5, 3, Blocks.CYAN_STAINED_GLASS_PANE);

        c.serverRack(-4, 1, 5, 3, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.OBSERVER);
        c.serverRack(-4, 1, 7, 3, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.OBSERVER);
        c.tallCover(1, 5, 2, 5, 1, Blocks.CYAN_CONCRETE, Blocks.SMOOTH_STONE_SLAB);
        c.bunkerCoverL(-4, 6, 3, 2, 2, Blocks.IRON_BLOCK, Blocks.SMOOTH_STONE_SLAB);

        c.staircaseZ(4, 5, 0, 5, 4, 1, Blocks.STONE_BRICK_STAIRS, Blocks.IRON_BLOCK, Blocks.DEEPSLATE_TILES);
        c.ceilingLights(-3, 2, 4, 2, 8, 4, 4, Blocks.SEA_LANTERN);

        c.loot(-5, 1, 2); c.loot(-2, 1, 8); c.loot(2, 1, 7); c.loot(5, 1, 1);
        c.loot(-4, 6, 2); c.loot(-3, 6, 7); c.loot(3, 6, 3); c.loot(1, 6, 8);
    }

    // ── 第三層：野外戰術微據點（8 種，露天掩體＋3 個掩體旁物資點）────────────────

    private static void buildCheckpoint(BuildingCanvas c, RegionBiome biome) {
        Block wall = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SANDSTONE : Blocks.DEEPSLATE_BRICKS;
        Block slab = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SMOOTH_SANDSTONE_SLAB : Blocks.STONE_BRICK_SLAB;
        Block ground = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SMOOTH_SANDSTONE : Blocks.GRAVEL;

        c.floor(-5, 0, -5, 5, 5, ground);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.bunkerCoverL(-4, 1, -4, 3, 2, wall, slab);
        c.bunkerCoverL(4, 1, 4, -3, -2, wall, slab);
        c.parkedCar(-2, 1, 1, Blocks.GREEN_CONCRETE, true);
        c.pillar(4, 1, 4, -4, Blocks.IRON_BARS);
        c.set(4, 5, -4, Blocks.SEA_LANTERN);

        c.loot(-3, 1, -3);
        c.loot(3, 1, 3);
        c.loot(0, 1, 1);
    }

    private static void buildFieldCamp(BuildingCanvas c, RegionBiome biome) {
        Block ground = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SANDSTONE : (biome == RegionBiome.ARCTIC_SNOW ? Blocks.SNOW_BLOCK : Blocks.COARSE_DIRT);
        Block tentA = (biome == RegionBiome.ARCTIC_SNOW) ? Blocks.WHITE_WOOL : Blocks.GREEN_WOOL;
        Block tentB = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON) ? Blocks.ORANGE_WOOL : Blocks.BROWN_WOOL;

        c.floor(-5, 0, -5, 5, 5, ground);
        c.clear(-5, 1, -5, 5, 6, 5);
        for (int z = -4; z <= -1; z++) {
            c.box(-4, 1, z, -4, 2, z, tentA);
            c.box(-1, 1, z, -1, 2, z, tentA);
            c.box(-4, 3, z, -1, 3, z, tentA);
        }
        for (int z = 1; z <= 4; z++) {
            c.box(1, 1, z, 1, 2, z, tentB);
            c.box(4, 1, z, 4, 2, z, tentB);
            c.box(1, 3, z, 4, 3, z, tentB);
        }
        c.tallCover(1, -3, 3, -3, 1, Blocks.OAK_LOG, Blocks.OAK_SLAB);
        c.set(0, 1, 0, Blocks.CAMPFIRE);
        c.pillar(-4, 1, 4, 4, Blocks.OAK_FENCE);
        c.set(-4, 5, 4, Blocks.SHROOMLIGHT);

        c.loot(-3, 1, -2);
        c.loot(2, 1, 3);
        c.loot(2, 1, -2);
    }

    private static void buildContainerYard(BuildingCanvas c, RegionBiome biome) {
        c.floor(-5, 0, -5, 5, 5, Blocks.POLISHED_ANDESITE);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.box(-5, 1, -3, -2, 3, 2, Blocks.BLUE_CONCRETE);
        c.clear(-4, 1, -3, -3, 2, 2);
        c.box(2, 1, -2, 5, 3, 3, Blocks.ORANGE_CONCRETE);
        c.clear(3, 1, -2, 4, 2, 3);
        c.ladder(1, 1, 3, 0, Direction.WEST);
        c.bunkerCoverL(0, 1, 4, 2, -1, Blocks.DEEPSLATE_BRICKS, Blocks.SMOOTH_STONE_SLAB);

        c.loot(-3, 1, 0);
        c.loot(3, 1, 1);
        c.loot(3, 4, 0);
    }

    private static void buildRuinWalls(BuildingCanvas c, RegionBiome biome) {
        Block stone = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SANDSTONE : Blocks.MOSSY_STONE_BRICKS;
        Block slab = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SANDSTONE_SLAB : Blocks.STONE_BRICK_SLAB;
        Block ground = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SMOOTH_SANDSTONE : Blocks.MOSS_BLOCK;

        c.floor(-5, 0, -5, 5, 5, ground);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.bunkerCoverL(-4, 1, -4, 4, 3, stone, slab);
        c.bunkerCoverL(4, 1, 4, -4, -3, stone, slab);
        c.pillar(-4, 1, 4, -4, stone);
        c.pillar(4, 1, 4, 4, stone);
        c.tallCover(-1, 0, 1, 0, 1, stone, slab);
        c.set(-4, 5, -4, Blocks.SHROOMLIGHT);

        c.loot(-3, 1, -3);
        c.loot(3, 1, 3);
        c.loot(0, 1, 1);
    }

    private static void buildCrashedConvoy(BuildingCanvas c, RegionBiome biome) {
        Block ground = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SAND : Blocks.GRAVEL;
        c.floor(-5, 0, -5, 5, 5, ground);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.parkedCar(-2, 1, -1, Blocks.TERRACOTTA, false);
        c.parkedCar(2, 1, 2, Blocks.YELLOW_CONCRETE, true);
        c.tallCover(-4, 3, -1, 3, 1, Blocks.DEEPSLATE_BRICKS, Blocks.STONE_BRICK_SLAB);

        c.loot(-2, 1, 1);
        c.loot(0, 1, 2);
        c.loot(-3, 1, -3);
    }

    private static void buildWaterTower(BuildingCanvas c, RegionBiome biome) {
        c.floor(-5, 0, -5, 5, 5, Blocks.GRAVEL);
        c.clear(-5, 1, -5, 5, 10, 5);
        c.cornerPillars(-2, 1, -2, 2, 5, 2, Blocks.IRON_BARS);
        c.box(-3, 6, -3, 3, 6, 3, Blocks.POLISHED_ANDESITE);
        c.walls(-3, 7, -3, 3, 9, 3, Blocks.LIGHT_GRAY_CONCRETE);
        c.box(-3, 9, -3, 3, 9, 3, Blocks.DEEPSLATE_TILES);
        c.ladder(0, 1, 6, -2, Direction.SOUTH);
        c.bunkerCoverL(-4, 1, 4, 2, -2, Blocks.COBBLESTONE, Blocks.STONE_SLAB);

        c.loot(0, 1, 0);
        c.loot(-3, 1, 3);
        c.loot(3, 1, -3);
    }

    private static void buildTrenchPost(BuildingCanvas c, RegionBiome biome) {
        Block wall = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.CUT_SANDSTONE : Blocks.STONE_BRICKS;
        Block slab = (biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON)
            ? Blocks.SMOOTH_SANDSTONE_SLAB : Blocks.SMOOTH_STONE_SLAB;
        c.floor(-5, 0, -5, 5, 5, Blocks.COARSE_DIRT);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.tallCover(-4, -3, 4, -3, 1, wall, slab);
        c.tallCover(-4, 3, 4, 3, 1, wall, slab);
        c.box(-1, 1, -1, 1, 2, 1, Blocks.OAK_PLANKS);
        c.box(-1, 1, 0, 1, 1, 0, Blocks.AIR);

        c.loot(-3, 1, -2);
        c.loot(3, 1, 2);
        c.loot(2, 1, 0);
    }

    private static void buildLumberCamp(BuildingCanvas c, RegionBiome biome) {
        Block log = (biome == RegionBiome.ARCTIC_SNOW) ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG;
        Block plank = (biome == RegionBiome.ARCTIC_SNOW) ? Blocks.SPRUCE_PLANKS : Blocks.OAK_PLANKS;
        c.floor(-5, 0, -5, 5, 5, Blocks.COARSE_DIRT);
        c.clear(-5, 1, -5, 5, 6, 5);
        c.box(-4, 1, -4, -1, 2, -3, log);
        c.box(1, 1, 2, 4, 1, 4, log);
        c.tallCover(-4, 2, -2, 2, 1, plank, Blocks.OAK_SLAB);
        c.set(0, 1, -1, Blocks.CAMPFIRE);
        c.pillar(3, 1, 4, -3, Blocks.OAK_FENCE);
        c.set(3, 5, -3, Blocks.SHROOMLIGHT);

        c.loot(-2, 1, -2);
        c.loot(2, 1, 1);
        c.loot(-3, 1, 3);
    }
}
