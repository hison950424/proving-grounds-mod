package com.provinggrounds.client.anim;

/**
 * 檔案: DampedEase.java
 * 目的: 第一人稱共用的阻尼曲線。常數要與 scripts/generate_gun_models.py 的 DAMPING／ARRIVE_* 一致。
 */
public final class DampedEase {

    public static final float DAMPING = 5.0f;
    public static final float ARRIVE_OVERSHOOT = 0.05f;
    public static final float ARRIVE_SPLIT = 0.5f;

    private DampedEase() {}

    /** 指數阻尼回正：u=0 為 1 且速度為 0，u=1 剛好歸零。 */
    public static float settle(float u) {
        if (u >= 1.0f) return 0.0f;
        float x = Math.max(0.0f, u);
        float tail = (1.0f + DAMPING) * (float) Math.exp(-DAMPING);
        return ((1.0f + DAMPING * x) * (float) Math.exp(-DAMPING * x) - tail) / (1.0f - tail);
    }

    /** 由 0 到 1 的回正進度：先快速靠近、超過一點，再阻尼收回 1。 */
    public static float arrive(float u) {
        if (u >= 1.0f) return 1.0f;
        if (u <= ARRIVE_SPLIT) {
            float x = Math.max(0.0f, u) / ARRIVE_SPLIT;
            return (1.0f + ARRIVE_OVERSHOOT) * x * x * (3.0f - 2.0f * x);
        }
        return 1.0f + ARRIVE_OVERSHOOT * settle((u - ARRIVE_SPLIT) / (1.0f - ARRIVE_SPLIT));
    }
}
