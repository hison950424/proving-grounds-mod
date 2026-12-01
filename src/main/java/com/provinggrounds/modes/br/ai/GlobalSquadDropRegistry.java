package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: GlobalSquadDropRegistry.java
 * 目的: 單局共用的「AI 小隊跳傘落點預訂表」。每隊抽到落點就登記，其他隊依「離所有預訂點最遠」挑房區
 *       （互斥 96 格，找不到依序退到 64、48、不限），讓各隊散在整張地圖。換一局自動清空。
 */
final class GlobalSquadDropRegistry {

    /** 互斥半徑的退讓階段。 */
    static final double[] TIERS = { 96, 64, 48, 0 };
    /** 這個距離內還有次級排斥。 */
    static final double FAR = 128;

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
