package com.provinggrounds.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 檔案: HotZones.java
 * 目的: 第 21 批：物資「熱點大區域」。純函式。
 *       第 43 批起：熱點不再固定。地圖先有一份「候選大區域」（{@link #candidates}：每個大城區一個圓，
 *       沒有大城區資料才退回點位最密集的幾塊），熱點數量依地圖大小決定（{@link #zoneCount}，最少 1 個），
 *       每場開局從候選中隨機抽（{@link #pick}，盡量避開上一場抽過的）。
 *       熱點內：生成箱子的機率較高、高階箱的權重較高（數值在 [loot] 設定）；大地圖上畫出範圍。
 */
public final class HotZones {

    private HotZones() {}

    /** 熱點圓：世界座標中心與半徑（格）。 */
    public record Zone(double x, double z, double r) {
        public boolean contains(double px, double pz) {
            double dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= r * r;
        }
    }

    /** 熱點數量下限：少於這麼多點位的地圖不設熱點。 */
    public static final int MIN_POINTS = 60;
    /** 點位達這個數量才設 3 個熱點，否則 2 個。 */
    public static final int THREE_ZONE_POINTS = 240;

    /** 候選大區域內至少要有這麼多物資點才算數（太冷清的城區不當熱點）。 */
    public static final int MIN_ZONE_POINTS = 8;
    /** 地圖半徑每多少格多一處熱點（四捨五入，最少 1 處）。 */
    public static final double RADIUS_PER_ZONE = 170.0;
    /** 沒有大城區資料、改用點位密度找候選時，最多找幾塊。 */
    public static final int FALLBACK_CANDIDATES = 6;

    /**
     * 每場的熱點數量：地圖半徑 ÷ 170 四捨五入、最少 1；但不超過候選數的一半（無條件進位），
     * 才留得出空間讓每場抽到不同的位置。沒有候選＝0。
     */
    public static int zoneCount(double mapRadius, int candidates) {
        if (candidates <= 0) return 0;
        int byRadius = Math.max(1, (int) Math.round(mapRadius / RADIUS_PER_ZONE));
        int cap = Math.max(1, (candidates + 1) / 2);
        return Math.min(byRadius, Math.min(cap, candidates));
    }

    /**
     * 候選大區域：每個大城區中心（centers，{x, z}）一個圓，圓內物資點要有 {@link #MIN_ZONE_POINTS} 個以上、中心在地圖內；
     * 一個都沒有（例如手工匯入的地圖沒有區域標籤）就退回依點位密度找（最多 {@link #FALLBACK_CANDIDATES} 塊）。
     * 點位少於 {@link #MIN_POINTS} 的地圖沒有候選。
     */
    public static List<Zone> candidates(List<double[]> centers, double[] xs, double[] zs,
                                        double mapCx, double mapCz, double mapRadius) {
        List<Zone> out = new ArrayList<>();
        if (xs.length < MIN_POINTS || mapRadius <= 0) return out;
        double r = zoneRadius(mapRadius);
        double r2 = r * r;
        for (double[] c : centers) {
            if (Math.hypot(c[0] - mapCx, c[1] - mapCz) > mapRadius) continue;
            boolean dup = false;
            for (Zone z : out) if (Math.abs(z.x() - c[0]) < 1 && Math.abs(z.z() - c[1]) < 1) { dup = true; break; }
            if (dup) continue;
            int n = 0;
            for (int i = 0; i < xs.length; i++) {
                double dx = xs[i] - c[0], dz = zs[i] - c[1];
                if (dx * dx + dz * dz <= r2) n++;
            }
            if (n >= MIN_ZONE_POINTS) out.add(new Zone(c[0], c[1], r));
        }
        if (out.isEmpty()) return findN(xs, zs, mapCx, mapCz, mapRadius, FALLBACK_CANDIDATES);
        return out;
    }

    /**
     * 從候選抽 want 處：先把上一場抽過的排到後面，再隨機打亂，依序挑與已選的至少相隔 max(2.2 倍半徑, 地圖半徑的 40%) 的；
     * 不夠就放寬到 2 倍半徑（不重疊）、再不夠不限距離；沒抽過的全部試完才輪到上一場抽過的。
     * 結果只由 rnd 決定。
     */
    public static List<Zone> pick(List<Zone> candidates, int want, double mapRadius, List<Zone> previous, Random rnd) {
        List<Zone> out = new ArrayList<>();
        if (want <= 0 || candidates.isEmpty()) return out;
        List<Zone> fresh = new ArrayList<>(), old = new ArrayList<>();
        for (Zone z : candidates) (previous.contains(z) ? old : fresh).add(z);
        Collections.shuffle(fresh, rnd);
        Collections.shuffle(old, rnd);
        double r = candidates.get(0).r();
        double[] seps = { Math.max(2.2 * r, 0.4 * mapRadius), 2.0 * r, 0.0 };
        for (List<Zone> group : List.of(fresh, old)) {
            for (double sep : seps) {
                for (Zone z : group) {
                    if (out.size() >= want) return out;
                    if (out.contains(z)) continue;
                    boolean far = true;
                    for (Zone o : out) if (Math.hypot(z.x() - o.x(), z.z() - o.z()) < sep) { far = false; break; }
                    if (far) out.add(z);
                }
            }
        }
        return out;
    }

    /** 熱點半徑：地圖半徑的 16%，限制在 40～90 格。 */
    public static double zoneRadius(double mapRadius) {
        return Math.max(40.0, Math.min(90.0, mapRadius * 0.16));
    }

    /**
     * 找熱點。以每個點位為候選中心，數半徑內的點位數，取最密的；
     * 之後的熱點與已選的至少相隔 max(2.2 倍半徑, 地圖半徑的 40%)，且中心在地圖半徑 85% 以內。
     * 最後把中心移到圈內點位的平均位置（一次）。結果與點位順序無關（同密度時取座標較小者）。
     */
    public static List<Zone> find(double[] xs, double[] zs, double mapCx, double mapCz, double mapRadius) {
        return findN(xs, zs, mapCx, mapCz, mapRadius, xs.length >= THREE_ZONE_POINTS ? 3 : 2);
    }

    /** 同 {@link #find}，但自己指定要找幾塊。 */
    public static List<Zone> findN(double[] xs, double[] zs, double mapCx, double mapCz, double mapRadius, int want) {
        int n = xs.length;
        List<Zone> out = new ArrayList<>();
        if (n < MIN_POINTS || mapRadius <= 0) return out;
        double r = zoneRadius(mapRadius);
        double r2 = r * r;
        double minSep = Math.max(2.2 * r, 0.4 * mapRadius);
        double maxCenter = mapRadius * 0.85;

        int[] score = new int[n];
        for (int i = 0; i < n; i++) {
            int c = 0;
            for (int j = 0; j < n; j++) {
                double dx = xs[i] - xs[j], dz = zs[i] - zs[j];
                if (dx * dx + dz * dz <= r2) c++;
            }
            score[i] = c;
        }
        boolean[] used = new boolean[n];
        while (out.size() < want) {
            int best = -1;
            for (int i = 0; i < n; i++) {
                if (used[i]) continue;
                if (Math.hypot(xs[i] - mapCx, zs[i] - mapCz) > maxCenter) continue;
                boolean far = true;
                for (Zone z : out) if (Math.hypot(xs[i] - z.x(), zs[i] - z.z()) < minSep) { far = false; break; }
                if (!far) continue;
                if (best < 0 || score[i] > score[best]
                    || (score[i] == score[best] && (xs[i] < xs[best] || (xs[i] == xs[best] && zs[i] < zs[best])))) best = i;
            }
            if (best < 0 || score[best] < 8) break;
            used[best] = true;
            double sx = 0, sz = 0; int c = 0;
            for (int j = 0; j < n; j++) {
                double dx = xs[best] - xs[j], dz = zs[best] - zs[j];
                if (dx * dx + dz * dz <= r2) { sx += xs[j]; sz += zs[j]; c++; }
            }
            out.add(new Zone(sx / c, sz / c, r));
        }
        return out;
    }
}
