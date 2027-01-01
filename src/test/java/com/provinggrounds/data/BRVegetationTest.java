package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 野外植被規則：不長在水裡、建築道路旁、不會擋死路，結果只看種子（可重現）。 */
@org.junit.jupiter.api.Tag("map")
class BRVegetationTest {

    private static List<BRVegetation.Plant> all(Plan plan, BRVegetation.Region reg) {
        int r = plan.preset.radius();
        List<BRVegetation.Plant> out = new ArrayList<>(BRVegetation.trees(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r));
        out.addAll(BRVegetation.smalls(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r));
        return out;
    }

    @Test
    void plantsStayOutOfWaterBuildingsAndRoads() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            int r = preset.radius();
            BRVegetation.Region reg = new BRVegetation.Region(plan, plan.centerX - r - 4, plan.centerX + r + 4, plan.centerZ - r - 4, plan.centerZ + r + 4);
            List<BRVegetation.Plant> plants = all(plan, reg);
            assertTrue(preset.theme() == BRMapPresets.Theme.NEON ? plants.isEmpty() : !plants.isEmpty(), preset.key() + " 植物有無不符（霓虹深城應該完全沒有）");
            for (BRVegetation.Plant p : plants) {
                // 蘆葦本來就貼著水邊長，但植株本身那格不是水
                assertTrue(plan.waterTop(p.x(), p.z()) == Plan.NO_WATER && plan.surfaceY(p.x(), p.z()) > preset.waterLevel(),
                    preset.key() + " 植物長在水裡 " + p);
                assertEquals(plan.surfaceY(p.x(), p.z()), p.y(), preset.key() + " 植物高度與地面不同 " + p);
                assertTrue(reg.blocked(p.x(), p.z()) == false, preset.key() + " 植物長在禁區 " + p);
                assertTrue(plan.roadDistance(p.x(), p.z()) > 2.0, preset.key() + " 植物長在路上 " + p);
                for (var d : plan.districts) {
                    assertFalse(p.x() >= d.minX() && p.x() <= d.maxX() && p.z() >= d.minZ() && p.z() <= d.maxZ(), preset.key() + " 植物長在城區 " + p);
                }
                for (var c : plan.compounds) {
                    assertFalse(p.x() >= c.minX() && p.x() <= c.maxX() && p.z() >= c.minZ() && p.z() <= c.maxZ(), preset.key() + " 植物長在小房區 " + p);
                }
                for (var b : plan.smallBuildings) {
                    assertFalse(p.x() >= b.minX() && p.x() <= b.maxX() && p.z() >= b.minZ() && p.z() <= b.maxZ(), preset.key() + " 植物長在小建築 " + p);
                }
            }
        }
    }

    @Test
    void fieldCropsSitOnFarmlandWithWaterInReach() {
        int fields = 0;
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            int r = preset.radius();
            BRVegetation.Region reg = new BRVegetation.Region(plan, plan.centerX - r - 4, plan.centerX + r + 4, plan.centerZ - r - 4, plan.centerZ + r + 4);
            for (BRVegetation.Plant s : BRVegetation.sites(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r)) {
                if (s.kind() != BRVegetation.Kind.FIELD) continue;
                fields++;
                List<BRVegetation.Cell> cells = BRVegetation.cells(s);
                for (BRVegetation.Cell c : cells) {
                    if (!BRVegetation.isCrop(c.mat())) continue;
                    // 作物正下方一定有一格耕地
                    assertTrue(cells.stream().anyMatch(g -> g.x() == c.x() && g.z() == c.z() && g.y() == c.y() - 1
                        && g.mat() == BRVegetation.Mat.FARMLAND), preset.key() + " 作物下面不是耕地 " + c);
                    // 耕地搆得到水（水平 4 格內、同高或高一格）
                    assertTrue(cells.stream().anyMatch(w -> w.mat() == BRVegetation.Mat.WATER
                        && Math.abs(w.x() - c.x()) <= 4 && Math.abs(w.z() - c.z()) <= 4
                        && w.y() >= c.y() - 1 && w.y() <= c.y()), preset.key() + " 作物旁沒有水 " + c);
                }
                for (BRVegetation.Cell w : cells) {
                    if (w.mat() != BRVegetation.Mat.WATER) continue;
                    // 水的四周同高的格子不能是空的（不會流出去）：地面不比水低
                    for (int[] d : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
                        assertTrue(reg.sy(w.x() + d[0], w.z() + d[1]) >= w.y(), preset.key() + " 水旁地面較低 " + w);
                    }
                }
            }
        }
        assertTrue(fields > 0, "測試地圖裡一塊農田都沒有，測不到東西");
    }

    @Test
    void sitesAreFlatAndKeepAwayFromEverything() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            int r = preset.radius();
            BRVegetation.Region reg = new BRVegetation.Region(plan, plan.centerX - r - 4, plan.centerX + r + 4, plan.centerZ - r - 4, plan.centerZ + r + 4);
            List<BRVegetation.Plant> sites = BRVegetation.sites(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r);
            java.util.Map<BRVegetation.Kind, Integer> count = new java.util.EnumMap<>(BRVegetation.Kind.class);
            for (BRVegetation.Plant s : sites) {
                count.merge(s.kind(), 1, Integer::sum);
                for (BRVegetation.Cell c : BRVegetation.cells(s)) {
                    assertFalse(reg.blocked(c.x(), c.z()), preset.key() + " 場景壓到禁區 " + s.kind() + " " + c);
                    assertTrue(plan.waterTop(c.x(), c.z()) == Plan.NO_WATER, preset.key() + " 場景在水裡 " + s.kind() + " " + c);
                    assertTrue(Math.abs(c.x() - s.x()) <= s.rx() && Math.abs(c.z() - s.z()) <= s.rz(), preset.key() + " 場景超出自己的範圍 " + s.kind() + " " + c);
                }
            }
            System.out.println("SITES " + preset.key() + " " + count);
            assertTrue(preset.theme() == BRMapPresets.Theme.NEON ? sites.isEmpty() : !sites.isEmpty(), preset.key() + " 野外場景有無不符（霓虹深城應該完全沒有）");
        }
    }

    @Test
    void treesKeepSpacingAndLeaveOpenGround() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            int r = preset.radius();
            BRVegetation.Region reg = new BRVegetation.Region(plan, plan.centerX - r - 4, plan.centerX + r + 4, plan.centerZ - r - 4, plan.centerZ + r + 4);
            List<BRVegetation.Plant> trees = BRVegetation.trees(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r);
            java.util.Set<Long> trunks = new java.util.HashSet<>();
            for (BRVegetation.Plant t : trees) {
                assertTrue(trunks.add(((long) t.x() << 32) ^ (t.z() & 0xFFFFFFFFL)), preset.key() + " 兩棵樹同一格");
            }
            // 相鄰樹幹至少隔 3 格（切比雪夫距離），人與 AI 永遠擠得過
            for (BRVegetation.Plant a : trees) {
                for (BRVegetation.Plant b : trees) {
                    if (a == b) continue;
                    if (Math.abs(a.x() - b.x()) > 4 || Math.abs(a.z() - b.z()) > 4) continue;
                    assertTrue(Math.max(Math.abs(a.x() - b.x()), Math.abs(a.z() - b.z())) >= 3, preset.key() + " 樹幹太近 " + a + " " + b);
                }
            }
            // 樹冠涵蓋的面積不到陸地的 55%，保留空地給對槍
            java.util.Set<Long> canopy = new java.util.HashSet<>();
            for (BRVegetation.Plant t : trees) {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) canopy.add(((long) (t.x() + dx) << 32) ^ ((t.z() + dz) & 0xFFFFFFFFL));
            }
            long land = 0;
            for (int x = -r; x <= r; x += 3) {
                for (int z = -r; z <= r; z += 3) {
                    if (Math.hypot(x, z) < r - 6 && !plan.wetAt(plan.centerX + x, plan.centerZ + z)) land++;
                }
            }
            double cover = canopy.size() / 9.0 / Math.max(1, land);
            System.out.println("VEG " + preset.key() + " trees=" + trees.size() + " cover=" + String.format("%.2f", cover));
            assertTrue(cover < 0.55, preset.key() + " 樹冠太滿 " + cover);
        }
    }

    @Test
    void sameSeedSamePlantsAndShapesStayAboveGround() {
        Preset preset = BRMapPresets.all().get(0);
        Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
        int cx = plan.centerX, cz = plan.centerZ;
        BRVegetation.Region a = new BRVegetation.Region(plan, cx - 80, cx + 80, cz - 80, cz + 80);
        BRVegetation.Region b = new BRVegetation.Region(plan, cx - 80, cx + 80, cz - 80, cz + 80);
        List<BRVegetation.Plant> p1 = new ArrayList<>(BRVegetation.trees(a, cx - 60, cx + 60, cz - 60, cz + 60));
        p1.addAll(BRVegetation.smalls(a, cx - 60, cx + 60, cz - 60, cz + 60));
        List<BRVegetation.Plant> p2 = new ArrayList<>(BRVegetation.trees(b, cx - 60, cx + 60, cz - 60, cz + 60));
        p2.addAll(BRVegetation.smalls(b, cx - 60, cx + 60, cz - 60, cz + 60));
        assertEquals(p1, p2);
        for (BRVegetation.Kind k : BRVegetation.Kind.values()) {
            if (k.ordinal() >= BRVegetation.Kind.FIELD.ordinal()) continue; // 野外場景的方塊由 siteAt 建好，不能用空殼測
            BRVegetation.Plant pl = new BRVegetation.Plant(0, 0, 70, k, 5, 7);
            for (BRVegetation.Cell c : BRVegetation.cells(pl)) assertTrue(c.y() > 70, k + " 方塊在地面以下");
            assertFalse(BRVegetation.cells(pl).isEmpty(), k + " 沒有方塊");
        }
    }

    @Test
    void treesNeverSpanMoreThanCanopyRadius() {
        for (BRVegetation.Kind k : BRVegetation.Kind.values()) {
            if (k.ordinal() >= BRVegetation.Kind.FIELD.ordinal()) continue;
            for (int h = 2; h <= 10; h++) {
                BRVegetation.Plant pl = new BRVegetation.Plant(0, 0, 70, k, h, 3);
                for (BRVegetation.Cell c : BRVegetation.cells(pl)) {
                    assertTrue(Math.abs(c.x()) <= BRVegetation.CANOPY && Math.abs(c.z()) <= BRVegetation.CANOPY, k + " 超出樹冠半徑 " + c);
                }
            }
        }
    }
}
