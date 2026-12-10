package com.provinggrounds.client.anim;

/**
 * 檔案: AdsLockPunch.java
 * 目的: 開鏡舉槍的「抵肩鎖定頓點」（純數學，可單元測試；只動畫面，不動彈道、FOV 與開鏡進度本身）。
 *   - 開鏡進度往上衝過 FIRE_AT 的那一幀給一次沿槍軸往肩膀（骨架 +Z）的衝量：臨界阻尼脈衝
 *     x(t)＝A·ωt·e^(1-ωt)，約 22ms 到峰值 PEAK_PX，之後沉穩收回、不來回彈。
 *   - 只有 Z 軸：開鏡到位時槍身旋轉為 0，Z 就是光軸方向，準心與鏡框中心不偏移，只是鏡框微微靠近一下。
 *   - 進度掉回 REARM_BELOW 以下（關鏡）才會再觸發；換彈、預覽時由呼叫端 rearm。
 */
public final class AdsLockPunch {

    public static final AdsLockPunch LOCAL = new AdsLockPunch();

    /** 觸發門檻（開鏡進度，已套 Ease-Out）。 */
    public static final float FIRE_AT = 0.90f;
    /** 進度低於這個值才重新上膛（避免在門檻附近抖動重複觸發）。 */
    public static final float REARM_BELOW = 0.50f;
    /** 頓點峰值（px，+Z＝往肩膀）。 */
    public static final float PEAK_PX = 0.42f;
    /** 角頻率（rad/s）：峰值時間 1/ω ≈ 22ms，約 0.15 秒內收回 5% 以下。 */
    public static final float OMEGA = 45.0f;

    private boolean armed = true;
    private float lastAds;
    private float x, v;

    /** 每幀呼叫：回傳本幀要加到槍身的 Z 位移（px）。 */
    public synchronized float update(float ads, float dtSec) {
        if (armed && lastAds < FIRE_AT && ads >= FIRE_AT) {
            v += PEAK_PX * (float) Math.E * OMEGA;
            armed = false;
        }
        lastAds = ads;
        float dt = Math.max(0f, Math.min(0.1f, dtSec));
        if (dt > 0f) {
            float decay = (float) Math.exp(-OMEGA * dt);
            float b = v + OMEGA * x;
            x = (x + b * dt) * decay;
            v = (v - OMEGA * b * dt) * decay;
        }
        if (Math.abs(x) < 1.0e-4f && Math.abs(v) < 1.0e-3f) x = v = 0f;
        return x;
    }

    /** 關鏡、換彈、預覽：允許下一次開鏡再觸發。 */
    public synchronized void rearm() {
        armed = true;
    }

    public synchronized void reset() {
        armed = true;
        lastAds = 0f;
        x = v = 0f;
    }
}
