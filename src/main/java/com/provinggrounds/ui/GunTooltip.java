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
        event.getToolTip().add(Component.literal(String.format("實際傷害（%s）身體 %.1f／爆頭 %.1f（%.2fx）", shot, info.body(),
            info.body() * info.headMultiplier(), info.headMultiplier())).withStyle(ChatFormatting.GOLD));
        int t3Shots = (int) Math.ceil(140.0 / info.body() - 1.0e-4); // 對 T3 紫甲（100HP + 胸甲40，若只打胸甲為140 EHP；滿破200總護盾亦供參考）
        int total200Shots = (int) Math.ceil(200.0 / info.body() - 1.0e-4);
        event.getToolTip().add(Component.literal(
            String.format("無甲 %d 發｜擊穿 T3 胸側 %d 發｜200 總甲血 %d 發", info.shots(), t3Shots, total200Shots))
            .withStyle(ChatFormatting.GRAY));
    }
}
