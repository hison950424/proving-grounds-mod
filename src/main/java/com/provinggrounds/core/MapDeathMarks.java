package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.network.MapDeathMarkSyncPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: MapDeathMarks.java
 * 目的: 大逃殺同隊隊友死亡位置標記（計畫書 V-06）。陣亡時由 BattleRoyaleMode 登記；每秒同步一次，
 *       只送給陣亡者的同隊成員（敵隊嚴格收不到）。移除時機：該隊友被祭壇復活、墓碑（戰利品箱）消失、
 *       對局開始／結束。AI 隊友一樣登記（AI 是 ServerPlayer，同一套流程）。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MapDeathMarks {

    private record Entry(MapDeathMarkSyncPacket.Mark mark, long tick) {}

    private static final Map<UUID, Entry> DEATHS = new LinkedHashMap<>();
    private static final Map<UUID, List<MapDeathMarkSyncPacket.Mark>> SENT = new HashMap<>();
    /** 登記後多久之內不檢查墓碑（墓碑生成的位置可能偏移）。 */
    private static final long GRACE_TICKS = 40;
    private static final double TOMBSTONE_RANGE = 6.0;

    private MapDeathMarks() {}

    public static void add(UUID id, String name, Vec3 pos, long tick) {
        DEATHS.put(id, new Entry(new MapDeathMarkSyncPacket.Mark(id, name, pos.x, pos.z), tick));
    }

    public static void remove(UUID id) {
        if (DEATHS.remove(id) != null) syncNow();
    }

    public static void clear() {
        DEATHS.clear();
        syncNow();
    }

    private static void syncNow() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) sync(server);
    }

    private static void sync(MinecraftServer server) {
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            List<MapDeathMarkSyncPacket.Mark> list = new ArrayList<>();
            for (Entry e : DEATHS.values()) {
                if (TeamManager.get().isSameTeam(viewer.getUUID(), e.mark().owner())) list.add(e.mark());
            }
            List<MapDeathMarkSyncPacket.Mark> before = SENT.getOrDefault(viewer.getUUID(), List.of());
            if (list.equals(before)) continue;
            SENT.put(viewer.getUUID(), list);
            PGNetwork.sendTo(viewer, new MapDeathMarkSyncPacket(list));
        }
    }

    /** 墓碑沒了（被搜空或被清掉）就移除標記。 */
    private static void dropVanished(MinecraftServer server, long now) {
        if (DEATHS.isEmpty()) return;
        ServerLevel level = server.overworld();
        List<BlockPos> stones = Tombstones.positions(level);
        DEATHS.values().removeIf(e -> {
            if (now - e.tick() < GRACE_TICKS) return false;
            for (BlockPos p : stones) {
                double dx = p.getX() + 0.5 - e.mark().x(), dz = p.getZ() + 0.5 - e.mark().z();
                if (dx * dx + dz * dz <= TOMBSTONE_RANGE * TOMBSTONE_RANGE) return false;
            }
            return true;
        });
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 11) return;
        if (DEATHS.isEmpty() && SENT.isEmpty()) return;
        dropVanished(event.getServer(), event.getServer().getTickCount());
        sync(event.getServer());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }
}
