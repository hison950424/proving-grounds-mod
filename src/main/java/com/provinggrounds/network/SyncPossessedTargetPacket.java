package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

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
                                        boolean aiming, float aimingProgress, boolean reloading) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SyncPossessedTargetPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "sync_possessed_target"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SyncPossessedTargetPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SyncPossessedTargetPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static SyncPossessedTargetPacket clear() {
        return new SyncPossessedTargetPacket(-1, "", List.of(), ItemStack.EMPTY, 0, 0, 0, 0, -1, -1, false, 0f, false);
    }

    public boolean isClear() { return targetId < 0; }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(targetId + 1);
        if (isClear()) return;
        buf.writeUtf(name, 32);
        for (int i = 0; i < 9; i++) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, i < hotbar.size() ? hotbar.get(i) : ItemStack.EMPTY);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, offhand);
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

    public static SyncPossessedTargetPacket decode(RegistryFriendlyByteBuf buf) {
        int id = buf.readVarInt() - 1;
        if (id < 0) return clear();
        String name = buf.readUtf(32);
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) hotbar.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        return new SyncPossessedTargetPacket(id, name, hotbar, ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readByte(), buf.readFloat(), buf.readFloat(),
            buf.readVarInt(), buf.readVarInt() - 1, buf.readVarInt() - 1,
            buf.readBoolean(), buf.readFloat(), buf.readBoolean());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.client.PossessClientState.apply(this)));
}

    public static void handle(SyncPossessedTargetPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
