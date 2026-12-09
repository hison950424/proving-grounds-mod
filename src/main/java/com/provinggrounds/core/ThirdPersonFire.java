package com.provinggrounds.core;

import net.minecraft.util.Mth;

import javax.annotation.Nullable;

/**
 * 檔案: ThirdPersonFire.java
 * 目的: 第三人稱開火表現的時間曲線（純數學，只影響別人／F5 看到的模型，不影響彈道與命中判定）：
 *   recoil＝後座上抬量：0.030 秒 Cubic Ease-Out 踢到頂，再以指數阻尼回正（與第一人稱同一形狀）。
 *   raise＝開火後把槍舉到對準視線的比例（腰射、衝刺中開槍時看得出在朝哪裡打）。
 */
public final class ThirdPersonFire {

    public static final float KICK_SECONDS = 0.030f;
    public static final float SETTLE_SECONDS = 0.19f;
    /** 連射疊加上限（單發峰值＝1）。 */
    public static final float MAX_RECOIL = 1.6f;
    public static final float RAISE_IN_SECONDS = 0.06f;
    public static final float RAISE_HOLD_SECONDS = 0.45f;
    public static final float RAISE_OUT_SECONDS = 0.30f;

    /** 最近一發的時間，以及那一刻畫面上還沒消掉的後座與舉槍比例。 */
    public record Shot(long startMs, float carryRecoil, float carryRaise) {}

    private ThirdPersonFire() {}

    public static Shot next(@Nullable Shot previous, long nowMs) {
        return new Shot(nowMs, recoil(previous, nowMs), raise(previous, nowMs));
    }

    public static float recoil(@Nullable Shot shot, long nowMs) {
        if (shot == null) return 0.0f;
        float t = (nowMs - shot.startMs()) / 1000.0f;
        if (t < 0.0f) return 0.0f;
        float kick;
        if (t < KICK_SECONDS) {
            float left = 1.0f - t / KICK_SECONDS;
            kick = 1.0f - left * left * left;
        } else {
            kick = settle(t - KICK_SECONDS);
        }
        return Math.min(MAX_RECOIL, shot.carryRecoil() * settle(t) + kick);
    }

    public static float raise(@Nullable Shot shot, long nowMs) {
        if (shot == null) return 0.0f;
        float t = (nowMs - shot.startMs()) / 1000.0f;
        if (t < 0.0f || t >= RAISE_HOLD_SECONDS + RAISE_OUT_SECONDS) return 0.0f;
        if (t > RAISE_HOLD_SECONDS) return 1.0f - smooth((t - RAISE_HOLD_SECONDS) / RAISE_OUT_SECONDS);
        return Mth.lerp(smooth(t / RAISE_IN_SECONDS), shot.carryRaise(), 1.0f);
    }

    /** (1+5u)e^(-5u)：峰值先頓住再拉回、尾段緩收。 */
    private static float settle(float seconds) {
        float u = seconds / SETTLE_SECONDS;
        if (u >= 2.0f) return 0.0f;
        return (float) ((1.0 + 5.0 * u) * Math.exp(-5.0 * u));
    }

    private static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }
}
