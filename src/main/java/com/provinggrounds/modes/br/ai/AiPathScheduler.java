package com.provinggrounds.modes.br.ai;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiPathScheduler.java
 * 目的: 全伺服器的尋路分幀預算：每個 tick 最多讓幾位 AI 做完整的 3D A* 運算，其他人排隊
 *       （優先級高的先、同級等最久的先），避免決賽圈縮圈時一群 AI 同時重算拖垮伺服器。
 */
final class AiPathScheduler {

    /** 每 tick 最多幾位。 */
    private static final int PER_TICK = 3;
    /** 超過幾 tick 沒再要求就從佇列移除。 */
    private static final int STALE = 3;

    private static final class Request {
        int priority;
        long since, last;
    }

    private static final Map<UUID, Request> QUEUE = new HashMap<>();
    private static long tick;
    private static int used;

    private AiPathScheduler() {}

    /** 要一次尋路額度。priority：2 緊急（交戰、逃毒圈）、1 一般、0 試算。拿到回傳 true。 */
    static boolean acquire(UUID id, int priority, long now) {
        if (now != tick) {
            tick = now;
            used = 0;
            QUEUE.values().removeIf(r -> now - r.last > STALE || r.last > now);
        }
        Request mine = QUEUE.computeIfAbsent(id, k -> {
            Request r = new Request();
            r.since = now;
            return r;
        });
        mine.priority = priority;
        mine.last = now;
        if (used >= PER_TICK) return false;
        int ahead = 0;
        for (Map.Entry<UUID, Request> e : QUEUE.entrySet()) {
            Request r = e.getValue();
            if (e.getKey().equals(id)) continue;
            if (r.priority > mine.priority || (r.priority == mine.priority && r.since < mine.since)) ahead++;
        }
        if (ahead >= PER_TICK - used) return false;
        used++;
        QUEUE.remove(id);
        return true;
    }
}
