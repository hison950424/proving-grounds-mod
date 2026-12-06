package com.provinggrounds.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.Map;
import java.util.function.Consumer;

/**
 * 檔案: PgGunItem.java
 * 目的: 計畫書 47-01 原生 JSON 驅動武器物品。
 *   不可堆疊、以耐久條顯示當前彈匣余彈比例，並在 Tooltip 展示槍種、基礎傷害、射速與五大配件槽位狀態。
 */
public class PgGunItem extends Item {

    public PgGunItem(Properties props) {
        super(props.stacksTo(1));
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
        return GunDataHelper.getMaxMagazine(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int max = GunDataHelper.getMaxMagazine(stack);
        if (max <= 0) return 0;
        int ammo = Math.min(max, GunDataHelper.getAmmoCount(stack));
        return Mth.clamp(Math.round(13.0f * ammo / (float) max), 0, 13);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        int max = GunDataHelper.getMaxMagazine(stack);
        if (max <= 0) return 0x38BDF8;
        float ratio = Mth.clamp(GunDataHelper.getAmmoCount(stack) / (float) max, 0.0f, 1.0f);
        return Mth.hsvToRgb(ratio * 0.35f, 0.85f, 0.95f);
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
