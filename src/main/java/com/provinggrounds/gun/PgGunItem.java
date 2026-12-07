package com.provinggrounds.gun;

import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 檔案: PgGunItem.java
 * 目的: 計畫書 v0.51.0 原生純彈藥系統槍械物品（格洛克 17 glock_17 示範）：
 *   1. 徹底廢除耐久度／耐久條（永不損壞，僅顯示彈匣與備彈資訊）。
 *   2. 覆寫 shouldCauseReequipAnimation：同槽位同槍械更新彈藥數／換彈進度時禁止觸發重舉動畫，
 *      徹底修復「開槍一直抬槍」抽搐問題。
 */
public class PgGunItem extends Item {

    public PgGunItem(Properties props) {
        super(props.stacksTo(1));
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, @Nullable EquipmentSlot slot) {
        if (!level.isClientSide() && PgDataComponents.GUN_STATE.isBound()
                && !stack.has(PgDataComponents.GUN_STATE.get())) {
            WeaponDefinition def = GunDefinitionRegistry.getWeapon("glock_17");
            int mag = def != null ? def.magazineSize() : 17;
            String mode = def != null ? def.defaultFireMode().code : "SEMI";
            stack.set(PgDataComponents.GUN_STATE.get(),
                new PgDataComponents.GunState("glock_17", mag, mode, 0, 0, false, Map.of(), true));
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        String id = GunDataHelper.getGunId(stack);
        if (id != null) {
            return Component.translatable("item.provinggrounds.gun." + id);
        }
        return super.getName(stack);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return false;
    }

    @Override
    public boolean isDamaged(ItemStack stack) {
        return false;
    }

    @Override
    public int getMaxDamage(ItemStack stack) {
        return 0;
    }

    @Override
    public boolean isDamageable(ItemStack stack) {
        return false;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return shouldCauseReequip(
            slotChanged,
            oldStack.getItem() == newStack.getItem(),
            GunDataHelper.getGunId(oldStack),
            GunDataHelper.getGunId(newStack)
        );
    }

    /** 純邏輯判定是否需要觸發切槍動畫（開火／換彈更新同槍同槽位元件一律回傳 false，禁止抽搐重舉）。 */
    public static boolean shouldCauseReequip(boolean slotChanged, boolean sameItem,
                                             @javax.annotation.Nullable String oldGunId,
                                             @javax.annotation.Nullable String newGunId) {
        if (slotChanged || !sameItem) return true;
        return !Objects.equals(oldGunId, newGunId);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(stack);
        if (def == null) {
            String rawId = GunDataHelper.getGunId(stack);
            tooltip.accept(Component.literal(rawId == null ? "未設定武器資料" : "未載入武器定義: " + rawId)
                .withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        WeaponDefinition.EffectiveStats eff = GunDataHelper.getEffectiveStats(stack);
        int maxMag = eff != null ? eff.magazineSize() : def.magazineSize();
        int ammo = GunDataHelper.getAmmoCount(stack);
        FireMode mode = GunDataHelper.getFireMode(stack);

        tooltip.accept(Component.literal(String.format("%s｜彈藥: %s", def.category().zhLabel, def.ammoType().zhLabel))
            .withStyle(ChatFormatting.AQUA));
        String dmgLabel = def.pelletCount() > 1
            ? String.format("傷害: %.1f x %d (爆頭 %.2fx)｜射速: %d RPM", def.baseDamage(), def.pelletCount(), def.headshotMultiplier(), def.rpm())
            : String.format("傷害: %.1f (爆頭 %.2fx)｜射速: %d RPM", def.baseDamage(), def.headshotMultiplier(), def.rpm());
        tooltip.accept(Component.literal(dmgLabel).withStyle(ChatFormatting.GOLD));
        tooltip.accept(Component.literal(String.format("彈匣: %d / %d｜模式: %s",
            ammo, maxMag, mode != null ? mode.zhLabel : "-")).withStyle(ChatFormatting.GRAY));

        Map<AttachmentSlot, String> installed = GunDataHelper.getInstalledAttachments(stack);
        tooltip.accept(Component.literal("── 配件槽位 ──").withStyle(ChatFormatting.DARK_GRAY));
        for (AttachmentSlot slot : AttachmentSlot.values()) {
            String aid = installed.get(slot);
            if (aid == null || aid.isBlank()) {
                tooltip.accept(Component.literal("  " + slot.zhLabel + ": 空").withStyle(ChatFormatting.DARK_GRAY));
            } else {
                tooltip.accept(Component.literal("  " + slot.zhLabel + ": ")
                    .withStyle(ChatFormatting.GRAY)
                    .append(Component.translatable("item.provinggrounds.attachment." + aid).withStyle(ChatFormatting.GREEN)));
            }
        }
    }
}
