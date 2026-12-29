package com.provinggrounds.modes.br;

/**
 * 檔案: AirdropSpot.java
 * 目的: 空投箱（3×3×3）落點避讓的純規則（第 27 批，可單元測試）：
 *   1. 原地放得下就用原地；
 *   2. 放不下就水平平移，由近到遠，兩軸各最多 {@link #MAX_SHIFT} 格；
 *   3. 都放不下才從原地往上找第一個完整的 3×3×3 空間（可能架在屋頂或崖邊上）。
 * 絕不蓋掉既有方塊；回傳的永遠是中心格。
 */
final class AirdropSpot {
    private AirdropSpot() {}

    /** 水平平移上限（格）。 */
    static final int MAX_SHIFT = 4;
    /** 平放時九欄地面允許的高低差。 */
    static final int MAX_SLOPE = 2;

    /** 世界查詢介面。 */
    interface Probe {
        /** 這一欄地面上方第一個可放的 y。 */
        int ground(int x, int z);
        /** 這一欄地面不適合平放（水面、別的空投箱上面）。 */
        boolean bad(int x, int groundY, int z);
        /** 這一格是可取代的空間。 */
        boolean free(int x, int y, int z);
        /** 中心格 y 的上限（含）。 */
        int maxCenterY();
    }

    /** 由近到遠排好的平移量（第一個是原地）。 */
    private static final int[][] SHIFTS = shifts();

    private static int[][] shifts() {
        java.util.List<int[]> l = new java.util.ArrayList<>();
        for (int dx = -MAX_SHIFT; dx <= MAX_SHIFT; dx++) for (int dz = -MAX_SHIFT; dz <= MAX_SHIFT; dz++) l.add(new int[] { dx, dz });
        l.sort(java.util.Comparator.comparingInt(d -> d[0] * d[0] + d[1] * d[1]));
        return l.toArray(new int[0][]);
    }

    /** 回傳中心格 {x, y, z}；整欄到頂都沒有空間才回 null。 */
    static int[] find(int x, int z, Probe p) {
        for (int[] d : SHIFTS) {
            int y = flatFit(x + d[0], z + d[1], p);
            if (y != Integer.MIN_VALUE) return new int[] { x + d[0], y, z + d[1] };
        }
        for (int y = p.ground(x, z) + 1; y <= p.maxCenterY(); y++) {
            if (cubeFree(x, y, z, p)) return new int[] { x, y, z };
        }
        return null;
    }

    private static int flatFit(int cx, int cz, Probe p) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                int g = p.ground(cx + i, cz + j);
                if (p.bad(cx + i, g, cz + j)) return Integer.MIN_VALUE;
                lo = Math.min(lo, g);
                hi = Math.max(hi, g);
            }
        }
        if (hi - lo > MAX_SLOPE || hi + 1 > p.maxCenterY()) return Integer.MIN_VALUE;
        return cubeFree(cx, hi + 1, cz, p) ? hi + 1 : Integer.MIN_VALUE;
    }

    private static boolean cubeFree(int cx, int cy, int cz, Probe p) {
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) for (int k = -1; k <= 1; k++) {
            if (!p.free(cx + i, cy + k, cz + j)) return false;
        }
        return true;
    }
}
