package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: SizeSyncPacket.java
 * 目的: 伺服器 → 客戶端。目前體型被放大／縮小的玩家（含 AI）與倍率；不在清單裡的就是正常大小。
 */
public record SizeSyncPacket(Map<UUID, Float> scales) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SizeSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "size_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SizeSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SizeSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(scales.size());
        scales.forEach((id, f) -> {
            buf.writeUUID(id);
            buf.writeFloat(f);
        });
    }

    public static SizeSyncPacket decode(RegistryFriendlyByteBuf buf) {
        int n = buf.readVarInt();
        Map<UUID, Float> map = new HashMap<>();
        for (int i = 0; i < n; i++) {
            UUID id = buf.readUUID();
            map.put(id, buf.readFloat());
        }
        return new SizeSyncPacket(map);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.special.client.ClientPlan15.applySizes(this)));
}

    public static void handle(SizeSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
