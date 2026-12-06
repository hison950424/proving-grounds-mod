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
 * 檔案: BackpackSyncPacket.java
 * 目的: 伺服器 → 客戶端。玩家的背包欄內容一變就送（B3）。
 *   原版只在「物品欄畫面」是目前開著的畫面時才同步背包欄那一格；開著箱子時從箱子 Shift 拿到背包，
 *   客戶端不知道容量變了，鎖格遮罩要關掉畫面再打開才會更新。這個封包讓它立刻更新。
 */
public record BackpackSyncPacket(ItemStack stack) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BackpackSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "backpack_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BackpackSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), BackpackSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
    }

    public static BackpackSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new BackpackSyncPacket(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.ClientBackpackSync.apply(stack)));
}

    public static void handle(BackpackSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
