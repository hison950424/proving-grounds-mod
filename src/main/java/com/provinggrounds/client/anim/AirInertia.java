package com.provinggrounds.client.anim;

/**
 * 檔案: AirInertia.java
 * 目的: 空中時槍身的微幅垂直慣性（純數學，可單元測試）。上升時槍身微幅下沉、槍口略低；
 *   下墜時微幅上浮、槍口略高。依垂直速度加上垂直加速度（速度變化的高通成分），並以指數平滑避免跳動。
 */
public final class AirInertia {

    public static final float MAX_OFFSET_PX = 0.45f;
    public static final float MAX_PITCH_DEG = 1.8f;

    private float lagVy;
    private float offsetPx;
    private float pitchDeg;

    /**
     * @param vy       垂直速度（格／tick），向上為正
     * @param onGround 站在地面時垂直速度視為 0
     * @param dtSec    這一幀的秒數
     */
    public void update(float vy, boolean onGround, float dtSec) {
        float dt = Math.max(0f, Math.min(0.1f, dtSec));
        float v = onGround ? 0f : vy;
        lagVy += (v - lagVy) * follow(8f, dt);
        float drive = v + (v - lagVy) * 0.6f;
        float targetOffset = clamp(-drive * 1.0f, MAX_OFFSET_PX);
        float targetPitch = clamp(-drive * 4.0f, MAX_PITCH_DEG);
        float a = follow(12f, dt);
        offsetPx += (targetOffset - offsetPx) * a;
        pitchDeg += (targetPitch - pitchDeg) * a;
    }

    public float offsetPx() {
        return offsetPx;
    }

    /** 正值＝槍口上抬。 */
    public float pitchDeg() {
        return pitchDeg;
    }

    public void reset() {
        lagVy = 0f;
        offsetPx = 0f;
        pitchDeg = 0f;
    }

    private static float follow(float rate, float dt) {
        return 1f - (float) Math.exp(-rate * dt);
    }

    private static float clamp(float v, float max) {
        return Math.max(-max, Math.min(max, v));
    }
}
