package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.Capacity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 檔案: CapacityTooltip.java（只在客戶端）　目的: 大逃殺中物品提示多一行容量（每個與整疊），計劃書 34。 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class CapacityTooltip {

    private CapacityTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (!Backpack.clientRulesActive && !com.provinggrounds.modes.br.Capacity.clientFixed) return;
        ItemStack s = event.getItemStack();
        if (s.isEmpty() || com.provinggrounds.modes.br.HotbarRules.isGun(s)) return;
        double w = Capacity.weightOf(s);
        String each = w == Math.rint(w) ? String.valueOf((int) w) : String.valueOf(w);
        String text = s.getCount() > 1 ? String.format("容量 %s（整疊 %d）", each, (int) Math.ceil(w * s.getCount())) : "容量 " + each;
        event.getToolTip().add(Component.literal(text).withStyle(ChatFormatting.DARK_AQUA));
    }
}
