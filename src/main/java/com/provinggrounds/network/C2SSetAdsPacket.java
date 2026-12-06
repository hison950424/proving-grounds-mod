package com.provinggrounds.network;

import com.provinggrounds.gun.PgWeaponRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: C2SSetAdsPacket.java
 * 目的: 計畫書 47-06 同步玩家開鏡狀態給伺服器以套用低散布與開鏡移速懲罰。
 */
public record C2SSetAdsPacket(boolean aiming) {

    public static void encode(C2SSetAdsPacket pkt, FriendlyByteBuf buf) {
        buf.writeBoolean(pkt.aiming);
    }

    public static C2SSetAdsPacket decode(FriendlyByteBuf buf) {
        return new C2SSetAdsPacket(buf.readBoolean());
    }

    public static void handle(C2SSetAdsPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                PgWeaponRuntime.syncServerAdsWithSpeed(sender, pkt.aiming);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
