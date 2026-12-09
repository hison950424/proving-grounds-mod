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
 * 檔案: C2SStartUnloadPacket.java
 * 目的: 玩家長按換彈鍵時請求伺服器退彈（彈匣與膛內子彈退回背包）。
 */
public record C2SStartUnloadPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SStartUnloadPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_start_unload"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SStartUnloadPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SStartUnloadPacket::encode, C2SStartUnloadPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SStartUnloadPacket pkt, RegistryFriendlyByteBuf buf) {}

    public static C2SStartUnloadPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SStartUnloadPacket();
    }

    public static void handle(C2SStartUnloadPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgReloadManager.startUnload(sender);
            }
        });
}
}
