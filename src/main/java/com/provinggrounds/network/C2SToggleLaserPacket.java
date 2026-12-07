package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.PgAttachmentService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 檔案: C2SToggleLaserPacket.java
 * 目的: 計畫書 v0.51.0 客戶端切換戰術紅外線雷射指示器（laser_sight）開關請求封包。
 */
public record C2SToggleLaserPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SToggleLaserPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_toggle_laser"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SToggleLaserPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SToggleLaserPacket::encode, C2SToggleLaserPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(C2SToggleLaserPacket pkt, RegistryFriendlyByteBuf buf) {}

    public static C2SToggleLaserPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SToggleLaserPacket();
    }

    public static void handle(C2SToggleLaserPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                PgAttachmentService.toggleLaser(sp);
            }
        });
    }
}
