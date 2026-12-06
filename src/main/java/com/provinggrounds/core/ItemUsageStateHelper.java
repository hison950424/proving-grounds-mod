package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.PgMedkitItem;
import com.provinggrounds.item.PgThrowableItem;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SnowballItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.ItemUseAnimation;

/**
 * 檔案: ItemUsageStateHelper.java
 * 目的: 計畫書 AU-01「手持物品使用中（Active Item In-Use）」全系統統一判定器（雙端共用）：
 *   1. 醫療用品（activeHealTicks > 0）與 [護甲電池]（activeBatteryChargeTicks > 0）：單擊右鍵後即使已放開滑鼠，
 *      於讀條跑滿完成或主動二次點擊／切槍前，一律判定為使用中。
 *   2. 原生投擲物或原版：長按右鍵拔銷預備（preparing）或握持掐雷（cooking）中。
 *   3. 原生槍械 槍械：持續扣住板機開火（isShooting）或戰術／空倉換彈讀條（isReloading）中。
 *   4. 其他引導／讀條類特殊道具：飲食、舉盾或持續引導使用中。
 */
public final class ItemUsageStateHelper {

    public enum ActiveUsageKind {
        NONE,
        MEDICAL_CHANNEL,
        BATTERY_CHANNEL,
        THROWABLE_CHARGE,
        GUN_ACTION,
        OTHER_CHANNEL
    }

    private ItemUsageStateHelper() {}

    /** 是否正在進行任何手持物品動作／讀條／蓄力／換彈／射擊（AU-01 核心入口）。 */
    public static boolean isActivelyUsingItem(LivingEntity entity) {
        return detectUsage(entity) != ActiveUsageKind.NONE;
    }

    /** 傳回目前使用中之動作類型，方便狀態判定與除錯。 */
    public static ActiveUsageKind detectUsage(LivingEntity entity) {
        if (entity == null || !entity.isAlive()) return ActiveUsageKind.NONE;
        if (activeBatteryChargeTicks(entity) > 0) return ActiveUsageKind.BATTERY_CHANNEL;
        if (activeHealTicks(entity) > 0) return ActiveUsageKind.MEDICAL_CHANNEL;
        if (entity.isUsingItem()) {
            ItemStack active = entity.getUseItem();
            if (isThrowableItem(active)) return ActiveUsageKind.THROWABLE_CHARGE;
            return ActiveUsageKind.OTHER_CHANNEL;
        }
        if (com.provinggrounds.special.SpecialPreviewManager.isPinPulled(entity)) {
            return ActiveUsageKind.THROWABLE_CHARGE;
        }
        if (GunCompat.isReloading(entity) || GunCompat.isShooting(entity)) {
            return ActiveUsageKind.GUN_ACTION;
        }
        return ActiveUsageKind.NONE;
    }

    /** 醫療用品單擊讀條進行中的 tick（> 0 代表醫療讀條尚未完成或取消）。 */
    public static int activeHealTicks(LivingEntity entity) {
        if (entity == null || !entity.isUsingItem()) return 0;
        ItemStack stack = entity.getUseItem();
        if (!isMedicalItem(stack)) return 0;
        return Math.max(1, Math.max(entity.getTicksUsingItem(), entity.getUseItemRemainingTicks()));
    }

    /** [護甲電池] 三階段充能讀條進行中的 tick（> 0 代表電池充能讀條尚未完成或取消）。 */
    public static int activeBatteryChargeTicks(LivingEntity entity) {
        if (entity == null || !entity.isUsingItem()) return 0;
        ItemStack stack = entity.getUseItem();
        if (stack.isEmpty() || !(stack.getItem() instanceof ArmorBatteryItem)) return 0;
        return Math.max(1, Math.max(entity.getTicksUsingItem(), entity.getUseItemRemainingTicks()));
    }

    public static boolean isMedicalItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.getItem() instanceof ArmorBatteryItem) return false;
        return stack.is(HotbarRules.HEALING) || PgMedkitItem.isMedkit(stack);
    }

    public static boolean isThrowableItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.is(HotbarRules.THROWABLE) || stack.getItem() instanceof PgThrowableItem) return true;
        var item = stack.getItem();
        if (item instanceof SnowballItem || item instanceof EggItem || item instanceof EnderpearlItem
            || item instanceof BowItem || item instanceof CrossbowItem || item instanceof TridentItem) {
            return true;
        }
        return stack.getUseAnimation() == ItemUseAnimation.SPEAR || stack.getUseAnimation() == ItemUseAnimation.BOW;
    }

    /** 取得實體目前「正在使用／持有操作中」的物品堆疊（優先使用中物品，其次槍械動作時的主手武器）。 */
    public static ItemStack activeHandledStack(LivingEntity entity) {
        if (entity == null) return ItemStack.EMPTY;
        if (entity.isUsingItem() && !entity.getUseItem().isEmpty()) {
            return entity.getUseItem();
        }
        if (com.provinggrounds.special.SpecialPreviewManager.isPinPulled(entity) && entity instanceof Player pl) {
            return com.provinggrounds.special.SpecialSlot.get(pl);
        }
        if (GunCompat.isReloading(entity) || GunCompat.isShooting(entity)) {
            return entity.getItemInHand(InteractionHand.MAIN_HAND);
        }
        return ItemStack.EMPTY;
    }

    /** AU-03：判斷玩家透過輪盤選中的目標物品是否就是「目前正在使用的同一物品」。 */
    public static boolean isSameAsActiveItem(Player player, int targetSlot, int fromSlot) {
        if (player == null || !isActivelyUsingItem(player)) return false;
        if (fromSlot < 0 || fromSlot > 35) return false;
        ItemStack active = activeHandledStack(player);
        ItemStack chosen = player.getInventory().getItem(fromSlot);
        if (active.isEmpty() || chosen.isEmpty()) return false;
        if (!ItemStack.isSameItemSameComponents(active, chosen)) return false;
        int selected = player.getInventory().getSelectedSlot();
        return fromSlot == selected || targetSlot == selected;
    }
}
