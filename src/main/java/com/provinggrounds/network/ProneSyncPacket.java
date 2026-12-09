package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientProneData;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: ProneSyncPacket.java
 * 目的: 伺服器 → 客戶端。目前正在趴著的玩家名單（有變動時廣播、登入時送一次），
 *       客戶端據此替這些玩家套用趴下姿勢並放慢趴下／站起的動畫；diving 是其中正在戰術飛撲滯空的人（第三人稱飛撲姿勢）。
 */
public record ProneSyncPacket(List<UUID> prone, List<UUID> diving) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ProneSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "prone_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ProneSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ProneSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        writeIds(buf, prone);
        writeIds(buf, diving);
    }

    private static void writeIds(RegistryFriendlyByteBuf buf, List<UUID> ids) {
        buf.writeVarInt(ids.size());
        for (UUID id : ids) buf.writeUUID(id);
    }

    public static ProneSyncPacket decode(RegistryFriendlyByteBuf buf) {
        List<UUID> prone = readIds(buf);
        return new ProneSyncPacket(prone, readIds(buf));
    }

    private static List<UUID> readIds(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 1000);
        List<UUID> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(buf.readUUID());
        return list;
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientProneData.set(prone, diving));
}

    public static void handle(ProneSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
