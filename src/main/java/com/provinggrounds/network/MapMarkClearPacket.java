package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: MapMarkClearPacket.java
 * 目的: 客戶端 → 伺服器：刪除自己的地圖標點（再點一次自己的標點，或按大地圖的「清除標點」）。
 *   只能刪自己的；沒有標點時什麼都不做。
 */
public record MapMarkClearPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static MapMarkClearPacket decode(FriendlyByteBuf buf) { return new MapMarkClearPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            com.provinggrounds.core.MapMarks.remove(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
