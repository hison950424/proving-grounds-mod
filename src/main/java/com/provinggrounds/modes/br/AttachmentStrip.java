package com.provinggrounds.modes.br;

import com.provinggrounds.compat.GunCompat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AttachmentStrip.java
 * 目的: 玩家把槍放進非自己物品欄的容器（物資箱、墓碑、一般箱子…）時，槍上的配件自動退回自己身上（放不下掉腳邊）。
 *   由 ContainerMenuMixin 在點擊前記下容器格子、點擊後比對「新出現的槍」。創造模式與 AI 不拆；有配件鎖的槍不拆。
 */
public final class AttachmentStrip {

    private AttachmentStrip() {}

    /** 點擊前：記下所有非玩家物品欄格子的內容（沒有這種格子回傳 null）。 */
    public static ItemStack[] before(AbstractContainerMenu menu, ServerPlayer p) {
        if (p.isCreative() || p.isSpectator()) return null;
        Inventory inv = p.getInventory();
        ItemStack[] out = null;
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container == inv) continue;
            if (out == null) out = new ItemStack[menu.slots.size()];
            out[i] = s.getItem().copy();
        }
        return out;
    }

    /** 點擊後：容器格子裡新出現的槍，拆下配件還給玩家。 */
    public static void after(AbstractContainerMenu menu, ServerPlayer p, ItemStack[] before) {
        if (before == null) return;
        int n = Math.min(before.length, menu.slots.size());
        List<ItemStack> returned = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ItemStack was = before[i];
            if (was == null) continue;
            ItemStack now = menu.slots.get(i).getItem();
            if (now.isEmpty() || GunCompat.classify(now) == com.provinggrounds.compat.GunClass.NONE || ItemStack.matches(was, now)) continue;
            returned.addAll(GunCompat.removeAttachments(p, now));
            menu.slots.get(i).setChanged();
        }
        if (returned.isEmpty()) return;
        for (ItemStack a : returned) {
            if (HotbarRules.active(p)) HotbarRules.insert(p, a);
            else p.getInventory().add(a);
            if (!a.isEmpty()) HotbarRules.dropAtFeet(p, a);
        }
        p.displayClientMessage(Component.literal("槍上的配件已退回身上").withStyle(net.minecraft.ChatFormatting.AQUA), true);
        menu.broadcastChanges();
        menu.sendAllDataToRemote();
    }
}
