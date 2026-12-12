package com.provinggrounds.gun;

import javax.annotation.Nullable;

/**
 * 檔案: WeaponHandling.java
 * 目的: 武器重量倍率（Weapon Weight Factor）的通用範本。Glock 17 為基準 1.0，越重越慢。
 *   切槍、換彈、退彈、開鏡、衝刺進出過渡全部由這裡換算，新武器只要在 weapons/*.json 的
 *   animation_profile.weight_factor 填一個數字（沒填就用類別預設值）。純函式，可單元測試。
 */
public final class WeaponHandling {

    public static final float MIN_WEIGHT = 0.6f;
    public static final float MAX_WEIGHT = 2.0f;
    /** equip 軌道原始長度（秒），與 generate_gun_models.py 一致。 */
    public static final float EQUIP_CLIP_SEC = 0.82f;

    /** 身法後舉槍（raise）軌道長度。 */
    public static final float RAISE_CLIP_SEC = 0.36f;
    /** 身法起手快速收槍（holster_fast）軌道長度；不受重量影響，身法不等人。 */
    public static final float HOLSTER_CLIP_SEC = 0.15f;

    private WeaponHandling() {}

    /** 計時鎖結束且抬槍軌道也播完，槍才算舉好。 */
    public static boolean weaponReady(boolean equipLockActive, boolean drawClipPlaying) {
        return !equipLockActive && !drawClipPlaying;
    }

    /**
     * 衝刺／走路軌道時間＝步態相位（{@link GaitPhase}，鎖定 walkDist，與腳步聲同拍）。
     * 舊版用原版肢體擺動位置 walkAnimation（cos(pos×0.6662)），比腳步聲快約 1.3 倍，已不用。
     */
    public static float sprintClipTime(float gaitTheta, float clipLength) {
        return GaitPhase.clipTime(gaitTheta, clipLength);
    }

    /** 掏出武器（切槍、身法後恢復持槍）一律播這條軌道：純抬槍，不論彈量都不拉滑套。 */
    public static final String DRAW_CLIP = "raise";

    /**
     * 每幀推進第一人稱動畫軌道的秒數：抬槍軌道照重量放慢（dt／重量）；抬槍第一幀（frameZero）固定 0，
     * 新武器第一幀嚴格停在正下方起手點（軌道時間 0），不因該幀的 dt 先被爆發曲線甩上來一截。
     */
    public static float drawAdvanceSec(boolean frameZero, boolean drawClip, float dtSec, float w) {
        if (frameZero) return 0.0f;
        float dt = Math.max(0.0f, dtSec);
        return drawClip ? dt / clampWeight(w) : dt;
    }

    public static int raiseLockTicks(float w) {
        return (int) Math.ceil(RAISE_CLIP_SEC * clampWeight(w) * 20.0f - 1.0e-3f);
    }

    public static float defaultWeight(WeaponCategory category) {
        return switch (category) {
            case PISTOL -> 1.0f;
            case SMG -> 1.15f;
            case AR -> 1.35f;
            case SG -> 1.45f;
            case DMR -> 1.5f;
            case SR -> 1.7f;
        };
    }

    public static float clampWeight(float w) {
        if (!Float.isFinite(w) || w <= 0.0f) return 1.0f;
        return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, w));
    }

    public static float weightOf(@Nullable WeaponDefinition def) {
        return def == null ? 1.0f : clampWeight(def.animationProfile().weightFactor());
    }

    public static float equipSec(float w) {
        return EQUIP_CLIP_SEC * clampWeight(w);
    }

    /** equip 期間禁止開火／開鏡／換彈的 tick 數。 */
    public static int equipLockTicks(float w) {
        return (int) Math.ceil(equipSec(w) * 20.0f - 1.0e-3f);
    }

    /** 走路／待機 → 衝刺的混成時間：0.22～0.35 秒。 */
    public static float sprintInSec(float w) {
        return Math.max(0.22f, Math.min(0.35f, 0.24f * clampWeight(w)));
    }

    /** 衝刺 → 持槍的混成時間。 */
    public static float sprintOutSec(float w) {
        return Math.max(0.14f, Math.min(0.30f, 0.16f * clampWeight(w)));
    }

    public static int scaleTicks(int baseTicks, float w) {
        return Math.max(1, Math.round(baseTicks * clampWeight(w)));
    }

    /** 開鏡進度每秒的推進量。 */
    public static float adsSpeedPerSec(int adsTicks, float w) {
        return 20.0f / (Math.max(1, adsTicks) * clampWeight(w));
    }

    /** 動作音效音高：放慢的動作以較低音高播放，事件時間點跟著拉長。 */
    public static float actionSoundPitch(float w) {
        return Math.max(0.6f, Math.min(1.4f, 1.0f / clampWeight(w)));
    }

    /** 沉重阻尼曲線（smootherstep）：起步與收尾都慢，沒有速度突變。 */
    public static float heavyCurve(float a) {
        float x = Math.max(0.0f, Math.min(1.0f, a));
        return x * x * x * (x * (x * 6.0f - 15.0f) + 10.0f);
    }

    /** 配件與姿勢疊加後的後座力下限（相對裸槍站立）。 */
    public static final double MIN_RECOIL_SCALE = 0.35;
    /** 配件與姿勢疊加後的散射半徑下限（相對裸槍站立）。 */
    public static final double MIN_SPREAD_SCALE = 0.30;

    /** 最終後座倍率＝配件倍率 × 姿勢倍率，不低於 {@link #MIN_RECOIL_SCALE}。 */
    public static float finalRecoilScale(double attachmentMultiplier, float postureScale) {
        return (float) Math.max(MIN_RECOIL_SCALE, attachmentMultiplier * postureScale);
    }

    /** 趴下／蹲下對後座的倍率（腰射偏移上限與開鏡上抬共用）。 */
    public static float recoilPostureScale(boolean prone, boolean crouching) {
        return prone ? 0.65f : (crouching ? 0.80f : 1.0f);
    }
}
