package com.provinggrounds.data;

import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.CastleGorge.Geo;
import com.provinggrounds.data.CastleWorks.Mechanism;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** 山吹城（機關城）：關著的橋、山道、城門真的過不去，打開就過得去，淺灘永遠能走，誰都不會被關死。 */
@org.junit.jupiter.api.Tag("map")
class CastleWorksTest {

    private static final int R = 285, W = 2 * R + 1;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 一張地圖的可走模型：地面＋人工結構；不含建築與植被（它們都離屏障 5 格以上）。 */
    private static final class World {
        final BRMapLayout.Plan plan;
        final Preset p;
        final Geo g;
        final int[] ground = new int[W * W], water = new int[W * W];
        final boolean[] cliff = new boolean[W * W];
        final Map<BlockPos, BlockState> works = new HashMap<>();
        final Map<Long, int[]> range = new HashMap<>();
        final List<Mechanism> mechs;
        boolean fordBlocked;

        World(long seed) {
            plan = BRMapLayout.rollPlan(BRMapPresets.byDisplayName("山吹城"), seed, 0, 0);
            p = plan.preset;
            g = CastleGorge.geo(p);
            for (int x = -R; x <= R; x++) {
                for (int z = -R; z <= R; z++) {
                    int i = idx(x, z);
                    ground[i] = plan.surfaceY(x, z);
                    water[i] = plan.waterTop(x, z);
                    cliff[i] = BRMapGenerator.gorgeCliff(plan, x, z, ground[i]);
                }
            }
            CastleWorks.build(p, 0, 0, (x, y, z, s) -> set(new BlockPos(x, y, z), s));
            mechs = CastleWorks.mechanisms(p, 0, 0);
        }

        void set(BlockPos at, BlockState s) {
            works.put(at, s);
            range.merge(((long) at.getX() << 32) ^ (at.getZ() & 0xffffffffL), new int[] { at.getY(), at.getY() },
                (a, b) -> new int[] { Math.min(a[0], b[0]), Math.max(a[1], b[1]) });
        }

