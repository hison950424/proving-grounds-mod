package com.provinggrounds.data;

import com.provinggrounds.data.BRMapPresets.Preset;

/**
 * 檔案: BRWasteland.java
 * 目的: 焦土廢城的地形特徵（純函式、不碰方塊）：彈坑、地裂縫、乾涸河床、輻射水窪。
 *   - 彈坑、裂縫、河床都只是「高度的修改量」，由 {@link BRMapLayout#baseHeight} 疊在自然高程上，
 *     所以道路、植被、建築規劃自然就看得到它們；裂縫與彈坑離城區與主幹道越近越淺（calm 係數）；
 *   - 輻射水窪是地表往下挖 1 格再灌水的圓形小水塘（位置只看座標，下一批的輻射機制用 {@link #puddle} 查詢）；
 *   - 座標一律先轉成標準方位（canonX／canonZ），換方位時整張圖一起轉。
 */
public final class BRWasteland {

    private BRWasteland() {}

    private static double smooth(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    /** 乾河床中心線（標準方位的 x，隨 z 蜿蜒）。 */
    private static double riverCenter(Preset p, double cz) {
        double r = p.radius();
        return r * 0.16 * Math.sin(cz * 0.0105 + 1.3) + r * 0.07 * Math.sin(cz * 0.027 + 0.4) + r * 0.12;
    }

    /** 乾河床的半寬（河床底）：6～9 格。 */
    private static double riverHalf(double cz) {
        return 7.5 + 1.5 * Math.sin(cz * 0.04);
    }

    /** 這個位置是不是在乾涸河床的河床底（給下一批的機制與測試用）。 */
    public static boolean inRiverbed(Preset p, double relX, double relZ) {
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        return Math.abs(cx - riverCenter(p, cz)) <= riverHalf(cz);
    }

    /**
     * 地形高度修改量（負＝往下挖，正＝隆起）。calm：0～1，離城區與主幹道越近越小，
     * 彈坑與裂縫乘它；乾河床只在城區附近淡出（河床穿過城市沒有道理），不受道路影響。
     */
    static double delta(Preset p, double relX, double relZ, double calm, double districtDist) {
        long s = p.seed();
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        double d = 0.0;

        // 乾河床：底寬 2×half，兩側各 7 格緩坡往上，深 3 格；城區 30～60 格內淡出
        double half = riverHalf(cz);
        double dist = Math.abs(cx - riverCenter(p, cz));
        if (dist < half + 7.0) {
            double t = 1.0 - smooth((dist - half) / 7.0);
            double town = smooth((districtDist - 30.0) / 30.0);
            d -= 3.0 * t * town;
        }

        // 彈坑：64 格一格，每格 45% 有一個，半徑 10～22、深 2.5～4，外圈隆起的坑緣
        int gx0 = (int) Math.floor(cx / 64.0), gz0 = (int) Math.floor(cz / 64.0);
        for (int gx = gx0 - 1; gx <= gx0 + 1; gx++) {
            for (int gz = gz0 - 1; gz <= gz0 + 1; gz++) {
                if (BRMapPresets.hash01(gx, gz, s ^ 0xC4A7L) >= 0.45) continue;
                double px = gx * 64.0 + 14.0 + BRMapPresets.hash01(gx, gz, s ^ 0xC4A8L) * 36.0;
                double pz = gz * 64.0 + 14.0 + BRMapPresets.hash01(gx, gz, s ^ 0xC4A9L) * 36.0;
                double rad = 10.0 + BRMapPresets.hash01(gx, gz, s ^ 0xC4AAL) * 12.0;
                double depth = 2.5 + BRMapPresets.hash01(gx, gz, s ^ 0xC4ABL) * 1.5;
                double t = Math.hypot(cx - px, cz - pz) / rad;
                if (t < 1.0) d -= depth * (1.0 - t * t) * calm;
                else if (t < 1.3) d += 1.2 * smooth((1.3 - t) / 0.3) * calm;
            }
        }

        // 地裂縫：山脊雜訊的谷底線（一條條彎曲的細縫），只出現在雜訊遮罩較高的區域，寬約 5、深 2.5
        double mask = smooth((BRMapPresets.noise2D(cx * 0.0045 + 4.0, cz * 0.0045 - 9.0, s ^ 0xF1550L) - 0.52) / 0.12);
        if (mask > 0.0) {
            double n = BRMapPresets.noise2D(cx * 0.012 + 3.0, cz * 0.012 - 8.0, s ^ 0xF155L);
            double f = Math.abs(2.0 * n - 1.0);
            if (f < 0.05) d -= 2.5 * (1.0 - f / 0.05) * mask * calm;
        }
        return d;
    }

    /** 輻射水窪的圓心與半徑（40 格一格，18% 有一個，半徑 2～4.5）；回傳 null＝這格沒有。 */
    private static double[] puddleIn(Preset p, int gx, int gz) {
        long s = p.seed();
        if (BRMapPresets.hash01(gx, gz, s ^ 0x9D1EL) >= 0.18) return null;
        double px = gx * 40.0 + 6.0 + BRMapPresets.hash01(gx, gz, s ^ 0x9D1FL) * 28.0;
        double pz = gz * 40.0 + 6.0 + BRMapPresets.hash01(gx, gz, s ^ 0x9D20L) * 28.0;
        return new double[] { px, pz, 2.0 + BRMapPresets.hash01(gx, gz, s ^ 0x9D21L) * 2.5 };
    }

    /** 這個世界相對座標是不是在輻射水窪裡（只看座標；實際會不會挖還要地面夠平，見 BRMapGenerator.columnSpec）。 */
    public static boolean puddle(Preset p, int relX, int relZ) {
        double cx = p.canonX(relX + 0.5, relZ + 0.5), cz = p.canonZ(relX + 0.5, relZ + 0.5);
        int gx = (int) Math.floor(cx / 40.0), gz = (int) Math.floor(cz / 40.0);
        double[] c = puddleIn(p, gx, gz);
        return c != null && Math.hypot(cx - c[0], cz - c[1]) <= c[2];
    }
}
