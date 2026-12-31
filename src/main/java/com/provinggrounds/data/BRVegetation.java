package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import com.provinggrounds.data.BRMapPresets.Theme;
import java.util.ArrayList;
import java.util.List;

/**
 * 大逃殺地圖的野外植被（純函式，只看 Plan 與種子，不碰 Minecraft 方塊，方便單元測試）。
 * <p>
 * 樹用 5 格一格的抖動格點（相鄰樹幹至少隔 3 格，AI 與玩家永遠有路），生成機率由三層不同尺度的雜訊決定，
 * 所以林地大小不一、中間留有空地；小型植物（草、蕨、花、甘蔗、仙人掌）逐格決定。
 * 城區、小房區、微據點、祭壇、道路、掩體周圍與水裡一律不種。
 * 要改植被的規則只改這裡；方塊對照在 {@link #cells}，由 BRMapGenerator 寫進區塊。
 */
final class BRVegetation {
    private BRVegetation() {}

    /** 植物種類。 */
    enum Kind { OAK, BIRCH, SPRUCE, DARK_OAK, CHERRY, ACACIA, SNAG, CACTUS, BUSH, DEAD_BUSH, GRASS, FERN, FLOWER, CANE,
        FIELD, CAMP, RUIN, BOULDER, FALLEN_LOG, CHARRED, GINKGO }

    /** 放在方塊上的材質（對照在 BRMapGenerator）。 */
    enum Mat {
        OAK_LOG, BIRCH_LOG, SPRUCE_LOG, DARK_OAK_LOG, CHERRY_LOG, ACACIA_LOG,
        OAK_LEAF, BIRCH_LEAF, SPRUCE_LEAF, DARK_OAK_LEAF, CHERRY_LEAF, ACACIA_LEAF,
        CACTUS, DEAD_BUSH, GRASS, FERN, SUGAR_CANE,
        POPPY, DANDELION, CORNFLOWER, AZURE_BLUET, OXEYE_DAISY, ALLIUM, PINK_TULIP,
        FARMLAND, DIRT_PATH, COARSE_DIRT, WHEAT, CARROTS, POTATOES, BEETROOTS, OAK_FENCE, CARVED_PUMPKIN, COAL_BLOCK,
        COBBLESTONE, STONE, ANDESITE, MOSSY_COBBLESTONE, SANDSTONE, CUT_SANDSTONE, RED_SANDSTONE, TERRACOTTA,
        STONE_BRICKS, MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS,
        OAK_LOG_X, OAK_LOG_Z, SPRUCE_LOG_X, SPRUCE_LOG_Z, BIRCH_LOG_X, BIRCH_LOG_Z, ACACIA_LOG_X, ACACIA_LOG_Z,
        WOOL_RED, WOOL_GREEN, WOOL_GRAY, WOOL_BROWN,
        GINKGO_LEAF, YAMABUKI, WATER
    }

    /** 農作物（必須種在耕地上）。 */
    static boolean isCrop(Mat m) {
        return m == Mat.WHEAT || m == Mat.CARROTS || m == Mat.POTATOES || m == Mat.BEETROOTS;
    }

    /** 一株植物：x、z 是樹幹／植株位置，y 是地面高度（方塊從 y+1 開始），h 是高度，var 是外觀變化。 */
    record Plant(int x, int z, int y, Kind kind, int h, int var, int rx, int rz, List<Cell> extra) {
        Plant(int x, int z, int y, Kind kind, int h, int var) {
            this(x, z, y, kind, h, var, 0, 0, null);
        }
    }

    /** 植物的一個方塊，座標是世界座標。data：低 4 位是柵欄連接（1 北、2 東、4 南、8 西），GROUND 表示取代地表方塊。 */
    record Cell(int x, int y, int z, Mat mat, int data) {
        Cell(int x, int y, int z, Mat mat) {
            this(x, y, z, mat, 0);
        }
    }

    /** Cell.data 旗標：這個方塊是取代地表（農田、小路、營地地面），只能蓋在泥土、沙、雪上。 */
    static final int GROUND = 16;

    /** 地面種類：決定能長什麼。 */
    enum Surf { NONE, GRASS, SAND, SNOW, DRY }

    /** 樹冠最大半徑，找影響某範圍的樹時要多看這麼遠。 */
    static final int CANOPY = 3;
    /** FLOWER 的 h 用這個值代表山吹花。 */
    private static final int YAMABUKI_FLOWER = 100;
    private static final int TREE_CELL = 5;
    private static final int SITE_CELL = 26;
    /** 小場景最大半徑，找影響某範圍的場景時要多看這麼遠。 */
    static final int SITE_REACH = 14;

    // ── 區域限制：這個區塊附近有哪些東西不能種 ─────────────────────────────

    /** 某個範圍內不能種植物的地方（從 Plan 預先挑出，查詢才夠快）。 */
    static final class Region {
        private final List<int[]> boxes = new ArrayList<>(); // minX,maxX,minZ,maxZ
        private final List<int[]> roads = new ArrayList<>(); // x0,z0,x1,z1,距離上限（含半寬）
        private final Plan plan;
        private final java.util.HashMap<Long, Integer> ys = new java.util.HashMap<>();
        private final int bMinX, bMaxX, bMinZ, bMaxZ;
        private List<Plant> sites;

