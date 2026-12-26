package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientFovLock.java（只在客戶端）
 * 目的: 全體玩家的視野（FOV 設定）固定 103：每 tick 把選項值設回 103（改了也會被拉回）。
 *   只鎖「選項值」；衝刺、藥水、TaCZ 開鏡縮放等動態調整照常。手持動畫（第一人稱手臂）依這個視野廣度設計。
 *   可在客戶端設定 [video] fov_lock（預設開）關掉，方便除錯。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientFovLock {
    public static final int FIXED_FOV = 103;

    private ClientFovLock() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        boolean on;
        try { on = com.provinggrounds.config.PGClientConfig.CLIENT.fovLock.get(); } catch (RuntimeException ex) { on = true; }
        if (on && mc.options.fov().get() != FIXED_FOV) mc.options.fov().set(FIXED_FOV);
    }
}
