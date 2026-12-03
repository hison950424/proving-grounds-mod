package com.provinggrounds.client;

import com.provinggrounds.network.SyncPossessedTargetPacket;

import javax.annotation.Nullable;

/**
 * 檔案: PossessClientState.java
 * 目的: 客戶端：目前附身目標的唯讀快照（計畫書 Y-02）。伺服器每 2 tick 更新；超過 1.5 秒沒更新視為失效。
 *       任何退出觀戰的場合都呼叫 clear()，確保不殘留他人的快捷欄。
 */
public final class PossessClientState {

    @Nullable private static volatile SyncPossessedTargetPacket snapshot;
    private static volatile long updatedMs;

    private PossessClientState() {}

    public static void apply(SyncPossessedTargetPacket p) {
        if (p.isClear()) {
            clear();
            return;
        }
        snapshot = p;
        updatedMs = System.currentTimeMillis();
    }

    public static void clear() {
        snapshot = null;
    }

    public static boolean isPossessing() {
        return current() != null;
    }

    @Nullable
    public static SyncPossessedTargetPacket current() {
        SyncPossessedTargetPacket s = snapshot;
        if (s == null) return null;
        if (System.currentTimeMillis() - updatedMs > 1500) {
            snapshot = null;
            return null;
        }
        return s;
    }
}
