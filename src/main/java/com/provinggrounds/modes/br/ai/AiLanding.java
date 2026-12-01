package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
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

    /** 原定落點附近（也在自己看得到的 48 格內）正在俯衝的敵人數。 */
    private static int divers(AiPlayer self, Vec3 spot, boolean nearSelf) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamManager teams = TeamManager.get();
        int n = 0;
        for (var p : self.serverLevel().players()) {
            if (p == self || !br.isAliveParticipant(p.getUUID()) || !br.isAirborne(p.getUUID())
                || teams.isSameTeam(p.getUUID(), self.getUUID())) continue;
            if (nearSelf && Math.hypot(p.getX() - self.getX(), p.getZ() - self.getZ()) > 48) continue;
            if (Math.hypot(p.getX() - spot.x, p.getZ() - spot.z) < 30) n++;
        }
        return n;
    }

    /** 空中改道：原落點擠了兩名以上敵人，改飛最近、沒人爭、盡量在安全區內的房區。 */
    static void redirect(AiPlayer self, long now) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Vec3 spot = squad.landing;
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        if (spot == null || map == null || now < squad.nextRedirect || divers(self, spot, true) < 2) return;
        double height = Math.max(0, self.getY() - spot.y);
        double reach = height * (BattleRoyaleMode.get().isChuteOpen(self.getUUID()) ? 1.0 : 2.0);
        Circle circle = BattleRoyaleMode.get().circle();
        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos p : map.lootPoints) {
            double flat = Math.hypot(p.getX() - self.getX(), p.getZ() - self.getZ());
            if (flat > reach) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (at.distanceToSqr(spot) < 40 * 40 || divers(self, at, false) > 0) continue;
            double score = flat;
            if (circle != null && circle.nextRadius() >= 0) {
                score += Math.max(0, Math.hypot(p.getX() - circle.nextX(), p.getZ() - circle.nextZ()) - circle.nextRadius()) * 1.5;
            }
            if (score < bestScore) {
                bestScore = score;
                best = at;
            }
        }
        if (best != null) {
            squad.landing = best;
            squad.spots.clear();
            squad.nextRedirect = now + 60;
        }
    }

    /** 在落點房區裡分配給自己的位置：優先屋頂、平坦處，隊友之間至少隔 9 格。 */
    @Nullable
    static Vec3 memberSpot(AiPlayer self) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Vec3 mine = squad.spots.get(self.getUUID());
        if (mine != null || squad.landing == null) return mine;
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        if (map == null) return null;
        ServerLevel level = self.serverLevel();
        Vec3 center = squad.landing;
        Map<Vec3, Double> scored = new HashMap<>();
        for (BlockPos p : map.lootPoints) {
            if (Math.abs(p.getX() - center.x) > 30 || Math.abs(p.getZ() - center.z) > 30) continue;
            for (int dx = -3; dx <= 3; dx += 3) {
                for (int dz = -3; dz <= 3; dz += 3) {
                    int x = p.getX() + dx, z = p.getZ() + dz;
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    int flat = 0;
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        int nx = x + side.getStepX(), nz = z + side.getStepZ();
                        if (level.hasChunk(nx >> 4, nz >> 4)
                            && Math.abs(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - y) <= 0) flat++;
                    }
                    double rise = Math.max(0, Math.min(8, y - p.getY())); // 屋頂、二樓陽台
                    scored.put(new Vec3(x + 0.5, y, z + 0.5), rise * 2 + flat * 3 - Math.hypot(x - center.x, z - center.z) * 0.2);
                }
            }
        }
        if (scored.isEmpty()) return null;
        List<Vec3> order = new ArrayList<>(scored.keySet());
        order.sort(Comparator.comparingDouble((Vec3 v) -> scored.get(v)).reversed());
        List<Vec3> taken = new ArrayList<>(squad.spots.values());
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (squad.spots.containsKey(mate.getUUID())) continue;
            for (Vec3 v : order) {
                if (taken.stream().noneMatch(t -> Math.hypot(t.x - v.x, t.z - v.z) < 9)) {
                    squad.spots.put(mate.getUUID(), v);
                    taken.add(v);
                    break;
                }
            }
        }
        return squad.spots.get(self.getUUID());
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
