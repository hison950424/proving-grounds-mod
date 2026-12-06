package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * 檔案: ClientDebugLock.java
 * 目的: F3 的功能只有管理員（權限等級 ≥ 2）能用（只在客戶端）。一般玩家：
 *   - F3 除錯畫面（座標、方向、區塊資訊、效能圖表）不顯示；
 *   - F3＋B 碰撞箱、F3＋G 區塊邊界一律關閉；
 *   - F3＋H 進階顯示（物品 ID、耐久數字）常駐關閉。
 *   原版的 F3 按鍵處理沒有事件可以取消，所以每個 tick 與算繪前把這些開關改回關閉。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientDebugLock {

    private ClientDebugLock() {}

    private static boolean restricted(Minecraft mc) {
        LocalPlayer p = mc.player;
        return p != null && !p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static void enforceLock(Minecraft mc) {
        if (!restricted(mc)) return;
        if (mc.debugEntries.isOverlayVisible()) mc.debugEntries.setOverlayVisible(false);
        var overlay = mc.getDebugOverlay();
        if (overlay.showFpsCharts()) overlay.toggleFpsCharts();
        if (overlay.showNetworkCharts()) overlay.toggleNetworkCharts();
        if (overlay.showProfilerChart()) overlay.toggleProfilerChart();
        if (mc.options.advancedItemTooltips) {
            mc.options.advancedItemTooltips = false;
            mc.options.save();
        }
        if (mc.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES)) {
            mc.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.NEVER);
        }
        if (mc.debugEntries.isCurrentlyEnabled(DebugScreenEntries.CHUNK_BORDERS)) {
            mc.debugEntries.setStatus(DebugScreenEntries.CHUNK_BORDERS, DebugScreenEntryStatus.NEVER);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        enforceLock(Minecraft.getInstance());
    }

    /** 同一個 tick 內按下 F3 也不會閃出除錯文字。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        enforceLock(Minecraft.getInstance());
    }
}
