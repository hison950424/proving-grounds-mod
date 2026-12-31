package com.provinggrounds.ui;

/**
 * 檔案: DeltaBar.java（只在客戶端）
 * 目的: 血條／護甲條數值瞬間變化時，用另一種顏色的區段顯示變化量。
 *   減少：[cur, lossTop] 白色段停留 0.5 秒後往下收縮（連續受傷累加）；
 *   增加：[gainFrom, cur] 淺色段停留 0.5 秒後併入本色。
 *   第一次、key 或最大值改變、超過 300ms 沒更新（HUD 被隱藏）一律直接對齊，不顯示段。
 */
public final class DeltaBar {
    public static final DeltaBar HP = new DeltaBar();
    public static final DeltaBar SHIELD = new DeltaBar();
    public static final DeltaBar SPEC_HP = new DeltaBar();
    public static final DeltaBar SPEC_SHIELD = new DeltaBar();

    public static final long HOLD_MS = 500;
    public static final float SPEED_PER_SEC = 1.0f;
    public static final float EPS = 0.01f;
    public static final long GAP_RESET_MS = 300;

    private boolean init;
    private float last, lastMax;
    private int lastKey;
    private float lossTop = Float.NaN, gainFrom = Float.NaN;
    private long holdUntil, lastNanos;

    public void update(float cur, float max, int key) {
        long nowN = System.nanoTime();
        long nowMs = nowN / 1_000_000L;
        long gapMs = (nowN - lastNanos) / 1_000_000L;
        float dt = Math.min(0.1f, (nowN - lastNanos) / 1.0e9f);
        boolean snap = !init || key != lastKey || max != lastMax || gapMs > GAP_RESET_MS;
        lastNanos = nowN;
        init = true;
        lastKey = key;
        lastMax = max;
        if (snap) {
            lossTop = Float.NaN;
            gainFrom = Float.NaN;
            last = cur;
            return;
        }
        if (cur < last - EPS) {
            if (Float.isNaN(lossTop)) lossTop = last;
            gainFrom = Float.NaN;
            holdUntil = nowMs + HOLD_MS;
        } else if (cur > last + EPS) {
            if (Float.isNaN(gainFrom)) gainFrom = last;
            lossTop = Float.NaN;
            holdUntil = nowMs + HOLD_MS;
        }
        last = cur;
        if (nowMs >= holdUntil) {
            float step = SPEED_PER_SEC * max * dt;
            if (!Float.isNaN(lossTop)) {
                lossTop -= step;
                if (lossTop <= cur + EPS) lossTop = Float.NaN;
            }
            if (!Float.isNaN(gainFrom)) {
                gainFrom += step;
                if (gainFrom >= cur - EPS) gainFrom = Float.NaN;
            }
        } else {
            if (!Float.isNaN(lossTop) && lossTop <= cur + EPS) lossTop = Float.NaN;
            if (!Float.isNaN(gainFrom) && gainFrom >= cur - EPS) gainFrom = Float.NaN;
        }
    }

    /** 損失段上緣（無段回傳 NaN）。 */
    public float lossTop() { return lossTop; }

    /** 增加段下緣（無段回傳 NaN）。 */
    public float gainFrom() { return gainFrom; }

    public void reset() {
        init = false;
        lossTop = Float.NaN;
        gainFrom = Float.NaN;
    }

    public static void resetAll() {
        HP.reset();
        SHIELD.reset();
        SPEC_HP.reset();
        SPEC_SHIELD.reset();
    }
}
