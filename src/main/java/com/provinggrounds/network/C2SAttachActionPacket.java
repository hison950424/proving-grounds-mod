package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.PgAttachmentService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: C2SAttachActionPacket.java
 * 目的: 計畫書 47-06 配件改裝選單（Z 鍵）對五大槽位執行一鍵裝配或卸除的封包。
 */
public record C2SAttachActionPacket(int action, int slotOrdinal, int invIndex) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SAttachActionPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_attach_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SAttachActionPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SAttachActionPacket::encode, C2SAttachActionPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SAttachActionPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(pkt.action);
        buf.writeVarInt(pkt.slotOrdinal);
        buf.writeVarInt(pkt.invIndex);
    }

    public static C2SAttachActionPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SAttachActionPacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(C2SAttachActionPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgAttachmentService.handleAction(sender, pkt.action, pkt.slotOrdinal, pkt.invIndex);
            }
        });
}
}
