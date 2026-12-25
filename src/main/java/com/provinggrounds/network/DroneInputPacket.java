package com.provinggrounds.network;

import com.provinggrounds.special.ReconSpecials;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: DroneInputPacket.java
 * 目的: 客戶端 → 伺服器。遙控無人機時每 tick 回報視角與按鍵（bits 見 ReconSpecials.FORWARD 等位元）。
 */
public record DroneInputPacket(float yaw, float pitch, int bits) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeByte(bits);
    }

    public static DroneInputPacket decode(FriendlyByteBuf buf) {
        return new DroneInputPacket(buf.readFloat(), buf.readFloat(), buf.readByte());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) ReconSpecials.droneInput(p, yaw, pitch, bits);
        });
        ctx.get().setPacketHandled(true);
    }
}
