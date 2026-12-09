package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;

/**
 * 檔案: ClientVanillaDeclutter.java
 * 目的: 關掉干擾戰術介面的原版提示：成就／配方解鎖／教學彈窗、成就畫面、新手教學流程。
 *   系統提示（SystemToast 等）照常顯示。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientVanillaDeclutter {

    private ClientVanillaDeclutter() {}

    static boolean isBlockedToast(Class<? extends Toast> type) {
        return AdvancementToast.class.isAssignableFrom(type)
            || RecipeToast.class.isAssignableFrom(type)
            || TutorialToast.class.isAssignableFrom(type);
    }

    @SubscribeEvent
    public static void onToast(ToastAddEvent event) {
        if (isBlockedToast(event.getToast().getClass())) event.setCanceled(true);
    }

    /** 教學步驟直接設為「已完成」，移動／砍樹／開背包等觸發器就不會再跑（會寫入 options.txt）。 */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.tutorialStep != TutorialSteps.NONE) mc.getTutorial().setStep(TutorialSteps.NONE);
    }

    /** 成就畫面（預設 L 鍵、暫停選單按鈕）不開啟。 */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof AdvancementsScreen) event.setCanceled(true);
    }
}
