package com.provinggrounds.client;

import com.provinggrounds.modes.br.RankLevel;
import com.provinggrounds.modes.br.RankSystem;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 小階換算與排位結算動畫時間表。 */
class RankTimelineTest {

    @Test
    void everyTierHasTheSameNumberOfLevels() {
        RankSystem.Tier[] all = RankSystem.Tier.values();
        for (int i = 0; i < all.length - 1; i++) {
            assertEquals(RankLevel.STEPS, RankLevel.steps(all[i]));
            assertEquals(all[i + 1].minRp - all[i].minRp, RankLevel.size(all[i]) * RankLevel.STEPS); // 除得盡
            assertEquals(100, RankLevel.size(all[i])); // 每小階一樣長，讀條一樣快
        }
        assertEquals((all.length - 1) * RankLevel.STEPS + 1, RankLevel.COUNT);
        int prev = 0;
        for (int rp = 0; rp < 5000; rp++) {
            RankLevel l = RankLevel.forRp(rp);
            assertEquals(RankSystem.Tier.forRp(rp), l.tier());
            assertTrue(l.index() == prev || l.index() == prev + 1);
            assertTrue(l.minRp() <= rp && (l.endless() || rp < l.minRp() + l.size()));
            prev = l.index();
        }
        assertEquals(RankLevel.COUNT - 1, prev);
        assertEquals("青銅 1", RankLevel.nameOf(0));
        assertEquals("黃金 3", RankLevel.nameOf(1245));
        assertEquals("大師 5", RankLevel.nameOf(2999));
        assertEquals("戰神", RankLevel.nameOf(9000));
    }

    @Test
    void everyLevelHasItsOwnBadgeTexture() throws Exception {
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Set<String> keys = new java.util.TreeSet<>();
        for (int rp = 0; rp <= 3000; rp++) keys.add(RankLevel.forRp(rp).key());
        assertEquals(RankLevel.COUNT, keys.size());
        for (String key : keys) {
            try (var in = getClass().getResourceAsStream("/assets/provinggrounds/textures/gui/rank/" + key + ".png")) {
                assertNotNull(in, key);
                assertTrue(seen.add(java.util.Arrays.toString(in.readAllBytes())), key);
            }
        }
    }

    @Test
    void risingFillsTheBarThenContinuesFromZero() {
        RankTimeline t = new RankTimeline(480, 530); // 青銅 5 → 白銀 1
        assertEquals(80, t.at(RankTimeline.DELAY + 0.5).number());
        boolean full = false, zero = false;
        for (double s = 0; s < t.end(); s += 0.01) {
            RankTimeline.State st = t.at(s);
            if (st.level().index() == 4 && st.number() == 100) { full = true; assertFalse(zero); }
            if (st.level().index() == 5 && st.number() == 0) { zero = true; assertTrue(full); if (st.change() >= 0) assertTrue(st.tierChange()); }
        }
        assertTrue(full && zero);
        assertEquals(30, t.at(t.end()).number());
    }

    @Test
    void fallingEmptiesTheBarThenContinuesFromNinetyNine() {
        RankTimeline t = new RankTimeline(1220, 1180); // 黃金 3 → 黃金 2
        boolean empty = false, top = false;
        for (double s = 0; s < t.end(); s += 0.01) {
            RankTimeline.State st = t.at(s);
            if (st.level().step() == 3 && st.number() == 0) { empty = true; assertFalse(top); }
            if (st.level().step() == 2 && st.number() == 99) { top = true; assertTrue(empty); }
            assertTrue(st.number() < 100);
        }
        assertTrue(empty && top);
        assertEquals(80, t.at(t.end()).number());
    }

    @Test
    void legendShowsTheAccumulatedScore() {
        RankTimeline up = new RankTimeline(2960, 3030);
        assertEquals(60, up.at(0).number());
        assertEquals(3030, up.at(up.end()).number());
        RankTimeline down = new RankTimeline(3020, 2970);
        assertEquals(3020, down.at(0).number());
        assertEquals(70, down.at(down.end()).number());
    }

    @Test
    void anyChangeStartsAndEndsOnTheRealScoreAndNeverJumpsBack() {
        Random r = new Random(31);
        for (int n = 0; n < 3000; n++) {
            int before = r.nextInt(3600), after = Math.max(0, before - 120 + r.nextInt(320));
            RankTimeline t = new RankTimeline(before, after);
            assertShows(before, t.at(0));
            assertShows(after, t.at(t.end() - 0.01));
            assertTrue(t.settled(t.end() - RankTimeline.FADE_OUT));
            int prev = t.at(0).level().index();
            for (double s = 0; s < t.end(); s += 0.05) {
                RankTimeline.State st = t.at(s);
                int now = st.level().index();
                assertTrue(t.up ? now >= prev && now <= prev + 1 : now <= prev && now >= prev - 1);
                assertTrue(t.up ? st.bar() >= st.mark() - 1e-4 : st.bar() <= st.mark() + 1e-4, before + "→" + after);
                prev = now;
            }
        }
    }

    @Test
    void biggestPossibleMatchChangeStaysShort() {
        assertTrue(new RankTimeline(499, 687).end() < 11); // 單場最多約 +188（吃雞＋戰鬥分上限）
        assertTrue(new RankTimeline(3010, 2930).end() < 10);
        assertEquals(0, new RankTimeline(1000, 1000).at(3).number()); // 沒變化也能播
    }

    private static void assertShows(int rp, RankTimeline.State s) {
        RankLevel l = RankLevel.forRp(rp);
        assertEquals(l.index(), s.level().index());
        assertEquals(l.endless() ? rp : (rp - l.minRp()) * 100 / l.size(), s.number());
        assertTrue(s.change() < 0);
    }
}
