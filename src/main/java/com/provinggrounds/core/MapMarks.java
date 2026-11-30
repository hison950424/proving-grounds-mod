package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.MapMarkSyncPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
 * 檔案: MapMarks.java
 * 目的: 地圖標點。每位玩家最多一個，標新的就取代舊的；不會隨時間消失（開新的一局、回大廳時清空）。
 *       只有自己與同隊看得到。來源：大地圖左鍵點擊，或按標點鍵（X）。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MapMarks {

    private static final Map<UUID, MapMarkSyncPacket.Mark> MARKS = new LinkedHashMap<>();
    /** 每位玩家上次收到的清單（有變化才重送；換隊、重新登入也會跟上）。 */
    private static final Map<UUID, List<MapMarkSyncPacket.Mark>> SENT = new HashMap<>();

    private MapMarks() {}

    public static void set(ServerPlayer owner, double x, double z) {
        MARKS.put(owner.getUUID(), new MapMarkSyncPacket.Mark(owner.getUUID(), owner.getGameProfile().getName(), x, z));
        sync(owner.server);
    }

    public static void clear() {
        MARKS.clear();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) sync(server);
    }

    private static void sync(MinecraftServer server) {
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            List<MapMarkSyncPacket.Mark> list = new ArrayList<>();
            for (MapMarkSyncPacket.Mark m : MARKS.values()) {
                if (TeamManager.get().isSameTeam(viewer.getUUID(), m.owner())) list.add(m);
            }
            List<MapMarkSyncPacket.Mark> before = SENT.getOrDefault(viewer.getUUID(), List.of());
            if (list.equals(before)) continue;
            SENT.put(viewer.getUUID(), list);
            PGNetwork.sendTo(viewer, new MapMarkSyncPacket(list));
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 7) return;
        if (MARKS.isEmpty() && SENT.isEmpty()) return;
        sync(event.getServer());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }
}
