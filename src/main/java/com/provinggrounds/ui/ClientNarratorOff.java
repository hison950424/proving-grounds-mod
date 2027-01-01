package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientNarratorOff.java（只在客戶端）
 * 目的: 移除原版朗讀（旁白）：選項值固定為關（含 options.txt 原本開著的玩家，第一個 tick 就改回並存檔），
 *   無障礙設定畫面的旁白鈕停用並加說明。朗讀本身、Ctrl+B、首次啟動畫面的旁白鈕由 mixin/GameNarratorMixin 擋掉。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientNarratorOff {
    private ClientNarratorOff() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        if (mc.options.narrator().get() != NarratorStatus.OFF) {
            mc.options.narrator().set(NarratorStatus.OFF);
            mc.options.save();
        }
    }

    /** 無障礙設定畫面：旁白按鈕停用（值固定為關），滑鼠移上去說明原因。 */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof AccessibilityOptionsScreen)) return;
        Minecraft mc = Minecraft.getInstance();
        for (GuiEventListener l : e.getListenersList()) {
            if (l instanceof OptionsList list) {
                AbstractWidget w = list.findOption(mc.options.narrator());
                if (w != null) {
                    w.active = false;
                    w.setTooltip(Tooltip.create(Component.literal("本模組已移除朗讀（旁白）功能")));
                }
            }
        }
    }
}
