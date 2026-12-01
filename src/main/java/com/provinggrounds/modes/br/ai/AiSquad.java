package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiSquad.java
 * 目的: AI 小隊共享的資料：共同的跳傘落點，以及隊友「親眼看到或被打到」才有的情報（仍然反透視）。
 *   情報全隊都收得到。
 */
final class AiSquad {

    /** 一筆分享情報。from = 分享者當時位置。 */
    record Report(AiSenses.Contact contact, UUID sender, Vec3 from) {}

    private static final Map<String, AiSquad> SQUADS = new HashMap<>();
    private static long gameId;

    /** 共享物資記憶：箱子位置 → 指定去拿的隊友。 */
    final Map<net.minecraft.core.BlockPos, UUID> tips = new HashMap<>();

    /** 完全受困、走不出來的隊友（誰 → 位置）。 */
    final Map<UUID, Vec3> trapped = new HashMap<>();
    /** 隊友即將從外面爆破（受困者 → 爆點）。 */
    final Map<UUID, Vec3> incoming = new HashMap<>();

    // 勸架
    @Nullable Vec3 fight;
    Vec3 flank = Vec3.ZERO;
    long fightExpires, lastShot, strikeAt = -1, nextFight;
    // 舔包警戒
    /** 最後一次有隊員看到敵人的時間。 */
    long lastCombat;
    @Nullable net.minecraft.core.BlockPos lootSite;
    UUID looter;
    long siteExpires;
    final java.util.Set<net.minecraft.core.BlockPos> looted = new java.util.HashSet<>();

    /** 本隊的跳傘落點。 */
    @Nullable Vec3 landing;
    private final Map<UUID, Report> reports = new HashMap<>();

    // 隊友受擊時喊的大概方向
    @Nullable private Vec3 alertPoint;

    private UUID alertSender;
    private long alertTick;

    void alert(AiPlayer sender, Vec3 point, long now) {
        alertPoint = point;

        alertSender = sender.getUUID();
        alertTick = now;
    }

    /** 隊友 5 秒內受擊的大概位置。 */
    @Nullable
    Vec3 alertFor(AiPlayer self, long now) {
        if (alertPoint == null || now - alertTick > 100 || self.getUUID().equals(alertSender)) return null;
        return alertPoint;
    }

    static AiSquad of(UUID member) {
        long now = BattleRoyaleMode.get().currentGameId();
        if (now != gameId) {
            SQUADS.clear();
            gameId = now;
        }
        return SQUADS.computeIfAbsent(TeamManager.get().teamKey(member), k -> new AiSquad());
    }

    /** 把自己親眼看到的情報告訴隊友。 */
    void report(AiPlayer sender, AiSenses.Contact seen) {
        Report old = reports.get(seen.id);
        if (old != null && old.contact().seenTick >= seen.seenTick) return;
        reports.put(seen.id, new Report(seen.copyShared(), sender.getUUID(), sender.position()));
    }

    /** 收隊友的情報（比自己知道的新才收）。 */
    void receive(AiPlayer self, Map<UUID, AiSenses.Contact> contacts, long now) {
        reports.values().removeIf(r -> now - r.contact().seenTick > 200 || !BattleRoyaleMode.get().isAliveParticipant(r.contact().id));
        for (Report r : reports.values()) {
            if (r.sender().equals(self.getUUID())) continue;

            AiSenses.Contact mine = contacts.get(r.contact().id);
            if (mine == null || (!mine.visible && mine.seenTick < r.contact().seenTick)) {
                contacts.put(r.contact().id, r.contact().copyShared());
            }
        }
    }

    /** 同隊還活著的 AI 隊友（含自己），固定順序。 */
    static List<AiPlayer> mates(AiPlayer self) {
        List<AiPlayer> out = new ArrayList<>();
        for (var p : self.serverLevel().players()) {
            if (p instanceof AiPlayer ai && BattleRoyaleMode.get().isAliveParticipant(ai.getUUID())
                && (ai == self || TeamManager.get().isSameTeam(ai.getUUID(), self.getUUID()))) {
                out.add(ai);
            }
        }
        out.sort(java.util.Comparator.comparing(AiPlayer::getUUID));
        return out;
    }
}
