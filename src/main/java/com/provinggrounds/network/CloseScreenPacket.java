package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: CloseScreenPacket.java　目的: 遊戲開始時，伺服器通知客戶端關掉目前開著的任何介面（選單、大地圖、背包、設定等）。 */
public record CloseScreenPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static CloseScreenPacket decode(FriendlyByteBuf buf) { return new CloseScreenPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.provinggrounds.ui.ClientScreenCloser::closeAll));
        ctx.get().setPacketHandled(true);
    }
}
