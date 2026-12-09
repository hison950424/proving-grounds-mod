package com.provinggrounds.ui;

/**
 * 檔案: CameraContinuity.java
 * 目的: 身法切換（進入／取消窺探、貼牆滑行、攀爬開始／中斷／完成）時讓第一人稱鏡頭連續，不瞬移。
 *   做法：切換的那一幀記下「上一幀畫面上的位置／視角」與新位置的差，之後 0.14 秒以 Ease-Out 收斂到 0。
 *   只影響鏡頭，玩家實體座標照常。每一幀更新（跟 partialTick 一起走），純數學可單元測試。
 */
public final class CameraContinuity {

    public static final float DURATION_SEC = 0.14f;
    /** 超過這個距離視為真正的傳送，不做平滑。 */
    static final double MAX_OFFSET = 2.5;
    /** 視角差小於這個角度視為一般滑鼠移動。 */
    static final float MIN_YAW_JUMP = 2.0f;
    private static final long STALE_NANOS = 250_000_000L;

    private int posKey;
    private long posStart;
    private long posLast;
    private boolean posSeen;
    private double lx, ly, lz;
    private double ox, oy, oz;

    private int yawKey;
    private long yawStart;
    private long yawLast;
    private boolean yawSeen;
    private float lastYaw;
    private float yawOffset;

    /** 剩餘偏移比例：1 → 0 的三次 Ease-Out。 */
    public static float remaining(float elapsedSec) {
        float t = Math.max(0.0f, Math.min(1.0f, elapsedSec / DURATION_SEC));
        float u = 1.0f - t;
        return u * u * u;
    }

    /** @param key 目前身法型態（沒有身法＝-1）；改變時開始一次平滑。 */
    public double[] position(int key, double x, double y, double z, long nowNanos) {
        if (!posSeen || nowNanos - posLast > STALE_NANOS) {
            posSeen = true;
            posKey = key;
            ox = oy = oz = 0.0;
        } else if (key != posKey) {
            posKey = key;
            posStart = nowNanos;
            ox = lx - x;
            oy = ly - y;
            oz = lz - z;
            if (ox * ox + oy * oy + oz * oz > MAX_OFFSET * MAX_OFFSET) ox = oy = oz = 0.0;
        }
        float k = remaining((nowNanos - posStart) / 1.0e9f);
        lx = x + ox * k;
        ly = y + oy * k;
        lz = z + oz * k;
        posLast = nowNanos;
        return new double[]{lx, ly, lz};
    }

    public float yaw(int key, float yaw, long nowNanos) {
        if (!yawSeen || nowNanos - yawLast > STALE_NANOS) {
            yawSeen = true;
            yawKey = key;
            yawOffset = 0.0f;
        } else if (key != yawKey) {
            yawKey = key;
            yawStart = nowNanos;
            yawOffset = wrap(lastYaw - yaw);
            if (Math.abs(yawOffset) < MIN_YAW_JUMP) yawOffset = 0.0f;
        }
        float out = yaw + yawOffset * remaining((nowNanos - yawStart) / 1.0e9f);
        lastYaw = out;
        yawLast = nowNanos;
        return out;
    }

    public void reset() {
        posSeen = false;
        yawSeen = false;
    }

    private static float wrap(float deg) {
        float d = deg % 360.0f;
        if (d >= 180.0f) d -= 360.0f;
        if (d < -180.0f) d += 360.0f;
        return d;
    }
}
