package com.provinggrounds.network;

import com.provinggrounds.core.PendingWheelSwitchManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: PendingWheelSwitchSyncPacket.java
 * 目的: 伺服器 → 客戶端（計畫書 AU-02 ～ AU-04）：
 *   同步目前等待切換中的物品輪盤目標（供客戶端在快捷欄上方渲染「使用後切換：[物品名稱]」角標及立即淡出）。
 */
public record PendingWheelSwitchSyncPacket(boolean active, int targetSlot, int fromSlot, ItemStack previewStack) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeVarInt(targetSlot);
        buf.writeVarInt(fromSlot);
        buf.writeItem(previewStack == null ? ItemStack.EMPTY : previewStack);
    }

    public static PendingWheelSwitchSyncPacket decode(FriendlyByteBuf buf) {
        return new PendingWheelSwitchSyncPacket(
            buf.readBoolean(),
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readItem()
        );
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
            PendingWheelSwitchManager.applyClientSync(active, targetSlot, fromSlot, previewStack)));
        ctx.get().setPacketHandled(true);
    }
}
