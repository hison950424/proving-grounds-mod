package com.provinggrounds.admin.build;

import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.ToIntFunction;

/**
 * 檔案: WildCovers.java
 * 目的: 野外小掩體（24 種，分小／中／大），依地區挑選樣式與材質，並跟著地面高低擺放，不會浮空。
 */
public final class WildCovers {

    /** 順序會存進佈局紀錄，新增樣式只能往後加。radius 是從中心量的最大佔地半徑（最多 7）。 */
    public enum CoverKind {
        CAR(2), SANDBAG_L(4), CONTAINER(2), GROVE(6), BOULDERS(3), LOW_WALL(3), HAY(2), PIPES(3),
        ROCK(1), FALLEN_LOG(3), BUSHES(2), BROKEN_CORNER(4), ROCK_ARCH(5), ROCK_PILLARS(4), RIDGE(7), ICE_SPIKES(4),
        SNOW_WALL(3), LANTERNS(2), HEDGE(6), CART(2), SPOOLS(2), CRATES(3), BOAT_RACK(4), BIG_TREE(4);

        public final int radius;

        CoverKind(int radius) { this.radius = radius; }

        /** 0 小、1 中、2 大。 */
        public int tier() { return radius <= 2 ? 0 : radius <= 4 ? 1 : 2; }
    }

    private static final CoverKind[] BY_ID = CoverKind.values();

    private WildCovers() {}

    public static CoverKind byId(int id) { return BY_ID[Math.floorMod(id, BY_ID.length)]; }

    private static CoverKind[] k(CoverKind... kinds) { return kinds; }

    /** 一個地區可用的掩體，分小、中、大三級。 */
    public static CoverKind[][] kindsFor(RegionBiome biome) {
        return switch (biome) {
            case DESERT_SAND -> new CoverKind[][] {
                k(CoverKind.ROCK, CoverKind.CAR, CoverKind.CART, CoverKind.CONTAINER),
                k(CoverKind.ROCK_PILLARS, CoverKind.SANDBAG_L, CoverKind.BROKEN_CORNER, CoverKind.LOW_WALL, CoverKind.CRATES),
                k(CoverKind.RIDGE, CoverKind.ROCK_ARCH) };
            case RED_CANYON -> new CoverKind[][] {
                k(CoverKind.ROCK, CoverKind.ROCK, CoverKind.CONTAINER, CoverKind.CART),
                k(CoverKind.ROCK_PILLARS, CoverKind.BOULDERS, CoverKind.BROKEN_CORNER, CoverKind.SANDBAG_L),
                k(CoverKind.ROCK_ARCH, CoverKind.RIDGE) };
            case ARCTIC_SNOW -> new CoverKind[][] {
                k(CoverKind.ROCK, CoverKind.CAR, CoverKind.CONTAINER, CoverKind.SPOOLS),
                k(CoverKind.ICE_SPIKES, CoverKind.SNOW_WALL, CoverKind.BOULDERS, CoverKind.FALLEN_LOG, CoverKind.CRATES),
                k(CoverKind.GROVE, CoverKind.RIDGE, CoverKind.GROVE) };
            case SAKURA_HIGHLAND -> new CoverKind[][] {
                k(CoverKind.LANTERNS, CoverKind.BUSHES, CoverKind.ROCK, CoverKind.CART),
                k(CoverKind.BIG_TREE, CoverKind.BOULDERS, CoverKind.LOW_WALL, CoverKind.FALLEN_LOG),
                k(CoverKind.GROVE, CoverKind.HEDGE) };
            case GOLDEN_HILLS -> new CoverKind[][] {
                k(CoverKind.LANTERNS, CoverKind.BUSHES, CoverKind.ROCK, CoverKind.CART, CoverKind.HAY),
                k(CoverKind.BIG_TREE, CoverKind.BOULDERS, CoverKind.LOW_WALL, CoverKind.FALLEN_LOG, CoverKind.CRATES),
                k(CoverKind.GROVE, CoverKind.HEDGE, CoverKind.ROCK_ARCH) };
            case MEDIEVAL_VALLEY -> new CoverKind[][] {
                k(CoverKind.HAY, CoverKind.CART, CoverKind.BUSHES, CoverKind.ROCK),
                k(CoverKind.BROKEN_CORNER, CoverKind.LOW_WALL, CoverKind.BIG_TREE, CoverKind.FALLEN_LOG),
                k(CoverKind.GROVE, CoverKind.HEDGE, CoverKind.ROCK_ARCH) };
            case INDUSTRIAL_YARD -> new CoverKind[][] {
                k(CoverKind.SPOOLS, CoverKind.CAR, CoverKind.CONTAINER, CoverKind.ROCK),
                k(CoverKind.PIPES, CoverKind.CRATES, CoverKind.SANDBAG_L, CoverKind.LOW_WALL, CoverKind.BROKEN_CORNER),
                k(CoverKind.RIDGE, CoverKind.GROVE) };
            case HARBOR_COAST -> new CoverKind[][] {
                k(CoverKind.CONTAINER, CoverKind.SPOOLS, CoverKind.ROCK, CoverKind.CAR),
                k(CoverKind.BOAT_RACK, CoverKind.CRATES, CoverKind.BOULDERS, CoverKind.SANDBAG_L),
                k(CoverKind.GROVE, CoverKind.RIDGE) };
            case NEON_CITY, NEON_SLUM -> new CoverKind[][] {
                k(CoverKind.CAR, CoverKind.CONTAINER, CoverKind.SPOOLS, CoverKind.LANTERNS),
                k(CoverKind.PIPES, CoverKind.CRATES, CoverKind.SANDBAG_L, CoverKind.LOW_WALL, CoverKind.BROKEN_CORNER),
                k(CoverKind.RIDGE, CoverKind.ROCK_ARCH) };
            case ASH_WASTE, SCORCHED_RUINS -> new CoverKind[][] {
                k(CoverKind.ROCK, CoverKind.CAR, CoverKind.CART, CoverKind.CONTAINER),
                k(CoverKind.BROKEN_CORNER, CoverKind.LOW_WALL, CoverKind.ROCK_PILLARS, CoverKind.BOULDERS, CoverKind.PIPES),
                k(CoverKind.RIDGE, CoverKind.ROCK_ARCH) };
            default -> new CoverKind[][] {
                k(CoverKind.CAR, CoverKind.HAY, CoverKind.BUSHES, CoverKind.ROCK),
                k(CoverKind.BIG_TREE, CoverKind.FALLEN_LOG, CoverKind.SANDBAG_L, CoverKind.LOW_WALL, CoverKind.BOULDERS),
                k(CoverKind.GROVE, CoverKind.HEDGE, CoverKind.GROVE) };
        };
    }

