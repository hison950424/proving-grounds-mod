package com.provinggrounds.network;

import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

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
public record SpectateInvPacket(String name, List<ItemStack> items, ItemStack backpack, ItemStack special, long lockedMask) {

    /** 物品欄格數（快捷欄 0～8、背包 9～35、防具 36～39、副手 40）。 */
    public static final int SIZE = 41;

    public static SpectateInvPacket request() {
        return new SpectateInvPacket("", List.of(), ItemStack.EMPTY, ItemStack.EMPTY, 0);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(name, 64);
        buf.writeVarInt(items.size());
        for (ItemStack s : items) buf.writeItem(s);
        buf.writeItem(backpack);
        buf.writeItem(special);
        buf.writeLong(lockedMask);
    }

    public static SpectateInvPacket decode(FriendlyByteBuf buf) {
        String name = buf.readUtf(64);
        int n = Math.min(buf.readVarInt(), SIZE);
        List<ItemStack> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) items.add(buf.readItem());
        return new SpectateInvPacket(name, items, buf.readItem(), buf.readItem(), buf.readLong());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context c = ctx.get();
        if (c.getDirection().getReceptionSide().isServer()) {
            c.enqueueWork(() -> reply(c.getSender()));
        } else {
            c.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.provinggrounds.ui.SpectateInventoryScreen.apply(this)));
        }
        c.setPacketHandled(true);
    }

    private static final java.util.Map<java.util.UUID, java.util.UUID> LAST = new java.util.HashMap<>();

    /** 一般旁觀者沒有附身時：依名字順序輪流附身同世界的存活玩家（含 AI，AI 不在原版旁觀選單裡）。競技對局的參賽者不可用，避免偷看敵人。 */
    private static void attachNext(ServerPlayer viewer) {
        com.provinggrounds.modes.BattleRoyaleMode br = com.provinggrounds.modes.BattleRoyaleMode.get();
        if (br.isCompetitiveActive() && br.isParticipant(viewer.getUUID())) return;
        List<ServerPlayer> list = new ArrayList<>();
        for (ServerPlayer p : viewer.serverLevel().players()) {
            if (p != viewer && !p.isSpectator() && p.isAlive()) list.add(p);
        }
        if (list.isEmpty()) return;
        list.sort(java.util.Comparator.comparing(p -> p.getGameProfile().getName()));
        java.util.UUID last = LAST.get(viewer.getUUID());
        int idx = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).getUUID().equals(last)) idx = (i + 1) % list.size();
        ServerPlayer t = list.get(idx);
        LAST.put(viewer.getUUID(), t.getUUID());
        viewer.setCamera(t);
    }

    private static void reply(ServerPlayer viewer) {
        if (viewer == null || !viewer.isSpectator()) return;
        if (viewer.getCamera() == viewer) { attachNext(viewer); return; } // 自由旁觀按背包鍵：附身下一位（含 AI）
        if (!(viewer.getCamera() instanceof ServerPlayer target) || target == viewer || target.isSpectator() || !target.isAlive()) return;
        List<ItemStack> items = new ArrayList<>(SIZE);
        long locked = 0;
        for (int i = 0; i < SIZE; i++) {
            items.add(target.getInventory().getItem(i).copy());
            if (i >= 9 && i <= 35 && Backpack.locked(target, i)) locked |= 1L << i;
        }
        PGNetwork.sendTo(viewer, new SpectateInvPacket(target.getGameProfile().getName(), items,
            Backpack.container(target).getItem(0).copy(), SpecialSlot.get(target).copy(), locked));
    }
}
