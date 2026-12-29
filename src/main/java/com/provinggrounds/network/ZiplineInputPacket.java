package com.provinggrounds.network;

import com.provinggrounds.core.Zipline;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客戶端 → 伺服器（第 26 批）：騎乘中的按鍵。action 0＝放手（跳或蹲）、1＝反向（S）。 */
public record ZiplineInputPacket(int action) {

    public void encode(FriendlyByteBuf buf) { buf.writeByte(action); }

    public static ZiplineInputPacket decode(FriendlyByteBuf buf) { return new ZiplineInputPacket(buf.readByte()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) Zipline.onInput(p, action);
        });
        ctx.get().setPacketHandled(true);
    }
}
