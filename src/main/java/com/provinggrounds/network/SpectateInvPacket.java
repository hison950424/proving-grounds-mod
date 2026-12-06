package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: SpectateInvPacket.java
 * 目的: 觀戰者查看附身目標的背包（唯讀）。
 *   客戶端 → 伺服器：空的請求（畫面開著時每 0.5 秒一次）。
 *   伺服器 → 客戶端：目標的名字、物品欄 0～40、背包欄、特殊物品欄、哪些背包格鎖住。
 *   只有旁觀模式、而且鏡頭附身在另一位存活玩家（含 AI）身上時才回覆；內容取自伺服器，客戶端不能改。
 */
public record SpectateInvPacket(String name, List<ItemStack> items, ItemStack backpack, ItemStack special, long lockedMask) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpectateInvPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "spectate_inv"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpectateInvPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpectateInvPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 物品欄格數（快捷欄 0～8、背包 9～35、防具 36～39、副手 40）。 */
    public static final int SIZE = 41;

    public static SpectateInvPacket request() {
        return new SpectateInvPacket("", List.of(), ItemStack.EMPTY, ItemStack.EMPTY, 0);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(name, 64);
        buf.writeVarInt(items.size());
        for (ItemStack s : items) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, s);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, backpack);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, special);
        buf.writeLong(lockedMask);
    }

    public static SpectateInvPacket decode(RegistryFriendlyByteBuf buf) {
        String name = buf.readUtf(64);
        int n = Math.min(buf.readVarInt(), SIZE);
        List<ItemStack> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) items.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        return new SpectateInvPacket(name, items, ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readLong());
    }

    private void handleInst(IPayloadContext ctx) {
        IPayloadContext c = ctx;
        if (c.flow().isServerbound()) {
            c.enqueueWork(() -> reply((c.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null)));
        } else {
            c.enqueueWork(() -> PgDist.runClient(
                () -> () -> com.provinggrounds.ui.SpectateInventoryScreen.apply(this)));
        }
}

    private static void reply(ServerPlayer viewer) {
        if (viewer == null || !viewer.isSpectator()) return;
        if (!(viewer.getCamera() instanceof ServerPlayer target) || target == viewer || target.isSpectator() || !target.isAlive()) return;
        List<ItemStack> items = new ArrayList<>(SIZE);
        long locked = 0;
        for (int i = 0; i < SIZE; i++) {
            items.add(target.getInventory().getItem(i).copy());
            if (i >= 9 && i <= 35 && Backpack.locked(target, i)) locked |= 1L << i;
        }
        PGNetwork.sendTo(viewer, new SpectateInvPacket(target.getGameProfile().name(), items,
            Backpack.container(target).getItem(0).copy(), SpecialSlot.get(target).copy(), locked));
    }

    public static void handle(SpectateInvPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
