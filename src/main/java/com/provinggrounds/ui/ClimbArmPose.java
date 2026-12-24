package com.provinggrounds.ui;

/**
 * 檔案: ClimbArmPose.java
 * 目的: 第一人稱窺探／攀爬手臂關鍵格（純數學，可單元測試）。
 *   格式：{手掌 x,y,z, 手臂後段指向點 x,y,z}，鏡頭座標（+X 右、+Y 上、-Z 前），以右手寫、左手鏡射。
 *   從窺探接攀爬時直接由目前的窺探手臂高度接續下壓翻越，不回到畫面下方重播起手。
 */
public final class ClimbArmPose {

    static final float[] PEEK_LOW  = { 0.40f, -0.80f, -0.55f, 0.55f, -1.20f, -0.10f };
    static final float[] PEEK_HOLD = { 0.32f, -0.30f, -0.85f, 0.52f, -0.68f, -0.28f };

    private static final float[] KEY_T = { 0.00f, 0.30f, 0.45f, 0.80f, 1.00f };
    private static final float[][] KEY_ARM = {
        { 0.38f, -0.75f, -0.55f, 0.55f, -1.25f, -0.10f }, // 畫面下方
        { 0.30f, -0.08f, -0.95f, 0.48f, -0.60f, -0.35f }, // 往前伸出去
        PEEK_PRESS(),                                      // 手掌按上牆頂
        { 0.30f, -0.42f, -0.68f, 0.52f, -0.22f, -0.12f }, // 往下施力：手肘抬到手掌上方後側
        { 0.36f, -0.80f, -0.55f, 0.55f, -0.75f, -0.05f }, // 收手
    };

    private ClimbArmPose() {}

    private static float[] PEEK_PRESS() {
        return new float[]{ 0.30f, -0.18f, -0.90f, 0.48f, -0.60f, -0.33f };
    }

    /** 窺探中的手臂：rise 0（畫面下方）→ 1（撐住牆頂）。 */
    public static float[] peek(float rise) {
        return mix(PEEK_LOW, PEEK_HOLD, smooth(rise));
    }

    /** 一般攀爬軌跡（t＝0..1）。 */
    public static float[] climb(float t) {
        for (int i = 1; i < KEY_T.length; i++) {
            if (t <= KEY_T[i]) return mix(KEY_ARM[i - 1], KEY_ARM[i], smooth((t - KEY_T[i - 1]) / (KEY_T[i] - KEY_T[i - 1])));
        }
        return KEY_ARM[KEY_ARM.length - 1].clone();
    }

    /** 從窺探接續：t=0 就是當下窺探姿態，之後併入攀爬軌跡的「按牆下壓」段。 */
    public static float[] climbFromPeek(float t, float peekRise) {
        float c = Math.max(0.0f, Math.min(1.0f, t));
        float[] along = climb(0.45f + 0.55f * c);
        return mix(peek(peekRise), along, smooth(c / 0.30f));
    }

    static final float[] DIVE_REACH = { 0.30f, -0.20f, -1.00f, 0.52f, -0.66f, -0.38f };
    static final float[] DIVE_BRACE = { 0.40f, -0.58f, -0.72f, 0.58f, -0.74f, -0.18f };

    /** 戰術飛撲雙手：rise 0→1 由畫面下方前撲出去；grounded 0→1 落地後下壓撐地。 */
    public static float[] dive(float rise, float grounded) {
        float[] air = mix(PEEK_LOW, DIVE_REACH, smooth(rise));
        return mix(air, DIVE_BRACE, smooth(grounded));
    }

    /** 收手終點：整條手臂沉到第一人稱畫面下緣以外。 */
    static final float[] DIVE_STOWED = { 0.46f, -1.55f, -0.55f, 0.62f, -1.95f, -0.10f };

    /** 收手：u 0→1 由 from 平滑下沉到畫面外（起步慢、單調向下）。 */
    public static float[] retract(float[] from, float u) {
        return mix(from, DIVE_STOWED, smooth(u));
    }

    static float[] mix(float[] a, float[] b, float u) {
        float[] out = new float[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i] + (b[i] - a[i]) * u;
        return out;
    }

    static float smooth(float v) {
        float c = Math.max(0.0f, Math.min(1.0f, v));
        return c * c * (3.0f - 2.0f * c);
    }
}
