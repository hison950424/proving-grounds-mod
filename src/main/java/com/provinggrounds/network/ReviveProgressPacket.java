package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ReviveProgressPacket.java
 * 目的: 伺服器 → 客戶端。非大逃殺模式的扶起讀條（計畫書 V-04）：用和大逃殺同一個讀條畫法。
 *       kind 沿用 ClientBRState：0 清除、1 正在扶隊友、2 隊友正在扶你；progress 0～1。
 */
public record ReviveProgressPacket(byte kind, float progress) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeFloat(progress);
    }

    public static ReviveProgressPacket decode(FriendlyByteBuf buf) {
        return new ReviveProgressPacket(buf.readByte(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.client.ClientReviveState.set(kind, progress)));
        ctx.get().setPacketHandled(true);
    }
}
