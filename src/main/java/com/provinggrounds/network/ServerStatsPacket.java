package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ServerStatsPacket.java
 * 目的: 伺服器 → 客戶端。全服累計數據（players 清單：每人一份 PlayerStats 的存檔格式，加上 id、level、parkour_best）。
 */
public record ServerStatsPacket(CompoundTag data) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ServerStatsPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "server_stats"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerStatsPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ServerStatsPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) { buf.writeNbt(data); }

    public static ServerStatsPacket decode(RegistryFriendlyByteBuf buf) {
        net.minecraft.nbt.Tag raw = buf.readNbt(net.minecraft.nbt.NbtAccounter.unlimitedHeap());
        CompoundTag t = raw instanceof CompoundTag ct ? ct : null;
        return new ServerStatsPacket(t == null ? new CompoundTag() : t);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.ServerStatsScreen.receive(data)));
}

    public static void handle(ServerStatsPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
