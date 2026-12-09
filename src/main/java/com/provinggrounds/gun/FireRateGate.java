package com.provinggrounds.gun;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: FireRateGate.java
 * 目的: 伺服器端射速限制。以「排程時間」累計而非「距上一發多久」：網路抖動讓幾發封包擠在同一個 tick 時
 *   仍然全部成立（不會掉子彈、掉槍聲），但長時間的平均射速上限不變。
 */
public final class FireRateGate {

    /** 最多容許提早到達的時間；慢射速武器不得因此連發。 */
    public static final long MAX_LEEWAY_NS = 250_000_000L;

    private final Map<UUID, Long> nextShotNs = new ConcurrentHashMap<>();

    /** intervalNs 為兩發之間的最短平均間隔；允許則記錄並回傳 true。 */
    public boolean tryAcquire(UUID id, long nowNs, long intervalNs) {
        Long next = nextShotNs.get(id);
        long leeway = Math.min(intervalNs * 2, MAX_LEEWAY_NS);
        if (next != null && next - nowNs > leeway) return false;
        nextShotNs.put(id, (next == null || next - nowNs < 0 ? nowNs : next) + intervalNs);
        return true;
    }

    public void clear(UUID id) {
        nextShotNs.remove(id);
    }
}
