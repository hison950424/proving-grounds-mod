package com.provinggrounds.admin.build;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.function.Consumer;

import static com.provinggrounds.admin.build.BuildingStyle.WASTE;

/**
 * 檔案: WasteBuildings.java
 * 目的: 焦土廢城的廢墟建築：10 種結構 × 2 種外觀／損毀版本 ＝ 20 棟。
 *   一般廢墟：方正的樓層骨架先蓋好，再用雜訊「打掉」——樓層越高損毀越重，頂層牆緣參差、樓板破洞，
 *   破口邊緣長出鋼筋（鐵柵欄）、牆面有焦黑與裂痕、洞下方堆著瓦礫。一樓永遠走得進去（正門＋隨機破口），
 *   樓梯組不受損毀影響，所以樓上的物資點一定走得到。
 *   物資稀少：一般廢墟 6～10 個點（多半在一樓），只有「地堡金庫」與「輻射觀測站」是高價值據點（18～26 個）。
 *   座標：lx 左右（中心 0）、lz 前後（0 是正門）、ly 往上；每層高 5。
 */
final class WasteBuildings {

    private WasteBuildings() {}

    private static final int FLOOR_H = 5;

    private enum Shape { MALL, HOSPITAL, TOWER, FLATS, FACTORY, SCHOOL, MOTEL, VAULT, RADAR, OVERPASS }

    private record Spec(String key, String name, String desc, int w, int d, int floors, double collapse, int loot, Shape shape) {}

    private static final Spec[] SPECS = {
        new Spec("mall", "崩塌商場", "三層購物中心：中庭塌了一半、手扶梯與店面被瓦礫埋住，樓板滿是破洞", 33, 25, 3, 0.45, 9, Shape.MALL),
        new Spec("hospital", "半毀醫院", "四層醫院：東翼整片塌掉，病房牆倒的倒、焦黑的焦黑", 29, 21, 4, 0.5, 8, Shape.HOSPITAL),
        new Spec("tower", "斷頂辦公塔", "九層高樓：上半截被衝擊波削掉，樓板像剝開的千層派，是看得很遠的狙擊點", 21, 21, 9, 0.55, 7, Shape.TOWER),
        new Spec("flats", "焦黑公寓", "五層住宅：整排窗戶燒空，樓板塌成斜坡", 31, 17, 5, 0.5, 8, Shape.FLATS),
        new Spec("factory", "廢棄工廠", "兩層廠房加半截煙囪：天車軌道、鏽蝕機台和大破口", 35, 23, 2, 0.4, 9, Shape.FACTORY),
        new Spec("school", "燒毀學校", "三層校舍：教室牆倒塌，走廊變成露天", 27, 19, 3, 0.45, 7, Shape.SCHOOL),
        new Spec("motel", "沙漠汽車旅館", "兩層旅館與停車棚：幾輛燒毀的車停在門口", 29, 15, 2, 0.35, 6, Shape.MOTEL),
        new Spec("vault", "地堡金庫", "高價值據點：厚混凝土的戰前地堡，只有一道正門，內部是迴廊與多間庫房，物資集中", 27, 27, 1, 0.05, 26, Shape.VAULT),
        new Spec("radar", "輻射觀測站", "高價值據點：保存較完整的三層觀測站，頂上的雷達盤還立著，內部有大量物資", 21, 21, 3, 0.12, 18, Shape.RADAR),
        new Spec("overpass", "斷裂高架橋", "高架公路在中間斷開：前半段走得上去，車輛殘骸散在橋面，橋下是最好的掩體", 15, 45, 1, 0.0, 8, Shape.OVERPASS),
    };

    static void register(Consumer<BuildingBlueprint> out) {
        for (Spec s : SPECS) {
            for (int v = 0; v < 2; v++) {
                final int variant = v;
                int h = s.shape == Shape.OVERPASS ? 16 : Math.max(12, s.floors * FLOOR_H + (s.shape == Shape.RADAR ? 8 : 2) + (s.shape == Shape.FACTORY ? 8 : 0));
                out.accept(new BuildingBlueprint("ws_" + s.key + "_" + (v == 0 ? "a" : "b"), WASTE, s.name + (v == 0 ? "" : "（乙）"),
                    s.desc + "（物資點 " + s.loot + " 個）", s.w, s.d, h, s.loot, c -> build(c, s, variant)));
            }
        }
    }

