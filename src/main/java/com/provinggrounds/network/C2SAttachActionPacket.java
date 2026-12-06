package com.provinggrounds.network;

import com.provinggrounds.gun.PgAttachmentService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: C2SAttachActionPacket.java
 * 目的: 計畫書 47-06 配件改裝選單（Z 鍵）對五大槽位執行一鍵裝配或卸除的封包。
 */
public record C2SAttachActionPacket(int action, int slotOrdinal, int invIndex) {

    public static void encode(C2SAttachActionPacket pkt, FriendlyByteBuf buf) {
        buf.writeVarInt(pkt.action);
        buf.writeVarInt(pkt.slotOrdinal);
        buf.writeVarInt(pkt.invIndex);
    }

    public static C2SAttachActionPacket decode(FriendlyByteBuf buf) {
        return new C2SAttachActionPacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(C2SAttachActionPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                PgAttachmentService.handleAction(sender, pkt.action, pkt.slotOrdinal, pkt.invIndex);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
