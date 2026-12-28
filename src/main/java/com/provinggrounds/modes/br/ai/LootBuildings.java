package com.provinggrounds.modes.br.ai;

import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: LootBuildings.java
 * 目的: 把地圖物資點聚成「有物資潛力的建築」。AI 只拿得到建築的範圍、入口與屋內巡房點，
 *       拿不到裡面有幾個箱子、箱子在哪（箱子要進去親眼看到）。每局重建。
 */
final class LootBuildings {

    static final class Building {
        final int id;
        int minX, minY, minZ, maxX, maxY, maxZ;
        @Nullable private Vec3 entrance;
        @Nullable private List<Vec3> rooms;

        private Building(int id, BlockPos p) {
            this.id = id;
            minX = maxX = p.getX();
            minY = maxY = p.getY();
            minZ = maxZ = p.getZ();
        }

        private boolean near(BlockPos p) {
            return p.getX() >= minX - 9 && p.getX() <= maxX + 9 && p.getZ() >= minZ - 9 && p.getZ() <= maxZ + 9
                && p.getY() >= minY - 8 && p.getY() <= maxY + 8 && Math.max(maxX, p.getX()) - Math.min(minX, p.getX()) <= 40
                && Math.max(maxZ, p.getZ()) - Math.min(minZ, p.getZ()) <= 40;
        }

        private void add(BlockPos p) {
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
            maxZ = Math.max(maxZ, p.getZ());
        }

        Vec3 center() { return new Vec3((minX + maxX) / 2.0 + 0.5, minY, (minZ + maxZ) / 2.0 + 0.5); }

        boolean contains(Vec3 at) {
            return at.x >= minX - 2 && at.x <= maxX + 3 && at.z >= minZ - 2 && at.z <= maxZ + 3 && at.y >= minY - 2 && at.y <= maxY + 4;
        }

        /** 地面層的入口：離 from 最近的門或柵欄門；沒有門就用建築中央的落腳點。區塊沒載入先回傳中央。 */
        Vec3 entrance(ServerLevel level, Vec3 from) {
            if (entrance != null) return entrance;
            if (!level.isLoaded(BlockPos.containing(center()))) return center();
            Vec3 best = null;
            for (BlockPos p : BlockPos.betweenClosed(minX - 4, minY - 1, minZ - 4, maxX + 4, minY + 2, maxZ + 4)) {
                BlockState s = level.getBlockState(p);
                if (!(s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock)) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (best == null || at.distanceToSqr(from) < best.distanceToSqr(from)) best = at;
            }
            if (best == null) {
                Vec3 c = center();
                BlockPos p = AiNavigator.standPos(level, c.x, minY, c.z);
                best = p == null ? c : Vec3.atBottomCenterOf(p);
            }
            entrance = best;
            return best;
        }

        /** 屋內（頭上有遮蔽）可站的巡房點，每 5 格取一個。 */
        List<Vec3> rooms(ServerLevel level) {
            if (rooms != null) return rooms;
            if (!level.isLoaded(BlockPos.containing(center()))) return List.of();
            rooms = new ArrayList<>();
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int x = minX - 1; x <= maxX + 1; x += 5) {
                for (int z = minZ - 1; z <= maxZ + 1; z += 5) {
                    int last = Integer.MIN_VALUE;
                    for (int y = minY - 1; y <= maxY + 1 && rooms.size() < 40; y++) {
                        p.set(x, y, z);
                        if (y - last < 3 || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                            || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                            || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                            || level.canSeeSky(p)) continue;
                        rooms.add(Vec3.atBottomCenterOf(p));
                        last = y;
                    }
                }
            }
            return rooms;
        }
    }

    private static final List<Building> ALL = new ArrayList<>();
    private static long gameId = -1;

    private LootBuildings() {}

    static List<Building> all() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return List.of();
        if (gameId != AiMatch.currentGameId()) {
            gameId = AiMatch.currentGameId();
            ALL.clear();
            for (BlockPos p : map.lootPoints) {
                Building into = null;
                for (Building b : ALL) {
                    if (b.near(p)) {
                        into = b;
                        break;
                    }
                }
                if (into == null) ALL.add(new Building(ALL.size(), p));
                else into.add(p);
            }
        }
        return ALL;
    }
}
