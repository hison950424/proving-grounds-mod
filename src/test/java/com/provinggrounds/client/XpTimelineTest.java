package com.provinggrounds.client;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 對局經驗結算動畫時間表。 */
class XpTimelineTest {

    /** Lv1 從 0 起、Lv2 從 100 起，之後每級 50（目前的等級曲線）。 */
    private static long[] linear(int startLevel, int count) {
        long[] t = new long[count];
        for (int i = 0; i < count; i++) {
            int lv = startLevel + i;
            t[i] = lv <= 1 ? 0 : 100 + 50L * (lv - 2);
        }
        return t;
    }

    @Test
    void noLevelUpStaysInOneLevelAndCountsUpEvenly() {
        XpTimeline tl = new XpTimeline(120, 140, 2, linear(2, 2)); // Lv2：100～150
        assertEquals(0, tl.levelsGained());
        XpTimeline.State first = tl.at(0);
        assertEquals(0f, first.alpha(), 1e-6);
        assertEquals(2, first.level());
        assertEquals(20, first.xpInLevel());
        assertEquals(50, first.need());
        XpTimeline.State end = tl.at(tl.end() - 0.001);
        assertEquals(20, end.gained());
        assertEquals(40, end.xpInLevel());
    }

    @Test
    void levelUpChangesLevelAndRestartsFromZero() {
        XpTimeline tl = new XpTimeline(140, 260, 2, linear(2, 5)); // Lv2→Lv3→Lv4→Lv5（門檻 100／150／200／250／300）
        assertEquals(3, tl.levelsGained());
        long prevGained = -1;
        int prevLevel = 2;
        boolean sawReset = false;
        for (double t = 0; t <= tl.end(); t += 0.01) {
            XpTimeline.State s = tl.at(t);
            assertTrue(s.gained() >= prevGained, "已加的經驗不能倒退");
            assertTrue(s.level() >= prevLevel, "等級不能倒退");
            assertTrue(s.bar() >= 0f && s.bar() <= 1f);
            if (s.level() > prevLevel && s.change() >= 0.5f) { sawReset = true; assertTrue(s.xpInLevel() == 0); }
            prevGained = s.gained();
            prevLevel = s.level();
        }
        assertTrue(sawReset);
        XpTimeline.State last = tl.at(tl.end() - 0.001);
        assertEquals(5, last.level());
        assertEquals(120, last.gained());
        assertEquals(260 - 250, last.xpInLevel());
    }

    @Test
    void settledOnlyAfterCountingFinishes() {
        XpTimeline tl = new XpTimeline(0, 99, 1, linear(1, 2)); // Lv1：0～100
        assertFalse(tl.settled(1.0));
        assertTrue(tl.settled(tl.end() - XpTimeline.FADE_OUT - 0.1));
        assertTrue(tl.end() < 12, "單場動畫不能拖太久");
    }

    @Test
    void randomRunsAreMonotonicAndLandOnTheRightLevel() {
        Random r = new Random(7);
        for (int n = 0; n < 300; n++) {
            int startLevel = 1 + r.nextInt(30);
            long start = startLevel <= 1 ? 0 : 100 + 50L * (startLevel - 2);
            long before = start + r.nextInt(50);
            long gained = 1 + r.nextInt(400);
            long after = before + gained;
            int endLevel = after < 100 ? 1 : (int) (2 + (after - 100) / 50);
            int count = endLevel - startLevel + 2;
            XpTimeline tl = new XpTimeline(before, after, startLevel, linear(startLevel, count));
            long prev = -1;
            for (double t = 0; t <= tl.end(); t += 0.02) {
                XpTimeline.State s = tl.at(t);
                assertTrue(s.gained() >= prev);
                assertTrue(s.xpInLevel() >= 0 && s.xpInLevel() <= s.need());
                prev = s.gained();
            }
            XpTimeline.State s = tl.at(tl.end() - 0.001);
            assertEquals(endLevel, s.level());
            assertEquals(gained, s.gained());
            assertEquals(endLevel - startLevel, tl.levelsGained());
        }
    }

    @Test
    void beforeBelowFirstThresholdIsClamped() {
        // 跨太多級時封包只送最後幾級：起點被夾到第一級的起點，不會當掉
        XpTimeline tl = new XpTimeline(0, 300, 3, linear(3, 4)); // Lv3 起 150，門檻 150／200／250／300
        XpTimeline.State s = tl.at(tl.end() - 0.001);
        assertEquals(5, s.level());
        assertTrue(s.gained() <= 150);
        assertEquals(2, tl.levelsGained());
    }
}
