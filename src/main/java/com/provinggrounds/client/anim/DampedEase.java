package com.provinggrounds.client.anim;

/**
 * 檔案: DampedEase.java
 * 目的: 第一人稱共用的張力曲線（Snappy Force Curve）：極速爆發 → 約 10% 機械慣性過衝 → 指數阻尼沉穩鎖定。
 *   常數要與 scripts/generate_gun_models.py 的 DAMPING／ARRIVE_* 與 snap01() 一致。
 */
public final class DampedEase {

    public static final float DAMPING = 5.0f;
    /** 過衝比例（規範 8%～12%）。 */
    public static final float ARRIVE_OVERSHOOT = 0.10f;
    /** 前 40% 爆發衝過目標，後 60% 阻尼收回。 */
    public static final float ARRIVE_SPLIT = 0.40f;

    private DampedEase() {}

    /** 指數阻尼回正：u=0 為 1 且速度為 0，u=1 剛好歸零。 */
    public static float settle(float u) {
        if (u >= 1.0f) return 0.0f;
        float x = Math.max(0.0f, u);
        float tail = (1.0f + DAMPING) * (float) Math.exp(-DAMPING);
        return ((1.0f + DAMPING * x) * (float) Math.exp(-DAMPING * x) - tail) / (1.0f - tail);
    }

    /** 極速爆發：起步就全速（Ease-Out 三次方），到過衝頂點時速度剛好歸零。 */
    public static float snap(float x) {
        float r = 1.0f - Math.max(0.0f, Math.min(1.0f, x));
        return 1.0f - r * r * r;
    }

    /** 由 0 到 1 的回正進度：極速爆發衝過目標約 10%，再阻尼沉穩收回 1（不來回彈）。 */
    public static float arrive(float u) {
        if (u >= 1.0f) return 1.0f;
        if (u <= ARRIVE_SPLIT) {
            return (1.0f + ARRIVE_OVERSHOOT) * snap(Math.max(0.0f, u) / ARRIVE_SPLIT);
        }
        return 1.0f + ARRIVE_OVERSHOOT * settle((u - ARRIVE_SPLIT) / (1.0f - ARRIVE_SPLIT));
    }
}
