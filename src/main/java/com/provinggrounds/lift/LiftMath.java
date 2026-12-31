package com.provinggrounds.lift;

import java.util.Collection;

/**
 * 檔案: LiftMath.java（第 28 批，純函式，有單測）
 * 目的: 電梯平台的升降速度曲線、樓層編號與停靠高度換算。伺服器與客戶端用同一套算式，兩邊的平台走法一致。
 *   高度一律指「平台表面」的 y；停靠高度＝呼叫按鈕所在格的 y − 1（按鈕在地板上第 2 格）。
 */
public final class LiftMath {

    /** 平台板厚度。 */
    public static final double SLAB = 0.25;
    /** 每 tick 速度變化（加速與煞車）。 */
    public static final double ACCEL = 0.035;
    /** 平台底面與下方的人頭頂至少留多少。 */
    public static final double CRUSH_GAP = 0.35;
    /** 呼叫按鈕離平台水平最多幾格、往上最多幾格。 */
    public static final int BUTTON_REACH = 2, MAX_RISE = 128;
    /** 一部電梯最多幾層（車廂面板的樓層鈕只有 15 顆）。 */
    public static final int MAX_STOPS = 15;

    private LiftMath() {}

    public record Motion(double y, double v) {}

    /** 往 goal 走一 tick：加速、等速、煞車，到了就剛好停在 goal。 */
    public static Motion step(double y, double v, double goal, double maxSpeed) {
        double d = goal - y;
        double dist = Math.abs(d);
        if (dist <= ACCEL + 1.0e-9 && Math.abs(v) <= 2 * ACCEL + 1.0e-9) return new Motion(goal, 0);
        double allow = (-ACCEL + Math.sqrt(ACCEL * ACCEL + 8 * ACCEL * dist)) / 2;
        double want = Math.signum(d) * Math.min(dist, Math.min(maxSpeed, allow));
        double nv = Math.max(v - ACCEL, Math.min(v + ACCEL, want));
        return new Motion(y + nv, nv);
    }

    /** 從現在的速度煞到停要走多遠。 */
    public static double brakeDistance(double v) {
        double s = Math.abs(v);
        return s <= 0 ? 0 : s * (s - ACCEL) / (2 * ACCEL);
    }

    public static int stopOfButton(int buttonY) { return buttonY - 1; }

    /** 離這個高度最近的樓層索引；沒有樓層回傳 -1。 */
    public static int nearest(int[] stops, double y) {
        int best = -1;
        for (int i = 0; i < stops.length; i++) {
            if (best < 0 || Math.abs(stops[i] - y) < Math.abs(stops[best] - y)) best = i;
        }
        return best;
    }

    /** 樓層標籤（由下往上 1F、2F…）。 */
    public static String label(int index) { return (index + 1) + "F"; }

    /** 開局隨機樓層：同一場、同一部電梯固定，跟區塊什麼時候載入無關。 */
    public static int randomFloor(long epoch, long pos, int count) {
        if (count <= 0) return -1;
        long h = (epoch ^ pos * 0x9E3779B97F4A7C15L) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 30)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (int) Math.floorMod(h, (long) count);
    }

    /** 建築樓層超過 MAX_STOPS 層時挑出要停的樓層：一樓與頂層一定保留，中間平均抽掉多的（回傳新陣列，順序不變）。 */
    public static int[] trimFloors(int[] floors) {
        int n = floors.length;
        if (n <= MAX_STOPS) return floors.clone();
        int[] out = new int[MAX_STOPS];
        for (int i = 0; i < MAX_STOPS; i++) out[i] = floors[(int) Math.round(i * (n - 1) / (double) (MAX_STOPS - 1))];
        return out;
    }

    /** 由小到大、去掉重複；超過 MAX_STOPS 層只留最低的 15 層。 */
    public static int[] sorted(Collection<Integer> ys) {
        return ys.stream().distinct().sorted().limit(MAX_STOPS).mapToInt(Integer::intValue).toArray();
    }
}
