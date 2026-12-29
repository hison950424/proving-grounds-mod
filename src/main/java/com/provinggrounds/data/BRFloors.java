package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 區域地板與道路的材質（第 18 批）：大城區地板、小房區院落、支路／田埂／獸徑的路面。
 * 地板不是整區一種方塊：用兩層雜訊分「新、舊、破損」三種狀態，各自再混幾種材質，
 * 所有區域共用同一套規則，只看地板分不出是哪個區域；邊緣用雜訊扭曲，輪廓不是方框。
 * 只吃座標與種子，不碰世界。
 */
final class BRFloors {
    private BRFloors() {}

    // ── 區域邊緣（有號距離，負數在裡面）──────────────────────────────────────────

    /** 到最近城區範圍的有號距離：在範圍內為負（離邊的深度），範圍外為正（到邊的距離）。四角沒有圓角。 */
    static double districtSigned(Plan plan, int wx, int wz) {
        double minOut = Double.MAX_VALUE;
        for (DistrictBox d : plan.districts) {
            double dxo = Math.max(0.0, Math.max(d.minX() - wx, wx - d.maxX()));
            double dzo = Math.max(0.0, Math.max(d.minZ() - wz, wz - d.maxZ()));
            if (dxo <= 0.0 && dzo <= 0.0) {
                return -Math.min(Math.min(wx - d.minX(), d.maxX() - wx), Math.min(wz - d.minZ(), d.maxZ() - wz));
            }
            double dist = Math.hypot(dxo, dzo);
            if (dist < minOut) minOut = dist;
        }
        return minOut;
    }

    /** 靠近城區邊的四個角削成圓角（半徑 6）：回傳削角後的有號距離，離邊很遠就直接回原值。 */
    private static double roundedDistrict(Plan plan, int wx, int wz, double sd) {
        if (sd > 0.0 || sd < -6.0) return sd;
        for (DistrictBox d : plan.districts) {
            if (wx < d.minX() || wx > d.maxX() || wz < d.minZ() || wz > d.maxZ()) continue;
            double dxi = Math.min(wx - d.minX(), d.maxX() - wx), dzi = Math.min(wz - d.minZ(), d.maxZ() - wz);
            if (dxi < 6.0 && dzi < 6.0) return -(6.0 - Math.hypot(6.0 - dxi, 6.0 - dzi));
            return sd;
        }
        return sd;
    }

    static double compoundSigned(Plan plan, int wx, int wz) {
        double minOut = Double.MAX_VALUE;
        for (CompoundBox c : plan.compounds) {
            double dxo = Math.max(0.0, Math.max(c.minX() - wx, wx - c.maxX()));
            double dzo = Math.max(0.0, Math.max(c.minZ() - wz, wz - c.maxZ()));
            if (dxo <= 0.0 && dzo <= 0.0) {
                return -Math.min(Math.min(wx - c.minX(), c.maxX() - wx), Math.min(wz - c.minZ(), c.maxZ() - wz));
            }
            double dist = Math.hypot(dxo, dzo);
            if (dist < minOut) minOut = dist;
        }
        return minOut;
    }

    /**
     * 用雜訊把邊界推進或推出：正值＝往裡侵蝕（地板縮小），負值＝往外長出碎片。
     * 道路接進來的地方不侵蝕，路才接得上地板。
     */
    private static double edgeWarp(int wx, int wz, long seed, double amp, double roadDist) {
        double n1 = BRMapPresets.noise2D(wx * 0.045 + 13.0, wz * 0.045 - 7.0, seed ^ 0x7E1L);
        double n2 = BRMapPresets.noise2D(wx * 0.13, wz * 0.13 + 9.0, seed ^ 0x7E2L);
        double w = ((n1 - 0.5) * 1.5 + (n2 - 0.5) * 0.6) * amp;
        if (w > 0.0 && roadDist < 10.0) w *= Math.max(0.0, roadDist) / 10.0;
        return w;
    }

