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
@org.junit.jupiter.api.Tag("map")
class BRMapDistributionTest {

    private static final int SEEDS = 25;

    @Test
    void everySideOfTheMapGetsSmallAreas() {
        for (Preset base : BRMapPresets.all()) {
            for (int s = 0; s < SEEDS; s++) {
                Plan p = BRMapLayout.rollPlan(base, 7919L * s + 13, 4992, -5008);
                String at = base.key() + " 種子 " + s;
                assertTrue(BRMapLayout.isComplete(p), at + " 佈局不完整");
                if (base.theme() == BRMapPresets.Theme.NEON) continue; // 200 格塞滿高樓，沒有留給小房區的空地
                // 每一側分到的數量要跟得上那一側可蓋的陸地比例（海的方位每次不同；河湖邊的空地蓋不了，所以門檻放寬到 0.4）
                int[] land = new int[4], got = new int[4];
                int landAll = 0;
                for (int x = -base.radius(); x <= base.radius(); x += 12) {
                    for (int z = -base.radius(); z <= base.radius(); z += 12) {
                        final int wx = p.centerX + x, wz = p.centerZ + z;
                        // 河與湖也不是可蓋的陸地（第 16 批水系）
                        if (Math.hypot(x, z) > base.radius() - 36
                            || BRMapLayout.evalNaturalHeight(p.preset, x, z) <= base.waterLevel() + 1.5 || p.wetAt(wx, wz)) continue;
                        if (p.districts.stream().anyMatch(d -> wx >= d.minX() - 26 && wx <= d.maxX() + 26
                            && wz >= d.minZ() - 26 && wz <= d.maxZ() + 26)) continue;
                        landAll++;
                        side(land, x, z);
                    }
                }
                for (CompoundBox c : p.compounds) side(got, c.centerX() - p.centerX, c.centerZ() - p.centerZ);
                for (MicroPoi m : p.microPois) side(got, m.x() - p.centerX, m.z() - p.centerZ);
                double total = p.compounds.size() + p.microPois.size();
                for (int i = 0; i < 4; i++) {
                    assertTrue(got[i] / total >= 0.4 * land[i] / landAll,
                        at + " 第 " + i + " 側太空：" + got[i] + "/" + total + "，陸地 " + land[i] + "/" + landAll);
                }
            }
        }
    }

    private static void side(int[] n, int x, int z) {
        n[x > 0 ? 0 : 1]++;
        n[z > 0 ? 2 : 3]++;
    }

    @Test
    void districtsVaryInPlaceAndSizeButKeepEveryBuilding() {
        for (Preset base : BRMapPresets.all()) {
            if (base.key().equals("neon")) continue; // 霓虹深城是固定棋盤街廓（NeonGrid），城區位置與大小不隨種子變
            java.util.Set<String> places = new java.util.HashSet<>();
            int want = base.districts().stream().mapToInt(d -> d.buildingIds().size()).sum();
            for (int s = 0; s < SEEDS; s++) {
                Preset p = base.withSeed(31L * s + 5);
                assertEquals(p, base.withSeed(31L * s + 5), "同種子要得到同佈局");
                int cell = base.radius() <= 250 ? 27 : 40; // 200 格的霓虹深城格子縮小
                places.add(p.districts().get(0).relX() / cell + "," + p.districts().get(0).relZ() / cell);
                assertEquals(want, p.districts().stream().mapToInt(d -> d.buildingIds().size()).sum());
                int min = p.districts().stream().mapToInt(d -> d.buildingIds().size()).min().orElse(0);
                int max = p.districts().stream().mapToInt(d -> d.buildingIds().size()).max().orElse(0);
                assertTrue(min >= 2 && max - min >= 2, base.key() + " 城區大小太一致 " + min + "～" + max);
            }
            assertTrue(places.size() >= 8, base.key() + " 主城位置變化太少 " + places);
        }
    }