        Region(Plan plan, int minX, int maxX, int minZ, int maxZ) {
            this.plan = plan;
            this.bMinX = minX;
            this.bMaxX = maxX;
            this.bMinZ = minZ;
            this.bMaxZ = maxZ;
            int m = 14;
            int ax = minX - m, bx = maxX + m, az = minZ - m, bz = maxZ + m;
            for (var d : plan.districts) add(ax, bx, az, bz, d.minX() - 9, d.maxX() + 9, d.minZ() - 9, d.maxZ() + 9);
            for (var c : plan.compounds) add(ax, bx, az, bz, c.minX() - 6, c.maxX() + 6, c.minZ() - 6, c.maxZ() + 6);
            for (var b : plan.buildings) add(ax, bx, az, bz, b.minX() - 4, b.maxX() + 4, b.minZ() - 4, b.maxZ() + 4);
            for (var s : plan.smallBuildings) add(ax, bx, az, bz, s.minX() - 4, s.maxX() + 4, s.minZ() - 4, s.maxZ() + 4);
            for (var m2 : plan.microPois) add(ax, bx, az, bz, m2.x() - m2.halfX() - 9, m2.x() + m2.halfX() + 9, m2.z() - m2.halfZ() - 9, m2.z() + m2.halfZ() + 9);
            for (var a : plan.altars) add(ax, bx, az, bz, a.getX() - 10, a.getX() + 10, a.getZ() - 10, a.getZ() + 10);
            for (var c : plan.covers) {
                int r = com.provinggrounds.admin.build.WildCovers.byId(c.kind()).radius + 3;
                add(ax, bx, az, bz, c.x() - r, c.x() + r, c.z() - r, c.z() + r);
            }
            for (var r : plan.roads) {
                int pad = r.halfWidth() + 3;
                if (Math.max(r.x0(), r.x1()) + pad < ax || Math.min(r.x0(), r.x1()) - pad > bx
                    || Math.max(r.z0(), r.z1()) + pad < az || Math.min(r.z0(), r.z1()) - pad > bz) continue;
                roads.add(new int[] { r.x0(), r.z0(), r.x1(), r.z1(), pad });
            }
        }

        private void add(int ax, int bx, int az, int bz, int minX, int maxX, int minZ, int maxZ) {
            if (maxX < ax || minX > bx || maxZ < az || minZ > bz) return;
            boxes.add(new int[] { minX, maxX, minZ, maxZ });
        }

        boolean blocked(int x, int z) {
            for (int[] b : boxes) if (x >= b[0] && x <= b[1] && z >= b[2] && z <= b[3]) return true;
            for (int[] r : roads) {
                if (segDist(x + 0.5, z + 0.5, r[0] + 0.5, r[1] + 0.5, r[2] + 0.5, r[3] + 0.5) <= r[4]) return true;
            }
            return false;
        }

        Plan plan() { return plan; }

        /** 範圍內（含向外 14 格）所有野外小場景，第一次用到才算。 */
        List<Plant> sites() {
            if (sites == null) {
                sites = new ArrayList<>();
                int g0 = Math.floorDiv(bMinX - SITE_REACH, SITE_CELL), g1 = Math.floorDiv(bMaxX + SITE_REACH, SITE_CELL);
                int h0 = Math.floorDiv(bMinZ - SITE_REACH, SITE_CELL), h1 = Math.floorDiv(bMaxZ + SITE_REACH, SITE_CELL);
                for (int gx = g0; gx <= g1; gx++) {
                    for (int gz = h0; gz <= h1; gz++) {
                        Plant s = siteAt(this, gx, gz);
                        if (s != null) sites.add(s);
                    }
                }
            }
            return sites;
        }

        /** 是不是在某個野外小場景的範圍裡（含 1 格外框），樹與草不長進去。 */
        boolean inSite(int x, int z) {
            for (Plant s : sites()) {
                if (Math.abs(x - s.x()) <= s.rx() + 1 && Math.abs(z - s.z()) <= s.rz() + 1) return true;
            }
            return false;
        }

