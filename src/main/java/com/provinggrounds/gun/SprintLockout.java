package com.provinggrounds.gun;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: SprintLockout.java
 * 目的: 開火後禁止衝刺的計時器。每次擊發重新計時 15 tick（0.75 秒）；期間任何來源的 setSprinting(true)
 *   （Ctrl、雙擊 W、自動奔跑、伺服器收到的衝刺封包）都會被 LivingSprintLockMixin 改成 false。
 *   只管衝刺旗標，不碰移動輸入，W 前進不受影響。
 *   客戶端與伺服器分開記錄（單人遊戲兩端在同一個 JVM）。計時以該實體自己的 tickCount 為準。
 */
public final class SprintLockout {

    public static final int LOCK_TICKS = 15;

    /** 伺服器端少鎖 2 tick：容許網路抖動，避免客戶端解鎖後送來的「開始衝刺」被伺服器吃掉而兩端不一致。 */
    public static final int SERVER_LOCK_TICKS = LOCK_TICKS - 2;

    public static final SprintLockout CLIENT = new SprintLockout(LOCK_TICKS);
    public static final SprintLockout SERVER = new SprintLockout(SERVER_LOCK_TICKS);

    private final int durationTicks;
    private final Map<UUID, Integer> lastShotTick = new ConcurrentHashMap<>();

    public SprintLockout(int durationTicks) {
        this.durationTicks = durationTicks;
    }

    public static SprintLockout of(boolean clientSide) {
        return clientSide ? CLIENT : SERVER;
    }

    public void onShot(UUID id, int nowTick) {
        lastShotTick.put(id, nowTick);
    }

    /** nowTick 小於擊發 tick 代表實體已重建（重生、換維度），視為未鎖定。 */
    public boolean isLocked(UUID id, int nowTick) {
        if (lastShotTick.isEmpty()) return false;
        Integer shot = lastShotTick.get(id);
        if (shot == null) return false;
        int elapsed = nowTick - shot;
        return elapsed >= 0 && elapsed < durationTicks;
    }

    /** setSprinting 的參數過濾：鎖定中一律回傳 false。 */
    public boolean filterSprint(boolean requested, UUID id, int nowTick) {
        return requested && !isLocked(id, nowTick);
    }

    public void clear(UUID id) {
        lastShotTick.remove(id);
    }
}
