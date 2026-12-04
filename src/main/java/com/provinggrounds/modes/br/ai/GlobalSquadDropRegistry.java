package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: GlobalSquadDropRegistry.java
 * 目的: 單局共用的「AI 小隊跳傘落點登記表」與跳機錯峰時間。選定落點立刻登記，別隊在排他距離內不能再選。
 *       換一局自動清空。
 */
final class GlobalSquadDropRegistry {

    private static final Map<String, Vec3> RESERVED = new HashMap<>();
    private static long gameId;
    private static long lastJump = -1000;

    private GlobalSquadDropRegistry() {}

    private static void sync() {
        long now = BattleRoyaleMode.get().currentGameId();
        if (now != gameId) {
            RESERVED.clear();
            lastJump = -1000;
            gameId = now;
        }
    }

    /** 登記（同一隊重抽會覆蓋原本的）。 */
    static void reserve(String team, Vec3 spot) {
        sync();
        RESERVED.put(team, spot);
    }

    /** 離上一支小隊跳機是否已經隔得夠久。 */
    static boolean mayJump(long now, int spacing) {
        sync();
        return now - lastJump >= spacing;
    }

    static void jumped(long now) {
        sync();
        lastJump = now;
    }

    /** 到別隊最近預訂點的距離；還沒有人訂回傳無限大。 */
    static double nearest(String team, double x, double z) {
        sync();
        double best = Double.POSITIVE_INFINITY;
        for (Map.Entry<String, Vec3> e : RESERVED.entrySet()) {
            if (!e.getKey().equals(team)) best = Math.min(best, Math.hypot(e.getValue().x - x, e.getValue().z - z));
        }
        return best;
    }
}
