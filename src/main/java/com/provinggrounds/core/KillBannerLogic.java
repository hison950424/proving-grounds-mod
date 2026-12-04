package com.provinggrounds.core;

/**
 * 檔案: KillBannerLogic.java
 * 目的: Phase 4 [P4-01] 原生擊殺旗幟的彈入縮放／停留／淡出時間軸、連殺徽章階級（1～5+）與 8 秒連殺重置計算（純邏輯，可單測）。
 */
public final class KillBannerLogic {

    /** 彈入（3 ticks = 150ms）、停留（40 ticks = 2000ms）、淡出（10 ticks = 500ms）。 */
    public static final long POP_IN_MS = 150L;
    public static final long STAY_MS = 2000L;
    public static final long FADE_MS = 500L;
    public static final long TOTAL_MS = POP_IN_MS + STAY_MS + FADE_MS;

    /** 非大逃殺模式連殺重置窗口：8 秒。 */
    public static final long NON_BR_STREAK_WINDOW_MS = 8000L;

    public static final float POP_START_SCALE = 1.25f;
    public static final float BASE_SCALE = 1.00f;

    private KillBannerLogic() {}

    /** 旗幟縮放：前 3 ticks 由 1.25x 平滑過渡至 1.0x，其後維持 1.0x。 */
    public static float scaleAt(long elapsedMs) {
        if (elapsedMs <= 0) return POP_START_SCALE;
        if (elapsedMs >= POP_IN_MS) return BASE_SCALE;
        float t = elapsedMs / (float) POP_IN_MS;
        float easeOut = 1.0f - (1.0f - t) * (1.0f - t);
        return POP_START_SCALE + (BASE_SCALE - POP_START_SCALE) * easeOut;
    }

    /** 旗幟透明度：0 ～ 2150ms 維持 1.0，2150 ～ 2650ms 平滑淡出至 0.0。 */
    public static float alphaAt(long elapsedMs) {
        if (elapsedMs < 0) return 0f;
        long fadeStart = POP_IN_MS + STAY_MS;
        if (elapsedMs <= fadeStart) return 1.0f;
        if (elapsedMs >= TOTAL_MS) return 0.0f;
        return 1.0f - (elapsedMs - fadeStart) / (float) FADE_MS;
    }

    /** 非 BR 模式 8 秒連殺判定：超過 8000ms 歸 1 殺，否則遞增。 */
    public static int nextTimedStreak(long prevKillMs, long nowMs, int prevStreak) {
        if (prevKillMs <= 0L || nowMs - prevKillMs > NON_BR_STREAK_WINDOW_MS) {
            return 1;
        }
        return Math.max(1, prevStreak) + 1;
    }

    /** 徽章階級（1～5 對應 1殺、2連殺、3連殺、4連殺、5連殺以上）。 */
    public static int badgeTier(int streak) {
        if (streak <= 1) return 1;
        return Math.min(5, streak);
    }
}
