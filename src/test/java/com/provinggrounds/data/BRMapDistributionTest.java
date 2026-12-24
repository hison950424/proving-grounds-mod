package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.MicroPoi;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: BRMapDistributionTest.java
 * 目的: 用多組種子確認小區域與微據點散佈全圖、每次重製佈局不同、局部重製不動沒勾選的層，
 *       以及半徑相同的手工舊地圖不會被當成主題地圖。
 */
class BRMapDistributionTest {

    private static final int SEEDS = 25;

    @Test
    void everySideOfTheMapGetsSmallAreas() {
        for (Preset base : BRMapPresets.all()) {
            for (int s = 0; s < SEEDS; s++) {
                Plan p = BRMapLayout.rollPlan(base, 7919L * s + 13, 4992, -5008);
                String at = base.key() + " 種子 " + s;
                assertTrue(BRMapLayout.isComplete(p), at + " 佈局不完整");
                // 東、西、北三側都要有（南側在港灣與大陸是海，另外不檢查）
                int east = 0, west = 0, north = 0;
                for (CompoundBox c : p.compounds) {
                    if (c.centerX() > p.centerX) east++; else west++;
                    if (c.centerZ() < p.centerZ) north++;
                }
                for (MicroPoi m : p.microPois) {
                    if (m.x() > p.centerX) east++; else west++;
                    if (m.z() < p.centerZ) north++;
                }
                int total = p.compounds.size() + p.microPois.size();
                assertTrue(east >= total * 0.25 && west >= total * 0.25, at + " 東西失衡 " + west + "/" + east);
                assertTrue(north >= total * 0.25, at + " 北側過空 " + north + "/" + total);
            }
        }
    }

    @Test
    void differentSeedsGiveDifferentLayouts() {
        for (Preset base : BRMapPresets.all()) {
            Plan a = BRMapLayout.rollPlan(base, 1, 0, 0), b = BRMapLayout.rollPlan(base, 2, 0, 0);
            assertNotEquals(a.compounds, b.compounds);
            assertNotEquals(a.microPois, b.microPois);
        }
    }

    @Test
    void partialRebuildKeepsUnselectedLayersAndStoreRoundTrips() {
        for (Preset base : BRMapPresets.all()) {
            Plan old = BRMapLayout.rollPlan(base, 42, 4992, 4992);
            Plan back = BRLayoutStore.decode(BRLayoutStore.encode(old));
            assertNotNull(back);
            assertEquals(old.preset, back.preset);
            assertEquals(old.buildings, back.buildings);
            assertEquals(old.smallBuildings, back.smallBuildings);
            assertEquals(old.districts, back.districts);
            assertEquals(old.compounds, back.compounds);
            assertEquals(old.roads, back.roads);
            assertEquals(old.altars, back.altars);
            assertEquals(old.microPois, back.microPois);
            assertEquals(old.covers, back.covers);

            BRMapLayout.Rebuild r = BRMapLayout.rebuildLayers(back, false, true, false, false, 99);
            Plan now = r.plan();
            assertNotEquals(old.compounds, now.compounds);
            assertEquals(old.buildings, now.buildings);
            assertEquals(old.altars, now.altars);
            assertEquals(old.microPois, now.microPois);
            assertTrue(old.covers.containsAll(now.covers));
            assertTrue(BRMapLayout.isComplete(now), base.key() + " 局部重製撞到祭壇");
            // 地表有變的位置一定要在清除範圍內，否則會留下斷崖或舊房子
            for (int x = old.centerX - base.radius(); x <= old.centerX + base.radius(); x += 5) {
                for (int z = old.centerZ - base.radius(); z <= old.centerZ + base.radius(); z += 5) {
                    if (old.surfaceY(x, z) == now.surfaceY(x, z)) continue;
                    final int fx = x, fz = z;
                    assertTrue(r.areas().stream().anyMatch(a -> a.near(fx, fz, 0)), base.key() + " 漏清 " + x + "," + z);
                }
            }

            Plan wild = BRMapLayout.rebuildLayers(old, false, false, true, false, 99).plan();
            assertEquals(old.smallBuildings, wild.smallBuildings);
            assertNotEquals(old.microPois, wild.microPois);
        }
    }

    @Test
    void handmadeMapsWithSameRadiusAreNotMatched() {
        for (String name : new String[] { "經典", "腐蝕之地", "櫻峰之城", "山吹城", "普羅米修斯禁區", null }) {
            assertNull(BRMapPresets.byDisplayName(name));
        }
        for (Preset p : BRMapPresets.all()) assertSame(p, BRMapPresets.byDisplayName(p.displayName()));
    }
}
