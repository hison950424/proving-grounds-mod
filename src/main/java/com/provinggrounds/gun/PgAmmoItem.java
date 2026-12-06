package com.provinggrounds.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * 檔案: PgAmmoItem.java
 * 目的: 計畫書 47-01 原生彈藥物品（輕型／重型／狙擊／霰彈，單格可堆疊 64 發）。
 */
public class PgAmmoItem extends Item {

    private final AmmoType ammoType;

    public PgAmmoItem(AmmoType ammoType, Properties props) {
        super(props.stacksTo(64));
        this.ammoType = ammoType;
    }

    public AmmoType ammoType() {
        return ammoType;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal("適用彈種: " + ammoType.zhLabel).withStyle(ChatFormatting.GRAY));
    }
}
