package com.provinggrounds.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 等級曲線：Lv2 要 100，之後每級所需 50、55、60…（遞增）。 */
class LevelCurveTest {

    private static int lv(long xp) { return PlayerDataManager.levelFor(xp, 100, 50, 5); }

    @Test
    void knownPoints() {
        assertEquals(1, lv(0));
        assertEquals(1, lv(99));
        assertEquals(2, lv(100));
        assertEquals(2, lv(149));
        assertEquals(3, lv(150));   // Lv2→3 要 50
        assertEquals(3, lv(204));
        assertEquals(4, lv(205));   // Lv3→4 要 55
        assertEquals(8, lv(500));
        assertEquals(13, lv(1000));
        assertEquals(24, lv(2500));
    }

    @Test
    void matchesStepByStepAccumulationEverywhere() {
        long threshold = 100; // Lv2 的門檻
        int level = 2;
        long need = 50;
        for (long xp = 0; xp < 200_000; xp++) {
            if (xp == threshold + need) { threshold += need; need += 5; level++; }
            assertEquals(xp < 100 ? 1 : level, lv(xp), "xp=" + xp);
        }
    }

    @Test
    void zeroGrowthIsTheOldLinearCurve() {
        for (long xp = 0; xp < 5000; xp += 7) {
            int old = xp < 100 ? 1 : (int) (2 + (xp - 100) / 50);
            assertEquals(old, PlayerDataManager.levelFor(xp, 100, 50, 0));
        }
    }
}
