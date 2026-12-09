package com.provinggrounds.client.anim;

import javax.annotation.Nullable;

/**
 * 檔案: AnimPreview.java
 * 目的: 第一人稱動畫預覽的播放狀態（/pganim 指令控制、槍械渲染端讀取）：
 *   指定軌道、單次／循環、慢動作倍率、暫停定格、跳到指定時間或幀。僅影響本機畫面。
 * 執行者: 客戶端渲染執行緒。
 */
public final class AnimPreview {

    /** 「幀」的定義：1 幀 = 1/60 秒。 */
    public static final float FPS = 60.0f;
    public static final float MIN_SPEED = 0.01f;
    public static final float MAX_SPEED = 4.0f;

    @Nullable private static String clip;
    private static float timeSec;
    private static float speed = 1.0f;
    private static boolean loop;
    private static boolean paused;
    private static float lengthSec;

    private AnimPreview() {}

    public static boolean isActive() { return clip != null; }
    @Nullable public static String clip() { return clip; }
    public static float timeSec() { return timeSec; }
    public static float speed() { return speed; }
    public static boolean isLooping() { return loop; }
    public static boolean isPaused() { return paused; }

    /** 開始播放；clipLengthSec 供跳轉時限制範圍。 */
    public static void play(String clipName, float clipLengthSec, boolean looping, float playSpeed) {
        clip = clipName;
        lengthSec = Math.max(1e-4f, clipLengthSec);
        loop = looping;
        paused = false;
        timeSec = 0.0f;
        setSpeed(playSpeed);
    }

    public static void setSpeed(float playSpeed) {
        speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, playSpeed));
    }

    public static void pause() { paused = true; }

    public static void resume() {
        // 單次播放停在結尾時，resume 從頭再播
        if (!loop && timeSec >= lengthSec) timeSec = 0.0f;
        paused = false;
    }

    /** 跳到指定秒數並暫停定格。 */
    public static void seek(float seconds) {
        timeSec = Math.max(0.0f, Math.min(lengthSec, seconds));
        paused = true;
    }

    /** 前進（正）或後退（負）指定幀數並暫停定格。 */
    public static void step(int frames) {
        seek(timeSec + frames / FPS);
    }

    public static void stop() {
        clip = null;
        timeSec = 0.0f;
        speed = 1.0f;
        paused = false;
        loop = false;
    }

    /** 每個渲染幀推進一次，回傳要顯示的時間點。clipLengthSec 以目前載入的動畫為準（熱重載後可能改變）。 */
    public static float advance(float dtSec, float clipLengthSec) {
        lengthSec = Math.max(1e-4f, clipLengthSec);
        if (!paused) {
            timeSec += Math.max(0.0f, dtSec) * speed;
            if (loop) timeSec %= lengthSec;
        }
        timeSec = Math.min(timeSec, lengthSec);
        return timeSec;
    }
}
