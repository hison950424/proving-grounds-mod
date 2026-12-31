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

    // ── 第 43 批：每場隨機、數量隨地圖大小、一定在大區域 ─────────────────────────────

    private static List<double[]> centers(double[]... c) { return List.of(c); }

    @Test
    void zoneCountScalesWithRadiusAndNeverBelowOne() {
        assertEquals(0, HotZones.zoneCount(300, 0));
        assertEquals(1, HotZones.zoneCount(50, 8), "再小的圖也至少 1 處");
        assertEquals(1, HotZones.zoneCount(200, 8));
        assertEquals(2, HotZones.zoneCount(300, 7));
        assertEquals(2, HotZones.zoneCount(400, 7));
        assertEquals(3, HotZones.zoneCount(500, 6));
        assertEquals(4, HotZones.zoneCount(700, 7));
        assertEquals(1, HotZones.zoneCount(700, 1), "只有 1 個候選就只能 1 處");
        assertEquals(2, HotZones.zoneCount(700, 4), "不超過候選的一半，才換得出位置");
        int last = 0;
        for (int r = 100; r <= 800; r += 25) {
            int n = HotZones.zoneCount(r, 20);
            assertTrue(n >= last, "地圖越大熱點不會變少");
            last = n;
        }
    }

    @Test
    void candidatesAreDistrictsWithEnoughPoints() {
        double[][] all = concat(cluster(11, 30, -120, 0, 15), cluster(12, 30, 120, 0, 15), cluster(13, 3, 0, 150, 10), cluster(14, 40, 0, -150, 15));
        List<double[]> c = centers(new double[] { -120, 0 }, new double[] { 120, 0 }, new double[] { 0, 150 }, new double[] { 0, -150 },
            new double[] { 900, 900 }, new double[] { 120.3, 0.2 });
        List<HotZones.Zone> z = HotZones.candidates(c, all[0], all[1], 0, 0, 300);
        assertEquals(3, z.size(), "點太少的城區、圖外的中心、重複的中心都不算");
        for (HotZones.Zone q : z) assertEquals(HotZones.zoneRadius(300), q.r(), 1e-9);
        assertTrue(z.stream().anyMatch(q -> q.x() == -120 && q.z() == 0));
        assertTrue(z.stream().anyMatch(q -> q.x() == 0 && q.z() == -150));
    }

    @Test
    void candidatesFallBackToDensityWithoutDistricts() {
        double[][] all = concat(cluster(15, 80, -150, 0, 20), cluster(16, 80, 150, 0, 20), cluster(17, 80, 0, 200, 20));
        List<HotZones.Zone> z = HotZones.candidates(List.of(), all[0], all[1], 0, 0, 400);
        assertFalse(z.isEmpty());
        assertTrue(z.stream().anyMatch(q -> q.contains(-150, 0)));
        assertTrue(HotZones.candidates(List.of(), cluster(18, 40, 0, 0, 30)[0], cluster(18, 40, 0, 0, 30)[1], 0, 0, 400).isEmpty(), "點太少不設");
    }

    private static List<HotZones.Zone> ring(int n, double radius, double zoneR) {
        List<HotZones.Zone> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new HotZones.Zone(Math.cos(i * 2 * Math.PI / n) * radius, Math.sin(i * 2 * Math.PI / n) * radius, zoneR));
        return out;
    }

    @Test
    void pickHonorsCountAndStaysInsideCandidates() {
        List<HotZones.Zone> cands = ring(7, 220, 48);
        for (int seed = 0; seed < 200; seed++) {
            List<HotZones.Zone> got = HotZones.pick(cands, 3, 300, List.of(), new Random(seed));
            assertEquals(3, got.size());
            assertEquals(3, new java.util.HashSet<>(got).size(), "不重複");
            assertTrue(cands.containsAll(got), "一定是候選大區域");
        }
        assertTrue(HotZones.pick(cands, 0, 300, List.of(), new Random(1)).isEmpty());
        assertTrue(HotZones.pick(List.of(), 2, 300, List.of(), new Random(1)).isEmpty());
        assertEquals(7, HotZones.pick(cands, 99, 300, List.of(), new Random(1)).size(), "要的比候選多就全給");
    }

    @Test
    void pickIsDeterministicForSameSeed() {
        List<HotZones.Zone> cands = ring(7, 220, 48);
        assertEquals(HotZones.pick(cands, 2, 300, List.of(), new Random(42)), HotZones.pick(cands, 2, 300, List.of(), new Random(42)));
    }

    /** 每場不同：候選夠多時，連抽的兩場完全不重複；每個候選都有機會被抽到。 */
    @Test
    void consecutiveRollsDifferAndEveryCandidateGetsChosen() {
        List<HotZones.Zone> cands = ring(7, 220, 48);
        Random rnd = new Random(2027);
        List<HotZones.Zone> prev = List.of();
        java.util.Set<HotZones.Zone> seen = new java.util.HashSet<>();
        for (int i = 0; i < 300; i++) {
            List<HotZones.Zone> got = HotZones.pick(cands, 2, 300, prev, rnd);
            for (HotZones.Zone z : got) assertFalse(prev.contains(z), "第 " + i + " 場與上一場重複");
            seen.addAll(got);
            prev = got;
        }
        assertEquals(7, seen.size(), "每個大區域都抽得到");
        // 只有 1 處、候選 ≥ 2：永遠換地方
        prev = List.of();
        for (int i = 0; i < 100; i++) {
            List<HotZones.Zone> got = HotZones.pick(cands, 1, 200, prev, rnd);
            assertEquals(1, got.size());
            assertNotEquals(prev, got);
            prev = got;
        }
    }

    @Test
    void pickSeparatesZonesWhenPossibleAndStillFillsWhenNot() {
        List<HotZones.Zone> cands = ring(7, 220, 48);
        double minSep = Math.max(2.2 * 48, 0.4 * 300);
        for (int seed = 0; seed < 100; seed++) {
            List<HotZones.Zone> got = HotZones.pick(cands, 2, 300, List.of(), new Random(seed));
            assertTrue(Math.hypot(got.get(0).x() - got.get(1).x(), got.get(0).z() - got.get(1).z()) >= minSep - 1e-9, "能分開就分開");
        }
        // 全部擠在一起：放寬距離也要湊滿
        List<HotZones.Zone> tight = List.of(new HotZones.Zone(0, 0, 48), new HotZones.Zone(10, 0, 48), new HotZones.Zone(20, 0, 48));
        assertEquals(2, HotZones.pick(tight, 2, 300, List.of(), new Random(5)).size());
    }
}
