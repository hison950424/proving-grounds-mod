package com.provinggrounds.gun;

/**
 * 檔案: MuzzleSmokeCurve.java
 * 目的: 第一人稱槍口煙絲的尺寸／透明度曲線（純函式）。小、淡、很快散掉，開鏡時再淡化，不擋瞄準線。
 */
public final class MuzzleSmokeCurve {

    public static final long LIFE_MS = 240L;
    public static final int MAX_WISPS = 5;
    public static final float PEAK_ALPHA = 0.22f;

    private MuzzleSmokeCurve() {}

    /** u = 0..1 的生命進度；strength = 這一縷的濃度倍率；ads = 開鏡進度。 */
    public static float alpha(float u, float strength, float ads) {
        if (u < 0.0f || u >= 1.0f) return 0.0f;
        float fade = (1.0f - u) * (1.0f - u);
        return PEAK_ALPHA * strength * fade * (1.0f - 0.7f * Math.max(0.0f, Math.min(1.0f, ads)));
    }

    /** 煙絲半徑（公尺）。 */
    public static float radius(float u) {
        return 0.012f + 0.030f * Math.max(0.0f, Math.min(1.0f, u));
    }
}
