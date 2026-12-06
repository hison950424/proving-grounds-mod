package com.provinggrounds.network;

import com.provinggrounds.gun.PgReloadManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: C2SStartReloadPacket.java
 * 目的: 計畫書 47-05 玩家按 R 或空匣扣板機時請求伺服器啟動戰術／空倉換彈。
 */
public record C2SStartReloadPacket() {

    public static void encode(C2SStartReloadPacket pkt, FriendlyByteBuf buf) {}

    public static C2SStartReloadPacket decode(FriendlyByteBuf buf) {
        return new C2SStartReloadPacket();
    }

    public static void handle(C2SStartReloadPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                PgReloadManager.startReload(sender);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
