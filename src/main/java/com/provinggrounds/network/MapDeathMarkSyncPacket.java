package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: MapDeathMarkSyncPacket.java
 * 目的: 伺服器 → 客戶端（計畫書 V-06）。自己看得到的同隊隊友死亡位置（整份清單取代舊的）。
 *       只會送給陣亡者的同隊成員（含已陣亡觀戰中的隊友），敵隊收不到。
 */
public record MapDeathMarkSyncPacket(List<Mark> marks) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MapDeathMarkSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "map_death_mark_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MapDeathMarkSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MapDeathMarkSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public record Mark(UUID owner, String name, double x, double z) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(marks.size());
        for (Mark m : marks) {
            buf.writeUUID(m.owner());
            buf.writeUtf(m.name(), 32);
            buf.writeDouble(m.x());
            buf.writeDouble(m.z());
        }
    }

    public static MapDeathMarkSyncPacket decode(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 200);
        List<Mark> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Mark(buf.readUUID(), buf.readUtf(32), buf.readDouble(), buf.readDouble()));
        return new MapDeathMarkSyncPacket(list);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> com.provinggrounds.ui.ClientPing.receiveDeaths(marks)));
}

    public static void handle(MapDeathMarkSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
