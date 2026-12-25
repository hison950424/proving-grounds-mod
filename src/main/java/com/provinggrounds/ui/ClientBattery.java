package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.ArmorBatteryItem;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 檔案: ClientBattery.java
 * 目的: 護甲電池單擊右鍵就自動讀條（放開不中斷，見 mixin/MultiPlayerGameModeMixin），讀條中再按一次右鍵取消。只在客戶端。
 *   換到別格（數字鍵、滾輪）由原版直接停止使用，不用另外處理。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientBattery {

    private ClientBattery() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS && mc.options.keyUse.matchesMouse(event.getButton()) && cancel(mc)) event.setCanceled(true);
    }

    /** 使用鍵改綁到鍵盤時。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS && mc.options.keyUse.matches(event.getKey(), event.getScanCode())) cancel(mc);
    }

    private static boolean cancel(Minecraft mc) {
        if (mc.screen != null || mc.player == null || mc.gameMode == null || !mc.player.isUsingItem()
            || !(mc.player.getUseItem().getItem() instanceof ArmorBatteryItem || mc.player.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) return false;
        ArmorBatteryItem.allowNextRelease();
        mc.gameMode.releaseUsingItem(mc.player);
        while (mc.options.keyUse.consumeClick()) { /* 同一下不要立刻重開 */ }
        mc.options.keyUse.setDown(false);
        return true;
    }
}
