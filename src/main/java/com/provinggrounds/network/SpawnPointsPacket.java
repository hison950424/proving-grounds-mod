package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: SpawnPointsPacket.java
 * 目的: 伺服器 → 客戶端。顯示／隱藏箱子生成點（計畫書 B9），只送給切換的那位管理員；點位變動時重送。
 */
public record SpawnPointsPacket(boolean show, List<BlockPos> points) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpawnPointsPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "spawn_points"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpawnPointsPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpawnPointsPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(show);
        buf.writeVarInt(points.size());
        for (BlockPos p : points) buf.writeBlockPos(p);
    }

    public static SpawnPointsPacket decode(RegistryFriendlyByteBuf buf) {
        boolean show = buf.readBoolean();
        int n = buf.readVarInt();
        List<BlockPos> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(buf.readBlockPos());
        return new SpawnPointsPacket(show, list);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.SpawnPointRenderer.set(show, points)));
}

    public static void handle(SpawnPointsPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
