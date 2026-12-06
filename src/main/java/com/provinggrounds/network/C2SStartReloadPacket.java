package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.PgReloadManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: C2SStartReloadPacket.java
 * 目的: 計畫書 47-05 玩家按 R 或空匣扣板機時請求伺服器啟動戰術／空倉換彈。
 */
public record C2SStartReloadPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SStartReloadPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_start_reload"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SStartReloadPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SStartReloadPacket::encode, C2SStartReloadPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SStartReloadPacket pkt, RegistryFriendlyByteBuf buf) {}

    public static C2SStartReloadPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SStartReloadPacket();
    }

    public static void handle(C2SStartReloadPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgReloadManager.startReload(sender);
            }
        });
}
}
