package com.provinggrounds.network;

import com.provinggrounds.gun.PgWeaponFireService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: C2SCycleFireModePacket.java
 * 目的: 計畫書 47-03 客戶端切換射擊模式（全自動／三連發／半自動）請求封包。
 */
public record C2SCycleFireModePacket() {

    public static void encode(C2SCycleFireModePacket pkt, FriendlyByteBuf buf) {}

    public static C2SCycleFireModePacket decode(FriendlyByteBuf buf) {
        return new C2SCycleFireModePacket();
    }

    public static void handle(C2SCycleFireModePacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                PgWeaponFireService.tryCycleFireMode(sender);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
