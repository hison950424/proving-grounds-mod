package com.provinggrounds.gun;

/**
 * 檔案: HoldKeyGate.java
 * 目的: 分辨「短按」與「長按」同一顆鍵（換彈鍵：短按換彈、按住超過 0.4 秒退彈）。純邏輯，可單元測試。
 *   短按在放開時觸發；長按在跨過門檻的當下觸發一次，之後放開不再觸發短按。
 */
public final class HoldKeyGate {

    public static final long HOLD_MS = 400L;

    public enum Action { NONE, TAP, HOLD }

    private long pressStartMs = -1L;
    private boolean fired;

    /**
     * @param down   此刻鍵是否按著
     * @param clicked 上次呼叫後是否按下過（抓兩次呼叫之間的極短點按）
     */
    public Action update(boolean down, boolean clicked, long nowMs) {
        if (down) {
            if (pressStartMs < 0L) {
                pressStartMs = nowMs;
                fired = false;
            }
            if (!fired && nowMs - pressStartMs >= HOLD_MS) {
                fired = true;
                return Action.HOLD;
            }
            return Action.NONE;
        }
        if (pressStartMs >= 0L) {
            pressStartMs = -1L;
            return fired ? Action.NONE : Action.TAP;
        }
        return clicked ? Action.TAP : Action.NONE;
    }

    /** 開啟介面、換手上物品時丟棄進行中的按壓。 */
    public void reset() {
        pressStartMs = -1L;
        fired = false;
    }
}
