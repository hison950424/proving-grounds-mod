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

    /** 80 格內正往同一個方向滑翔的別隊成員（平均位置）；沒有回傳 null。 */
    @Nullable
    private static Vec3 gliders(AiPlayer self, Vec3 spot) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamManager teams = TeamManager.get();
        Vec3 heading = spot.subtract(self.position()).multiply(1, 0, 1).normalize();
        Vec3 sum = Vec3.ZERO;
        int n = 0;
        for (var p : self.serverLevel().players()) {
            if (p == self || !br.isAliveParticipant(p.getUUID()) || !br.isAirborne(p.getUUID())
                || teams.isSameTeam(p.getUUID(), self.getUUID())
                || Math.hypot(p.getX() - self.getX(), p.getZ() - self.getZ()) > 80) continue;
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            if (look.dot(heading) < 0.5) continue;
            sum = sum.add(p.position());
            n++;
        }
        return n == 0 ? null : sum.scale(1.0 / n);
    }

    /** 空中改道：原落點擠了兩名以上敵人，改飛最近、沒人爭、盡量在安全區內的房區。 */
    static void redirect(AiPlayer self, long now) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Vec3 spot = squad.landing;
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        if (spot == null || map == null || now < squad.nextRedirect) return;
        Vec3 crowd = BattleRoyaleMode.get().isChuteOpen(self.getUUID()) ? gliders(self, spot) : null;
        if (crowd == null && divers(self, spot, true) < 2) return;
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
            if (crowd != null) { // 有別隊跟著飛：往背離他們的扇區大幅偏轉，越遠越好
                Vec3 away = self.position().subtract(crowd).multiply(1, 0, 1).normalize();
                Vec3 to = at.subtract(self.position()).multiply(1, 0, 1).normalize();
                if (away.dot(to) < 0.25) continue;
                String key = TeamManager.get().teamKey(self.getUUID());
                score = -Math.min(160, GlobalSquadDropRegistry.nearest(key, at.x, at.z)) - away.dot(to) * 40 + flat * 0.2;
            }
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
            GlobalSquadDropRegistry.reserve(TeamManager.get().teamKey(self.getUUID()), best);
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
        // 大編制：每組 3～4 人分到落點旁 24～48 格的不同建築
        List<AiPlayer> all = TeamBlackboard.mates(self);
        int groupSize = AiConfig.groupSize();
        int group = all.size() > AiConfig.bigSquad() ? Math.max(0, all.indexOf(self)) / groupSize : 0;
        if (group > 0) center = groupCenter(map, squad.landing, group);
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
        for (AiPlayer mate : all) {
            if (squad.spots.containsKey(mate.getUUID())
                || (all.size() > AiConfig.bigSquad() && all.indexOf(mate) / groupSize != group)) continue;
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

    /** 第 group 組的落點：離主落點 24～48 格、彼此至少 16 格的建築；不夠就在周圍繞圈分開。 */
    private static Vec3 groupCenter(MapRegistry.BRMap map, Vec3 main, int group) {
        List<Vec3> picked = new ArrayList<>();
        for (BlockPos p : map.lootPoints) {
            double d = Math.hypot(p.getX() - main.x, p.getZ() - main.z);
            if (d < 24 || d > 48) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (picked.stream().noneMatch(v -> v.distanceToSqr(at) < 16 * 16)) picked.add(at);
            if (picked.size() >= group) return picked.get(group - 1);
        }
        double angle = group * 2.4;
        return main.add(Math.cos(angle) * 28, 0, Math.sin(angle) * 28);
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
            if (along > 0 && along < remaining && side < Math.min(340, map.radius * 0.95)) reachable.add(p);
        }
        if (reachable.isEmpty() && !airborne) reachable.addAll(map.lootPoints); // 航線附近沒有房區：全圖找
        if (reachable.isEmpty()) return airborne ? null : new Vec3(map.centerX, 0, map.centerZ);
        // 依 48 格方格分成房區
        Map<Long, List<BlockPos>> areas = new HashMap<>();
        for (BlockPos p : reachable) {
            long key = ((long) Math.floorDiv(p.getX(), 48) << 32) ^ (Math.floorDiv(p.getZ(), 48) & 0xFFFFFFFFL);
            areas.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
        }
        String team = TeamManager.get().teamKey(self.getUUID());
        var random = self.getRandom();
        Circle circle = br.circle();
        List<Vec3> spots = new ArrayList<>();
        List<Double> loot = new ArrayList<>();
        List<Double> apart = new ArrayList<>();
        List<Boolean> safe = new ArrayList<>();
        for (List<BlockPos> area : areas.values()) {
            Vec3 at = Vec3.atBottomCenterOf(area.get(random.nextInt(area.size())));
            spots.add(at);
            loot.add(Math.min(14, area.size()) / 14.0);
            apart.add(GlobalSquadDropRegistry.nearest(team, at.x, at.z));
            safe.add(circle == null || circle.nextRadius() < 0
                || Math.hypot(at.x - circle.nextX(), at.z - circle.nextZ()) <= circle.nextRadius());
        }
        // 只在安全區內的房區裡挑；一個都沒有才全部考慮
        boolean anySafe = safe.contains(true);
        boolean contested = apart.stream().anyMatch(d -> d != Double.POSITIVE_INFINITY);
        List<Integer> pool = new ArrayList<>();
        double[] tiers = GlobalSquadDropRegistry.tiers(map.radius * 2);
        double farRange = tiers[0] * 4 / 3; // 次級排斥（240 → 320）
        for (double tier : tiers) {
            for (int i = 0; i < spots.size(); i++) {
                if ((!anySafe || safe.get(i)) && apart.get(i) >= tier) pool.add(i);
            }
            if (!pool.isEmpty()) break;
        }
        // 優先挑自己跳機航段兩側 120～320 格的房區，前中後段跳機的隊伍各飛各的區域
        if (!airborne) {
            double slot = DropSchedule.progress(team) * br.planeLength() - (br.planeLength() - remaining);
            List<Integer> sector = new ArrayList<>();
            for (int i : pool) {
                double dx = spots.get(i).x - from.x, dz = spots.get(i).z - from.z;
                double along = dx * dir.x + dz * dir.z, side = Math.abs(dx * dir.z - dz * dir.x);
                if (side >= 120 && side <= 320 && Math.abs(along - slot) < 160) sector.add(i);
            }
            if (!sector.isEmpty()) {
                pool.clear();
                pool.addAll(sector);
            }
        }
        double widest = 1;
        for (int i : pool) {
            if (apart.get(i) != Double.POSITIVE_INFINITY) widest = Math.max(widest, apart.get(i));
        }
        Map<Integer, Double> score = new HashMap<>();
        for (int i : pool) {
            // 已經有人訂點：距離佔 90%、物資 10%；第一隊只看物資加隨機
            double s = contested ? 0.9 * Math.min(1, apart.get(i) / widest) + 0.1 * loot.get(i)
                : loot.get(i) * (0.65 + random.nextDouble() * 0.7);
            if (apart.get(i) < farRange) s *= 0.9;
            if (enemyTeams(self, spots.get(i)) > 1) s *= 0.5;
            score.put(i, s);
        }
        pool.sort(Comparator.comparingDouble((Integer i) -> score.get(i)).reversed());
        // 前 3 名裡隨機
        Vec3 chosen = spots.get(pool.get(random.nextInt(Math.min(3, pool.size()))));
        GlobalSquadDropRegistry.reserve(team, chosen);
        return chosen;
    }
}
