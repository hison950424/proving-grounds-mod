package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: PingSyncPacket.java
 * 目的: 標點（使用者回饋）。伺服器 → 客戶端：自己或隊友的新標點（同一個人的新標點會取代舊的）。畫面由 ui/ClientPing 處理。
 */
public record PingSyncPacket(UUID owner, String name, double x, double y, double z) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PingSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "ping_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PingSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), PingSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeUUID(owner);
        buf.writeUtf(name, 32);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static PingSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new PingSyncPacket(buf.readUUID(), buf.readUtf(32), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> com.provinggrounds.ui.ClientPing.receive(this)));
}

    public static void handle(PingSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