        void state(Set<Integer> open) {
            for (Mechanism m : mechs) {
                boolean solid = open.contains(m.id()) == m.solidWhenOpen();
                for (List<CastleWorks.Cell> row : m.rows()) {
                    for (CastleWorks.Cell c : row) works.put(c.pos(), solid ? CastleWorks.solid(m, c.part())
                        : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        }

        static int idx(int x, int z) { return (x + R) * W + z + R; }

        boolean solid(int x, int y, int z) {
            BlockState s = works.get(new BlockPos(x, y, z));
            return s != null ? !s.isAir() : y <= ground[idx(x, z)];
        }

        boolean slick(int x, int y, int z) {
            BlockState s = works.get(new BlockPos(x, y, z));
            if (s != null) return s.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS) || s.is(net.minecraft.world.level.block.Blocks.WHITE_CONCRETE)
                || s.is(net.minecraft.world.level.block.Blocks.DARK_OAK_PLANKS) || s.is(net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS);
            return cliff[idx(x, z)];
        }

        List<Integer> feet(int x, int z) {
            List<Integer> out = new ArrayList<>();
            int i = idx(x, z);
            int[] r = range.get(((long) x << 32) ^ (z & 0xffffffffL));
            int lo = ground[i] + 1, hi = lo;
            if (r != null) { lo = Math.min(lo, r[0]); hi = Math.max(hi, r[1] + 1); }
            for (int y = lo; y <= hi; y++) {
                if (water[i] != BRMapLayout.Plan.NO_WATER && y <= water[i]) continue;
                if (solid(x, y - 1, z) && !solid(x, y, z) && !solid(x, y + 1, z)) out.add(y);
            }
            if (water[i] != BRMapLayout.Plan.NO_WATER && !solid(x, water[i], z) && !solid(x, water[i] + 1, z)) out.add(water[i]);
            return out;
        }

        /** 從標準方位的點出發走得到的區塊。 */
        Set<Integer> reach(int cx, int cz) {
            int sx = CastleGorge.worldX(p, cx, cz), sz = CastleGorge.worldZ(p, cx, cz);
            Set<Integer> regions = new TreeSet<>();
            Set<Long> seen = new HashSet<>();
            ArrayDeque<int[]> q = new ArrayDeque<>();
            int y0 = ground[idx(sx, sz)] + 1;
            q.add(new int[] { sx, y0, sz });
            seen.add(BlockPos.asLong(sx, y0, sz));
            while (!q.isEmpty()) {
                int[] a = q.poll();
                double ax = p.canonX(a[0], a[2]), az = p.canonZ(a[0], a[2]);
                // 站在牆上、城門樓上不算進到那一區
                if (a[1] == ground[idx(a[0], a[2])] + 1 && CastleGorge.barrierDist(p, a[0], a[2]) > 6) regions.add(CastleGorge.region(g, ax, az));
                for (int d = 0; d < 4; d++) {
                    int x = a[0] + (d == 0 ? 1 : d == 1 ? -1 : 0), z = a[2] + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (Math.abs(x) > R || Math.abs(z) > R) continue;
                    if (fordBlocked && Math.abs(p.canonX(x, z) - g.fordX()) < CastleGorge.FORD_HALF + 32
                        && p.canonZ(x, z) < CastleGorge.riverZ(g, p.canonX(x, z)) && p.canonZ(x, z) > CastleGorge.riverZ(g, p.canonX(x, z)) - 60) continue; // 連北岸坡道一起封住
                    int down = Integer.MIN_VALUE;
                    for (int f : feet(x, z)) {
                        if (f > a[1]) {
                            int up = f - a[1];
                            boolean room = true;
                            for (int y = a[1] + 2; y <= f + 1; y++) room &= !solid(a[0], y, a[2]);
                            if (room && up <= (slick(x, f - 1, z) ? 1 : 3)) add(q, seen, x, f, z);
                        } else down = Math.max(down, f);
                    }
                    if (down != Integer.MIN_VALUE && !solid(x, a[1], z) && !solid(x, a[1] + 1, z)) add(q, seen, x, down, z);
                }
            }
            return regions;
        }

        private static void add(ArrayDeque<int[]> q, Set<Long> seen, int x, int y, int z) {
            if (seen.add(BlockPos.asLong(x, y, z))) q.add(new int[] { x, y, z });
        }
    }

    @Test
    void mechanismsReallyControlPassage() {
        for (long seed : new long[] { 600302L, 11L, 222L, 3333L }) {
            World w = new World(seed);
            Geo g = w.g;
            int sx = g.bridges()[1], sz = CastleWorks.southBank(g, sx) + 14;
            String at = "種子 " + seed + " 轉向 " + w.p.turn();
            w.state(Set.of());
            assertEquals(Set.of(CastleGorge.SOUTH, CastleGorge.NORTH_LOW), land(w.reach(sx, sz)), at + "：全關只有淺灘能過河");
            w.fordBlocked = true;
            assertEquals(Set.of(CastleGorge.SOUTH), land(w.reach(sx, sz)), at + "：不走淺灘就過不了河");
            w.state(Set.of(0));
            assertTrue(w.reach(sx, sz).contains(CastleGorge.NORTH_LOW), at + "：西橋");
            w.state(Set.of(1));
            assertTrue(w.reach(sx, sz).contains(CastleGorge.NORTH_LOW), at + "：中橋");
            w.state(Set.of(2));
            Set<Integer> high = w.reach(sx, sz);
            assertTrue(high.contains(CastleGorge.NORTH_HIGH), at + "：高橋");
            assertFalse(high.contains(CastleGorge.CASTLE), at + "：城門關著進不了主城");
            w.fordBlocked = false;
            w.state(Set.of(CastleWorks.TRAIL));
            high = w.reach(sx, sz);
            assertTrue(high.contains(CastleGorge.NORTH_HIGH), at + "：山道");
            assertFalse(high.contains(CastleGorge.CASTLE), at + "：城門關著進不了主城");
            w.state(Set.of(CastleWorks.TRAIL, CastleWorks.BIG_GATE));
            assertTrue(w.reach(sx, sz).contains(CastleGorge.CASTLE), at + "：大城門");
            w.state(Set.of(CastleWorks.TRAIL, CastleWorks.SMALL_GATE));
            assertTrue(w.reach(sx, sz).contains(CastleGorge.CASTLE), at + "：小城門");
            w.state(Set.of());
            assertTrue(w.reach(g.gateX(), g.castleZ1() - 8).contains(CastleGorge.SOUTH), at + "：全關時城裡的人出得來");
        }
    }

    private static Set<Integer> land(Set<Integer> r) {
        Set<Integer> out = new TreeSet<>(r);
        out.remove(CastleGorge.RIVER);
        return out;
    }

    @Test
    void consolesStandOnReachableGround() {
        for (long seed = 1; seed <= 12; seed++) {
            Preset p = BRMapPresets.byDisplayName("山吹城").withSeed(seed);
            List<Mechanism> all = CastleWorks.mechanisms(p, 32, -48);
            assertEquals(6, all.size());
            Set<BlockPos> cells = new HashSet<>();
            for (int i = 0; i < 6; i++) {
                assertEquals(i, all.get(i).id());
                all.get(i).rows().forEach(r -> r.forEach(c -> assertTrue(cells.add(c.pos()), "機關格子重複")));
            }
            for (Mechanism m : all) {
                for (BlockPos c : m.consoles()) {
                    assertFalse(cells.contains(c));
                    int y = CastleWorks.groundY(p, (int) p.canonX(c.getX() - 32, c.getZ() + 48), (int) p.canonZ(c.getX() - 32, c.getZ() + 48));
                    assertEquals(y + 1, c.getY(), "種子 " + seed + " " + m.name() + " 機關台懸空或埋住");
                }
            }
        }
    }

    @Test
    void brokenBridgeCannotBeJumped() {
        for (long seed = 1; seed <= 12; seed++) {
            Geo g = CastleGorge.geo(BRMapPresets.byDisplayName("山吹城").withSeed(seed));
            int x = (g.bridges()[0] + g.bridges()[1]) / 2;
            assertTrue(CastleWorks.southBank(g, x) - CastleWorks.northBank(g, x) - 10 >= 9, "斷橋缺口太窄");
        }
    }

    @Test
    void routesFollowOpenPassages() {
        Preset p = BRMapPresets.byDisplayName("山吹城");
        Geo g = CastleGorge.geo(p);
        double sx = g.bridges()[1], sz = CastleWorks.southBank(g, g.bridges()[1]) + 20, tx = g.gateX(), tz = g.castleZ1() - 12;
        double wx = CastleGorge.worldX(p, (int) sx, (int) sz), wz = CastleGorge.worldZ(p, (int) sx, (int) sz);
        double gx = CastleGorge.worldX(p, (int) tx, (int) tz), gz = CastleGorge.worldZ(p, (int) tx, (int) tz);
        CastleRoutes.Step open = CastleRoutes.next(p, wx, 76, wz, gx, gz, m -> 0);
        assertNotNull(open);
        assertNotEquals(CastleRoutes.FORD, open.mechanism());
        CastleRoutes.Step closed = CastleRoutes.next(p, wx, 76, wz, gx, gz, m -> m < 3 ? 5000 : 0);
        assertNotNull(closed);
        assertEquals(CastleRoutes.FORD, closed.mechanism());
        assertNull(CastleRoutes.next(p, wx, 76, wz, wx + 3, wz, m -> 0), "同一區塊不需要中繼點");
        // 一步一步照著走一定走得到
        double x = wx, z = wz, y = 76;
        for (int i = 0; i < 12; i++) {
            CastleRoutes.Step s = CastleRoutes.next(p, x, y, z, gx, gz, m -> 0);
            if (s == null) break;
            x = s.x() - 0.5; y = s.y(); z = s.z() - 0.5;
        }
        assertEquals(CastleGorge.CASTLE, CastleGorge.region(g, p.canonX(x, z), p.canonZ(x, z)));
    }

    @Test
    void 只有敵人必經的機關才算擋得住() {
        for (long seed = 1; seed <= 12; seed++) {
            Preset p = BRMapPresets.byDisplayName("山吹城").withSeed(seed);
            Geo g = CastleGorge.geo(p);
            String at = "種子 " + seed;
            int bx = g.bridges()[1];
            double[] south = world(p, bx, CastleWorks.southBank(g, bx) + 6), north = world(p, bx, CastleWorks.northBank(g, bx) - 6);
            double[] deck = world(p, bx, (CastleWorks.southBank(g, bx) + CastleWorks.northBank(g, bx)) / 2);
            int y = CastleGorge.deckY(1) + 1;
            assertTrue(CastleRoutes.cuts(p, 1, south[0], south[1], north[0], y, north[1], m -> 0), at + "：敵人在對岸橋頭");
            assertTrue(CastleRoutes.cuts(p, 1, south[0], south[1], deck[0], y, deck[1], m -> 0), at + "：敵人在橋上");
            assertFalse(CastleRoutes.cuts(p, 1, south[0], south[1], deck[0], 56, deck[1], m -> 0), at + "：敵人在橋下的水裡");
            assertFalse(CastleRoutes.cuts(p, 0, south[0], south[1], north[0], y, north[1], m -> 0), at + "：他不走西橋");
            assertFalse(CastleRoutes.cuts(p, 1, south[0], south[1], south[0] + 2, y, south[1], m -> 0), at + "：同一側");
            assertFalse(CastleRoutes.cuts(p, CastleWorks.BIG_GATE, south[0], south[1], north[0], y, north[1], m -> 0), at + "：城門不在旁邊");
            double[] in = world(p, g.gateX(), g.castleZ1() - 8), out = world(p, g.gateX(), g.castleZ1() + 8);
            assertTrue(CastleRoutes.cuts(p, CastleWorks.BIG_GATE, in[0], in[1], out[0], CastleWorks.groundY(p, g.gateX(), g.castleZ1() + 8) + 1, out[1], m -> 0), at + "：大城門");
        }
    }

    private static double[] world(Preset p, int cx, int cz) {
        return new double[] { CastleGorge.worldX(p, cx, cz), CastleGorge.worldZ(p, cx, cz) };
    }
}
