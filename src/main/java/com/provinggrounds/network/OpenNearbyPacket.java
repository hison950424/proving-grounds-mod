package com.provinggrounds.network;

import com.provinggrounds.events.NearbyOpen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: OpenNearbyPacket.java　目的: 大逃殺中按背包鍵：客戶端先請伺服器看附近有沒有物資箱或墓碑，有就直接開（計劃書 34 階段 2），沒有伺服器回 OpenInventoryPacket。 */
public record OpenNearbyPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static OpenNearbyPacket decode(FriendlyByteBuf buf) { return new OpenNearbyPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            if (!NearbyOpen.tryOpen(p)) PGNetwork.sendTo(p, new OpenInventoryPacket());
        });
        ctx.get().setPacketHandled(true);
    }
}
