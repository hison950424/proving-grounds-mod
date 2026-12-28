package com.provinggrounds.core;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AssistTracker.java
 * 目的: 所有模式共用的助攻規則（純邏輯，不碰遊戲物件，方便測試）。大逃殺、團隊模式、迷你死鬥各有一份實例。
 *   - 擊殺助攻：死前 WINDOW（10 秒）內傷過他（含打在護盾上），而且不是拿到擊殺的人。
 *   - 倒地助攻：倒地前 10 秒內傷過他，而且不是擊倒的人。記下就不收回（被拉起也保留在戰績）。
 *   - 倒地後沒被拉起就死亡：那次的倒地助攻者一併算擊殺助攻（流血常常超過 10 秒，不能因此漏算）。
 *   - 一次死亡每人最多一次擊殺助攻；獎勵只看 death() 的結果，倒地時不發獎勵。
 *   時間單位是 tick，由呼叫端傳入（同一份實例要一直用同一個時鐘）。
 */
public final class AssistTracker {

    public static final int WINDOW = 200;

    private static final class Rec {
        final Map<UUID, Long> hits = new HashMap<>();
        /** 目前這次倒地的倒地助攻者（被拉起就清空）。 */
        final Set<UUID> knock = new HashSet<>();
    }

    private final Map<UUID, Rec> recs = new HashMap<>();

    /** attacker 傷到 victim（隊友、自傷由呼叫端先排除）。 */
    public void hit(UUID victim, UUID attacker, long now) {
        if (victim.equals(attacker)) return;
        recs.computeIfAbsent(victim, k -> new Rec()).hits.put(attacker, now);
    }

    /** victim 倒地：回傳這次的倒地助攻者。downer = 擊倒的人（沒有就是 null）。 */
    public Set<UUID> knock(UUID victim, @Nullable UUID downer, long now) {
        Rec r = recs.get(victim);
        if (r == null) return Set.of();
        Set<UUID> out = recent(r, downer, now);
        r.knock.clear();
        r.knock.addAll(out);
        return out;
    }

    /** victim 被拉起：這次倒地結束。10 秒內的傷害紀錄照舊保留。 */
    public void revived(UUID victim) {
        Rec r = recs.get(victim);
        if (r != null) r.knock.clear();
    }

    /** victim 死亡：回傳擊殺助攻者並清掉他的紀錄。killer = 拿到擊殺的人（沒有就是 null）。 */
    public Set<UUID> death(UUID victim, @Nullable UUID killer, long now) {
        Rec r = recs.remove(victim);
        if (r == null) return Set.of();
        Set<UUID> out = recent(r, killer, now);
        out.addAll(r.knock);
        if (killer != null) out.remove(killer);
        return out;
    }

    private static Set<UUID> recent(Rec r, @Nullable UUID except, long now) {
        Set<UUID> out = new LinkedHashSet<>();
        r.hits.forEach((id, at) -> { if (!id.equals(except) && now - at <= WINDOW) out.add(id); });
        return out;
    }

    public void clear(UUID victim) { recs.remove(victim); }

    public void clearAll() { recs.clear(); }
}
