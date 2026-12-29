package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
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
 *       只有自己與同隊看得到。來源：大地圖左鍵點擊，或按標點鍵（X）。標點上顯示擁有者的隊內編號。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MapMarks {

    private static final Map<UUID, MapMarkSyncPacket.Mark> MARKS = new LinkedHashMap<>();
    /** 每位玩家上次收到的清單（有變化才重送；換隊、重新登入也會跟上）。 */
    private static final Map<UUID, List<MapMarkSyncPacket.Mark>> SENT = new HashMap<>();

    private MapMarks() {}

    public static void set(ServerPlayer owner, double x, double z) {
        MARKS.put(owner.getUUID(), new MapMarkSyncPacket.Mark(owner.getUUID(), owner.getGameProfile().getName(), x, z, 0)); // 編號送出時才算
        sync(owner.server);
    }

    /** 刪除這位玩家自己的標點（沒有就不做事）。 */
    public static void remove(ServerPlayer owner) {
        if (MARKS.remove(owner.getUUID()) != null) sync(owner.server);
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
                if (TeamManager.get().isSameTeam(viewer.getUUID(), m.owner())) {
                    list.add(new MapMarkSyncPacket.Mark(m.owner(), m.name(), m.x(), m.z(), teamNumber(server, m.owner())));
                }
            }
            List<MapMarkSyncPacket.Mark> before = SENT.getOrDefault(viewer.getUUID(), List.of());
            if (list.equals(before)) continue;
            SENT.put(viewer.getUUID(), list);
            PGNetwork.sendTo(viewer, new MapMarkSyncPacket(list));
        }
    }

    /**
     * 隊內編號（1 起）。對局中依參賽順序排，整局固定（隊友淘汰、掉線也不會遞補）；
     * 不在對局裡時依線上同隊玩家的名字順序。孤狼是 1。
     */
    private static int teamNumber(MinecraftServer server, UUID id) {
        var arena = com.provinggrounds.modes.arena.ArenaManager.current(); // 團隊模式：照這一邊的參賽順序（與隊友列同一個編號）
        if (arena != null && arena.isParticipant(id)) return Math.max(1, arena.sideIndex(id));
        int inMatch = BattleRoyaleMode.get().teamNumber(id);
        if (inMatch > 0) return inMatch;
        List<ServerPlayer> mates = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (TeamManager.get().isSameTeam(p.getUUID(), id)) mates.add(p);
        }
        mates.sort(java.util.Comparator.comparing(p -> p.getGameProfile().getName()));
        for (int i = 0; i < mates.size(); i++) {
            if (mates.get(i).getUUID().equals(id)) return i + 1;
        }
        return 1;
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
