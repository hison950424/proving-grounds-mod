package com.provinggrounds.core;

/**
 * 檔案: MoveInputMath.java
 * 目的: 靜走／蹲行的移動輸入數學（純函式，可單元測試）。
 *   原版 LocalPlayer.modifyInput 會把「長度小於 1」的斜向輸入乘上 1／max(|x|,|y|)（單位方形投影），
 *   斜走最多快 41%。這裡先反向補償，讓任何方向的實際速度一致；另外清掉先前奔跑殘留的水平速度。
 */
public final class MoveInputMath {

    /** 原版輸入固定衰減。 */
    public static final float VANILLA_INPUT_SCALE = 0.98f;
    /** 平地穩態時 deltaMovement ≈ 單 tick 加速度 × 摩擦／(1 − 摩擦)。 */
    public static final double STEADY_VELOCITY_PER_ACCEL = 0.546 / (1.0 - 0.546);

    private MoveInputMath() {}

    /** 回傳要寫回輸入的向量 {x, y}：原版投影後的長度恰為 speed × 0.98（再乘蹲行倍率），與方向無關。 */
    public static float[] equalSpeedInput(float x, float y, float speed) {
        float len = (float) Math.sqrt(x * x + y * y);
        if (len < 1.0e-4f) return new float[]{0f, 0f};
        float dx = x / len;
        float dy = y / len;
        float k = Math.max(0f, speed) * Math.max(Math.abs(dx), Math.abs(dy));
        return new float[]{dx * k, dy * k};
    }

    /** 原版 modifyInput 的結果長度（供測試對照）。 */
    public static float vanillaOutputLength(float x, float y, float sneakFactor) {
        float len = (float) Math.sqrt(x * x + y * y);
        if (len < 1.0e-4f) return 0f;
        float square = 1f / Math.max(Math.abs(x / len), Math.abs(y / len));
        return Math.min(len * VANILLA_INPUT_SCALE * sneakFactor * square, 1f);
    }

    /** 靜走穩態的水平速度上限（格／tick）。 */
    public static double steadySpeedLimit(double inputLength, double movementSpeed) {
        return inputLength * VANILLA_INPUT_SCALE * movementSpeed * STEADY_VELOCITY_PER_ACCEL;
    }

    /** 把水平速度限制在 limit 以內（方向不變），回傳 {x, z}。 */
    public static double[] clampHorizontal(double x, double z, double limit) {
        double len = Math.sqrt(x * x + z * z);
        if (len <= limit || len < 1.0e-9) return new double[]{x, z};
        double k = Math.max(0.0, limit) / len;
        return new double[]{x * k, z * k};
    }
}
