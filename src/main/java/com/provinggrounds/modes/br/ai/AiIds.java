package com.provinggrounds.modes.br.ai;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: AiIds.java
 * 目的: 記錄哪些 UUID 是 AI 敵人（玩家資料、排行榜等地方用來排除）。
 *       只增不減：AI 離場後的結算、登出事件仍然認得出來。
 */
public final class AiIds {

    private static final Set<UUID> IDS = ConcurrentHashMap.newKeySet();

    private AiIds() {}

    public static void add(UUID id) { IDS.add(id); }

    public static boolean isAi(UUID id) { return id != null && IDS.contains(id); }
}