    /** 城區地板的邊界距離（負數＝地板內，0～7 是漸層，超過就是自然地面）。 */
    static double districtT(Plan plan, int wx, int wz, double sd, long seed, double roadDist) {
        if (sd > 13.0) return 99.0;
        return roundedDistrict(plan, wx, wz, sd) + edgeWarp(wx, wz, seed, 5.0, roadDist);
    }

    static double compoundT(int wx, int wz, double csd, long seed, double roadDist) {
        if (csd > 9.0) return 99.0;
        return csd + edgeWarp(wx + 500, wz - 300, seed ^ 0x3C1L, 2.4, roadDist);
    }

    // ── 材質 ─────────────────────────────────────────────────────────────────

    /** 依權重挑方塊；權重最後一個 null 代表「自然地面」。pairs＝方塊、權重、方塊、權重…… */
    private static BlockState pick(double f, BlockState natural, Object... pairs) {
        double total = 0.0;
        for (int i = 1; i < pairs.length; i += 2) total += (Double) pairs[i];
        double acc = 0.0;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            acc += (Double) pairs[i + 1] / total;
            if (f < acc) return pairs[i] == null ? natural : ((Block) pairs[i]).defaultBlockState();
        }
        Object last = pairs[pairs.length - 2];
        return last == null ? natural : ((Block) last).defaultBlockState();
    }

    /** 這一格是新（0）、舊（1）還是破損（2）：大片雜訊決定整塊的狀況，細雜訊讓它破碎，靠邊的地方老得快。 */
    private static int wearClass(int wx, int wz, long seed, double t, double edgeBias) {
        double wear = BRMapPresets.noise2D(wx * 0.05 + 31.0, wz * 0.05 - 17.0, seed ^ 0xF10L);
        double fine = BRMapPresets.noise2D(wx * 0.22, wz * 0.22 + 5.0, seed ^ 0xF12L);
        double v = wear * 0.75 + fine * 0.25 + (t > -4.0 ? edgeBias : 0.0);
        return v < 0.47 ? 0 : v < 0.60 ? 1 : 2;
    }

    /** 大城區地板：新舊破損三態各混多種材質（含少量跨風格的通用磚石），破損處夾雜自然地面。 */
    static BlockState districtFloor(RegionBiome biome, int wx, int wz, long seed, double t, BlockState natural) {
        double f = BRMapPresets.hash01(wx, wz, seed ^ 0xF11L);
        int c = wearClass(wx, wz, seed, t, 0.12);
        switch (biome) {
            case DESERT_SAND, RED_CANYON:
                return c == 0 ? pick(f, natural, Blocks.SMOOTH_SANDSTONE, 55.0, Blocks.CUT_SANDSTONE, 28.0, Blocks.SANDSTONE, 12.0, Blocks.SMOOTH_STONE, 5.0)
                    : c == 1 ? pick(f, natural, Blocks.SANDSTONE, 38.0, Blocks.CUT_SANDSTONE, 20.0, Blocks.SMOOTH_SANDSTONE, 14.0, Blocks.COBBLESTONE, 14.0, Blocks.STONE, 14.0)
                    : pick(f, natural, Blocks.SAND, 33.0, Blocks.COARSE_DIRT, 18.0, Blocks.GRAVEL, 20.0, Blocks.SANDSTONE, 10.0, null, 19.0);
            case SAKURA_HIGHLAND, MEDIEVAL_VALLEY, GOLDEN_HILLS:
                return c == 0 ? pick(f, natural, Blocks.STONE_BRICKS, 58.0, Blocks.SMOOTH_STONE, 20.0, Blocks.POLISHED_ANDESITE, 12.0, Blocks.STONE, 10.0)
                    : c == 1 ? pick(f, natural, Blocks.CRACKED_STONE_BRICKS, 32.0, Blocks.MOSSY_STONE_BRICKS, 24.0, Blocks.COBBLESTONE, 20.0, Blocks.ANDESITE, 24.0)
                    : pick(f, natural, Blocks.GRAVEL, 28.0, Blocks.COARSE_DIRT, 22.0, Blocks.MOSSY_COBBLESTONE, 15.0, Blocks.MOSS_BLOCK, 15.0, null, 20.0);
            case ARCTIC_SNOW:
                return c == 0 ? pick(f, natural, Blocks.POLISHED_DIORITE, 45.0, Blocks.SMOOTH_STONE, 28.0, Blocks.STONE_BRICKS, 17.0, Blocks.POLISHED_ANDESITE, 10.0)
                    : c == 1 ? pick(f, natural, Blocks.STONE, 24.0, Blocks.ANDESITE, 24.0, Blocks.COBBLESTONE, 20.0, Blocks.CRACKED_STONE_BRICKS, 20.0, Blocks.DIORITE, 12.0)
                    : pick(f, natural, Blocks.GRAVEL, 33.0, Blocks.SNOW_BLOCK, 28.0, Blocks.COARSE_DIRT, 9.0, null, 30.0);
            case NEON_CITY, NEON_SLUM:
                return c == 0 ? pick(f, natural, Blocks.POLISHED_BLACKSTONE, 40.0, Blocks.SMOOTH_BASALT, 22.0, Blocks.BLACK_CONCRETE, 22.0, Blocks.POLISHED_BLACKSTONE_BRICKS, 16.0)
                    : c == 1 ? pick(f, natural, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, 30.0, Blocks.GRAY_CONCRETE, 28.0, Blocks.BLACKSTONE, 22.0, Blocks.DEEPSLATE_TILES, 20.0)
                    : pick(f, natural, Blocks.GRAVEL, 26.0, Blocks.COBBLED_DEEPSLATE, 28.0, Blocks.BLACKSTONE, 24.0, Blocks.GRAY_CONCRETE, 22.0);
            case ASH_WASTE, SCORCHED_RUINS:
                return c == 0 ? pick(f, natural, Blocks.GRAY_CONCRETE, 30.0, Blocks.STONE, 26.0, Blocks.ANDESITE, 24.0, Blocks.COARSE_DIRT, 20.0)
                    : c == 1 ? pick(f, natural, Blocks.CRACKED_STONE_BRICKS, 24.0, Blocks.COBBLESTONE, 26.0, Blocks.GRAVEL, 26.0, Blocks.COARSE_DIRT, 24.0)
                    : pick(f, natural, Blocks.BLACKSTONE, 22.0, Blocks.COARSE_DIRT, 26.0, Blocks.GRAVEL, 24.0, Blocks.SAND, 12.0, null, 16.0);
            case INDUSTRIAL_YARD:
                return c == 0 ? pick(f, natural, Blocks.DEEPSLATE_TILES, 45.0, Blocks.POLISHED_ANDESITE, 24.0, Blocks.SMOOTH_STONE, 16.0, Blocks.DEEPSLATE_BRICKS, 15.0)
                    : c == 1 ? pick(f, natural, Blocks.CRACKED_DEEPSLATE_TILES, 30.0, Blocks.CRACKED_DEEPSLATE_BRICKS, 20.0, Blocks.ANDESITE, 20.0, Blocks.STONE, 15.0, Blocks.COBBLESTONE, 15.0)
                    : pick(f, natural, Blocks.GRAVEL, 28.0, Blocks.COARSE_DIRT, 18.0, Blocks.COBBLED_DEEPSLATE, 20.0, Blocks.BLACKSTONE, 10.0, null, 24.0);
            default:
                return c == 0 ? pick(f, natural, Blocks.SMOOTH_STONE, 55.0, Blocks.STONE_BRICKS, 25.0, Blocks.POLISHED_ANDESITE, 12.0, Blocks.STONE, 8.0)
                    : c == 1 ? pick(f, natural, Blocks.STONE, 28.0, Blocks.CRACKED_STONE_BRICKS, 24.0, Blocks.ANDESITE, 20.0, Blocks.COBBLESTONE, 16.0, Blocks.MOSSY_STONE_BRICKS, 12.0)
                    : pick(f, natural, Blocks.GRAVEL, 33.0, Blocks.COARSE_DIRT, 22.0, Blocks.COBBLESTONE, 14.0, Blocks.MOSSY_COBBLESTONE, 9.0, null, 22.0);
        }
    }

    /** 小房區院落：碎石、粗泥、小徑與自然地面成塊混合；靠邊越來越像荒地。 */
    static BlockState compoundYard(RegionBiome biome, int wx, int wz, long seed, double t, BlockState natural) {
        double f = BRMapPresets.hash01(wx, wz, seed ^ 0xCCDL);
        int c = wearClass(wx, wz, seed ^ 0xC1L, t, 0.18);
        switch (biome) {
            case DESERT_SAND, RED_CANYON:
                return c == 0 ? pick(f, natural, Blocks.SMOOTH_SANDSTONE, 26.0, Blocks.SANDSTONE, 28.0, Blocks.COARSE_DIRT, 20.0, Blocks.SAND, 20.0, null, 6.0)
                    : c == 1 ? pick(f, natural, Blocks.SANDSTONE, 24.0, Blocks.COARSE_DIRT, 26.0, Blocks.SAND, 24.0, Blocks.GRAVEL, 12.0, null, 14.0)
                    : pick(f, natural, Blocks.SAND, 40.0, Blocks.COARSE_DIRT, 20.0, null, 40.0);
            case NEON_CITY, NEON_SLUM:
                return c == 0 ? pick(f, natural, Blocks.GRAY_CONCRETE, 40.0, Blocks.POLISHED_BLACKSTONE_BRICKS, 30.0, Blocks.BLACKSTONE, 20.0, Blocks.SMOOTH_BASALT, 10.0)
                    : c == 1 ? pick(f, natural, Blocks.BLACKSTONE, 34.0, Blocks.GRAVEL, 26.0, Blocks.COBBLED_DEEPSLATE, 24.0, Blocks.GRAY_CONCRETE, 16.0)
                    : pick(f, natural, Blocks.COBBLED_DEEPSLATE, 40.0, Blocks.GRAVEL, 30.0, Blocks.BLACKSTONE, 30.0);
            case ASH_WASTE, SCORCHED_RUINS:
                return c == 0 ? pick(f, natural, Blocks.COARSE_DIRT, 34.0, Blocks.GRAVEL, 30.0, Blocks.COBBLESTONE, 20.0, Blocks.BLACKSTONE, 16.0)
                    : c == 1 ? pick(f, natural, Blocks.GRAVEL, 34.0, Blocks.COARSE_DIRT, 30.0, Blocks.BLACKSTONE, 18.0, null, 18.0)
                    : pick(f, natural, Blocks.COARSE_DIRT, 30.0, Blocks.GRAVEL, 20.0, null, 50.0);
            case ARCTIC_SNOW:
                return c == 0 ? pick(f, natural, Blocks.COBBLESTONE, 30.0, Blocks.SNOW_BLOCK, 24.0, Blocks.GRAVEL, 24.0, Blocks.COARSE_DIRT, 12.0, null, 10.0)
                    : c == 1 ? pick(f, natural, Blocks.GRAVEL, 28.0, Blocks.SNOW_BLOCK, 28.0, Blocks.COARSE_DIRT, 14.0, null, 30.0)
                    : pick(f, natural, Blocks.SNOW_BLOCK, 45.0, Blocks.GRAVEL, 15.0, null, 40.0);
            default:
                return c == 0 ? pick(f, natural, Blocks.COARSE_DIRT, 28.0, Blocks.DIRT_PATH, 24.0, Blocks.GRAVEL, 24.0, Blocks.COBBLESTONE, 12.0, null, 12.0)
                    : c == 1 ? pick(f, natural, Blocks.GRAVEL, 28.0, Blocks.COARSE_DIRT, 28.0, Blocks.MOSSY_COBBLESTONE, 10.0, Blocks.PODZOL, 6.0, null, 28.0)
                    : pick(f, natural, Blocks.COARSE_DIRT, 20.0, Blocks.GRAVEL, 14.0, Blocks.PODZOL, 10.0, null, 56.0);
        }
    }

    /** 主幹道路面：新鋪的深色、一般灰、老舊補丁與坑洞混合。 */
    static BlockState asphalt(int wx, int wz, long seed) {
        double wear = BRMapPresets.noise2D(wx * 0.07 + 17.0, wz * 0.07 - 3.0, seed ^ 0xA21L);
        double r = BRMapPresets.hash01(wx, wz, seed ^ 0xA22L);
        if (wear < 0.22) return (r < 0.96 ? Blocks.BLACK_CONCRETE : Blocks.GRAY_CONCRETE).defaultBlockState();
        if (wear > 0.74) {
            return (r < 0.55 ? Blocks.GRAY_CONCRETE : r < 0.80 ? Blocks.ANDESITE : r < 0.93 ? Blocks.STONE : Blocks.GRAVEL).defaultBlockState();
        }
        return (r < 0.97 ? Blocks.GRAY_CONCRETE : Blocks.GRAVEL).defaultBlockState();
    }

    /**
     * 支路、田埂、獸徑的路面：不同層級用不同材質，每層再依區域換（沙漠砂岩、寒帶礫石）；
     * 路邊一部分露出自然地面，邊界不是一條直線。
     */
    static BlockState pathBlock(int kind, RegionBiome biome, double roadDist, BlockState natural, int wx, int wz, long seed) {
        double soft = BRMapPresets.hash01(wx, wz, seed ^ 0xA11L);
        if (roadDist > -0.55 && soft < (kind == BRRoadNet.BRANCH ? 0.35 : kind == BRRoadNet.LANE ? 0.30 : 0.25)) return natural;
        double patch = BRMapPresets.noise2D(wx * 0.09 + 9.0, wz * 0.09 - 4.0, seed ^ 0xA12L);
        double v = 0.55 * BRMapPresets.hash01(wx, wz, seed ^ 0xA13L) + 0.45 * patch;
        boolean dry = biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON
            || biome == RegionBiome.ASH_WASTE || biome == RegionBiome.SCORCHED_RUINS;
        boolean cold = biome == RegionBiome.ARCTIC_SNOW;
        if (biome == RegionBiome.NEON_CITY || biome == RegionBiome.NEON_SLUM) {
            // 霓虹深城：街道一律是混凝土、黑石與碎石，不露出自然地面
            Block nb = kind == BRRoadNet.BRANCH ? (v < 0.45 ? Blocks.GRAY_CONCRETE : v < 0.75 ? Blocks.BLACKSTONE : Blocks.POLISHED_BLACKSTONE_BRICKS)
                : (v < 0.5 ? Blocks.BLACKSTONE : v < 0.8 ? Blocks.COBBLED_DEEPSLATE : Blocks.GRAVEL);
            return nb.defaultBlockState();
        }
        Block b;
        if (kind == BRRoadNet.BRANCH) {
            if (dry) b = v < 0.28 ? Blocks.SMOOTH_SANDSTONE : v < 0.52 ? Blocks.SANDSTONE : v < 0.80 ? Blocks.COARSE_DIRT : Blocks.CUT_SANDSTONE;
            else if (cold) b = v < 0.40 ? Blocks.GRAVEL : v < 0.60 ? Blocks.COBBLESTONE : v < 0.85 ? Blocks.COARSE_DIRT : Blocks.STONE;
            else b = v < 0.38 ? Blocks.GRAVEL : v < 0.62 ? Blocks.COARSE_DIRT : v < 0.82 ? Blocks.DIRT_PATH : Blocks.COBBLESTONE;
        } else if (kind == BRRoadNet.LANE) {
            if (dry) b = v < 0.50 ? Blocks.COARSE_DIRT : v < 0.80 ? Blocks.SANDSTONE : Blocks.PACKED_MUD;
            else if (cold) b = v < 0.50 ? Blocks.GRAVEL : v < 0.80 ? Blocks.COARSE_DIRT : Blocks.COBBLESTONE;
            else b = v < 0.55 ? Blocks.DIRT_PATH : v < 0.80 ? Blocks.COARSE_DIRT : Blocks.GRAVEL;
        } else {
            if (dry) b = v < 0.65 ? Blocks.COARSE_DIRT : Blocks.PACKED_MUD;
            else if (cold) b = v < 0.55 ? Blocks.GRAVEL : Blocks.COARSE_DIRT;
            else b = v < 0.34 ? Blocks.PODZOL : v < 0.68 ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH;
        }
        return b.defaultBlockState();
    }
}
