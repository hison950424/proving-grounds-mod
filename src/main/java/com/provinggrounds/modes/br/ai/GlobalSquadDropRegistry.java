package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: GlobalSquadDropRegistry.java
 * 目的: 單局共用的「AI 小隊跳傘落點預訂表」。每隊抽到落點就登記，其他隊在 56 格內的候選點權重大幅降低，
 *       讓各隊散在不同房區。換一局自動清空。
 */
final class GlobalSquadDropRegistry {

    static final double RADIUS = 56;

    private static final Map<String, Vec3> RESERVED = new HashMap<>();
    private static long gameId;

    private GlobalSquadDropRegistry() {}

    private static void sync() {
        long now = BattleRoyaleMode.get().currentGameId();
        if (now != gameId) {
            RESERVED.clear();
            gameId = now;
        }
    }

    /** 登記（同一隊重抽會覆蓋原本的）。 */
    static void reserve(String team, Vec3 spot) {
        sync();
        RESERVED.put(team, spot);
    }

    /** 這個點有沒有被別隊訂走。 */
    static boolean taken(String team, double x, double z) {
        sync();
        for (Map.Entry<String, Vec3> e : RESERVED.entrySet()) {
            if (!e.getKey().equals(team) && Math.hypot(e.getValue().x - x, e.getValue().z - z) < RADIUS) return true;
        }
        return false;
    }
}
