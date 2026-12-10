package com.provinggrounds.client.anim;

import org.joml.Vector3f;

/**
 * 檔案: WallRaise.java
 * 目的: 第一人稱貼牆避讓（Wall Collision High-Ready，2026-12）：槍口前方進入牆壁／方塊的距離門檻內時，
 *   依「離牆多近」把槍連雙手繞後方支點往上垂直舉起（槍口朝上、往胸前收），槍管、消音器、瞄具不插進方塊；
 *   離開牆壁後用共用張力曲線（DampedEase.arrive：極速爆發、約 10% 過衝、阻尼鎖定）放平回持槍姿勢。
 *   觸發距離依武器實際長度：腰射靜止時槍口離鏡頭多遠（M416 長、Glock 短）＋一點餘裕。
 *   舉起超過 ADS_BLOCK_ABOVE 禁止開鏡（低於 ADS_RELEASE_BELOW 才恢復，避免在門檻上來回閃）。
 *   純數學、無客戶端依賴，可單元測試。
 */
public final class WallRaise {

    /** 槍口前方還有多少餘裕（公尺）就開始舉：再往前就會碰牆。 */
    public static final float TRIGGER_MARGIN_M = 0.10f;
    /** 距離縮到觸發距離的這個比例以內就舉到頂（槍口完全朝上）。 */
    public static final float FULL_RAISE_FRACTION = 0.45f;
    /** 舉起：指數逼近速率（1/秒），快但不過衝（貼上牆那一刻要立刻讓開）。 */
    public static final float RAISE_RATE = 16.0f;
    /** 放平：共用張力曲線的總時間（秒）。 */
    public static final float LOWER_SEC = 0.24f;
    /** 舉到頂時槍口上仰角（度）、往上（px）與往胸前收（px，+Z＝往鏡頭後方）。 */
    public static final float MAX_PITCH_DEG = 52.0f;
    public static final float LIFT_PX = 2.6f;
    public static final float PULL_BACK_PX = 2.2f;
    /** 舉起超過這個比例禁止開鏡；低於 ADS_RELEASE_BELOW 才恢復。 */
    public static final float ADS_BLOCK_ABOVE = 0.40f;
    public static final float ADS_RELEASE_BELOW = 0.22f;

    public static final WallRaise LOCAL = new WallRaise();

    private float value;
    private boolean lowering;
    private float lowerFrom, lowerTo, lowerU;
    private boolean adsBlocked;

    /** 觸發距離（公尺）：腰射靜止時槍口離鏡頭的深度＋餘裕。 */
    public static float triggerDistance(float restMuzzleDepthM) {
        return Math.max(0.25f, restMuzzleDepthM) + TRIGGER_MARGIN_M;
    }

    /**
     * 目標舉起比例：前方沒東西或比觸發距離遠＝0；越近越高，縮到 FULL_RAISE_FRACTION 以內＝1。
     * @param hitDistM 從胸口／肩膀往前碰到方塊的距離（沒碰到傳 Float.POSITIVE_INFINITY）
     */
    public static float targetFor(float hitDistM, float triggerDistM) {
        if (!(hitDistM < triggerDistM)) return 0.0f;
        float full = triggerDistM * FULL_RAISE_FRACTION;
        float t = (triggerDistM - hitDistM) / Math.max(1.0e-4f, triggerDistM - full);
        t = Math.max(0.0f, Math.min(1.0f, t));
        return t * t * (3.0f - 2.0f * t);   // 頭尾平滑，貼近門檻時不抖
    }

    /** 每幀更新；回傳目前舉起比例（放平過衝時會短暫略小於 0）。 */
    public float update(float target, float dtSec) {
        float dt = Math.max(0.0f, Math.min(0.1f, dtSec));
        target = Math.max(0.0f, Math.min(1.0f, target));
        // 放平途中（含過衝到目標下方那段）目標沒有明顯升高就照曲線走完，不被「目標高於目前值」誤判成舉起
        boolean keepLowering = lowering && target <= lowerTo + 0.02f;
        if (!keepLowering && target >= value - 1.0e-4f) {
            lowering = false;
            value += (target - value) * (1.0f - (float) Math.exp(-RAISE_RATE * dt));
            if (Math.abs(target - value) < 1.0e-3f) value = target;
        } else {
            if (!lowering || target < lowerTo - 0.02f) {
                lowering = true;
                lowerFrom = value;
                lowerTo = target;
                lowerU = 0.0f;
            }
            lowerU = Math.min(1.0f, lowerU + dt / LOWER_SEC);
            if (lowerU > 0.9995f) lowerU = 1.0f;
            value = lowerFrom + (lowerTo - lowerFrom) * DampedEase.arrive(lowerU);
            if (lowerU >= 1.0f) {
                value = lowerTo;
                lowering = false;
            }
        }
        if (value > ADS_BLOCK_ABOVE) adsBlocked = true;
        else if (value < ADS_RELEASE_BELOW) adsBlocked = false;
        return value;
    }

    public float value() {
        return value;
    }

    /** 舉槍中禁止開鏡（含遲滯）。 */
    public boolean blocksAds() {
        return adsBlocked;
    }

    public void reset() {
        value = 0.0f;
        lowering = false;
        adsBlocked = false;
    }

    /** 槍身位移（px）：往上＋往胸前收。 */
    public static Vector3f offsetPx(float v) {
        return new Vector3f(0.0f, LIFT_PX * v, PULL_BACK_PX * v);
    }

    /** 槍身旋轉（度）：槍口上仰。 */
    public static Vector3f rotationDeg(float v) {
        return new Vector3f(MAX_PITCH_DEG * v, 0.0f, 0.0f);
    }
}
