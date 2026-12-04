package com.provinggrounds.core;

/**
 * 檔案: TacticalSoundMath.java
 * 目的: Phase 4 [P4-03] 擊殺／爆頭／模式事件／縮圈警報／結算音效之音量上限、音高鎖定與戰鬥自動衰減純計算引擎。
 */
public final class TacticalSoundMath {

    /** 擊殺回饋最大音量上限（必須低於主武器槍聲）。 */
    public static final float KILL_MAX_VOLUME = 0.78f;
    public static final float KILL_NORMAL_PITCH = 0.96f;
    public static final float KILL_HEADSHOT_BASE_PITCH = 1.02f;
    public static final float KILL_HEADSHOT_MAX_PITCH = 1.12f;
    /** 同幀多殺防疊加鎖定視窗（2 ticks = 100ms）。 */
    public static final long KILL_LOCK_MS = 100L;

    /** 槍王之王升階／特殊道具啟動音效限制。 */
    public static final float UPGRADE_MAX_VOLUME = 0.70f;
    public static final float UPGRADE_PITCH = 0.92f;

    /** 縮圈倒數／讀秒警報限制與交火中減半衰減。 */
    public static final float ZONE_ALARM_MAX_VOLUME = 0.60f;
    public static final float ZONE_ALARM_PITCH = 0.84f;
    public static final float ZONE_COMBAT_DUCK = 0.50f;
    public static final long COMBAT_WINDOW_MS = 3000L;

    /** 勝利／失敗／回合結算音效限制。 */
    public static final float SETTLEMENT_MAX_VOLUME = 0.65f;
    public static final float SETTLEMENT_PITCH = 0.88f;

    private TacticalSoundMath() {}

    public static float killVolume(float userScale) {
        return Math.max(0.0f, Math.min(KILL_MAX_VOLUME, userScale));
    }

    public static float killPitch(boolean headshot, int streak) {
        if (!headshot) return KILL_NORMAL_PITCH;
        float stepped = KILL_HEADSHOT_BASE_PITCH + 0.02f * Math.max(0, streak - 1);
        return Math.min(KILL_HEADSHOT_MAX_PITCH, Math.max(KILL_HEADSHOT_BASE_PITCH, stepped));
    }

    public static float upgradeVolume(float requested) {
        return Math.max(0.0f, Math.min(UPGRADE_MAX_VOLUME, requested));
    }

    public static float zoneAlarmVolume(float requested, boolean inRecentCombat3s) {
        float capped = Math.max(0.0f, Math.min(ZONE_ALARM_MAX_VOLUME, requested));
        return inRecentCombat3s ? capped * ZONE_COMBAT_DUCK : capped;
    }

    public static float settlementVolume(float requested) {
        return Math.max(0.0f, Math.min(SETTLEMENT_MAX_VOLUME, requested));
    }
}
