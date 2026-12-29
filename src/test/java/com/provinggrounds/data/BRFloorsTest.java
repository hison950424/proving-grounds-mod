package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 區域地板（第 18 批）：材質混合、輪廓不是方框、道路寬窄與材質依層級不同。 */
class BRFloorsTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void districtFloorsMixMaterialsAndEdgesAreIrregular() {
        for (Preset preset : BRMapPresets.all()) {
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            long seed = preset.seed();
            Set<Block> mats = new HashSet<>();
            int minEdge = Integer.MAX_VALUE, maxEdge = Integer.MIN_VALUE;
            for (DistrictBox d : plan.districts) {
                for (int x = d.minX() + 6; x <= d.maxX() - 6; x += 2) {
                    for (int z = d.minZ() + 6; z <= d.maxZ() - 6; z += 2) {
                        mats.add(BRMapGenerator.columnSpec(plan, seed, x, z).top().getBlock());
                    }
                }
                // 西側邊界：由外往內第一個算「地板」的 x，沿著邊要有明顯起伏（不是一條直線）
                for (int z = d.minZ() + 8; z <= d.maxZ() - 8; z += 3) {
                    int first = Integer.MIN_VALUE;
                    for (int x = d.minX() - 14; x <= d.minX() + 12; x++) {
                        double sd = BRFloors.districtSigned(plan, x, z);
                        if (BRFloors.districtT(plan, x, z, sd, seed, Double.MAX_VALUE) <= 0.0) {
                            first = x;
                            break;
                        }
                    }
                    if (first != Integer.MIN_VALUE) {
                        minEdge = Math.min(minEdge, first - d.minX());
                        maxEdge = Math.max(maxEdge, first - d.minX());
                    }
                }
            }
            System.out.println("FLOORS " + preset.key() + " materials=" + mats.size() + " edgeSpread=" + minEdge + ".." + maxEdge);
            assertTrue(mats.size() >= 5, preset.key() + " 地板材質太單調 " + mats.size());
            assertTrue(maxEdge - minEdge >= 5, preset.key() + " 區域邊緣太整齊 " + minEdge + ".." + maxEdge);
        }
    }

    @Test
    void roadTiersLookDifferent() {
        Preset preset = BRMapPresets.all().get(0);
        Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
        for (int kind = 0; kind <= 3; kind++) {
            Set<Block> mats = new HashSet<>();
            int width = 0, n = 0;
            for (var s : plan.roads) {
                if (s.kind() != kind) continue;
                int mx = (s.x0() + s.x1()) / 2, mz = (s.z0() + s.z1()) / 2;
                // 垂直於線段方向量路面寬度（有鋪面的格數）
                double dx = s.x1() - s.x0(), dz = s.z1() - s.z0(), len = Math.hypot(dx, dz);
                if (len < 4) continue;
                int count = 0;
                for (int o = -6; o <= 6; o++) {
                    int x = (int) Math.round(mx - dz / len * o), z = (int) Math.round(mz + dx / len * o);
                    var r = plan.nearestRoad(x, z);
                    if (r == null || r.kind() != kind) continue;
                    var c = BRMapGenerator.columnSpec(plan, preset.seed(), x, z);
                    if (plan.waterTop(x, z) != Plan.NO_WATER) continue;
                    mats.add(c.top().getBlock());
                    count++;
                }
                width += count;
                n++;
            }
            System.out.println("ROADKIND " + kind + " materials=" + mats.size() + " avgScan=" + (n == 0 ? 0 : width / (double) n));
            assertTrue(n > 0 && mats.size() >= 2, "種類 " + kind + " 材質太單調");
        }
    }
}
