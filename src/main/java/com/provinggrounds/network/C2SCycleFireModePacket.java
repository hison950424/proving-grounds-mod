package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.PgWeaponFireService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: C2SCycleFireModePacket.java
 * 目的: 計畫書 47-03 客戶端切換射擊模式（全自動／三連發／半自動）請求封包。
 */
public record C2SCycleFireModePacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SCycleFireModePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_cycle_fire_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SCycleFireModePacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SCycleFireModePacket::encode, C2SCycleFireModePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SCycleFireModePacket pkt, RegistryFriendlyByteBuf buf) {}

    public static C2SCycleFireModePacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SCycleFireModePacket();
    }

    public static void handle(C2SCycleFireModePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgWeaponFireService.tryCycleFireMode(sender);
            }
        });
}
}
