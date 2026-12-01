package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: AiLanding.java
 * 目的: 跳傘落點選擇：航線下方、物資點密集（中型以上建築群）的地方，避開看得到兩隊以上降落傘的區域。
 */
final class AiLanding {

    /** 一個建築群至少要有幾個物資點（30 格內）。 */
    private static final int CLUSTER = 6;

    private AiLanding() {}

    /** 這個落點附近正在降落的敵隊數量（看得到的降落傘）。 */
    static int enemyTeams(AiPlayer self, Vec3 spot) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamManager teams = TeamManager.get();
        Set<String> found = new HashSet<>();
        for (var p : self.serverLevel().players()) {
            if (p == self || !br.isAliveParticipant(p.getUUID()) || !br.isAirborne(p.getUUID())
                || teams.isSameTeam(p.getUUID(), self.getUUID())) continue;
            double dx = p.getX() - spot.x, dz = p.getZ() - spot.z;
            if (dx * dx + dz * dz < 60 * 60) found.add(teams.teamKey(p.getUUID()));
        }
        return found.size();
    }

    /** 挑一個飛得到的落點。 */
    @Nullable
    static Vec3 pick(AiPlayer self) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return null;
        Vec3 from = br.planePosition(), dir = br.planeDirection();
        double remaining = br.planeRemaining();
        List<BlockPos> reachable = new ArrayList<>();
        boolean airborne = br.isAirborne(self.getUUID());
        for (BlockPos p : map.lootPoints) {
            if (airborne) { // 已經跳出去：只能改到附近飄得到的地方
                double ax = p.getX() - self.getX(), az = p.getZ() - self.getZ();
                if (ax * ax + az * az < 110 * 110) reachable.add(p);
                continue;
            }
            double dx = p.getX() - from.x, dz = p.getZ() - from.z;
            double along = dx * dir.x + dz * dir.z, side = Math.abs(dx * dir.z - dz * dir.x);
            if (along > 0 && along < remaining && side < Math.min(160, map.radius * 0.7)) reachable.add(p);
        }
        if (reachable.isEmpty()) return airborne ? null : new Vec3(map.centerX, 0, map.centerZ);
        Vec3 fallback = null;
        int fallbackTeams = Integer.MAX_VALUE;
        // 隨機抽樣比較，讓各隊分散
        for (int i = 0; i < 40; i++) {
            BlockPos p = reachable.get(self.getRandom().nextInt(reachable.size()));
            Vec3 at = Vec3.atBottomCenterOf(p);
            int teams = enemyTeams(self, at);
            int near = 0;
            for (BlockPos q : map.lootPoints) {
                if (Math.abs(q.getX() - p.getX()) <= 30 && Math.abs(q.getZ() - p.getZ()) <= 30) near++;
            }
            if (teams <= 1 && near >= CLUSTER) return at;
            if (teams < fallbackTeams) {
                fallbackTeams = teams;
                fallback = at;
            }
        }
        return fallback;
    }
}
