package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.GunBalance;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: GunTooltip.java
 * 目的: 客戶端。在槍的物品提示加上「伺服器平衡後的實際傷害」（跟伺服器用同一套算式與同步過來的設定）。
 *       槍械模組自己顯示的傷害是槍包原始值，不是實際值。數值不含配件的傷害加成。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class GunTooltip {

    private GunTooltip() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onTooltip(ItemTooltipEvent event) {
        GunBalance.Info info = GunCompat.balanceInfo(event.getItemStack());
        if (info == null) return;
        String shot = info.shotgun() ? "整發" : "每發";
        event.getToolTip().add(Component.literal(String.format("實際傷害（%s）身體 %.1f／爆頭 %.1f", shot, info.body(),
            info.body() * info.headMultiplier())).withStyle(ChatFormatting.GOLD));
        event.getToolTip().add(Component.literal("無甲打身體 " + info.shots() + " 發擊倒（不含配件加成）").withStyle(ChatFormatting.GRAY));
    }
}