        /** 地面高度（同一範圍內反覆查很多次，所以記下來）。 */
        int sy(int x, int z) {
            return ys.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), k -> plan.surfaceY(x, z));
        }
    }

    private static double segDist(double px, double pz, double x0, double z0, double x1, double z1) {
        double dx = x1 - x0, dz = z1 - z0;
        double len2 = dx * dx + dz * dz;
        double t = len2 <= 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((px - x0) * dx + (pz - z0) * dz) / len2));
        return Math.hypot(px - (x0 + dx * t), pz - (z0 + dz * t));
    }

    // ── 地面與林地密度 ─────────────────────────────────────────────────

    /** 這格自然地面能長什麼（不含建築、道路等排除，那些由 Region 處理）。 */
    static Surf surfaceOf(Region reg, int x, int z) {
        return surfaceOf(reg, x, z, true);
    }

    /** strict 為 false 時不算「零星露岩」（落差 1 格的 12% 隨機岩石），場景取樣用，因為那種岩石不影響整體平坦。 */
    static Surf surfaceOf(Region reg, int x, int z, boolean strict) {
        Plan plan = reg.plan();
        Preset p = plan.preset;
        if (Math.hypot(x - plan.centerX, z - plan.centerZ) > p.radius() - 6) return Surf.NONE;
        if (p.theme() == Theme.NEON) return Surf.NONE;
        // 山吹城：岩壁、河谷、山道與城牆旁不種（樹不能變成翻牆的踏腳石），城內也不種
        if (p.theme() == Theme.GORGE && (CastleGorge.barrierDist(p, x - plan.centerX, z - plan.centerZ) < 7.0
            || CastleGorge.region(p, x - plan.centerX, z - plan.centerZ) == CastleGorge.CASTLE)) return Surf.NONE;
        if (p.theme() == Theme.WASTELAND && BRWasteland.puddle(p, x - plan.centerX, z - plan.centerZ)) return Surf.NONE;
        if (p.theme() == Theme.DESERT && BRQuicksand.patch(p, x - plan.centerX, z - plan.centerZ)) return Surf.NONE; // 流沙上不長東西
        int sy = reg.sy(x, z);
        if (sy <= p.waterLevel() + 1 || plan.waterTop(x, z) != Plan.NO_WATER) return Surf.NONE;
        // 崖壁與陡坡露出岩石（規則同 BRMapGenerator.columnSpec 的岩壁），不種東西
        int d1 = Math.max(Math.max(Math.abs(reg.sy(x + 1, z) - sy), Math.abs(reg.sy(x - 1, z) - sy)),
            Math.max(Math.abs(reg.sy(x, z + 1) - sy), Math.abs(reg.sy(x, z - 1) - sy)));
        if (d1 >= 2 || strict && d1 == 1 && BRMapPresets.hash01(x, z, p.seed() ^ 0x5C1L) < 0.12) return Surf.NONE;
        if (plan.rawY(x, z) < sy) return Surf.NONE; // 擋水用的礫石墩
        RegionBiome b = plan.biomeAtWorld(x, z);
        return switch (b) {
            case DESERT_SAND -> Surf.SAND;
            case RED_CANYON -> sy >= 77 ? Surf.DRY : Surf.SAND;
            case ARCTIC_SNOW -> sy >= 81 ? Surf.NONE : Surf.SNOW;
            case ASH_WASTE, SCORCHED_RUINS -> Surf.DRY; // 焦土：只有枯灌木與焦黑枯木
            default -> Surf.GRASS;
        };
    }

    /** 比周圍平緩才種樹：四方向 2 格外的高度差都不超過 3。 */
    static boolean gentle(Region reg, int x, int z, int sy) {
        return Math.abs(reg.sy(x + 2, z) - sy) <= 3 && Math.abs(reg.sy(x - 2, z) - sy) <= 3
            && Math.abs(reg.sy(x, z + 2) - sy) <= 3 && Math.abs(reg.sy(x, z - 2) - sy) <= 3;
    }

    private static double n(Preset p, double x, double z, double size, long salt) {
        return BRMapPresets.noise2D(x / size, z / size, p.seed() ^ salt);
    }

    /** 林地值 0～1 左右：三種尺度疊起來，林子大小不一；水邊（moist）加成。 */
    static double forest(Preset p, int x, int z, boolean moist) {
        double f = 0.5 * n(p, x, z, 120, 0xF01L) + 0.3 * n(p, x, z, 50, 0xF02L) + 0.2 * n(p, x, z, 20, 0xF03L);
        return moist ? f + 0.12 : f;
    }

    /** 林地門檻：越低林子越多。 */
    static double threshold(Theme t) {
        return switch (t) {
            case HARBOR -> 0.48;
            case DESERT -> 0.60;
            case ARCTIC -> 0.47;
            case IMPERIAL -> 0.43;
            case CONTINENT -> 0.41;
            case NEON -> 99.0; // 霓虹深城：沒有林地
            case WASTELAND -> 0.62;
            case GORGE -> 0.42;
        };
    }

    private static boolean moist(Plan plan, int x, int z) {
        return plan.wetNear(x, z, 10) || plan.wetNear(x, z, 5);
    }

    // ── 樹 ───────────────────────────────────────────────────────────

    /** 找某個格子裡的樹（沒有就 null）。 */
    static Plant treeAt(Region reg, int gx, int gz) {
        Plan plan = reg.plan();
        Preset p = plan.preset;
        long seed = p.seed();
        int x = gx * TREE_CELL + 1 + (int) (BRMapPresets.hash01(gx, gz, seed ^ 0x7E1L) * 3);
        int z = gz * TREE_CELL + 1 + (int) (BRMapPresets.hash01(gx, gz, seed ^ 0x7E2L) * 3);
        double f0 = forest(p, x, z, false);
        if (f0 + 0.12 < threshold(p.theme())) return null; // 連水邊加成都不夠，便宜地先擋掉
        Surf surf = surfaceOf(reg, x, z);
        if (surf == Surf.NONE || surf == Surf.DRY && p.theme() != Theme.WASTELAND) return null;
        boolean moist = moist(plan, x, z);
        // 沙漠只有水邊才有樹（綠洲），其餘地方的沙地見 smallAt 的仙人掌
        if (surf == Surf.SAND && !moist) return null;
        double f = moist ? f0 + 0.12 : f0;
        double chance = Math.max(0.0, Math.min(1.0, (f - threshold(p.theme())) / 0.16)) * 0.85;
        if (BRMapPresets.hash01(gx, gz, seed ^ 0x7E3L) >= chance) return null;
        if (reg.blocked(x, z) || reg.inSite(x, z)) return null;
        int sy = reg.sy(x, z);
        if (!gentle(reg, x, z, sy)) return null;

        double mix = n(p, x, z, 55, 0x517L);
        double r = BRMapPresets.hash01(gx, gz, seed ^ 0x7E4L);
        RegionBiome biome = plan.biomeAtWorld(x, z);
        Kind kind;
        if (surf == Surf.SNOW) kind = r < 0.8 ? Kind.SPRUCE : Kind.SNAG;
        else if (surf == Surf.SAND) kind = Kind.ACACIA;
        else kind = switch (p.theme()) {
            case HARBOR -> mix < 0.55 ? Kind.OAK : mix < 0.85 ? Kind.BIRCH : Kind.OAK;
            case IMPERIAL -> biome == RegionBiome.SAKURA_HIGHLAND
                ? (mix < 0.7 ? Kind.CHERRY : mix < 0.85 ? Kind.OAK : Kind.SPRUCE)
                : (mix < 0.4 ? Kind.OAK : mix < 0.7 ? Kind.BIRCH : Kind.SPRUCE);
            case CONTINENT -> sy >= 82 ? Kind.SPRUCE
                : mix < 0.32 ? Kind.OAK : mix < 0.55 ? Kind.BIRCH : mix < 0.78 ? (moist ? Kind.DARK_OAK : Kind.OAK) : Kind.SPRUCE;
            case DESERT -> Kind.ACACIA;
            case ARCTIC -> Kind.SPRUCE;
            case NEON -> Kind.SNAG;
            case WASTELAND -> Kind.CHARRED; // 焦黑枯木
            case GORGE -> mix < 0.72 ? Kind.GINKGO : mix < 0.88 ? Kind.SPRUCE : Kind.OAK; // 金黃銀杏為主
        };
        int h = switch (kind) {
            case SPRUCE -> 6 + (int) (r * 4);
            case BIRCH, GINKGO -> 5 + (int) (r * 3);
            case SNAG, CHARRED -> 2 + (int) (r * 3);
            case ACACIA -> 4 + (int) (r * 2);
            case DARK_OAK, CHERRY -> 4 + (int) (r * 2);
            default -> 4 + (int) (r * 3);
        };
        return new Plant(x, z, sy, kind, h, (int) (r * 1000));
    }

    /** 範圍內（含向外 CANOPY 格，因為樹冠會伸進來）所有樹。 */
    static List<Plant> trees(Region reg, int minX, int maxX, int minZ, int maxZ) {
        List<Plant> out = new ArrayList<>();
        int g0 = Math.floorDiv(minX - CANOPY, TREE_CELL), g1 = Math.floorDiv(maxX + CANOPY, TREE_CELL);
        int h0 = Math.floorDiv(minZ - CANOPY, TREE_CELL), h1 = Math.floorDiv(maxZ + CANOPY, TREE_CELL);
        for (int gx = g0; gx <= g1; gx++) {
            for (int gz = h0; gz <= h1; gz++) {
                Plant t = treeAt(reg, gx, gz);
                if (t != null) out.add(t);
            }
        }
        return out;
    }

    private static boolean isTrunk(Region reg, int x, int z) {
        Plant t = treeAt(reg, Math.floorDiv(x, TREE_CELL), Math.floorDiv(z, TREE_CELL));
        return t != null && t.x() == x && t.z() == z;
    }

    // ── 小型植物（逐格）─────────────────────────────────────────────────

    /** 這一格的小型植物，沒有就 null。灌木只長在林緣。 */
    static Plant smallAt(Region reg, int x, int z) {
        Plan plan = reg.plan();
        Preset p = plan.preset;
        long seed = p.seed();
        double u = BRMapPresets.hash01(x, z, seed ^ 0x61L);
        if (u > 0.30) return null; // 絕大多數格子什麼都不長，先便宜地擋掉
        if (reg.blocked(x, z) || reg.inSite(x, z)) return null;
        Surf surf = surfaceOf(reg, x, z);
        if (surf == Surf.NONE || surf == Surf.SNOW) return null;
        int sy = reg.sy(x, z);
        double v = BRMapPresets.hash01(x, z, seed ^ 0x62L);

        // 水邊的蘆葦：旁邊有河湖水（水面不低於這格地面）
        if (surf != Surf.DRY && bank(plan, x, z, sy)) {
            if (v < 0.3) return plant(x, z, sy, Kind.CANE, 1 + (int) (u * 10) % 3, v);
            return null;
        }
        if (surf == Surf.SAND) {
            if (u < 0.012 && cactusOk(reg, x, z)) return plant(x, z, sy, Kind.CACTUS, 1 + (int) (v * 3), v);
            if (u < 0.03) return plant(x, z, sy, Kind.DEAD_BUSH, 1, v);
            return null;
        }
        if (surf == Surf.DRY) return u < 0.02 ? plant(x, z, sy, Kind.DEAD_BUSH, 1, v) : null;
        // 草地：灌木在林緣，花成叢，草與蕨散布
        double f = forest(p, x, z, false);
        double thr = threshold(p.theme());
        if (Math.abs(f - thr) < 0.05 && u < 0.05 && !isTrunk(reg, x, z)) return plant(x, z, sy, Kind.BUSH, 2, v);
        double flowerField = n(p, x, z, 16, 0x62FL);
        if (p.theme() == Theme.GORGE) {
            if (flowerField > 0.52 && v < 0.6) return plant(x, z, sy, Kind.FLOWER, YAMABUKI_FLOWER, v);
        } else if (flowerField > 0.68 && v < 0.35) return plant(x, z, sy, Kind.FLOWER, (int) (n(p, x, z, 45, 0x630L) * 7), v);
        double grassField = n(p, x, z, 28, 0x631L);
        if (u < 0.05 + 0.20 * grassField) {
            if (isTrunk(reg, x, z)) return null;
            return plant(x, z, sy, f > thr + 0.1 && v < 0.35 ? Kind.FERN : Kind.GRASS, 1, v);
        }
        return null;
    }

    private static Plant plant(int x, int z, int y, Kind kind, int h, double v) {
        return new Plant(x, z, y, kind, h, (int) (v * 1000));
    }

    /** 仙人掌四周不能有別的方塊（掉落或被擠壞），所以只在四鄰也是空地的格子放。 */
    private static boolean cactusOk(Region reg, int x, int z) {
        return !isTrunk(reg, x + 1, z) && !isTrunk(reg, x - 1, z) && !isTrunk(reg, x, z + 1) && !isTrunk(reg, x, z - 1);
    }

    private static boolean bank(Plan plan, int x, int z, int sy) {
        return waterNext(plan, x + 1, z, sy) || waterNext(plan, x - 1, z, sy) || waterNext(plan, x, z + 1, sy) || waterNext(plan, x, z - 1, sy);
    }

    private static boolean waterNext(Plan plan, int x, int z, int sy) {
        int top = plan.waterTop(x, z);
        return top != Plan.NO_WATER && top >= sy && plan.inlandWater(x, z);
    }

    // ── 方塊 ─────────────────────────────────────────────────────────

    /** 一株植物的所有方塊（世界座標，不含地面）。 */
    static List<Cell> cells(Plant pl) {
        if (pl.extra() != null) return pl.extra();
        List<Cell> out = new ArrayList<>();
        int x = pl.x(), z = pl.z(), g = pl.y(), h = pl.h();
        switch (pl.kind()) {
            case OAK -> roundTree(out, pl, Mat.OAK_LOG, Mat.OAK_LEAF);
            case BIRCH -> roundTree(out, pl, Mat.BIRCH_LOG, Mat.BIRCH_LEAF);
            case GINKGO -> roundTree(out, pl, Mat.OAK_LOG, Mat.GINKGO_LEAF);
            case SPRUCE -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.SPRUCE_LOG));
                int[] radii = { 0, 1, 2, 1, 2, 3, 2, 3, 3 };
                for (int d = 0; d <= h - 2; d++) {
                    int r = radii[Math.min(d, radii.length - 1)];
                    disc(out, x, g + h + 1 - d, z, r, 0.3, Mat.SPRUCE_LEAF, true);
                }
            }
            case DARK_OAK -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.DARK_OAK_LOG));
                disc(out, x, g + h, z, 2, 0.4, Mat.DARK_OAK_LEAF, true);
                disc(out, x, g + h + 1, z, 3, 0.2, Mat.DARK_OAK_LEAF, true);
                disc(out, x, g + h + 2, z, 2, 0.3, Mat.DARK_OAK_LEAF, true);
            }
            case CHERRY -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.CHERRY_LOG));
                disc(out, x, g + h - 1, z, 2, 0.3, Mat.CHERRY_LEAF, true);
                disc(out, x, g + h, z, 3, 0.0, Mat.CHERRY_LEAF, true);
                disc(out, x, g + h + 1, z, 2, 0.3, Mat.CHERRY_LEAF, true);
            }
            case ACACIA -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.ACACIA_LOG));
                disc(out, x, g + h, z, 2, 0.5, Mat.ACACIA_LEAF, true);
                disc(out, x, g + h + 1, z, 1, 0.3, Mat.ACACIA_LEAF, true);
            }
            case SNAG -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.SPRUCE_LOG));
                if (h >= 3) out.add(new Cell(x + (pl.var() % 2 == 0 ? 1 : -1), g + h - 1, z, Mat.SPRUCE_LOG));
            }
            case CHARRED -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.DARK_OAK_LOG));
                if (h >= 3) out.add(new Cell(x + (pl.var() % 2 == 0 ? 1 : -1), g + h - 1, z, Mat.DARK_OAK_LOG));
            }
            case CACTUS -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.CACTUS));
            }
            case CANE -> {
                for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, Mat.SUGAR_CANE));
            }
            case BUSH -> {
                out.add(new Cell(x, g + 1, z, Mat.OAK_LEAF));
                out.add(new Cell(x, g + 2, z, Mat.OAK_LEAF));
                int dx = pl.var() % 4 < 2 ? (pl.var() % 2 == 0 ? 1 : -1) : 0;
                int dz = dx == 0 ? (pl.var() % 2 == 0 ? 1 : -1) : 0;
                out.add(new Cell(x + dx, g + 1, z + dz, Mat.OAK_LEAF));
            }
            case FIELD, CAMP, RUIN, BOULDER, FALLEN_LOG -> { }
            case DEAD_BUSH -> out.add(new Cell(x, g + 1, z, Mat.DEAD_BUSH));
            case GRASS -> out.add(new Cell(x, g + 1, z, Mat.GRASS));
            case FERN -> out.add(new Cell(x, g + 1, z, Mat.FERN));
            case FLOWER -> {
                Mat[] flowers = { Mat.POPPY, Mat.DANDELION, Mat.CORNFLOWER, Mat.AZURE_BLUET, Mat.OXEYE_DAISY, Mat.ALLIUM, Mat.PINK_TULIP };
                out.add(new Cell(x, g + 1, z, pl.h() == YAMABUKI_FLOWER ? Mat.YAMABUKI : flowers[Math.floorMod(pl.h(), flowers.length)]));
            }
        }
        return out;
    }

    private static void roundTree(List<Cell> out, Plant pl, Mat log, Mat leaf) {
        int x = pl.x(), z = pl.z(), g = pl.y(), h = pl.h();
        for (int y = 1; y <= h; y++) out.add(new Cell(x, g + y, z, log));
        disc(out, x, g + h - 1, z, 2, 0.5, leaf, true);
        disc(out, x, g + h, z, 2, 0.4, leaf, true);
        disc(out, x, g + h + 1, z, 1, 0.3, leaf, false);
        out.add(new Cell(x, g + h + 2, z, leaf));
    }

    /** 以 (cx, cz) 為中心的圓盤；樹幹那一格在樹幹範圍內由 log 覆蓋所以不放葉。 */
    private static void disc(List<Cell> out, int cx, int y, int cz, int r, double slack, Mat leaf, boolean skipTrunk) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (skipTrunk && dx == 0 && dz == 0 && r > 0) continue;
                if (Math.hypot(dx, dz) > r + slack) continue;
                if (Math.abs(dx) == r && Math.abs(dz) == r && r >= 2) continue; // 去掉四角，圓一點
                out.add(new Cell(cx + dx, y, cz + dz, leaf));
            }
        }
    }

    /** 整個矩形範圍的小型植物，只回傳錨點在範圍內者。 */
    static List<Plant> smalls(Region reg, int minX, int maxX, int minZ, int maxZ) {
        List<Plant> out = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Plant s = smallAt(reg, x, z);
                if (s != null) out.add(s);
            }
        }
        return out;
    }

    // ── 野外小場景（農田、營地、廢墟、巨石、倒木）────────────────────────────

    /**
     * 區域之間的填充：每 26 格一格，疏密由低頻雜訊決定（有的地方滿、有的地方空）。
     * 場景本身不放戰利品；農田與營地、廢墟只在沒有林地的開闊地，讓出對槍空地。
     */
    static Plant siteAt(Region reg, int gx, int gz) {
        // 一格最多試 4 個位置，大的場景（農田、營地、廢墟）先排前面，第一個合適的就用（城鎮與水多的地方才不會整格落空）
        for (int attempt = 0; attempt < 4; attempt++) {
            Plant s = trySite(reg, gx, gz, attempt);
            if (s != null) return s;
        }
        return null;
    }

    private static Plant trySite(Region reg, int gx, int gz, int attempt) {
        Plan plan = reg.plan();
        Preset p = plan.preset;
        long seed = p.seed() + attempt * 0x9E3779B1L;
        int x = gx * SITE_CELL + 8 + (int) (BRMapPresets.hash01(gx, gz, seed ^ 0x5A1L) * 11);
        int z = gz * SITE_CELL + 8 + (int) (BRMapPresets.hash01(gx, gz, seed ^ 0x5A2L) * 11);
        double dens = 0.2 + 0.75 * n(p, x, z, 90, 0x5A3L);
        if (BRMapPresets.hash01(gx, gz, p.seed() ^ 0x5A6L) >= dens) return null;
        if (reg.blocked(x, z)) return null;
        Surf surf = surfaceOf(reg, x, z, false);
        if (surf == Surf.NONE) return null;
        double r = BRMapPresets.hash01(gx, gz, seed ^ 0x5A4L);
        int var = (int) (BRMapPresets.hash01(gx, gz, seed ^ 0x5A5L) * 1000);
        Kind kind = pickSite(p.theme(), surf, r);
        int rx, rz, maxDiff;
        int fw = 9 + var % 5, fd = 7 + (var / 5) % 4;
        boolean swap = (var / 20) % 2 == 1;
        switch (kind) {
            case FIELD -> {
                rx = (swap ? fd : fw) / 2 + 2;
                rz = (swap ? fw : fd) / 2 + 2;
                maxDiff = 2;
            }
            case CAMP -> { rx = 5; rz = 4; maxDiff = 2; }
            case RUIN -> { rx = 5; rz = 4; maxDiff = 3; }
            case BOULDER -> { rx = 3; rz = 3; maxDiff = 3; }
            default -> { rx = 4; rz = 4; maxDiff = 3; }
        }
        if ((kind == Kind.FIELD || kind == Kind.CAMP || kind == Kind.RUIN) && forest(p, x, z, false) >= threshold(p.theme()) - 0.03) return null;
        int sy = reg.sy(x, z);
        int[][] pts = { { 0, 0 }, { rx, 0 }, { -rx, 0 }, { 0, rz }, { 0, -rz }, { rx, rz }, { -rx, -rz }, { rx, -rz }, { -rx, rz },
            { rx / 2, rz / 2 }, { -rx / 2, -rz / 2 }, { rx / 2, -rz / 2 }, { -rx / 2, rz / 2 } };
        for (int[] d : pts) {
            int px = x + d[0], pz = z + d[1];
            if (reg.blocked(px, pz) || surfaceOf(reg, px, pz, false) == Surf.NONE || Math.abs(reg.sy(px, pz) - sy) > maxDiff) return null;
        }
        List<Cell> cells = switch (kind) {
            case FIELD -> fieldCells(reg, x, z, swap ? fd : fw, swap ? fw : fd, var);
            case CAMP -> campCells(reg, x, z, var);
            case RUIN -> ruinCells(reg, x, z, surf, var);
            case BOULDER -> boulderCells(reg, x, z, surf, var);
            default -> logCells(reg, x, z, surf, var);
        };
        for (Cell c : cells) if (reg.blocked(c.x(), c.z())) return null; // 道路等從取樣點之間穿過去也不行
        return new Plant(x, z, sy, kind, 0, var, rx, rz, cells);
    }

    private static Kind pickSite(Theme t, Surf surf, double r) {
        Kind[] ks;
        double[] w;
        if (surf == Surf.SAND) {
            ks = new Kind[] { Kind.CAMP, Kind.RUIN, Kind.BOULDER };
            w = new double[] { 0.3, 0.4, 0.3 };
        } else if (surf == Surf.SNOW) {
            ks = new Kind[] { Kind.CAMP, Kind.RUIN, Kind.BOULDER, Kind.FALLEN_LOG };
            w = new double[] { 0.2, 0.3, 0.3, 0.2 };
        } else if (surf == Surf.DRY) {
            ks = new Kind[] { Kind.BOULDER, Kind.RUIN };
            w = new double[] { 0.6, 0.4 };
        } else if (t == Theme.HARBOR) {
            ks = new Kind[] { Kind.FIELD, Kind.CAMP, Kind.RUIN, Kind.BOULDER, Kind.FALLEN_LOG };
            w = new double[] { 0.25, 0.25, 0.2, 0.15, 0.15 };
        } else {
            ks = new Kind[] { Kind.FIELD, Kind.CAMP, Kind.RUIN, Kind.BOULDER, Kind.FALLEN_LOG };
            w = new double[] { 0.38, 0.2, 0.2, 0.12, 0.10 };
        }
        double acc = 0;
        for (int i = 0; i < ks.length; i++) {
            acc += w[i];
            if (r < acc) return ks[i];
        }
        return ks[ks.length - 1];
    }

    private static Cell ground(int x, int y, int z, Mat m) {
        return new Cell(x, y, z, m, GROUND);
    }

    private static List<Cell> fieldCells(Region reg, int cx, int cz, int w, int d, int var) {
        List<Cell> out = new ArrayList<>();
        Mat crop = switch (var % 4) { case 0 -> Mat.WHEAT; case 1 -> Mat.CARROTS; case 2 -> Mat.POTATOES; default -> Mat.BEETROOTS; };
        int x0 = cx - w / 2, z0 = cz - d / 2;
        // 灌溉溝：每 4 欄一條（i%4==3），兩端各留一格當田埂；只有四周地面都不比它低的格子才放水（水不會流出去、不會沖壞作物）
        List<int[]> water = new ArrayList<>();
        for (int i = 3; i < w; i += 4) {
            for (int j = 1; j <= d - 2; j++) {
                int x = x0 + i, z = z0 + j, y = reg.sy(x, z);
                if (reg.sy(x + 1, z) >= y && reg.sy(x - 1, z) >= y && reg.sy(x, z + 1) >= y && reg.sy(x, z - 1) >= y) {
                    water.add(new int[] { x, y, z });
                }
            }
        }
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < d; j++) {
                int x = x0 + i, z = z0 + j, y = reg.sy(x, z);
                if (i % 4 == 3) {
                    boolean wet = false;
                    for (int[] wt : water) if (wt[0] == x && wt[2] == z) { wet = true; break; }
                    out.add(ground(x, y, z, wet ? Mat.WATER : Mat.DIRT_PATH));
                } else if (hydrated(water, x, y, z)) {
                    out.add(ground(x, y, z, Mat.FARMLAND));
                    out.add(new Cell(x, y + 1, z, crop));
                } else {
                    out.add(ground(x, y, z, Mat.COARSE_DIRT)); // 搆不到水的格子不種（耕地沒水會乾裂）
                }
            }
        }
        // 柵欄：外圈一格，四邊中間各留 2 格缺口
        java.util.Set<Long> ring = new java.util.HashSet<>();
        List<int[]> posts = new ArrayList<>();
        for (int i = -1; i <= w; i++) {
            for (int j = -1; j <= d; j++) {
                boolean edge = i == -1 || i == w || j == -1 || j == d;
                if (!edge) continue;
                boolean gapX = (i == w / 2 || i == w / 2 - 1) && (j == -1 || j == d);
                boolean gapZ = (j == d / 2 || j == d / 2 - 1) && (i == -1 || i == w);
                if (gapX || gapZ) continue;
                posts.add(new int[] { x0 + i, z0 + j });
                ring.add(((long) (x0 + i) << 32) ^ ((z0 + j) & 0xFFFFFFFFL));
            }
        }
        for (int[] ps : posts) {
            int x = ps[0], z = ps[1];
            int data = (ring.contains(((long) x << 32) ^ ((z - 1) & 0xFFFFFFFFL)) ? 1 : 0)
                | (ring.contains(((long) (x + 1) << 32) ^ (z & 0xFFFFFFFFL)) ? 2 : 0)
                | (ring.contains(((long) x << 32) ^ ((z + 1) & 0xFFFFFFFFL)) ? 4 : 0)
                | (ring.contains(((long) (x - 1) << 32) ^ (z & 0xFFFFFFFFL)) ? 8 : 0);
            out.add(new Cell(x, reg.sy(x, z) + 1, z, Mat.OAK_FENCE, data));
        }
        // 稻草人：角落一根兩格柵欄加南瓜頭
        int sx = x0 + w - 1, sz = z0 + d - 1, sy = reg.sy(sx, sz);
        out.removeIf(c -> c.x() == sx && c.z() == sz && c.y() == sy + 1);
        out.removeIf(c -> c.x() == sx && c.z() == sz && c.y() == sy && c.mat() != Mat.WATER);
        out.add(ground(sx, sy, sz, Mat.COARSE_DIRT)); // 柵欄底下不能是耕地或田埂（會變回泥土）
        out.add(new Cell(sx, sy + 1, sz, Mat.OAK_FENCE, 0));
        out.add(new Cell(sx, sy + 2, sz, Mat.OAK_FENCE, 0));
        out.add(new Cell(sx, sy + 3, sz, Mat.CARVED_PUMPKIN, 0));
        return out;
    }

    /** 原版耕地吸水範圍：水平 4 格內、同高或高一格的水源。 */
    static boolean hydrated(List<int[]> water, int x, int y, int z) {
        for (int[] w : water) {
            if (Math.abs(w[0] - x) <= 4 && Math.abs(w[2] - z) <= 4 && w[1] >= y && w[1] <= y + 1) return true;
        }
        return false;
    }

    private static List<Cell> campCells(Region reg, int cx, int cz, int var) {
        List<Cell> out = new ArrayList<>();
        Mat wool = switch (var % 4) { case 0 -> Mat.WOOL_RED; case 1 -> Mat.WOOL_GREEN; case 2 -> Mat.WOOL_GRAY; default -> Mat.WOOL_BROWN; };
        int tx = cx - 2;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.hypot(dx, dz) > 3.6 || BRMapPresets.hash01(cx + dx, cz + dz, 0xCA3L) < 0.25) continue;
                int x = cx + dx, z = cz + dz;
                out.add(ground(x, reg.sy(x, z), z, Mat.COARSE_DIRT));
            }
        }
        for (int k = -1; k <= 1; k++) {
            int z = cz + k;
            out.add(new Cell(tx - 1, reg.sy(tx - 1, z) + 1, z, wool));
            out.add(new Cell(tx + 1, reg.sy(tx + 1, z) + 1, z, wool));
            out.add(new Cell(tx, reg.sy(tx, z) + 2, z, wool));
        }
        out.add(new Cell(tx, reg.sy(tx, cz - 1) + 1, cz - 1, wool)); // 後牆
        int fx = cx + 2;
        out.add(ground(fx, reg.sy(fx, cz), cz, Mat.COAL_BLOCK));
        for (int[] d : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
            out.add(ground(fx + d[0], reg.sy(fx + d[0], cz + d[1]), cz + d[1], Mat.COBBLESTONE));
        }
        out.add(new Cell(fx, reg.sy(fx, cz - 2) + 1, cz - 2, Mat.OAK_LOG_X));
        out.add(new Cell(fx, reg.sy(fx, cz + 2) + 1, cz + 2, Mat.OAK_LOG_X));
        return out;
    }

    private static List<Cell> ruinCells(Region reg, int cx, int cz, Surf surf, int var) {
        List<Cell> out = new ArrayList<>();
        int w = 7 + var % 3, d = 5 + (var / 3) % 3;
        int x0 = cx - w / 2, z0 = cz - d / 2;
        long seed = reg.plan().preset.seed();
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < d; j++) {
                boolean edge = i == 0 || i == w - 1 || j == 0 || j == d - 1;
                int x = x0 + i, z = z0 + j;
                double u = BRMapPresets.hash01(x, z, seed ^ 0x5B1L);
                int y = reg.sy(x, z);
                if (!edge) {
                    if (u < 0.12) out.add(new Cell(x, y + 1, z, wallMat(surf, u * 8)));
                    continue;
                }
                boolean door = j == 0 && i == w / 2 || i == 0 && j == d / 2;
                if (door || u < 0.3) continue;
                boolean corner = (i == 0 || i == w - 1) && (j == 0 || j == d - 1);
                int hMax = 1 + (int) (BRMapPresets.hash01(x, z, seed ^ 0x5B2L) * 3) + (corner ? 1 : 0);
                for (int dy = 1; dy <= hMax; dy++) out.add(new Cell(x, y + dy, z, wallMat(surf, BRMapPresets.hash01(x + dy, z, seed ^ 0x5B3L))));
            }
        }
        return out;
    }

    private static Mat wallMat(Surf surf, double u) {
        if (surf == Surf.SAND) return u < 0.6 ? Mat.SANDSTONE : Mat.CUT_SANDSTONE;
        if (surf == Surf.DRY) return u < 0.6 ? Mat.RED_SANDSTONE : Mat.TERRACOTTA;
        return u < 0.5 ? Mat.STONE_BRICKS : u < 0.75 ? Mat.MOSSY_STONE_BRICKS : u < 0.9 ? Mat.CRACKED_STONE_BRICKS : Mat.COBBLESTONE;
    }

    private static Mat rockMat(Surf surf, double u) {
        if (surf == Surf.SAND) return u < 0.8 ? Mat.SANDSTONE : Mat.CUT_SANDSTONE;
        if (surf == Surf.DRY) return u < 0.5 ? Mat.RED_SANDSTONE : Mat.TERRACOTTA;
        if (surf == Surf.SNOW) return u < 0.7 ? Mat.STONE : Mat.ANDESITE;
        return u < 0.5 ? Mat.STONE : u < 0.75 ? Mat.ANDESITE : u < 0.92 ? Mat.COBBLESTONE : Mat.MOSSY_COBBLESTONE;
    }

    private static List<Cell> boulderCells(Region reg, int cx, int cz, Surf surf, int var) {
        List<Cell> out = new ArrayList<>();
        long seed = reg.plan().preset.seed();
        int r = 1 + var % 2;
        blob(out, reg, cx, cz, r, surf, seed);
        if (var % 3 != 0) blob(out, reg, cx + (var % 2 == 0 ? 3 : -3), cz + (var % 5 < 2 ? 1 : -1), 0, surf, seed);
        return out;
    }

    private static void blob(List<Cell> out, Region reg, int cx, int cz, int r, Surf surf, long seed) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist > r + 0.4) continue;
                int hgt = Math.max(1, (int) Math.round(r + 1.2 - dist * 1.2));
                int x = cx + dx, z = cz + dz, y = reg.sy(x, z);
                for (int k = 1; k <= hgt; k++) out.add(new Cell(x, y + k, z, rockMat(surf, BRMapPresets.hash01(x + k, z, seed ^ 0x5B4L))));
            }
        }
    }

    private static List<Cell> logCells(Region reg, int cx, int cz, Surf surf, int var) {
        List<Cell> out = new ArrayList<>();
        boolean alongX = var % 2 == 0;
        int len = 4 + var % 3;
        Mat m;
        if (surf == Surf.SAND) m = alongX ? Mat.ACACIA_LOG_X : Mat.ACACIA_LOG_Z;
        else if (surf == Surf.SNOW || var % 5 == 0) m = alongX ? Mat.SPRUCE_LOG_X : Mat.SPRUCE_LOG_Z;
        else if (var % 5 == 1) m = alongX ? Mat.BIRCH_LOG_X : Mat.BIRCH_LOG_Z;
        else m = alongX ? Mat.OAK_LOG_X : Mat.OAK_LOG_Z;
        for (int i = 0; i < len; i++) {
            int x = alongX ? cx - len / 2 + i : cx, z = alongX ? cz : cz - len / 2 + i;
            out.add(new Cell(x, reg.sy(x, z) + 1, z, m));
        }
        return out;
    }

    /** 範圍內與之相交的野外小場景。 */
    static List<Plant> sites(Region reg, int minX, int maxX, int minZ, int maxZ) {
        List<Plant> out = new ArrayList<>();
        for (Plant s : reg.sites()) {
            if (s.x() + s.rx() < minX || s.x() - s.rx() > maxX || s.z() + s.rz() < minZ || s.z() - s.rz() > maxZ) continue;
            out.add(s);
        }
        return out;
    }
}
