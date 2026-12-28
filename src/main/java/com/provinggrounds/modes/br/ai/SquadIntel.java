package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: SquadIntel.java
 * 目的: 小隊共享敵情記憶表。只在「看到、聽到、被打」的事件發生時寫入（不追蹤敵人即時座標），
 *   保留約 18 秒：信心值隨時間線性下降、不確定半徑慢慢變大，信心太低就清掉。
 */
final class SquadIntel {

    /** 一筆敵情。identified = 知道是哪位玩家（聽到的槍聲不知道）。 */
    static final class SharedIntelEntry {
        final UUID intelId;
        final boolean identified;
        Vec3 lastKnownPos;
        double uncertaintyRadius;
        double baseConfidence;
        long lastSeenTick;

        private SharedIntelEntry(UUID id, boolean identified) {
            this.intelId = id;
            this.identified = identified;
        }

        double confidence(long now) {
            return baseConfidence - AiConfig.intelDecay() * Math.max(0, now - lastSeenTick) / 20.0;
        }

        double radius(long now) { return uncertaintyRadius + 0.5 * Math.max(0, now - lastSeenTick) / 20.0; }
    }

    private final Map<UUID, SharedIntelEntry> entries = new LinkedHashMap<>();

    /** 知道是誰：親眼看到、偵測器、被他打到、隊友被他打倒。較新的情報才蓋過舊的。 */
    void note(UUID enemy, Vec3 pos, double radius, double confidence, long tick) {
        SharedIntelEntry e = entries.computeIfAbsent(enemy, id -> new SharedIntelEntry(id, true));
        if (e.lastKnownPos != null && tick < e.lastSeenTick) return;
        e.lastKnownPos = pos;
        e.uncertaintyRadius = radius;
        e.baseConfidence = confidence;
        e.lastSeenTick = tick;
    }

    /** 只聽到聲音：併進附近的舊條目，沒有就新開一筆匿名的。 */
    void sound(Vec3 pos, double radius, long tick) {
        for (SharedIntelEntry e : entries.values()) {
            if (e.lastKnownPos.distanceTo(pos) > Math.max(radius, e.radius(tick))) continue;
            if (e.identified && tick - e.lastSeenTick < 40) return; // 剛親眼看到的比較準
            e.lastKnownPos = pos;
            e.uncertaintyRadius = radius;
            e.baseConfidence = 1;
            e.lastSeenTick = tick;
            return;
        }
        SharedIntelEntry fresh = new SharedIntelEntry(UUID.randomUUID(), false);
        fresh.lastKnownPos = pos;
        fresh.uncertaintyRadius = radius;
        fresh.baseConfidence = 1;
        fresh.lastSeenTick = tick;
        entries.put(fresh.intelId, fresh);
        if (entries.size() > 24) entries.remove(entries.keySet().iterator().next()); // 上限保護
    }

    /** 信心值至少 min 的敵情（順便清掉過期、已死亡或倒地的）。 */
    List<SharedIntelEntry> active(long now, double min) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        entries.values().removeIf(e -> now - e.lastSeenTick >= AiConfig.intelMemoryTicks() || e.confidence(now) <= 0.1
            || (e.identified && (!AiMatch.isAliveParticipant(e.intelId) || AiMatch.isDowned(e.intelId))));
        List<SharedIntelEntry> out = new ArrayList<>();
        for (SharedIntelEntry e : entries.values()) if (e.confidence(now) >= min) out.add(e);
        return out;
    }

    /** from 附近 range 內信心最高的一筆；沒有回傳 null。 */
    @Nullable
    SharedIntelEntry best(Vec3 from, double range, long now) {
        SharedIntelEntry best = null;
        for (SharedIntelEntry e : active(now, AiConfig.intelMinConfidence())) {
            if (e.lastKnownPos.distanceToSqr(from) <= range * range && (best == null || e.confidence(now) > best.confidence(now))) best = e;
        }
        return best;
    }
}
