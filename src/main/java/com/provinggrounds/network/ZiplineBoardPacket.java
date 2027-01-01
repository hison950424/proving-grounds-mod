package com.provinggrounds.network;

import com.provinggrounds.core.Zipline;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客戶端 → 伺服器：站在滑索固定架下按互動鍵，請求上索（伺服器再驗證位置與狀態一次）。 */
public record ZiplineBoardPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static ZiplineBoardPacket decode(FriendlyByteBuf buf) { return new ZiplineBoardPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) Zipline.tryBoard(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
