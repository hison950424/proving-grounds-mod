package com.provinggrounds.modes.br.ai;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;

import java.util.*;

/**
 * 檔案: DropSchedule.java
 * 目的: AI 小隊的跳機時間表：平均分配在航線 10%～88% 的位置，各隊前後抖動 1.5 秒、至少相隔 2 秒
 *       （隊伍多到排不下時間隔自動縮短）。每局重排。執行者：伺服器。
 */
final class DropSchedule {

    private static final double FIRST = 0.10, LAST = 0.88;

    private static final Map<String, Double> SLOTS = new HashMap<>();
    private static long gameId;
    private static int maxSpacing = 100;

    private DropSchedule() {}

    /** 這隊該在航線進度（0～1）多少時跳機。 */
    static double progress(String team) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (AiMatch.currentGameId() != gameId) {
            SLOTS.clear();
            gameId = AiMatch.currentGameId();
        }
        Double slot = SLOTS.get(team);
        if (slot == null) {
            build(br);
            slot = SLOTS.getOrDefault(team, 0.5);
        }
        return slot;
    }

    /** 兩隊跳機的間隔上限：隊伍越多越短，否則後面的隊伍會擠到航線尾端才跳。 */
    static int spacing(int wanted) { return Math.min(wanted, maxSpacing); }

    private static void build(BattleRoyaleMode br) {
        List<String> teams = new ArrayList<>();
        for (AiPlayer ai : AiManager.all()) {
            String key = TeamManager.get().teamKey(ai.getUUID());
            if (!teams.contains(key)) teams.add(key);
        }
        if (teams.isEmpty()) return;
        Collections.shuffle(teams);
        double speed;
        try {
            speed = PGConfig.SERVER.brPlaneSpeed.get() / 20.0;
        } catch (IllegalStateException e) {
            speed = 1.5;
        }
        double flightTicks = Math.max(100, br.planeLength() / Math.max(0.1, speed));
        int n = teams.size();
        maxSpacing = (int) ((LAST - FIRST) * flightTicks / n * 0.7);
        double gap = Math.min(40.0 / flightTicks, (LAST - FIRST) / Math.max(1, n - 1));
        double previous = FIRST - gap;
        var random = java.util.concurrent.ThreadLocalRandom.current();
        for (int i = 0; i < n; i++) {
            double base = n == 1 ? random.nextDouble(0.2, 0.7) : FIRST + (LAST - FIRST) * i / (n - 1);
            double at = base + random.nextDouble(-30, 30) / flightTicks;
            at = Math.min(LAST, Math.max(previous + gap, Math.max(FIRST, at)));
            previous = at;
            SLOTS.put(teams.get(i), at);
        }
    }
}
