package com.provinggrounds.gun;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: EquipLock.java
 * 目的: 切槍／重新舉槍（equip）的最高優先級鎖：播完前不能開火、開鏡、換彈、退彈，衝刺也不能打斷。
 *   客戶端與伺服器分開記錄；計時以該實體自己的 tickCount 為準。
 *   伺服器少鎖 2 tick 容許網路抖動。
 */
public final class EquipLock {

    public static final int SERVER_GRACE_TICKS = 2;

    public static final EquipLock CLIENT = new EquipLock();
    public static final EquipLock SERVER = new EquipLock();

    private record Window(int start, int duration) {}

    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();

    public static EquipLock of(boolean clientSide) {
        return clientSide ? CLIENT : SERVER;
    }

    public void lock(UUID id, int nowTick, int durationTicks) {
        if (durationTicks <= 0) windows.remove(id);
        else windows.put(id, new Window(nowTick, durationTicks));
    }

    /** nowTick 小於起始 tick 代表實體已重建（重生、換維度），視為未鎖定。 */
    public boolean isLocked(UUID id, int nowTick) {
        if (windows.isEmpty()) return false;
        Window w = windows.get(id);
        if (w == null) return false;
        int elapsed = nowTick - w.start();
        return elapsed >= 0 && elapsed < w.duration();
    }

    public void clear(UUID id) {
        windows.remove(id);
    }
}
