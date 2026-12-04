package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: DroneInputPacket.java
 * 目的: 客戶端 → 伺服器。遙控無人機時每 tick 回報視角與按鍵（位元：1 前、2 後、4 左、8 右、16 上升、32 潛行＝退出）。
 */
public record DroneInputPacket(float yaw, float pitch, int bits) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeVarInt(bits);
    }

    public static DroneInputPacket decode(FriendlyByteBuf buf) {
        return new DroneInputPacket(buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (p != null) com.provinggrounds.special.PlanGSpecials.droneInput(p, yaw, pitch, bits);
        });
        ctx.get().setPacketHandled(true);
    }
}
