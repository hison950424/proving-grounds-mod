package com.provinggrounds.data;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: HotZones.java
 * 目的: 第 21 批：物資「熱點大區域」。純函式，從地圖的物資點位算出 2～3 個熱點（點位最密集的幾塊圓形區域），
 *       不存檔（由點位決定性算出，舊存檔不用升級；點位變動就自動重算）。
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
        int n = xs.length;
        List<Zone> out = new ArrayList<>();
        if (n < MIN_POINTS || mapRadius <= 0) return out;
        int want = n >= THREE_ZONE_POINTS ? 3 : 2;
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
