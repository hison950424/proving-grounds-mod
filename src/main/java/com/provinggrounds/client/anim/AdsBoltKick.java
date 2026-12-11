package com.provinggrounds.client.anim;

/**
 * 檔案: AdsBoltKick.java
 * 目的: 倍鏡開鏡連射時鏡身＋槍身的機械後座（純數學，可單元測試；只動畫面）。
 *   位移只沿槍軸（骨架 +Z＝往肩膀／鏡頭），光軸上的分劃線因此永遠停在畫面中心，看得到的是鏡框一撞一頓。
 *   一般發：16ms 後撞到底 → 槍機復進往前頓過頭 → 75ms 內回位。最後一發（空倉）：後撞後回位，再補一下閉鎖前頓。
 */
public final class AdsBoltKick {

    /** 後撞峰值（px）。 */
    public static final float BACK_PX = 0.40f;
    /** 復進前頓／峰值。 */
    public static final float FORWARD_RATIO = 0.40f;
    private static final float ATTACK = 0.016f, FORWARD = 0.042f, END = 0.075f;

    private AdsBoltKick() {}

    /** @param sec 距離擊發的秒數 @param lastRound 這發打完彈匣空了 */
    public static float offsetPx(float sec, boolean lastRound) {
        if (sec <= 0.0f) return 0.0f;
        if (sec < ATTACK) return BACK_PX * out(sec / ATTACK);
        float low = lastRound ? 0.0f : -BACK_PX * FORWARD_RATIO;
        if (sec < FORWARD) return BACK_PX + (low - BACK_PX) * out((sec - ATTACK) / (FORWARD - ATTACK));
        if (sec < END) {
            float u = (sec - FORWARD) / (END - FORWARD);
            // 最後一發：槍機停在後方的閉鎖前頓；一般發：從前頓回到原位
            return lastRound ? -BACK_PX * 0.30f * (float) Math.sin(Math.PI * u) : low * (1.0f - out(u));
        }
        return 0.0f;
    }

    private static float out(float u) {
        float r = 1.0f - Math.max(0.0f, Math.min(1.0f, u));
        return 1.0f - r * r * r;
    }
}
