package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 分層道路網（第 18 批）：每個主題都要有支路、田埂、獸徑，連得到主幹道、不穿城區、橋不太長、不爬懸崖、有死路與岔路。 */
class BRRoadNetTest {

    private static double segDist(double px, double pz, RoadSeg s) {
        double vx = s.x1() - s.x0(), vz = s.z1() - s.z0();
        double l2 = vx * vx + vz * vz;
        double t = l2 <= 1e-9 ? 0 : Math.max(0, Math.min(1, ((px - s.x0()) * vx + (pz - s.z0()) * vz) / l2));
        return Math.hypot(px - (s.x0() + t * vx), pz - (s.z0() + t * vz));
    }

    private static double segSegDist(RoadSeg a, RoadSeg b) {
        return Math.min(Math.min(segDist(a.x0(), a.z0(), b), segDist(a.x1(), a.z1(), b)),
            Math.min(segDist(b.x0(), b.z0(), a), segDist(b.x1(), b.z1(), a)));
    }

    @Test
    void layeredNetworkIsSane() {
        for (Preset preset : BRMapPresets.all()) {
            long t0 = System.currentTimeMillis();
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            long ms = System.currentTimeMillis() - t0;
            int[] kinds = new int[4];
            for (RoadSeg s : plan.roads) kinds[s.kind()]++;
            System.out.println("ROADNET " + preset.key() + " main=" + kinds[0] + " branch=" + kinds[1] + " lane=" + kinds[2]
                + " trail=" + kinds[3] + " compounds=" + plan.compounds.size() + " micros=" + plan.microPois.size() + " ms=" + ms);
            assertTrue(kinds[1] > 0 || preset.theme() == BRMapPresets.Theme.NEON,  preset.key() + " 沒有支路");
            assertTrue(kinds[2] > 0 || preset.theme() == BRMapPresets.Theme.NEON, preset.key() + " 沒有田埂或林間步道");
            assertTrue(kinds[3] > 0 || preset.theme() == BRMapPresets.Theme.NEON, preset.key() + " 沒有獸徑");

            // 小房區大多接得到路
            int linked = 0;
            for (var c : plan.compounds) {
                for (RoadSeg s : plan.roads) {
                    if (s.kind() == BRRoadNet.BRANCH && (s.x0() == c.centerX() && s.z0() == c.centerZ())) {
                        linked++;
                        break;
                    }
                }
            }
            System.out.println("ROADNET stats(noRoute,detour,blocked,wet,ok)=" + java.util.Arrays.toString(BRRoadNet.LINK_STATS));
            System.out.println("ROADNET " + preset.key() + " linked=" + linked + "/" + plan.compounds.size());
            assertTrue(linked >= plan.compounds.size() * 0.8, preset.key() + " 太多小房區沒有路 " + linked + "/" + plan.compounds.size());

            // 連通：每條非主幹道線段都接得到主幹道
            int n = plan.roads.size();
            int[] parent = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;
            for (int i = 0; i < n; i++) {
                RoadSeg a = plan.roads.get(i);
                for (int j = i + 1; j < n; j++) {
                    RoadSeg b = plan.roads.get(j);
                    if (Math.abs(a.x0() - b.x0()) > 80 || Math.abs(a.z0() - b.z0()) > 80) continue;
                    if (segSegDist(a, b) <= 2.5) {
                        int ra = find(parent, i), rb = find(parent, j);
                        if (ra != rb) parent[ra] = rb;
                    }
                }
            }
            // 小房區裡面沒有畫路面：田埂從院落邊緣出發，算接在該小房區的支路上
            for (var c : plan.compounds) {
                int hub = -1;
                for (int i = 0; i < n; i++) {
                    RoadSeg s = plan.roads.get(i);
                    if (s.kind() == BRRoadNet.BRANCH && s.x0() == c.centerX() && s.z0() == c.centerZ()) { hub = i; break; }
                }
                if (hub < 0) continue;
                for (int i = 0; i < n; i++) {
                    RoadSeg s = plan.roads.get(i);
                    boolean touch = (s.x0() >= c.minX() - 2 && s.x0() <= c.maxX() + 2 && s.z0() >= c.minZ() - 2 && s.z0() <= c.maxZ() + 2)
                        || (s.x1() >= c.minX() - 2 && s.x1() <= c.maxX() + 2 && s.z1() >= c.minZ() - 2 && s.z1() <= c.maxZ() + 2);
                    if (touch) {
                        int ra = find(parent, i), rb = find(parent, hub);
                        if (ra != rb) parent[ra] = rb;
                    }
                }
            }
            // 主幹道本身（城區間）也算同一組
            int mainRoot = -1;
            for (int i = 0; i < n; i++) if (plan.roads.get(i).kind() == 0) { mainRoot = find(parent, i); break; }
            int detached = 0, sideCount = 0;
            for (int i = 0; i < n; i++) {
                if (plan.roads.get(i).kind() == 0) continue;
                sideCount++;
                if (find(parent, i) != mainRoot) {
                    detached++;
                    RoadSeg d = plan.roads.get(i);
                    System.out.println("ROADNET detached kind=" + d.kind() + " at " + d.x0() + "," + d.z0() + "->" + d.x1() + "," + d.z1());
                }
            }
            System.out.println("ROADNET " + preset.key() + " detached=" + detached + "/" + sideCount);
            assertTrue(detached <= sideCount * 0.04 + 2, preset.key() + " 孤立的小路太多 " + detached + "/" + sideCount);

            // 不穿城區；水上連續長度；落差
            int inDistrict = 0;
            double[] worstWet = new double[4];
            int[] bad = new int[4], samples = new int[4], worst = new int[4];
            for (RoadSeg s : plan.roads) {
                if (s.kind() == 0) continue;
                double len = Math.hypot(s.x1() - s.x0(), s.z1() - s.z0());
                int steps = Math.max(1, (int) Math.ceil(len));
                int prev = Integer.MIN_VALUE;
                for (int i = 0; i <= steps; i++) {
                    int x = (int) Math.round(s.x0() + (s.x1() - s.x0()) * (double) i / steps);
                    int z = (int) Math.round(s.z0() + (s.z1() - s.z0()) * (double) i / steps);
                    for (var d : plan.districts) {
                        if (x >= d.minX() - 1 && x <= d.maxX() + 1 && z >= d.minZ() - 1 && z <= d.maxZ() + 1) inDistrict++;
                    }
                    if (Math.hypot(x - plan.centerX, z - plan.centerZ) > preset.radius() - 16) { prev = Integer.MIN_VALUE; continue; }
                    if (plan.waterTop(x, z) != Plan.NO_WATER || plan.surfaceY(x, z) <= preset.waterLevel()) { prev = Integer.MIN_VALUE; continue; }
                    int y = plan.surfaceY(x, z);
                    if (prev != Integer.MIN_VALUE) {
                        int dy = Math.abs(y - prev);
                        worst[s.kind()] = Math.max(worst[s.kind()], dy);
                        if (dy > 1) bad[s.kind()]++;
                        samples[s.kind()]++;
                    }
                    prev = y;
                }
            }
            System.out.println("ROADNET " + preset.key() + " inDistrict=" + inDistrict
                + " grade branch worst=" + worst[1] + " bad=" + bad[1] + "/" + samples[1]
                + " lane worst=" + worst[2] + " bad=" + bad[2] + "/" + samples[2]
                + " trail worst=" + worst[3] + " bad=" + bad[3] + "/" + samples[3]);
            assertEquals(0, inDistrict, preset.key() + " 小路穿進城區");
            for (int k = 1; k <= 3; k++) {
                assertTrue(worst[k] <= 3 && bad[k] <= samples[k] / 100 + 2, preset.key() + " 種類 " + k + " 落差過大 worst=" + worst[k] + " bad=" + bad[k] + "/" + samples[k]);
            }

            // 有死路（端點附近沒有別的線段）也有岔路
            int deadEnds = 0;
            List<RoadSeg> side = new ArrayList<>();
            for (RoadSeg s : plan.roads) if (s.kind() >= 2) side.add(s);
            for (RoadSeg s : side) {
                for (int e = 0; e < 2; e++) {
                    double px = e == 0 ? s.x0() : s.x1(), pz = e == 0 ? s.z0() : s.z1();
                    boolean touched = false;
                    for (RoadSeg o : plan.roads) {
                        if (o == s) continue;
                        if (segDist(px, pz, o) <= 3.0) { touched = true; break; }
                    }
                    if (!touched) deadEnds++;
                }
            }
            System.out.println("ROADNET " + preset.key() + " deadEnds=" + deadEnds);
            assertTrue(deadEnds >= 3 || preset.theme() == BRMapPresets.Theme.NEON, preset.key() + " 沒有死路");
        }
    }

    private static int find(int[] p, int x) {
        while (p[x] != x) {
            p[x] = p[p[x]];
            x = p[x];
        }
        return x;
    }
}
