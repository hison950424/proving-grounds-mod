package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapLayout.SmallBuilding;
import com.provinggrounds.data.BRMapPresets.Preset;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 檔案: BRHydrologyTest.java
 * 目的: 第 16 批水系檢查：同一預設結果固定、水不外漏（水面旁不能有比水面低的陸地）、
 *       水不進城區／建築／祭壇、橋不能長得離譜、水面比例合理。
 */
@org.junit.jupiter.api.Tag("map")
class BRHydrologyTest {

    private static final int CX = 5000, CZ = 5000;

    @Test
    void hydrologyIsDeterministic() {
        for (Preset p : BRMapPresets.all()) {
            BRHydrology a = BRHydrology.of(p);
            BRHydrology b = BRHydrology.compute(p);
            System.out.println("OUT " + p.key() + " salt=" + a.salt() + " conflicts=" + a.conflicts + " riverLen=" + (int) a.riverLength + " lakeCells=" + a.lakeCells);
            assertEquals(a.segments(), b.segments(), p.key());
            assertEquals(a.lakeCells, b.lakeCells, p.key());
            for (int i = 0; i < 40; i++) {
                double x = (i * 37) % 300 - 150, z = (i * 91) % 300 - 150;
                assertEquals(a.waterTop(x, z), b.waterTop(x, z), p.key() + " " + x + "," + z);
            }
        }
    }

    @Test
    void waterNeverLeaksAndStaysOutOfBuildings() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), CX, CZ);
            int r = plan.preset.radius();
            int leaks = 0, wet = 0, total = 0;
            int[] dx = { 1, -1, 0, 0 };
            int[] dz = { 0, 0, 1, -1 };
            for (int x = -r; x <= r; x += 2) {
                for (int z = -r; z <= r; z += 2) {
                    if (Math.hypot(x, z) > r - 6) continue;
                    int wx = CX + x, wz = CZ + z;
                    total++;
                    int t = plan.waterTop(wx, wz);
                    if (t == Plan.NO_WATER) continue;
                    wet++;
                    for (int k = 0; k < 4; k++) {
                        int nx = wx + dx[k], nz = wz + dz[k];
                        int nt = plan.waterTop(nx, nz);
                        int ng = plan.surfaceY(nx, nz);
                        boolean held = nt != Plan.NO_WATER ? nt >= t : ng >= t;
                        if (!held) leaks++;
                    }
                }
            }
            assertEquals(0, leaks, preset.key() + " 有水會往旁邊漏出去的位置");
            double ratio = wet / (double) total;
            assertTrue(ratio < 0.30, preset.key() + " 水面過多 " + ratio);
        }
    }

    @Test
    void noWaterInsideSettlements() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), CX, CZ);
            for (DistrictBox d : plan.districts) {
                for (int x = d.minX(); x <= d.maxX(); x += 2) {
                    for (int z = d.minZ(); z <= d.maxZ(); z += 2) {
                        assertEquals(Plan.NO_WATER, plan.waterTop(x, z), preset.key() + " 城區 " + d.name() + " 裡有水 " + x + "," + z);
                    }
                }
            }
            for (CompoundBox c : plan.compounds) {
                for (int x = c.minX(); x <= c.maxX(); x += 2) {
                    for (int z = c.minZ(); z <= c.maxZ(); z += 2) {
                        assertEquals(Plan.NO_WATER, plan.waterTop(x, z), preset.key() + " 小房區裡有水 " + x + "," + z);
                    }
                }
            }
            for (PlacedBuilding b : plan.buildings) {
                assertFalse(plan.wetAt((b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2), preset.key() + " 建築中心是水 " + b.bp().id());
            }
            for (SmallBuilding b : plan.smallBuildings) {
                assertEquals(Plan.NO_WATER, plan.waterTop((b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2), preset.key() + " 小建築中心有水");
            }
            for (BlockPos a : plan.altars) {
                for (int dx = -6; dx <= 6; dx += 2) {
                    for (int dz = -6; dz <= 6; dz += 2) {
                        assertEquals(Plan.NO_WATER, plan.waterTop(a.getX() + dx, a.getZ() + dz), preset.key() + " 祭壇旁有水");
                    }
                }
            }
        }
    }

    @Test
    void bridgesStayShort() {
        // 水系規劃用預設座標（0,0）上的道路估算橋長；實際地圖的道路因地圖中心不同會有幾格偏移，所以這裡容許到 50 格
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), CX, CZ);
            for (RoadSeg s : plan.roads) {
                int n = Math.max(Math.abs(s.x1() - s.x0()), Math.abs(s.z1() - s.z0()));
                int run = 0, worst = 0;
                for (int i = 0; i <= n; i++) {
                    int x = s.x0() + (s.x1() - s.x0()) * i / Math.max(1, n);
                    int z = s.z0() + (s.z1() - s.z0()) * i / Math.max(1, n);
                    boolean wet = plan.waterTop(x, z) != Plan.NO_WATER;
                    run = wet ? run + 1 : 0;
                    worst = Math.max(worst, run);
                }
                assertTrue(worst <= 50, preset.key() + " 橋太長 " + worst + " 格，道路 (" + s.x0() + "," + s.z0() + ")→(" + s.x1() + "," + s.z1() + ")");
            }
        }
    }
}