    @Test
    void differentSeedsGiveDifferentLayouts() {
        for (Preset base : BRMapPresets.all()) {
            Plan a = BRMapLayout.rollPlan(base, 1, 0, 0), b = BRMapLayout.rollPlan(base, 2, 0, 0);
            if (!base.key().equals("neon")) assertNotEquals(a.compounds, b.compounds); // 霓虹深城沒有小房區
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
            if (!base.key().equals("neon")) assertNotEquals(old.compounds, now.compounds);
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
    void altarsAreFewAndSpreadOverTheWholeMap() {
        for (Preset base : BRMapPresets.all()) {
            double farthest = 0;
            for (int s = 0; s < SEEDS; s++) {
                Plan p = BRMapLayout.rollPlan(base, 104729L * s + 3, 4992, -5008);
                assertEquals(base.altarCount(), p.altars.size());
                assertTrue(BRMapLayout.altarsSpaced(p), base.key() + " 種子 " + s + " 祭壇太近 " + p.altars);
                farthest = Math.max(farthest, farthestFromAltar(p));
            }
            assertTrue(farthest <= base.radius() * 0.86, base.key() + " 有地方離祭壇太遠 " + farthest);
        }
    }

    private static double farthestFromAltar(Plan p) {
        double far = 0;
        int r = p.preset.radius();
        for (int x = -r; x <= r; x += 15) {
            for (int z = -r; z <= r; z += 15) {
                int wx = p.centerX + x, wz = p.centerZ + z;
                if (Math.hypot(x, z) > r * 0.95 || p.wetAt(wx, wz)) continue;
                far = Math.max(far, p.altars.stream().mapToDouble(a -> Math.hypot(a.getX() - wx, a.getZ() - wz)).min().orElse(9999));
            }
        }
        return far;
    }

    @Test
    void movingAltarsLeavesEverythingElseAlone() {
        for (Preset base : BRMapPresets.all()) {
            if (base.key().equals("neon")) continue; // 霓虹深城祭壇固定在四個角落廣場
            for (int s = 0; s < 6; s++) {
                Plan old = BRMapLayout.rollPlan(base, 42 + s, 4992, 4992);
                BRMapLayout.Rebuild r = BRMapLayout.relocateAltars(old, 99 + s);
                assertNotNull(r, base.key() + " 找不到空地");
                Plan now = r.plan();
                assertEquals(base.altarCount(), now.altars.size());
                assertTrue(BRMapLayout.altarsSpaced(now), base.key() + " 搬完太近 " + now.altars);
                assertTrue(BRMapLayout.isComplete(now), base.key() + " 搬完撞到建築");
                assertNotEquals(old.altars, now.altars);
                assertEquals(old.buildings, now.buildings);
                assertEquals(old.smallBuildings, now.smallBuildings);
                assertEquals(old.microPois, now.microPois);
                assertEquals(old.roads, now.roads);
                assertTrue(now.covers.size() >= old.covers.size() * 0.85, base.key() + " 掩體少太多");
                // 地面高度有變的位置都在清除範圍內，而且不在建築基地底下
                for (int x = old.centerX - base.radius(); x <= old.centerX + base.radius(); x += 4) {
                    for (int z = old.centerZ - base.radius(); z <= old.centerZ + base.radius(); z += 4) {
                        if (old.surfaceY(x, z) == now.surfaceY(x, z)) continue;
                        final int fx = x, fz = z;
                        assertTrue(r.areas().stream().anyMatch(a -> a.near(fx, fz, 0)), base.key() + " 漏清 " + x + "," + z);
                        assertTrue(now.districts.stream().noneMatch(d -> fx >= d.minX() && fx <= d.maxX() && fz >= d.minZ() && fz <= d.maxZ()));
                        assertTrue(now.compounds.stream().noneMatch(c -> fx >= c.minX() && fx <= c.maxX() && fz >= c.minZ() && fz <= c.maxZ()));
                    }
                }
            }
        }
    }

    @Test
    void openGroundAlwaysHasShelterNearbyButIsNotFilledUp() {
        for (Preset base : BRMapPresets.all()) {
            Plan p = BRMapLayout.rollPlan(base, 77, 0, 0);
            int land = 0, bare = 0, blocked = 0;
            for (int x = -base.radius() + 30; x <= base.radius() - 30; x += 9) {
                for (int z = -base.radius() + 30; z <= base.radius() - 30; z += 9) {
                    if (Math.hypot(x, z) > base.radius() - 30 || p.wetAt(x, z)) continue;
                    land++;
                    if (!BRMapLayout.hasShelterNear(x, z, 30.0, p.covers, p.buildings, p.smallBuildings, p.microPois)) bare++;
                    final int fx = x, fz = z;
                    if (p.covers.stream().anyMatch(c -> Math.hypot(c.x() - fx, c.z() - fz)
                        <= com.provinggrounds.admin.build.WildCovers.byId(c.kind()).radius + 3)) blocked++;
                }
            }
            assertTrue(bare <= land * 0.02, base.key() + " 太空曠的地方 " + bare + "/" + land);
            assertTrue(blocked <= land * 0.35, base.key() + " 掩體太密，空投難找空地 " + blocked + "/" + land);
            assertTrue(p.covers.stream().mapToInt(BRMapLayout.CoverSpot::kind).distinct().count() >= 9, base.key() + " 掩體樣式太少");
        }
    }

    @Test
    void handmadeMapsWithSameRadiusAreNotMatched() {
        for (String name : new String[] { "經典", "腐蝕之地", "櫻峰之城", "普羅米修斯禁區", null }) {
            assertNull(BRMapPresets.byDisplayName(name));
        }
        for (Preset p : BRMapPresets.all()) assertSame(p, BRMapPresets.byDisplayName(p.displayName()));
    }
}
