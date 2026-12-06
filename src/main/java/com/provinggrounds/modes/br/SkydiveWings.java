package com.provinggrounds.modes.br;

import com.provinggrounds.core.PgServerCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 檔案: SkydiveWings.java
 * 目的: 跳傘用的鞘翅。跳出飛機時穿在胸甲欄，開傘、落地、淘汰、還原時移除。
 *   用原版鞘翅物品做外觀（原版只替「原版鞘翅」畫翅膀），加上：
 *     - 標籤 pg_skydive：辨識用，任何地方發現都會被清掉，不會殘留
 *     - 綁定詛咒：生存／冒險模式無法從裝備欄取下
 *     - 可以正常滑翔：跳出飛機時伺服器直接讓玩家進入原版鞘翅滑翔；開傘時就把它拿掉，不能再回到滑翔
 *     - 不可破壞：不會因為耐久真的壞掉
 */
public final class SkydiveWings {

    public static final String TAG = "pg_skydive";

    private SkydiveWings() {}

    public static ItemStack create(HolderLookup.Provider registries) {
        ItemStack s = new ItemStack(Items.ELYTRA);
        s.enchant(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BINDING_CURSE), 1);
        com.provinggrounds.data.helper.PgItemDataHelper.setBoolean(s, TAG, true);
        com.provinggrounds.data.helper.PgItemDataHelper.setBoolean(s, "Unbreakable", true);
        com.provinggrounds.data.helper.PgItemDataHelper.setInt(s, "HideFlags", 127);
        com.provinggrounds.data.helper.PgItemDataHelper.setCustomName(s, Component.literal("跳傘鞘翅").withStyle(ChatFormatting.AQUA));
        return s;
    }

    public static boolean isWings(ItemStack s) {
        return !s.isEmpty() && com.provinggrounds.data.helper.PgItemDataHelper.getBoolean(s, TAG);
    }

    /** 暫存胸甲的玩家資料標籤（計畫書 6 E10～E12 重新跳傘：身上穿著護甲時）。 */
    private static final String SAVED_CHEST = "pg_skydive_saved_chest";

    /** 穿上翼裝。胸甲欄原本有東西（例如重新跳傘時穿著的護甲）就先暫存，拿掉翼裝時自動穿回去。 */
    public static void equip(ServerPlayer p) {
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.isEmpty() && !isWings(chest)) {
            ItemStack moved = chest.copy();
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            CompoundTag data = p.getPersistentData();
            if (data.contains(SAVED_CHEST)) { // 已經有暫存的（不應該發生）：舊的放回背包
                ItemStack old = PgServerCompat.loadStack(p.registryAccess(), data.getCompoundOrEmpty(SAVED_CHEST));
                if (!p.getInventory().add(old) && !old.isEmpty()) PgServerCompat.dropItem(p, old, false);
            }
            data.put(SAVED_CHEST, PgServerCompat.saveStack(p.registryAccess(), moved));
        }
        p.setItemSlot(EquipmentSlot.CHEST, create(p.registryAccess()));
    }

    /** 把暫存的胸甲穿回去（胸甲欄有東西就放背包，放不下掉在腳邊）。 */
    private static void restoreChest(ServerPlayer p) {
        CompoundTag data = p.getPersistentData();
        if (!data.contains(SAVED_CHEST)) return;
        ItemStack saved = PgServerCompat.loadStack(p.registryAccess(), data.getCompoundOrEmpty(SAVED_CHEST));
        data.remove(SAVED_CHEST);
        if (saved.isEmpty()) return;
        if (p.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) p.setItemSlot(EquipmentSlot.CHEST, saved);
        else if (!p.getInventory().add(saved) && !saved.isEmpty()) PgServerCompat.dropItem(p, saved, false);
    }

    /** 移除身上（含背包、游標）所有翼裝。 */
    public static void removeAll(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isWings(inv.getItem(i))) inv.setItem(i, ItemStack.EMPTY);
        }
        if (isWings(p.containerMenu.getCarried())) p.containerMenu.setCarried(ItemStack.EMPTY);
        restoreChest(p);
    }
}
