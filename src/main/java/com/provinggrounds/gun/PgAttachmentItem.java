package com.provinggrounds.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * 檔案: PgAttachmentItem.java
 * 目的: 計畫書 47-01 原生槍械配件物品，不可堆疊並依五大槽位區分渲染與裝配類型。
 */
public class PgAttachmentItem extends Item {

    private final AttachmentSlot slot;

    public PgAttachmentItem(AttachmentSlot slot, Properties props) {
        super(props.stacksTo(1));
        this.slot = slot;
    }

    public AttachmentSlot slot() {
        return slot;
    }

    @Override
    public Component getName(ItemStack stack) {
        String id = GunDataHelper.getAttachmentItemId(stack);
        if (id != null) {
            return Component.translatable("item.provinggrounds.attachment." + id);
        }
        return super.getName(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal("配件槽位: " + slot.zhLabel).withStyle(ChatFormatting.AQUA));
        String id = GunDataHelper.getAttachmentItemId(stack);
        AttachmentDefinition def = id == null ? null : GunDefinitionRegistry.getAttachment(id);
        if (def == null) return;
        if (slot == AttachmentSlot.SCOPE && Math.abs(def.adsFovMultiplier() - 1.0) > 0.01) {
            double zoom = AdsOpticTier.magnification(def.adsFovMultiplier());
            tooltip.accept(Component.literal(String.format("瞄準倍率: %.1fx", zoom)).withStyle(ChatFormatting.GREEN));
        }
        if (def.magazineBonus() > 0) {
            tooltip.accept(Component.literal("彈匣容量 +" + def.magazineBonus()).withStyle(ChatFormatting.GREEN));
        }
        if (Math.abs(def.recoilMultiplier() - 1.0) > 0.01) {
            tooltip.accept(Component.literal(String.format("後座力 %.0f%%", (def.recoilMultiplier() - 1.0) * 100.0))
                .withStyle(def.recoilMultiplier() < 1.0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        if (Math.abs(def.spreadMultiplier() - 1.0) > 0.01) {
            tooltip.accept(Component.literal(String.format("子彈散布 %.0f%%", (def.spreadMultiplier() - 1.0) * 100.0))
                .withStyle(def.spreadMultiplier() < 1.0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        if (Math.abs(def.adsSpeedBonus()) > 0.01) {
            tooltip.accept(Component.literal(String.format("開鏡速度 %+.0f%%", def.adsSpeedBonus() * 100.0))
                .withStyle(def.adsSpeedBonus() > 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        }
        if (def.soundRangeMultiplier() < 0.95) {
            tooltip.accept(Component.literal(String.format("消音距離 %.0f%%", def.soundRangeMultiplier() * 100.0))
                .withStyle(ChatFormatting.GREEN));
        }
    }
}