    /** 依地面高低放置：g 是該格地面相對於中心地面的高度。 */
    private record Site(BuildingCanvas c, ToIntFunction<BlockPos> surfaceY) {
        int g(int x, int z) {
            BlockPos w = c.toWorld(x, 0, z);
            return Math.max(-4, Math.min(4, surfaceY.applyAsInt(w) - w.getY()));
        }

        /** 從地面往上疊 h 格。 */
        void col(int x, int z, int h, Block block) {
            if (h > 0) c.pillar(x, g(x, z) + 1, g(x, z) + h, z, block);
        }

        /** 地面上疊 h 格，頂端再加半磚。 */
        void capped(int x, int z, int h, Block block, Block slab) {
            col(x, z, h, block);
            c.bottomSlab(x, g(x, z) + h + 1, z, slab);
        }

        /** 整體平放的物件在下坡側會懸空，往下補到地面。 */
        void fillUnder(int r, Block block) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    int g = g(x, z);
                    if (g < 0 && c.level().getBlockState(c.toWorld(x, 1, z)).blocksMotion()) c.pillar(x, g + 1, 0, z, block);
                }
            }
        }
    }

    private static BlockState leaf(Block leaves) {
        return leaves.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    /** variant 為 0～1 的固定亂數，讓同一種掩體的高矮、顏色有變化。 */
    public static void build(CoverKind kind, BuildingCanvas c, RegionBiome biome, double variant, ToIntFunction<BlockPos> surfaceY) {
        c.skipInteriorRules();
        Site s = new Site(c, surfaceY);
        WildPalette p = WildPalette.of(biome);
        int v = (int) (variant * 4) % 4;
        boolean dry = biome == RegionBiome.DESERT_SAND || biome == RegionBiome.RED_CANYON;
        Block trunk = switch (biome) {
            case ARCTIC_SNOW -> Blocks.SPRUCE_LOG;
            case SAKURA_HIGHLAND -> Blocks.CHERRY_LOG;
            default -> Blocks.OAK_LOG;
        };
        BlockState leaves = leaf(switch (biome) {
            case ARCTIC_SNOW -> Blocks.SPRUCE_LEAVES;
            case SAKURA_HIGHLAND -> Blocks.CHERRY_LEAVES;
            case GOLDEN_HILLS -> com.provinggrounds.block.CastleBlocks.ginkgoLeaves();
            default -> Blocks.OAK_LEAVES;
        });
        Block rock = switch (biome) {
            case DESERT_SAND -> Blocks.SANDSTONE;
            case RED_CANYON -> Blocks.RED_SANDSTONE;
            case ARCTIC_SNOW -> Blocks.PACKED_ICE;
            case MEDIEVAL_VALLEY, SAKURA_HIGHLAND, GOLDEN_HILLS -> Blocks.MOSSY_COBBLESTONE;
            case NEON_CITY, NEON_SLUM -> Blocks.BLACKSTONE;
            case ASH_WASTE, SCORCHED_RUINS -> Blocks.COBBLED_DEEPSLATE;
            default -> Blocks.ANDESITE;
        };
        Block rockSlab = switch (biome) {
            case DESERT_SAND -> Blocks.SANDSTONE_SLAB;
            case RED_CANYON -> Blocks.RED_SANDSTONE_SLAB;
            case ARCTIC_SNOW -> Blocks.SMOOTH_QUARTZ_SLAB;
            case MEDIEVAL_VALLEY, SAKURA_HIGHLAND, GOLDEN_HILLS -> Blocks.MOSSY_COBBLESTONE_SLAB;
            case NEON_CITY, NEON_SLUM -> Blocks.BLACKSTONE_SLAB;
            case ASH_WASTE, SCORCHED_RUINS -> Blocks.COBBLED_DEEPSLATE_SLAB;
            default -> Blocks.ANDESITE_SLAB;
        };
        Block paint = new Block[] { Blocks.BLUE_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.CYAN_CONCRETE, Blocks.RED_CONCRETE }[v];

        switch (kind) {
            case CAR -> {
                Block body = dry ? Blocks.TERRACOTTA : biome == RegionBiome.ARCTIC_SNOW ? Blocks.WHITE_CONCRETE
                    : new Block[] { Blocks.GREEN_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.RED_CONCRETE }[v];
                c.parkedCar(0, 1, 0, body, v % 2 == 0);
                s.fillUnder(2, p.base());
            }
            case SANDBAG_L -> {
                int len = 2 + v % 3;
                for (int i = 0; i <= len; i++) {
                    s.capped(i - 1, 0, 1, p.cover(), p.slab());
                    if (i > 0 && i <= 3) s.capped(-1, i, 1, p.cover(), p.slab());
                }
            }
            case CONTAINER -> {
                if (dry) {
                    for (int x = -2; x <= 2; x++) s.col(x, 0, new int[] { 3, 2, 1, 1, 2 }[x + 2], rock);
                    s.col(2, 1, 2, rock);
                    s.col(-2, -1, 1, rock);
                } else {
                    c.box(-1, 1, -2, 1, 3, 2, paint);
                    c.clear(0, 1, -2, 0, 2, 2);
                    s.fillUnder(2, p.base());
                }
            }
            case GROVE -> {
                int[][] trees = { { 0, 0, 4 + v % 2 }, { -4, -3, 3 }, { 4, 3, 5 }, { -3, 4, 4 } };
                for (int i = 0; i < (v == 0 ? 4 : 3); i++) tree(s, trees[i][0], trees[i][1], trees[i][2], trunk, leaves);
                for (int x = 1; x <= 4; x++) s.col(x, -2, 1, trunk);
                bush(s, 2, 1, leaves);
            }
            case BOULDERS -> {
                blob(s, -1, 0, 2, 3 + v % 2, rock);
                blob(s, 2, 2, 1, 2, rock);
                c.bottomSlab(2, s.g(2, -1) + 1, -1, rockSlab);
            }
            case LOW_WALL -> {
                int len = 2 + v % 2;
                for (int x = -len; x <= len; x++) {
                    if (v == 3 && x == 0) continue; // 中間缺口
                    s.capped(x, 0, 1, p.base(), p.slab());
                }
            }
            case HAY -> {
                s.col(-1, 0, 2, Blocks.HAY_BLOCK);
                s.col(0, 0, 1 + v % 2, Blocks.HAY_BLOCK);
                s.col(-1, 1, 1 + v / 2, Blocks.HAY_BLOCK);
                s.col(1, 0, 1, Blocks.HAY_BLOCK);
                for (int z = -1; z <= 1; z++) s.col(-2, z, 1, Blocks.OAK_FENCE);
            }
            case PIPES -> {
                for (int x = -3; x <= 3; x++) {
                    s.col(x, 0, Math.abs(x) <= 1 ? 2 : 1, v < 2 ? Blocks.OXIDIZED_COPPER : Blocks.CUT_COPPER);
                }
                s.col(-3, 1, 2, Blocks.IRON_BLOCK);
                s.col(3, -1, 2, Blocks.IRON_BLOCK);
            }
            case ROCK -> {
                s.col(0, 0, 2, rock);
                s.col(1, 0, 1 + v % 2, rock);
                s.capped(0, 1, 1, rock, rockSlab);
                if (v >= 2) s.col(-1, 0, 1, rock);
            }
            case FALLEN_LOG -> {
                for (int x = -3; x <= 2; x++) s.col(x, 0, 1, trunk);
                s.col(-3, 1, 1, trunk);
                s.col(3, 0, 2, trunk);
                c.set(-1, s.g(-1, 1) + 1, 1, leaves);
                c.set(0, s.g(0, -1) + 1, -1, leaves);
            }
            case BUSHES -> {
                bush(s, 0, 0, leaves);
                bush(s, v % 2 == 0 ? -1 : 1, 1, leaves);
                s.col(0, -1, 1, rock);
            }
            case BROKEN_CORNER -> {
                for (int i = 0; i <= 3; i++) {
                    s.col(i, 0, Math.max(1, 4 - i - v % 2), p.wall());
                    if (i > 0) s.col(0, i, Math.max(1, 3 - i + v % 2), p.wall());
                }
                s.col(3, 2, 1, p.wall());
                s.col(-1, 0, 1, p.base());
            }
            case ROCK_ARCH -> {
                int top = Math.max(s.g(-3, 0), s.g(3, 0)) + 4;
                for (int x : new int[] { -4, -3, 3, 4 }) {
                    for (int z = -1; z <= 1; z++) {
                        int h = top - s.g(x, z) - (Math.abs(x) == 4 && z != 0 ? 2 : 0);
                        s.col(x, z, h, rock);
                    }
                }
                c.box(-3, top, -1, 3, top, 1, rock);
                c.box(-2, top + 1, 0, 1 + v % 2, top + 1, 0, rock);
                s.capped(5, 1, 1, rock, rockSlab);
            }
            case ROCK_PILLARS -> {
                int[][] at = { { 0, 0, 4 }, { 1, 0, 2 }, { -3, 2, 3 }, { -3, 1, 1 }, { 3, -2, 5 - v % 2 }, { 2, -3, 2 }, { 2, 3, 2 + v % 2 } };
                for (int[] a : at) s.col(a[0], a[1], a[2], rock);
            }
            case RIDGE -> {
                // 長條土丘：可以趴在稜線後面
                Block soil = dry ? p.wall() : biome == RegionBiome.ARCTIC_SNOW ? Blocks.SNOW_BLOCK
                    : biome == RegionBiome.INDUSTRIAL_YARD ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK;
                for (int x = -7; x <= 7; x++) {
                    double mid = Math.sin(x * 0.45 + v) * 1.6;
                    for (int z = -4; z <= 4; z++) {
                        double h = 2.6 - Math.abs(z - mid) * 1.1 - Math.max(0, Math.abs(x) - 4) * 0.6;
                        s.col(x, z, (int) Math.round(h), soil);
                    }
                }
            }
            case ICE_SPIKES -> {
                int[][] at = { { 0, 0, 5 }, { 1, 0, 3 }, { 0, 1, 2 }, { -3, -2, 4 - v % 2 }, { -2, -2, 2 }, { 3, 2, 3 + v % 2 }, { 3, 1, 1 }, { 2, -3, 2 } };
                for (int[] a : at) s.col(a[0], a[1], a[2], a[2] >= 4 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE);
            }
            case SNOW_WALL -> {
                for (int x = -3; x <= 3; x++) {
                    int z = Math.abs(x) == 3 ? 1 : 0;
                    s.col(x, z, x == 0 && v % 2 == 0 ? 1 : 2, Blocks.SNOW_BLOCK);
                }
            }
            case LANTERNS -> {
                for (int x : new int[] { -2, 2 }) {
                    s.col(x, 0, 2, Blocks.STONE_BRICKS);
                    c.set(x, s.g(x, 0) + 3, 0, Blocks.SHROOMLIGHT);
                    c.bottomSlab(x, s.g(x, 0) + 4, 0, Blocks.STONE_BRICK_SLAB);
                }
                for (int x = -1; x <= 1; x++) s.capped(x, 1, 1, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB);
            }
            case HEDGE -> {
                for (int x = -6; x <= 6; x++) {
                    if (x == -2 || x == -1 || x == 3 + v % 2) continue; // 穿越用的缺口
                    int g = s.g(x, 0);
                    c.set(x, g + 1, 0, leaves);
                    c.set(x, g + 2, 0, leaves);
                    if (Math.floorMod(x, 4) == 0) s.col(x, 1, 1, p.base());
                }
            }
            case CART -> {
                c.box(-1, 1, 0, 1, 1, 1, Blocks.SPRUCE_PLANKS);
                c.set(-1, 2, 0, Blocks.SPRUCE_PLANKS);
                c.set(-1, 2, 1, Blocks.SPRUCE_PLANKS);
                c.set(v % 2, 2, 0, dry ? Blocks.TERRACOTTA : Blocks.HAY_BLOCK);
                c.set(2, 1, 0, Blocks.SPRUCE_FENCE);
                s.fillUnder(2, p.base());
            }
            case SPOOLS -> {
                s.col(-1, 0, 2, Blocks.STRIPPED_SPRUCE_WOOD);
                s.col(-1, 1, 2, Blocks.STRIPPED_SPRUCE_WOOD);
                s.col(1, -1, 1, Blocks.STRIPPED_SPRUCE_WOOD);
                s.col(1, 0, 1 + v % 2, Blocks.STRIPPED_SPRUCE_WOOD);
            }
            case CRATES -> {
                c.box(-2, 1, -1, 0, 2, 0, paint);
                c.box(1, 1, -1, 2, 1, 1, p.trim());
                c.box(-1, 3, -1, 0, 3, 0, p.trim());
                if (v >= 2) c.box(-3, 1, 1, -2, 1, 2, p.cover());
                s.fillUnder(3, p.base());
            }
            case BOAT_RACK -> {
                for (int x = -4; x <= 3; x++) {
                    int half = x == -4 || x == 3 ? 0 : 1;
                    for (int z = -half; z <= half; z++) c.set(x, 1, z, Blocks.SPRUCE_PLANKS);
                    if (half > 0 && x % 2 == 0) {
                        c.set(x, 2, 1, p.cloth());
                        c.set(x, 2, -1, p.cloth());
                    }
                }
                c.box(-1, 2, 0, 0, 2, 0, p.cloth());
                s.fillUnder(4, p.base());
            }
            case BIG_TREE -> {
                int g = s.g(0, 0), h = 6 + v % 2;
                for (int x = 0; x <= 1; x++) for (int z = 0; z <= 1; z++) s.col(x, z, h, trunk);
                for (int[] root : new int[][] { { -1, 0 }, { 2, 1 }, { 0, 2 }, { 1, -1 } }) s.col(root[0], root[1], 1, trunk);
                for (int y = 0; y <= 3; y++) {
                    int r = y == 0 || y == 2 ? 3 : y == 1 ? 4 : 1;
                    for (int x = -r + 1; x <= r; x++) {
                        for (int z = -r + 1; z <= r; z++) {
                            if (Math.hypot(x - 0.5, z - 0.5) > r) continue;
                            if (y < 2 && x >= 0 && x <= 1 && z >= 0 && z <= 1) continue;
                            c.set(x, g + h - 1 + y, z, leaves);
                        }
                    }
                }
            }
        }
    }

    private static void tree(Site s, int x, int z, int h, Block trunk, BlockState leaves) {
        int g = s.g(x, z);
        s.c().box(x - 2, g + h, z - 2, x + 2, g + h + 1, z + 2, leaves);
        s.c().box(x - 1, g + h + 2, z - 1, x + 1, g + h + 2, z + 1, leaves);
        s.col(x, z, h, trunk);
    }

    private static void bush(Site s, int x, int z, BlockState leaves) {
        s.c().set(x, s.g(x, z) + 1, z, leaves);
        s.c().set(x, s.g(x, z) + 2, z, leaves);
        s.c().set(x + 1, s.g(x + 1, z) + 1, z, leaves);
    }

    private static void blob(Site s, int cx, int cz, int r, int top, Block rock) {
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = Math.hypot(x, z);
                if (d <= r + 0.3) s.col(cx + x, cz + z, (int) Math.round(top - d * 1.1), rock);
            }
        }
    }
}
