package com.provinggrounds.modes.br;

import com.provinggrounds.compat.GunCompat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 檔案: AttachmentClick.java
 * 目的: 在背包／創造物品欄／箱子畫面直接點選裝配槍械配件（支援左鍵／右鍵、雙向點擊、創造模式與生存模式）：
 *   1. 游標拿配件點槍槽 -> 裝上配件（換下的舊配件留在游標上或放進背包）。
 *   2. 游標拿槍點配件槽 -> 將該格配件裝進游標槍械（換下的舊配件留在原格或放進背包）。
 */
public final class AttachmentClick {

    private AttachmentClick() {}

    /** 回傳 true = 已處理（呼叫端取消原版點擊）。 */
    public static boolean handle(AbstractContainerMenu menu, int slotId, int button, Player player) {
        if ((button != 0 && button != 1) || slotId < 0 || slotId >= menu.slots.size()) return false;
        ItemStack carried = menu.getCarried();
        Slot slot = menu.slots.get(slotId);
        ItemStack slotItem = slot.getItem();
        if (carried.isEmpty() || slotItem.isEmpty() || !slot.mayPickup(player)) return false;

        boolean carriedIsAtt = GunCompat.isAttachment(carried) && GunCompat.canAttach(slotItem, carried);
        boolean carriedIsGun = !carriedIsAtt && GunCompat.isAttachment(slotItem) && GunCompat.canAttach(carried, slotItem);
        if (!carriedIsAtt && !carriedIsGun) return false;

        if (!(player instanceof ServerPlayer sp)) {
            // 客戶端預測執行（並在創造模式「物品欄」分頁同步經由 broadcastChanges 送 ServerboundSetCreativeModeSlotPacket 到伺服器）
            if (carriedIsAtt) {
                ItemStack old = GunCompat.installAttachment(player, slotItem, carried);
                if (old == null) return true;
                carried.shrink(1);
                if (!old.isEmpty()) {
                    if (carried.isEmpty()) menu.setCarried(old);
                    else player.getInventory().add(old);
                }
            } else {
                ItemStack old = GunCompat.installAttachment(player, carried, slotItem);
                if (old == null) return true;
                slotItem.shrink(1);
                if (!old.isEmpty()) {
                    if (slotItem.isEmpty()) slot.set(old);
                    else player.getInventory().add(old);
                }
            }
            slot.setChanged();
            menu.broadcastChanges();
            return true;
        }

        if (carriedIsAtt) {
            ItemStack old = GunCompat.installAttachment(sp, slotItem, carried);
            if (old == null) {
                sp.sendOverlayMessage(Component.literal("這把槍現在不能改裝").withStyle(net.minecraft.ChatFormatting.RED));
                menu.sendAllDataToRemote();
                return true;
            }
            carried.shrink(1);
            if (!old.isEmpty()) {
                if (carried.isEmpty()) menu.setCarried(old);
                else if (!sp.getInventory().add(old)) HotbarRules.dropAtFeet(sp, old);
            }
        } else {
            ItemStack old = GunCompat.installAttachment(sp, carried, slotItem);
            if (old == null) {
                sp.sendOverlayMessage(Component.literal("這把槍現在不能改裝").withStyle(net.minecraft.ChatFormatting.RED));
                menu.sendAllDataToRemote();
                return true;
            }
            slotItem.shrink(1);
            if (!old.isEmpty()) {
                if (slotItem.isEmpty()) slot.set(old);
                else if (!sp.getInventory().add(old)) HotbarRules.dropAtFeet(sp, old);
            }
        }
        slot.setChanged();
        sp.level().playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.6f, 1.4f);
        menu.broadcastChanges();
        menu.sendAllDataToRemote();
        return true;
    }
}
