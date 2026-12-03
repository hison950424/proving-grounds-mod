package com.provinggrounds.client;

/**
 * 檔案: ClientReviveState.java
 * 目的: 客戶端：非大逃殺模式目前的扶起讀條（ReviveProgressPacket 餵進來）。伺服器每 2 tick 更新一次，
 *       超過 0.6 秒沒更新就視為結束（斷線、被打斷時不殘留）。
 */
public final class ClientReviveState {

    private static volatile byte kind;
    private static volatile float progress;
    private static volatile long updatedMs;

    private ClientReviveState() {}

    public static void set(byte k, float p) {
        kind = k;
        progress = p;
        updatedMs = System.currentTimeMillis();
    }

    public static void clear() {
        kind = 0;
    }

    /** 目前要畫的讀條種類；沒有回傳 0。 */
    public static byte kind() {
        return System.currentTimeMillis() - updatedMs > 600 ? 0 : kind;
    }

    public static float progress() { return progress; }
}
