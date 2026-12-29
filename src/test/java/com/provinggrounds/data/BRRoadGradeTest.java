package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import org.junit.jupiter.api.Test;

/**
 * 道路中線幾乎不能有高於 1 格的落差（跳一下就能上）：主幹道兩旁的山脊與土丘會收斂（BRMapLayout.mainRoadDist）；
 * 支路、田埂、獸徑（BRRoadNet）順地勢找路，各層的詳細落差統計在 BRRoadNetTest；這裡容許 1% 的取樣點超過 1 格。
 */
class BRRoadGradeTest {

    @Test
    void roadsHaveNoCliffSteps() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            int worst = 0, bad = 0, samples = 0;
            for (BRMapLayout.RoadSeg s : plan.roads) {
                double len = Math.hypot(s.x1() - s.x0(), s.z1() - s.z0());
                int n = (int) Math.ceil(len);
                int prev = Integer.MIN_VALUE;
                for (int i = 0; i <= n; i++) {
                    int x = (int) Math.round(s.x0() + (s.x1() - s.x0()) * (double) i / n);
                    int z = (int) Math.round(s.z0() + (s.z1() - s.z0()) * (double) i / n);
                    if (Math.hypot(x - plan.centerX, z - plan.centerZ) > preset.radius() - 16) { prev = Integer.MIN_VALUE; continue; } // 地圖邊緣的圍牆坡不算
                    if (plan.waterTop(x, z) != Plan.NO_WATER || plan.surfaceY(x, z) <= preset.waterLevel()) { prev = Integer.MIN_VALUE; continue; }
                    int y = plan.surfaceY(x, z);
                    if (prev != Integer.MIN_VALUE) {
                        int d = Math.abs(y - prev);
                        worst = Math.max(worst, d);
                        if (d > 1) bad++;
                        samples++;
                    }
                    prev = y;
                }
            }
            System.out.println("ROADGRADE " + preset.key() + " worst=" + worst + " bad=" + bad + "/" + samples);
            assertTrue(worst <= 3 && bad <= samples / 100 + 2, preset.key() + " 道路落差過大 worst=" + worst + " bad=" + bad + "/" + samples);
        }
    }
}
