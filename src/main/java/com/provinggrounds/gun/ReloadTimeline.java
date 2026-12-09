package com.provinggrounds.gun;

/**
 * 檔案: ReloadTimeline.java
 * 目的: 換彈／切槍上膛動畫裡「聲音與震動要發生的時間點」，必須與 scripts/generate_gun_models.py 的關鍵幀一致。
 *   換彈用進度 0..1（戰術 1.30 秒、空倉 1.90 秒），切槍用秒。
 */
public final class ReloadTimeline {

    public static final float TACTICAL_LENGTH_SEC = 1.30f;
    public static final float EMPTY_LENGTH_SEC = 1.90f;

    /** 彈匣卡榫釋放、彈匣開始退出（0.13／1.30、0.19／1.90）。 */
    public static final float MAG_RELEASE = 0.10f;
    /** 新彈匣插入彈匣井開始摩擦（戰術 0.65 秒、空倉 1.00 秒）。 */
    public static final float MAG_INSERT_TACTICAL = 0.65f / TACTICAL_LENGTH_SEC;
    public static final float MAG_INSERT_EMPTY = 1.00f / EMPTY_LENGTH_SEC;
    /** 掌心拍到底（0.832／1.30、1.216／1.90）。 */
    public static final float MAG_SLAP = 0.64f;
    /** 空倉：開始拉滑套（1.46 秒）。 */
    public static final float SLIDE_PULL = 1.46f / EMPTY_LENGTH_SEC;
    /** 空倉：滑套撞回定位（1.65 秒）。 */
    public static final float SLIDE_SLAM = 1.63f / EMPTY_LENGTH_SEC;

    public static final float EQUIP_SLIDE_PULL_SEC = 0.38f;
    public static final float EQUIP_SLIDE_SLAM_SEC = 0.55f;

    // 退彈（unload）：膛內有彈 1.40 秒（含拉滑套鎖住），否則只退彈匣 0.90 秒
    public static final float UNLOAD_LENGTH_SEC = 1.40f;
    public static final float UNLOAD_MAG_ONLY_LENGTH_SEC = 0.90f;
    public static final float UNLOAD_MAG_RELEASE_SEC = 0.26f;
    public static final float UNLOAD_SLIDE_PULL_SEC = 0.80f;
    public static final float UNLOAD_SLIDE_LOCK_SEC = 0.92f;

    private ReloadTimeline() {}

    /** 基準退彈 tick 數（重量倍率另外乘）。 */
    public static int unloadTicks(boolean rack) {
        return Math.round((rack ? UNLOAD_LENGTH_SEC : UNLOAD_MAG_ONLY_LENGTH_SEC) * 20.0f);
    }

    public static float magInsert(boolean empty) {
        return empty ? MAG_INSERT_EMPTY : MAG_INSERT_TACTICAL;
    }

    /** 進度退超過這個量才視為重新開始的新一輪。 */
    public static final float RESTART_DROP = 0.35f;

    /** 換彈／上膛進度只進不退：伺服器同步晚到造成的小幅倒退，停在原地等它追上。 */
    public static float monotonicProgress(float previous, float raw) {
        return raw < previous - RESTART_DROP ? raw : Math.max(previous, raw);
    }
}