    // ── 雜訊 ───────────────────────────────────────────────────────────────

    private static long hash(long a, long b, long c) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xBF58476D1CE4E5B9L ^ c * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        h *= 0xD6E8FEB86659FD93L;
        return h ^ (h >>> 32);
    }

    private static double r01(long h) {
        return ((h >>> 11) & 0xFFFFFFFFFFL) / (double) 0x10000000000L;
    }

    /** 平滑的二維值雜訊（格距 cell），0～1。 */
    private static double blob(double x, double z, double cell, long seed) {
        double fx = x / cell, fz = z / cell;
        long ix = (long) Math.floor(fx), iz = (long) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = r01(hash(ix, iz, seed)), b = r01(hash(ix + 1, iz, seed));
        double c = r01(hash(ix, iz + 1, seed)), d = r01(hash(ix + 1, iz + 1, seed));
        return (a + (b - a) * tx) + ((c + (d - c) * tx) - (a + (b - a) * tx)) * tz;
    }

    // ── 損毀規則 ───────────────────────────────────────────────────────────

    /** 一棟廢墟的上下文：尺寸、損毀程度、保護區（樓梯組周圍）。 */
    private static final class Ruin {
        final BuildingCanvas c;
        final int hw, D, F, zm;
        final double collapse;
        final long seed;
        final int variant;
        // 樓梯組保護區（x、z 範圍）；沒有樓梯就是空範圍
        int px0 = 1, px1 = 0, pz0 = 1, pz1 = 0;

        Ruin(BuildingCanvas c, Spec s, int variant) {
            this.c = c;
            this.hw = (s.w - 1) / 2;
            this.D = s.d;
            this.F = s.floors;
            this.zm = (s.d - 1) / 2;
            this.collapse = s.collapse;
            this.variant = variant;
            this.seed = hash(s.key.hashCode(), variant, 0x77AL);
        }

        boolean protectedCell(int x, int z) {
            return x >= px0 && x <= px1 && z >= pz0 && z <= pz1;
        }

        /** 第 k 層（0＝一樓）這個位置的結構要不要被打掉。樓層越高機率越大；頂層與樓板破得最兇。 */
        boolean gone(int x, int y, int z, boolean slab) {
            if (collapse <= 0.0 || protectedCell(x, z)) return false;
            int k = y / FLOOR_H;
            if (k == 0 && !slab) {
                // 一樓牆：只在雜訊很低的地方破口（窄一點、機率低）
                return blob(x, z, 4.0, seed ^ 0x11) < collapse * 0.22 && ((y - 1) % FLOOR_H) >= 1;
            }
            if (k == 0) return false;
            double rank = F <= 1 ? 1.0 : (double) k / (F - 1);
            double t = collapse * (0.30 + 0.70 * rank);
            if (slab) t *= 0.9;
            // 大塊塌陷：以雜訊低值區為洞，疊一點細碎的
            double n = 0.7 * blob(x + variant * 31, z, 7.0, seed ^ 0x21 + k) + 0.3 * blob(x, z + k * 17, 2.5, seed ^ 0x22);
            return n < t * 0.9;
        }

        /** 頂層牆緣的參差高度：回傳這一欄牆在頂層保留到第幾列（1～4）。 */
        int ragged(int x, int z) {
            return 1 + (int) (blob(x, z, 3.0, seed ^ 0x33) * 4.2);
        }
    }

    private static Block wallBlock(Ruin r, int x, int y, int z, Block base, Block trim) {
        double p = r01(hash(x * 131L + y, z, r.seed ^ 0x44));
        if (p < 0.10) return Blocks.BLACKSTONE;
        if (p < 0.22) return Blocks.CRACKED_STONE_BRICKS;
        if (p < 0.30) return Blocks.COBBLESTONE;
        return ((x + z) % 4 == 0) ? trim : base;
    }

    private static void put(Ruin r, int x, int y, int z, Block b, boolean slab) {
        if (r.gone(x, y, z, slab)) return;
        r.c.set(x, y, z, b);
    }

    // ── 本體 ───────────────────────────────────────────────────────────────

    private static void build(BuildingCanvas c, Spec s, int variant) {
        switch (s.shape) {
            case VAULT -> vault(c, s, variant);
            case OVERPASS -> overpass(c, s, variant);
            default -> ruin(c, s, variant);
        }
    }

    private static void ruin(BuildingCanvas c, Spec s, int variant) {
        Ruin r = new Ruin(c, s, variant);
        int hw = r.hw, D = r.D, F = r.F, zm = r.zm;
        Block base = variant == 0 ? Blocks.GRAY_CONCRETE : Blocks.BRICKS;
        Block trim = variant == 0 ? Blocks.STONE_BRICKS : Blocks.TERRACOTTA;
        Block floorB = variant == 0 ? Blocks.SMOOTH_STONE : Blocks.STONE;
        boolean radar = s.shape == Shape.RADAR;

        c.foundation(Blocks.COBBLESTONE);
        // 樓梯組（右前象限），保護區罩住梯段與兩側各一格、梯口前後各 2 格
        int xa = hw - 6, zS = 4;
        if (F > 1) {
            r.px0 = xa - 1;
            r.px1 = xa + 5;
            r.pz0 = zS - 2;
            r.pz1 = zS + 8;
        }

        // 一樓地板（髒地：混碎石與焦土）
        for (int x = -hw; x <= hw; x++) {
            for (int z = 0; z < D; z++) {
                double p = r01(hash(x, z, r.seed ^ 0x55));
                c.set(x, 0, z, p < 0.18 ? Blocks.GRAVEL : p < 0.30 ? Blocks.COARSE_DIRT : p < 0.38 ? Blocks.BLACKSTONE : floorB);
            }
        }
        // 樓板
        for (int k = 1; k <= F; k++) {
            int y = k * FLOOR_H;
            for (int x = -hw; x <= hw; x++) {
                for (int z = 0; z < D; z++) {
                    double p = r01(hash(x, z + k * 977L, r.seed ^ 0x56));
                    put(r, x, y, z, p < 0.15 ? Blocks.COBBLESTONE : p < 0.25 ? Blocks.CRACKED_STONE_BRICKS : floorB, true);
                }
            }
        }
        // 外牆與窗洞
        for (int k = 0; k < F; k++) {
            for (int row = 1; row <= 4; row++) {
                int y = k * FLOOR_H + row;
                boolean top = k == F - 1;
                for (int x = -hw; x <= hw; x++) {
                    boolean window = (row == 2 || row == 3) && Math.floorMod(x + hw, 4) >= 1 && Math.floorMod(x + hw, 4) <= 2;
                    for (int z : new int[] { 0, D - 1 }) {
                        if (window || top && row > r.ragged(x, z) && s.shape != Shape.RADAR) continue;
                        put(r, x, y, z, wallBlock(r, x, y, z, base, trim), false);
                    }
                }
                for (int z = 1; z < D - 1; z++) {
                    boolean window = (row == 2 || row == 3) && Math.floorMod(z, 4) >= 1 && Math.floorMod(z, 4) <= 2;
                    for (int x : new int[] { -hw, hw }) {
                        if (window || top && row > r.ragged(x, z) && s.shape != Shape.RADAR) continue;
                        put(r, x, y, z, wallBlock(r, x, y, z, base, trim), false);
                    }
                }
            }
        }
        // 內部：每隔 6 格一根柱子（承重柱，樓層越高越容易斷）
        for (int k = 0; k < F; k++) {
            for (int x = -hw + 6; x <= hw - 6; x += 6) {
                for (int z = 6; z <= D - 7; z += 6) {
                    if (r.protectedCell(x, z)) continue;
                    for (int row = 1; row <= 4; row++) put(r, x, k * FLOOR_H + row, z, base, false);
                }
            }
        }
        // 正門：5 寬 3 高（一樓永遠進得去）
        c.box(-2, 1, 0, 2, 3, 0, Blocks.AIR);
        c.box(-2, 1, D - 1, 2, 3, D - 1, Blocks.AIR);

        // 樓梯：每層都在同一組，兩條梯道＋折返（沿用霓虹塔同一套規則，StairFlightTest 會檢查）
        if (F > 1) bank(c, hw, F, xa, zS);

        // 各樓層的掩體與物資點
        int lootLeft = s.loot;
        int[][] ground = groundSpots(hw, D, r);
        for (int[] g : ground) {
            if (lootLeft <= 0) break;
            piece(c, g[0], 1, g[1], variant);
            c.loot(g[0] - 1, 1, g[1]);
            lootLeft--;
            if (lootLeft <= s.loot - groundShare(s)) break;
        }
        // 樓上的點：只放在樓梯保護區旁邊（損毀不會碰到，一定走得到）
        for (int k = 1; k < F && lootLeft > 0; k++) {
            int y = k * FLOOR_H + 1;
            int lx = xa + 2, lz = zS + 9;
            if (!r.protectedCell(lx, lz)) lz = zS + 8;
            c.counter(lx - 1, lz, lx + 1, lz, y, Blocks.IRON_BLOCK);
            c.loot(lx, y, lz);
            lootLeft--;
            if (lootLeft > 0 && k <= 2) {
                c.counter(xa - 1, zS + 8, xa, zS + 8, y, Blocks.CRACKED_STONE_BRICKS);
                c.loot(xa, y, zS + 8);
                lootLeft--;
            }
        }
        // 觀測站專屬：高價值，每層再補大量掩體與物資
        if (radar) radarTop(c, hw, D, F, zm, base);

        // 破口邊緣的鋼筋、洞下的瓦礫
        rebarAndRubble(r, floorB);
    }

    private static int groundShare(Spec s) {
        return Math.max(4, s.loot * 2 / 3 + 1);
    }

    /** 一樓可放掩體的格點：避開正門走道、樓梯保護區、柱子。 */
    private static int[][] groundSpots(int hw, int D, Ruin r) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int x = -hw + 3; x <= hw - 4; x += 5) {
            for (int z = 3; z <= D - 5; z += 5) {
                if (Math.abs(x) <= 3 && (z < 4 || z > D - 6)) continue;
                if (r.protectedCell(x, z) || r.protectedCell(x + 2, z) || r.protectedCell(x - 2, z)) continue;
                if (Math.floorMod(x + hw - 6, 6) == 0 && Math.floorMod(z - 6, 6) == 0) continue;
                out.add(new int[] { x, z });
            }
        }
        out.sort((a, b) -> Long.compare(hash(a[0], a[1], r.seed), hash(b[0], b[1], r.seed)));
        return out.toArray(new int[0][]);
    }

    private static void piece(BuildingCanvas c, int x, int y, int z, int variant) {
        if (variant == 0) {
            c.tallCover(x - 1, z, x + 1, z, y, Blocks.GRAY_CONCRETE, Blocks.SMOOTH_STONE_SLAB);
        } else {
            c.counter(x - 1, z, x + 1, z, y, Blocks.STONE_BRICKS);
            c.set(x, y + 1, z, Blocks.IRON_BARS);
        }
    }

    /** 雙跑折返樓梯（同霓虹塔：xa 起 2 寬、隔 1 欄再 2 寬）。 */
    private static void bank(BuildingCanvas c, int hw, int F, int xa, int zS) {
        Block stair = Blocks.COBBLESTONE_STAIRS;
        Block landing = Blocks.COBBLESTONE;
        Block under = Blocks.COBBLESTONE;
        for (int k = 0; k < F; k++) {
            int lo = k * FLOOR_H, hi = (k + 1) * FLOOR_H;
            if (k % 2 == 0) c.staircaseZ(xa, xa + 1, lo, hi, zS, 1, stair, landing, under);
            else c.staircaseZ(xa + 3, xa + 4, lo, hi, zS + 4, -1, stair, landing, under);
        }
        for (int k = 1; k <= F; k++) {
            for (int z = zS; z <= zS + 4; z++) {
                c.set(xa + 2, k * FLOOR_H + 1, z, Blocks.IRON_BARS);
                c.set(xa - 1, k * FLOOR_H + 1, z, Blocks.IRON_BARS);
                c.set(xa + 5, k * FLOOR_H + 1, z, Blocks.IRON_BARS);
            }
        }
    }

    private static void radarTop(BuildingCanvas c, int hw, int D, int F, int zm, Block base) {
        int top = F * FLOOR_H;
        c.box(-3, top + 1, zm - 3, 3, top + 2, zm + 3, Blocks.IRON_BLOCK);
        c.pillar(0, top + 3, top + 8, zm, Blocks.IRON_BARS);
        c.box(-4, top + 9, zm - 4, 4, top + 9, zm + 4, Blocks.LIGHT_GRAY_CONCRETE);
        c.box(-2, top + 10, zm - 2, 2, top + 10, zm + 2, Blocks.LIGHT_GRAY_CONCRETE);
        c.set(0, top + 11, zm, Blocks.REDSTONE_LAMP);
    }

    /** 樓板邊緣長鋼筋；有樓板、頭頂是空的地方偶爾堆瓦礫。 */
    private static void rebarAndRubble(Ruin r, Block floorB) {
        BuildingCanvas c = r.c;
        for (int k = 1; k <= r.F; k++) {
            int y = k * FLOOR_H;
            for (int x = -r.hw + 1; x <= r.hw - 1; x++) {
                for (int z = 1; z < r.D - 1; z++) {
                    if (r.protectedCell(x, z)) continue;
                    boolean here = !r.gone(x, y, z, true);
                    boolean edge = here && (r.gone(x + 1, y, z, true) || r.gone(x - 1, y, z, true) || r.gone(x, y, z + 1, true) || r.gone(x, y, z - 1, true));
                    if (edge && r01(hash(x, z + y, r.seed ^ 0x66)) < 0.22) {
                        int h = 1 + (int) (r01(hash(z, x, r.seed ^ 0x67)) * 3);
                        for (int i = 1; i <= h; i++) c.set(x, y + i, z, Blocks.IRON_BARS);
                    }
                    // 洞下面的一樓堆瓦礫
                    if (k == 1 && r.gone(x, y, z, true) && r01(hash(x, z, r.seed ^ 0x68)) < 0.35) {
                        double p = r01(hash(z, x, r.seed ^ 0x69));
                        c.bottomSlab(x, 1, z, p < 0.5 ? Blocks.COBBLESTONE_SLAB : Blocks.STONE_BRICK_SLAB);
                    }
                }
            }
        }
    }

    // ── 地堡金庫 ───────────────────────────────────────────────────────────

    private static void vault(BuildingCanvas c, Spec s, int variant) {
        int hw = (s.w - 1) / 2, D = s.d, zm = (D - 1) / 2;
        long seed = hash(7, variant, 0xB0A);
        Block conc = Blocks.GRAY_CONCRETE, dark = Blocks.BLACK_CONCRETE, floor = Blocks.POLISHED_ANDESITE;
        c.foundation(Blocks.STONE);
        c.floor(-hw, 0, 0, hw, D - 1, floor);
        // 外殼：兩層厚的牆，頂板厚 2，覆土坡
        c.box(-hw, 1, 0, hw, 5, D - 1, conc);
        c.box(-hw + 2, 1, 2, hw - 2, 4, D - 3, Blocks.AIR);
        c.box(-hw, 6, 0, hw, 6, D - 1, dark);
        c.box(-hw + 1, 7, 1, hw - 1, 7, D - 2, Blocks.COARSE_DIRT);
        c.box(-hw + 3, 8, 3, hw - 3, 8, D - 4, Blocks.COARSE_DIRT);
        // 正門：5 寬 3 高，兩側焦黑
        c.box(-2, 1, 0, 2, 3, 0, Blocks.AIR);
        c.box(-2, 1, 1, 2, 3, 1, Blocks.AIR);
        for (int y = 1; y <= 3; y++) {
            c.set(-3, y, 0, Blocks.BLACKSTONE);
            c.set(3, y, 0, Blocks.BLACKSTONE);
        }
        // 內部迴廊：中央十字走道寬 5，四個角落是庫房（各有 3 寬的門與掩體）
        for (int[] q : new int[][] { { 1, 0 }, { -1, 0 }, { 1, 1 }, { -1, 1 } }) {
            int x0 = q[0] > 0 ? 3 : -hw + 2, x1 = q[0] > 0 ? hw - 2 : -3;
            int z0 = q[1] == 0 ? 2 : zm + 3, z1 = q[1] == 0 ? zm - 3 : D - 3;
            for (int x = x0; x <= x1; x += 4) {
                for (int z = z0 + 1; z + 1 <= z1; z += 4) {
                    if (r01(hash(x, z, seed)) < 0.2) continue;
                    c.box(x, 1, z, x + 1, 1, z, Blocks.IRON_BLOCK);
                    c.set(x, 2, z, Blocks.IRON_BARS);
                    c.set(x + 1, 2, z, Blocks.IRON_BARS);
                    c.loot(x, 1, z + 1);
                }
            }
        }
        // 中央掩體與燈
        c.box(-1, 1, zm - 1, 1, 1, zm + 1, Blocks.POLISHED_BLACKSTONE);
        for (int x = -hw + 3; x <= hw - 3; x += 6) for (int z = 3; z <= D - 4; z += 6) c.set(x, 5, z, Blocks.REDSTONE_LAMP);
    }

    // ── 斷裂高架橋 ─────────────────────────────────────────────────────────

    private static void overpass(BuildingCanvas c, Spec s, int variant) {
        int hw = 7, D = s.d;
        long seed = hash(9, variant, 0x0B9);
        int deck = 9;                      // 橋面方塊的高度
        int rampLen = deck;                // 一階一格，樓梯長度＝高度
        int gap0 = 22 + variant, gap1 = gap0 + 6;  // 斷口（含）
        Block asphalt = Blocks.BLACK_CONCRETE, curb = Blocks.GRAY_CONCRETE;
        c.foundation(Blocks.COBBLESTONE);
        c.floor(-hw, 0, 0, hw, D - 1, Blocks.GRAVEL);
        int z0 = 2 + rampLen;              // 前坡道結束、橋面開始
        int z1 = D - 3 - rampLen;          // 橋面結束、後坡道開始
        for (int z = z0; z <= z1; z++) {
            if (z >= gap0 && z <= gap1) continue;
            for (int x = -4; x <= 4; x++) c.set(x, deck, z, ((x + z) % 7 == 0 && r01(hash(x, z, seed)) < 0.5) ? Blocks.CRACKED_STONE_BRICKS : asphalt);
            for (int x : new int[] { -5, 5 }) {
                c.set(x, deck, z, curb);
                if (r01(hash(x, z, seed ^ 5)) < 0.7) c.set(x, deck + 1, z, curb);
            }
        }
        // 斷口兩側的懸臂與鋼筋
        for (int x = -4; x <= 4; x += 2) {
            c.set(x, deck + 1, gap0 - 1, Blocks.IRON_BARS);
            c.set(x, deck + 1, gap1 + 1, Blocks.IRON_BARS);
            c.set(x, deck + 2, gap0 - 1, Blocks.IRON_BARS);
        }
        // 橋墩：每 8 格一組，斷口附近的矮一截
        for (int z = z0 + 2; z <= z1 - 2; z += 8) {
            for (int x : new int[] { -4, 3 }) {
                int h = (z >= gap0 - 4 && z <= gap1 + 4) ? 3 + (int) (r01(hash(x, z, seed)) * 3) : deck - 1;
                for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) c.box(x + dx, 1, z + dz, x + dx, h, z + dz, Blocks.GRAY_CONCRETE);
            }
        }
        // 前後坡道：寬 9（x -4..4），欄緣用混凝土
        c.staircaseZ(-4, 4, 0, deck, 2, 1, Blocks.COBBLESTONE_STAIRS, Blocks.GRAVEL, Blocks.COBBLESTONE);
        c.staircaseZ(-4, 4, 0, deck, D - 3, -1, Blocks.COBBLESTONE_STAIRS, Blocks.GRAVEL, Blocks.COBBLESTONE);
        // 橋面殘骸與物資（只放在前半段與橋下，後半段從前面走不到）
        c.parkedCar(-2, deck + 1, z0 + 5, Blocks.RED_CONCRETE, true);
        c.parkedCar(2, deck + 1, z0 + 9, Blocks.GRAY_CONCRETE, true);
        c.loot(-3, deck + 1, z0 + 7);
        c.loot(3, deck + 1, z0 + 3);
        c.loot(0, deck + 1, z0 + 11);
        // 橋下：瓦礫堆與翻覆的車
        c.parkedCar(0, 1, gap0 + 3, Blocks.ORANGE_CONCRETE, false);
        c.box(-2, 1, gap0, 2, 1, gap0 + 1, Blocks.COBBLESTONE);
        c.loot(-3, 1, gap0 + 3);
        c.loot(3, 1, gap0 + 3);
        c.loot(0, 1, gap1 + 3);
        c.loot(-3, 1, z0 + 2);
        c.loot(3, 1, D - 8);
    }
}
