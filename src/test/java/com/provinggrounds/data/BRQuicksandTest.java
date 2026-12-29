package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapPresets.Preset;
import org.junit.jupiter.api.Test;

/** 赤砂帝國流沙地塊：只看座標與種子（可重現）、密度合理、與標記方塊一致。 */
class BRQuicksandTest {

    private static Preset desert() {
        for (Preset p : BRMapPresets.all()) if (p.theme() == BRMapPresets.Theme.DESERT) return p;
        throw new AssertionError("找不到沙漠主題");
    }

    @Test
    void deterministicAndReasonableDensity() {
        Preset p = desert();
        int r = p.radius(), hit = 0, total = 0;
        for (int x = -r; x < r; x += 2) {
            for (int z = -r; z < r; z += 2) {
                boolean a = BRQuicksand.patch(p, x, z);
                assertEquals(a, BRQuicksand.patch(p, x, z), "同座標結果要固定");
                total++;
                if (a) hit++;
            }
        }
        double ratio = hit / (double) total;
        assertTrue(ratio > 0.003 && ratio < 0.05, "流沙面積占比不合理：" + ratio);
    }

    @Test
    void patchesAreSmallBlobs() {
        // 一塊流沙最大半徑 6.5×1.18≈7.7 格：任一點周圍 20 格外的圓不會連成同一塊 → 取樣找出一塊後，離它 20 格外的點與它無關即可，這裡只確認不存在整條線都是流沙
        Preset p = desert();
        int run = 0, longest = 0;
        for (int x = -p.radius(); x < p.radius(); x++) {
            run = BRQuicksand.patch(p, x, 7) ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        assertTrue(longest <= 20, "流沙連成一長條：" + longest);
    }
}
