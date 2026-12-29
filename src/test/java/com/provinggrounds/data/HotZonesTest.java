package com.provinggrounds.data;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 第 21 批：熱點大區域選取（純函式）。 */
class HotZonesTest {

    private static double[][] cluster(long seed, int n, double cx, double cz, double spread) {
        Random r = new Random(seed);
        double[] xs = new double[n], zs = new double[n];
        for (int i = 0; i < n; i++) { xs[i] = cx + r.nextGaussian() * spread; zs[i] = cz + r.nextGaussian() * spread; }
        return new double[][] {xs, zs};
    }

    private static double[][] concat(double[][]... parts) {
        int n = 0; for (double[][] p : parts) n += p[0].length;
        double[] xs = new double[n], zs = new double[n]; int k = 0;
        for (double[][] p : parts) for (int i = 0; i < p[0].length; i++) { xs[k] = p[0][i]; zs[k] = p[1][i]; k++; }
        return new double[][] {xs, zs};
    }

    @Test
    void tooFewPointsHasNoZone() {
        double[][] a = cluster(1, 40, 0, 0, 30);
        assertTrue(HotZones.find(a[0], a[1], 0, 0, 400).isEmpty());
    }

    @Test
    void twoOrThreeZonesAndSeparated() {
        // 均勻底噪＋三個密集團
        Random r = new Random(7);
        double[] bx = new double[300], bz = new double[300];
        for (int i = 0; i < 300; i++) { bx[i] = (r.nextDouble() - 0.5) * 700; bz[i] = (r.nextDouble() - 0.5) * 700; }
        double[][] all = concat(new double[][] {bx, bz}, cluster(2, 60, -200, -150, 25), cluster(3, 60, 180, 120, 25), cluster(4, 60, 0, 220, 25));
        List<HotZones.Zone> z = HotZones.find(all[0], all[1], 0, 0, 400);
        assertEquals(3, z.size());
        double r0 = HotZones.zoneRadius(400);
        for (int i = 0; i < z.size(); i++) {
            assertEquals(r0, z.get(i).r(), 1e-9);
            assertTrue(Math.hypot(z.get(i).x(), z.get(i).z()) <= 400 * 0.85 + r0, "中心在地圖內");
            for (int j = i + 1; j < z.size(); j++) {
                assertTrue(Math.hypot(z.get(i).x() - z.get(j).x(), z.get(i).z() - z.get(j).z()) >= 0.35 * 400, "熱點彼此要分開");
            }
        }
        // 最密的三團都被選到
        assertTrue(z.stream().anyMatch(q -> q.contains(-200, -150)));
        assertTrue(z.stream().anyMatch(q -> q.contains(180, 120)));
        assertTrue(z.stream().anyMatch(q -> q.contains(0, 220)));
    }

    @Test
    void smallerMapGetsTwo() {
        double[][] all = concat(cluster(5, 40, -100, 0, 20), cluster(6, 40, 100, 0, 20));
        List<HotZones.Zone> z = HotZones.find(all[0], all[1], 0, 0, 300);
        assertEquals(2, z.size());
    }

    @Test
    void deterministicAndOrderIndependent() {
        double[][] all = concat(cluster(8, 120, -150, 0, 30), cluster(9, 120, 150, 0, 30), cluster(10, 100, 0, 200, 30));
        List<HotZones.Zone> a = HotZones.find(all[0], all[1], 0, 0, 400);
        // 反轉點位順序
        int n = all[0].length;
        double[] rx = new double[n], rz = new double[n];
        for (int i = 0; i < n; i++) { rx[i] = all[0][n - 1 - i]; rz[i] = all[1][n - 1 - i]; }
        List<HotZones.Zone> b = HotZones.find(rx, rz, 0, 0, 400);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).x(), b.get(i).x(), 1e-6);
            assertEquals(a.get(i).z(), b.get(i).z(), 1e-6);
        }
    }

    @Test
    void radiusClamped() {
        assertEquals(40.0, HotZones.zoneRadius(100), 1e-9);
        assertEquals(90.0, HotZones.zoneRadius(2000), 1e-9);
        assertEquals(64.0, HotZones.zoneRadius(400), 1e-9);
    }
}
