package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.PendingWheelSwitchManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: PendingWheelSwitchSyncPacket.java
 * 目的: 伺服器 → 客戶端（計畫書 AU-02 ～ AU-04）：
 *   同步目前等待切換中的物品輪盤目標（供客戶端在快捷欄上方渲染「使用後切換：[物品名稱]」角標及立即淡出）。
 */
public record PendingWheelSwitchSyncPacket(boolean active, int targetSlot, int fromSlot, ItemStack previewStack) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PendingWheelSwitchSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pending_wheel_switch_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PendingWheelSwitchSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), PendingWheelSwitchSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeVarInt(targetSlot);
        buf.writeVarInt(fromSlot);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, previewStack == null ? ItemStack.EMPTY : previewStack);
    }

    public static PendingWheelSwitchSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new PendingWheelSwitchSyncPacket(
            buf.readBoolean(),
            buf.readVarInt(),
            buf.readVarInt(),
            ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)
        );
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () ->
            PendingWheelSwitchManager.applyClientSync(active, targetSlot, fromSlot, previewStack)));
}

    public static void handle(PendingWheelSwitchSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
