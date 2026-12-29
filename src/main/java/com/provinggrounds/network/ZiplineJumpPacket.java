package com.provinggrounds.network;

import com.provinggrounds.core.Zipline;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客戶端 → 伺服器（第 26 批）：空中再按一次跳躍，附近有滑索就請求掛上去（伺服器再驗證一次）。 */
public record ZiplineJumpPacket() {

    public void encode(FriendlyByteBuf buf) {}

    public static ZiplineJumpPacket decode(FriendlyByteBuf buf) { return new ZiplineJumpPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) Zipline.tryAttach(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
