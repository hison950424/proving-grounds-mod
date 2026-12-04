package com.provinggrounds.client;

/**
 * 檔案: ClientSpawnShield.java
 * 目的: 計畫書 AP-08：本地玩家是否在團隊死鬥重生區保護中（客戶端用來擋開火與近戰；純資料，專用伺服器載入也安全）。
 */
public final class ClientSpawnShield {

    private static volatile boolean active;

    private ClientSpawnShield() {}

    public static void set(boolean on) { active = on; }

    public static boolean active() { return active; }
}
