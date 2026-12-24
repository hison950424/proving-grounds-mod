package com.provinggrounds.network;

import com.provinggrounds.core.AirStrafePhysics;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: AirStrafeSyncPacket.java
 * 目的: 客戶端 → 伺服器同步一般跳躍滯空狀態、起跳初速與 Air Strafe / Air Brake 模式，
 *       讓伺服器端與客戶端一致掌握 stepHeight 歸零與空中速度封頂檢核。
 */
public record AirStrafeSyncPacket(boolean airJumping, float takeoffSpeed, byte mode) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(airJumping);
        buf.writeFloat(takeoffSpeed);
        buf.writeByte(mode);
    }

    public static AirStrafeSyncPacket decode(FriendlyByteBuf buf) {
        return new AirStrafeSyncPacket(buf.readBoolean(), buf.readFloat(), buf.readByte());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context c = ctx.get();
        c.enqueueWork(() -> {
            ServerPlayer sp = c.getSender();
            if (sp == null) return;
            float clampedTakeoff = Math.max(0.0f, Math.min(1.5f, Float.isFinite(takeoffSpeed) ? takeoffSpeed : 0.0f));
            AirStrafePhysics.applySyncPacket(sp.getUUID(), airJumping, clampedTakeoff, mode);
        });
        c.setPacketHandled(true);
    }
}
