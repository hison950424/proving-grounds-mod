package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SpecialSlotSyncPacket.java
 * 目的: 伺服器 → 客戶端。特殊物品欄的內容一變就送（原版只在物品欄畫面開著時才同步那一格）。
 */
public record SpecialSlotSyncPacket(ItemStack stack) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpecialSlotSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "special_slot_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpecialSlotSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpecialSlotSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) { ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack); }

    public static SpecialSlotSyncPacket decode(RegistryFriendlyByteBuf buf) { return new SpecialSlotSyncPacket(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)); }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.special.client.ClientSpecial.applySlot(stack)));
}

    public static void handle(SpecialSlotSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
