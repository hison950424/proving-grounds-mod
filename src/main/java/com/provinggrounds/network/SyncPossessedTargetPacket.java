package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: SyncPossessedTargetPacket.java
 * 目的: 伺服器 → 單一觀戰者（計畫書 Y-01，絕不廣播）。被附身目標的唯讀快照：9 格快捷欄、副手、選中格、
 *       血量／護甲、槍膛與備彈，以及 AB-03 追加的瞄準／瞄準進度／換彈中。targetId = -1 代表解除附身（客戶端清空快照）。
 */
public record SyncPossessedTargetPacket(int targetId, String name, List<ItemStack> hotbar, ItemStack offhand, int selected,
                                        float health, float maxHealth, int armor, int loaded, int reserve,
                                        boolean aiming, float aimingProgress, boolean reloading) {

    public static SyncPossessedTargetPacket clear() {
        return new SyncPossessedTargetPacket(-1, "", List.of(), ItemStack.EMPTY, 0, 0, 0, 0, -1, -1, false, 0f, false);
    }

    public boolean isClear() { return targetId < 0; }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(targetId + 1);
        if (isClear()) return;
        buf.writeUtf(name, 32);
        for (int i = 0; i < 9; i++) buf.writeItem(i < hotbar.size() ? hotbar.get(i) : ItemStack.EMPTY);
        buf.writeItem(offhand);
        buf.writeByte(selected);
        buf.writeFloat(health);
        buf.writeFloat(maxHealth);
        buf.writeVarInt(armor);
        buf.writeVarInt(loaded + 1);
        buf.writeVarInt(reserve + 1);
        buf.writeBoolean(aiming); // AB-03：追加欄位，放在最後
        buf.writeFloat(aimingProgress);
        buf.writeBoolean(reloading);
    }

    public static SyncPossessedTargetPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt() - 1;
        if (id < 0) return clear();
        String name = buf.readUtf(32);
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) hotbar.add(buf.readItem());
        return new SyncPossessedTargetPacket(id, name, hotbar, buf.readItem(), buf.readByte(), buf.readFloat(), buf.readFloat(),
            buf.readVarInt(), buf.readVarInt() - 1, buf.readVarInt() - 1,
            buf.readBoolean(), buf.readFloat(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.client.PossessClientState.apply(this)));
        ctx.get().setPacketHandled(true);
    }
}
