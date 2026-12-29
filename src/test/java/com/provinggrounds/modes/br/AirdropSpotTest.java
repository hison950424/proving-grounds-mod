package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 空投箱落點避讓：先水平最多 4 格、再往上，而且永遠是完整的 3×3×3 空間。 */
class AirdropSpotTest {

    /** 平地 y=0（地面上方第一格是 1），加上指定的實心方塊。 */
    private static final class World implements AirdropSpot.Probe {
        final Set<Long> solid = new HashSet<>();
        final Set<Long> wet = new HashSet<>();

        static long k(int x, int y, int z) { return ((long) (x + 512) << 40) | ((long) (y + 64) << 20) | (z + 512); }

        void wall(int x0, int x1, int z0, int z1, int h) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = 1; y <= h; y++) solid.add(k(x, y, z));
        }

        @Override public int ground(int x, int z) {
            for (int y = 60; y >= 1; y--) if (solid.contains(k(x, y, z))) return y + 1;
            return 1;
        }

        @Override public boolean bad(int x, int g, int z) { return wet.contains(k(x, 0, z)); }
        @Override public boolean free(int x, int y, int z) { return y >= 1 && !solid.contains(k(x, y, z)); }
        @Override public int maxCenterY() { return 100; }
    }

    private static void assertFits(World w, int[] c) {
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) for (int k = -1; k <= 1; k++) {
            assertTrue(w.free(c[0] + i, c[1] + k, c[2] + j), "卡進方塊");
        }
    }

    @Test
    void openGroundStaysPut() {
        assertArrayEquals(new int[] { 0, 2, 0 }, AirdropSpot.find(0, 0, new World()));
    }

    @Test
    void wallNearbyShiftsToNearestFreeSpot() {
        World w = new World();
        w.wall(1, 1, -20, 20, 10); // 東邊緊貼一道高牆
        int[] c = AirdropSpot.find(0, 0, w);
        assertArrayEquals(new int[] { -1, 2, 0 }, c); // 往西 1 格就夠
        assertFits(w, c);
    }

    @Test
    void shiftNeverExceedsFourThenGoesUp() {
        World w = new World();
        w.wall(-5, 5, -5, 5, 1);
        w.wall(0, 0, 0, 0, 6); // 原地是一根柱子
        for (int x = -5; x <= 5; x += 2) for (int z = -5; z <= 5; z += 2) w.wall(x, x, z, z, 9); // 四周密集高柱
        int[] c = AirdropSpot.find(0, 0, w);
        assertEquals(0, c[0]);
        assertEquals(0, c[2]);
        assertEquals(11, c[1]); // 9 格高柱上方
        assertFits(w, c);
    }

    @Test
    void waterIsAvoidedWithinReach() {
        World w = new World();
        for (int x = -2; x <= 40; x++) for (int z = -40; z <= 40; z++) w.wet.add(World.k(x, 0, z));
        int[] c = AirdropSpot.find(0, 0, w);
        assertEquals(-4, c[0]); // 岸邊在 -3，中心退到 -4
        assertFits(w, c);
    }
}
