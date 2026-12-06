package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.PgWeaponRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: C2SSetAdsPacket.java
 * 目的: 計畫書 47-06 同步玩家開鏡狀態給伺服器以套用低散布與開鏡移速懲罰。
 */
public record C2SSetAdsPacket(boolean aiming) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SSetAdsPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_set_ads"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SSetAdsPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SSetAdsPacket::encode, C2SSetAdsPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SSetAdsPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(pkt.aiming);
    }

    public static C2SSetAdsPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SSetAdsPacket(buf.readBoolean());
    }

    public static void handle(C2SSetAdsPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgWeaponRuntime.syncServerAdsWithSpeed(sender, pkt.aiming);
            }
        });
}
}
