package com.provinggrounds.gun;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: PgAmmoItem.java
 * 目的: 計畫書 47-01 原生彈藥物品（輕型／重型／狙擊／霰彈，單格可堆疊 64 發）。
 */
public class PgAmmoItem extends Item {

    private final AmmoType ammoType;

    public PgAmmoItem(AmmoType ammoType) {
        super(new Properties().stacksTo(64));
        this.ammoType = ammoType;
    }

    public AmmoType ammoType() {
        return ammoType;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("適用彈種: " + ammoType.zhLabel).withStyle(ChatFormatting.GRAY));
    }
}
