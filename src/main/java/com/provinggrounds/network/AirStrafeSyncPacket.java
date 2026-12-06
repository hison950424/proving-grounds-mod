package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.AirStrafePhysics;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: AirStrafeSyncPacket.java
 * 目的: 客戶端 → 伺服器同步一般跳躍滯空狀態、起跳初速與 Air Strafe / Air Brake 模式，
 *       讓伺服器端與客戶端一致掌握 stepHeight 歸零與空中速度封頂檢核。
 */
public record AirStrafeSyncPacket(boolean airJumping, float takeoffSpeed, byte mode) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<AirStrafeSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "air_strafe_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AirStrafeSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), AirStrafeSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(airJumping);
        buf.writeFloat(takeoffSpeed);
        buf.writeByte(mode);
    }

    public static AirStrafeSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new AirStrafeSyncPacket(buf.readBoolean(), buf.readFloat(), buf.readByte());
    }

    private void handleInst(IPayloadContext ctx) {
        IPayloadContext c = ctx;
        c.enqueueWork(() -> {
            ServerPlayer sp = (c.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sp == null) return;
            float clampedTakeoff = Math.max(0.0f, Math.min(1.5f, Float.isFinite(takeoffSpeed) ? takeoffSpeed : 0.0f));
            AirStrafePhysics.applySyncPacket(sp.getUUID(), airJumping, clampedTakeoff, mode);
        });
}

    public static void handle(AirStrafeSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
