package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.venue.Parkour;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: ServerStatsRequestPacket.java
 * 目的: 客戶端 → 伺服器。「查看伺服器數據」介面開啟時要求全服累計數據；伺服器回 ServerStatsPacket。
 *   同一位玩家 1 秒內只回一次；最多回傳 150 位玩家（自己一定包含）。
 */
public record ServerStatsRequestPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ServerStatsRequestPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "server_stats_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerStatsRequestPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ServerStatsRequestPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    private static final int MAX_PLAYERS = 150;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    public void encode(RegistryFriendlyByteBuf buf) {}

    public static ServerStatsRequestPacket decode(RegistryFriendlyByteBuf buf) { return new ServerStatsRequestPacket(); }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null) return;
            long now = System.currentTimeMillis();
            Long last = LAST.get(p.getUUID());
            if (last != null && now - last < 1000) return;
            LAST.put(p.getUUID(), now);
            PGNetwork.sendTo(p, new ServerStatsPacket(build(p)));
        });
}

    private static CompoundTag build(ServerPlayer viewer) {
        Map<UUID, Long> parkour = Parkour.bests(viewer.level().getServer());
        ListTag list = new ListTag();
        UUID self = viewer.getUUID();
        add(list, self, PlayerDataManager.get().getStats(self), parkour, viewer.getGameProfile().name());
        for (Map.Entry<UUID, PlayerDataManager.PlayerStats> e : PlayerDataManager.get().all().entrySet()) {
            if (list.size() >= MAX_PLAYERS) break;
            if (e.getKey().equals(self) || e.getValue().lastName.isEmpty()) continue;
            add(list, e.getKey(), e.getValue(), parkour, e.getValue().lastName);
        }
        CompoundTag out = new CompoundTag();
        out.put("players", list);
        return out;
    }

    private static void add(ListTag list, UUID id, PlayerDataManager.PlayerStats s, Map<UUID, Long> parkour, String name) {
        CompoundTag t = s.save();
        t.store("id", net.minecraft.core.UUIDUtil.CODEC, id);
        t.putString("name", name);
        t.putInt("level", s.getLevel());
        Long best = parkour.get(id);
        if (best != null) t.putLong("parkour_best", best);
        list.add(t);
    }

    public static void handle(ServerStatsRequestPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
