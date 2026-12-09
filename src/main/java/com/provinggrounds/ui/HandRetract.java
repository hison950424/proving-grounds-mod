package com.provinggrounds.ui;

/**
 * 檔案: HandRetract.java
 * 目的: 飛撲收尾的「收手」段：雙手從最後一幀的實際姿勢沉到畫面下緣以外，播完才接抬槍（raise）。
 *   時間由呼叫端傳入（毫秒），可單元測試。
 */
public final class HandRetract {

    /** 收手總長度（秒）。 */
    public static final float SEC = 0.26f;
    /** 前 80% 下沉，最後 20% 停在畫面外，保證抬槍前至少有幾幀看不到手。 */
    static final float SINK_PORTION = 0.80f;
    /** 超過這麼久沒畫過飛撲手臂，就不需要收手。 */
    private static final long RECENT_MS = 250L;

    private float[] lastPose;
    private float lastSway;
    private long lastShownMs;
    private long startMs;

    /** 每畫一幀飛撲手臂時記錄實際姿勢。 */
    public void shown(float[] pose, float sway, long nowMs) {
        lastPose = pose.clone();
        lastSway = sway;
        lastShownMs = nowMs;
    }

    /** 身法結束：剛剛畫面上有飛撲手臂才開始收手並回傳 true。 */
    public boolean begin(long nowMs) {
        if (lastPose == null || nowMs - lastShownMs > RECENT_MS) return false;
        startMs = Math.max(1L, nowMs);
        return true;
    }

    public boolean active() {
        return startMs != 0L;
    }

    /** 收手播完的那一次回傳 true（只回報一次）。 */
    public boolean takeFinished(long nowMs) {
        if (startMs == 0L || nowMs - startMs < (long) (SEC * 1000.0f)) return false;
        cancel();
        return true;
    }

    /** 收手途中又進入身法：停掉收手，但不清掉姿勢紀錄。 */
    public void cancelIfActive() {
        if (startMs != 0L) cancel();
    }

    public void cancel() {
        startMs = 0L;
        lastPose = null;
    }

    private float progress(long nowMs) {
        return Math.max(0.0f, Math.min(1.0f, (nowMs - startMs) / (SEC * 1000.0f * SINK_PORTION)));
    }

    public float[] pose(long nowMs) {
        return ClimbArmPose.retract(lastPose, progress(nowMs));
    }

    /** 左右手的高低差隨下沉淡出。 */
    public float sway(long nowMs) {
        return lastSway * (1.0f - ClimbArmPose.smooth(progress(nowMs)));
    }
}
