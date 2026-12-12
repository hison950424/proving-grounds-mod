package com.provinggrounds.client.anim;

/**
 * 檔案: TickProgressClock.java
 * 目的: 伺服器以整數 tick 倒數的進度（換彈、拉機柄）在客戶端改成逐渲染幀連續前進的時鐘。
 *   剩餘 tick 靠物品同步封包抵達，抵達時間跟客戶端的 partialTick 相位無關，直接用
 *   (已完成 + partialTick) / 總數 會一下跳一下停（畫面上就是 20 TPS 階梯卡頓）。
 *   這裡改用每幀實際秒數以 20 tick／秒前進，只用伺服器的整數值緩緩校正快慢（±50%），永不倒退。
 *   純數學，無客戶端依賴，可單元測試。
 */
public final class TickProgressClock {

    private static final float TICKS_PER_SEC = 20.0f;
    /** 每差 1 tick 調整多少速度，以及調整上限。 */
    private static final float CORRECTION_PER_TICK = 0.25f;
    private static final float MAX_CORRECTION = 0.5f;
    /** 落後超過這麼多 tick（卡頓、切回第一人稱）直接追上；最多領先伺服器這麼多 tick（伺服器停住就停住）。 */
    private static final float SNAP_BEHIND_TICKS = 3.0f;
    private static final float MAX_LEAD_TICKS = 2.0f;

    private float ticks;
    private int lastDone = -1;
    private int lastTotal;

    public void reset() {
        ticks = 0.0f;
        lastDone = -1;
        lastTotal = 0;
    }

    /**
     * @param remaining 伺服器同步的剩餘 tick
     * @param total     這次動作的總 tick
     * @param dtSec     這一幀的秒數
     * @return 0～1 的連續進度
     */
    public float update(int remaining, int total, float dtSec) {
        int len = Math.max(1, total);
        int done = Math.max(0, Math.min(len, len - remaining));
        if (lastDone < 0 || len != lastTotal || done < lastDone || done - ticks > SNAP_BEHIND_TICKS) {
            ticks = done; // 新的一次動作，或落後太多
        } else {
            // 伺服器剛回報的整數值平均落後真實時間半個 tick
            float error = done + 0.5f - ticks;
            float speed = 1.0f + Math.max(-MAX_CORRECTION, Math.min(MAX_CORRECTION, error * CORRECTION_PER_TICK));
            float next = ticks + Math.max(0.0f, dtSec) * TICKS_PER_SEC * speed;
            ticks = Math.max(ticks, Math.min(next, done + MAX_LEAD_TICKS));
        }
        lastDone = done;
        lastTotal = len;
        ticks = Math.min(ticks, len);
        return ticks / len;
    }
}
