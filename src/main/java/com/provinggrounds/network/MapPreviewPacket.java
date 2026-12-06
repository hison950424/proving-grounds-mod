package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.data.MapImageStore;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: MapPreviewPacket.java
 * 目的: 客戶端 → 伺服器。任何玩家在大地圖預覽裡換看另一張大逃殺地圖：伺服器回傳那張地圖的清單資料、
 *       俯視圖、區域名稱與祭壇（只傳給自己，不改大廳選定的地圖）。
 *       對局中還活著的參賽者不能換（會蓋掉自己小地圖的底圖）。
 */
public record MapPreviewPacket(int mapId) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MapPreviewPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "map_preview"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MapPreviewPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MapPreviewPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 每位玩家最短 0.5 秒換一次（俯視圖資料不小，避免連點洗版）。 */
    private static final long COOLDOWN_MS = 500;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(mapId);
    }

    public static MapPreviewPacket decode(RegistryFriendlyByteBuf buf) {
        return new MapPreviewPacket(buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null) return;
            BattleRoyaleMode br = BattleRoyaleMode.get();
            if (br.isInPlay() && br.isAliveParticipant(p.getUUID())) return;
            long now = System.currentTimeMillis();
            Long last = LAST.get(p.getUUID());
            if (last != null && now - last < COOLDOWN_MS) return;
            MapRegistry.BRMap map = MapRegistry.get(p.level().getServer()).getMap(mapId);
            if (map == null) return;
            LAST.put(p.getUUID(), now);
            PGNetwork.sendTo(p, MenuRequestPacket.build(p));
            MapImageStore.MapImage img = MapImageStore.get(p.level().getServer(), map.id);
            if (img != null) MapImagePacket.sendTo(p, img);
            else PGNetwork.sendTo(p, new MapImagePacket(map.id, 0, 0, 0, 0, 1, 0, 1, new byte[0]));
            MapLabelsPacket.sendTo(p, map);
        });
}

    public static void handle(MapPreviewPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
