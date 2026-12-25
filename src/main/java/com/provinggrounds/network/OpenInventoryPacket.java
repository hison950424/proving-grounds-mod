package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: OpenInventoryPacket.java　目的: 附近沒有可開的箱子時，伺服器通知客戶端照常開物品欄（計劃書 34 階段 2）。 */
public record OpenInventoryPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static OpenInventoryPacket decode(FriendlyByteBuf buf) { return new OpenInventoryPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.provinggrounds.ui.ClientNearbyOpen::openInventory));
        ctx.get().setPacketHandled(true);
    }
}
