package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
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
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.function.ToDoubleFunction;

/**
 * 檔案: AiLanding.java
 * 目的: 跳傘落點選擇：沿航線兩側挑物資多的房區，全部 AI 小隊透過 {@link GlobalSquadDropRegistry} 互相排他；
 *       不讀任何敵人的空中位置。
 */
final class AiLanding {

    private AiLanding() {}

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
            if (Math.abs(p.getX() - center.x) > 30 || Math.abs(p.getZ() - center.z) > 30 || !map.pointActive(p)) continue;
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
            if (d < 24 || d > 48 || !map.pointActive(p)) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (picked.stream().noneMatch(v -> v.distanceToSqr(at) < 16 * 16)) picked.add(at);
            if (picked.size() >= group) return picked.get(group - 1);
        }
        double angle = group * 2.4;
        return main.add(Math.cos(angle) * 28, 0, Math.sin(angle) * 28);
    }

    /** 一個房區（48 格方格）：代表點與物資點數。 */
    record Area(Vec3 spot, int loot) {}

    /** 選點結果：spot = null 表示前方還有沒人要的房區，等飛機靠近再選。 */
    record Pick(@Nullable Vec3 spot) {}

    /** 選點規則：互斥距離、航線兩側橫向範圍、離飛機最遠距離。 */
    record Rules(double exclusive, double lateralMin, double lateralMax, double max) {}

    private static List<Area> areas(AiPlayer self, MapRegistry.BRMap map) {
        Map<Long, List<BlockPos>> grid = new HashMap<>();
        for (BlockPos p : map.lootPoints) {
            if (!map.pointActive(p)) continue; // 這場沒被抽到的熱點裡，為了加密多放的點不算
            long key = ((long) Math.floorDiv(p.getX(), 48) << 32) ^ (Math.floorDiv(p.getZ(), 48) & 0xFFFFFFFFL);
            grid.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
        }
        List<Area> out = new ArrayList<>();
        boolean likes = likesHot(self);
        for (List<BlockPos> list : grid.values()) {
            BlockPos at = list.get(self.getRandom().nextInt(list.size()));
            int extra = 0;
            if (map.hotDoubled) for (BlockPos p : list) if (map.hotExtra.contains(p)) extra++;
            int loot = !likes ? list.size() - extra // 弱的不看熱點，也不知道那裡加密過
                : worth(list.size(), !map.hotDoubled && hot(map, at.getX(), at.getZ())); // 加密過的地圖點數本來就多，不再加權
            out.add(new Area(Vec3.atBottomCenterOf(at), loot));
        }
        return out;
    }

    /** 物資熱點（大地圖上對所有人畫出來）的房區在排名時多算一半（只用在還沒加密的舊地圖，加密過的直接看點數）。 */
    static int worth(int points, boolean hot) { return hot ? points + (points + 1) / 2 : points; }

    /** 弱的 AI 不看大地圖上的熱點。 */
    static boolean likesHot(AiPlayer self) { return AiDifficultyResolver.getEffectiveTier(self) != AiDifficultyResolver.Tier.WEAK; }

    static boolean hot(@Nullable MapRegistry.BRMap map, double x, double z) {
        if (map == null) return false;
        for (com.provinggrounds.data.HotZones.Zone zone : map.hotZones()) if (zone.contains(x + 0.5, z + 0.5)) return true;
        return false;
    }

    /**
     * 飛機上的選點：先挑前方、航線兩側、離飛機不太遠、沒被別隊佔用的房區（物資前 3 名隨機）；
     * 現在沒有但前方還有就等；都被佔滿或快到航線尾端才挑離所有已登記落點最遠的。沒有任何房區回傳 null。
     */
    @Nullable
    static Pick select(List<Area> all, Vec3 from, Vec3 dir, double remaining, ToDoubleFunction<Vec3> nearest, Rules rules,
                       IntUnaryOperator random) {
        List<Area> side = new ArrayList<>(), near = new ArrayList<>(), reachable = new ArrayList<>();
        boolean later = false;
        for (Area a : all) {
            double dx = a.spot().x - from.x, dz = a.spot().z - from.z;
            double along = dx * dir.x + dz * dir.z, lateral = Math.abs(dx * dir.z - dz * dir.x);
            if (along < 0 || along > remaining) continue;
            boolean close = Math.hypot(dx, dz) <= rules.max();
            if (close) reachable.add(a);
            if (nearest.applyAsDouble(a.spot()) < rules.exclusive()) continue;
            if (close) {
                near.add(a);
                if (lateral >= rules.lateralMin() && lateral <= rules.lateralMax()) side.add(a);
            } else if (lateral <= rules.max()) {
                later = true;
            }
        }
        List<Area> pool = side.isEmpty() ? near : side;
        if (!pool.isEmpty()) {
            pool.sort(Comparator.comparingInt(Area::loot).reversed());
            return new Pick(pool.get(random.applyAsInt(Math.min(3, pool.size()))).spot());
        }
        if (later && remaining > 150) return new Pick(null);
        Vec3 far = farthest(reachable.isEmpty() ? all : reachable, nearest);
        return far == null ? null : new Pick(far);
    }

    /** 飛機上由指揮官選落點，選定立刻登記；回傳 null = 再等一下。 */
    @Nullable
    static Vec3 pickFromPlane(AiPlayer self) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return null;
        String team = TeamManager.get().teamKey(self.getUUID());
        Pick pick = select(areas(self, map), br.planePosition(), br.planeDirection(), br.planeRemaining(),
            v -> GlobalSquadDropRegistry.nearest(team, v.x, v.z),
            new Rules(AiConfig.dropExclusive(), AiConfig.dropLateralMin(), AiConfig.dropLateralMax(), AiConfig.dropMaxDistance()),
            self.getRandom()::nextInt);
        Vec3 chosen = pick == null ? new Vec3(map.centerX, 0, map.centerZ) : pick.spot();
        if (chosen != null) GlobalSquadDropRegistry.reserve(team, chosen);
        return chosen;
    }

    /** 還沒選好落點就已經在空中（航線尾端被送下飛機）：飄得到的範圍內挑離別隊落點最遠的。 */
    @Nullable
    static Vec3 pickAirborne(AiPlayer self) {
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        if (map == null) return null;
        String team = TeamManager.get().teamKey(self.getUUID());
        List<Area> reachable = new ArrayList<>();
        for (Area a : areas(self, map)) {
            if (Math.hypot(a.spot().x - self.getX(), a.spot().z - self.getZ()) < 110) reachable.add(a);
        }
        Vec3 chosen = farthest(reachable, v -> GlobalSquadDropRegistry.nearest(team, v.x, v.z));
        if (chosen != null) GlobalSquadDropRegistry.reserve(team, chosen);
        return chosen;
    }

    /** 離所有已登記落點最遠的房區；一樣遠挑物資多的。 */
    @Nullable
    private static Vec3 farthest(List<Area> list, ToDoubleFunction<Vec3> nearest) {
        Area best = null;
        double bestScore = -1;
        for (Area a : list) {
            double score = Math.min(1.0e6, nearest.applyAsDouble(a.spot())) + a.loot() * 0.01;
            if (score > bestScore) {
                bestScore = score;
                best = a;
            }
        }
        return best == null ? null : best.spot();
    }
}
