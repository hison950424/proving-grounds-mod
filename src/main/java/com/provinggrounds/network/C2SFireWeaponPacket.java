package com.provinggrounds.network;

import com.provinggrounds.gun.PgWeaponFireService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: C2SFireWeaponPacket.java
 * 目的: 計畫書 47-03 客戶端開火請求封包（由伺服器進行 RPM 冷卻、持槍狀態與余彈量校驗後發射彈道）。
 */
public record C2SFireWeaponPacket(float yaw, float pitch, boolean ads) {

    public static void encode(C2SFireWeaponPacket pkt, FriendlyByteBuf buf) {
        buf.writeFloat(pkt.yaw);
        buf.writeFloat(pkt.pitch);
        buf.writeBoolean(pkt.ads);
    }

    public static C2SFireWeaponPacket decode(FriendlyByteBuf buf) {
        return new C2SFireWeaponPacket(buf.readFloat(), buf.readFloat(), buf.readBoolean());
    }

    public static void handle(C2SFireWeaponPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                PgWeaponFireService.tryFire(sender, pkt.yaw, pkt.pitch, pkt.ads);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
