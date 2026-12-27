package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.EvolutionCoreItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientUseFlash.java（只在客戶端）
 * 目的: 護甲電池／進化核心使用時間到（物品壓進胸口）時，畫面四周閃一圈邊框光（約 0.6 秒淡出）；沒有爆炸。音效由伺服器完成時播放。
 *   中途取消（進度不到 90%）不閃。邊框顏色＝當下護甲等級顏色（白／藍／紫／紅，沒護甲才用青色）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientUseFlash {
    private static boolean wasUsing;
    private static float lastProgress;
    private static boolean lastMedical, flashMedical;
    private static long startMs = -1;

    private ClientUseFlash() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { wasUsing = false; return; }
        boolean using = p.isUsingItem() && (p.getUseItem().getItem() instanceof ArmorBatteryItem || p.getUseItem().getItem() instanceof EvolutionCoreItem);
        if (using) {
            lastMedical = p.getUseItem().getItem() instanceof com.provinggrounds.item.MedicalItem;
            lastProgress = Math.min(1f, (float) p.getTicksUsingItem() / Math.max(1, p.getUseItem().getUseDuration()));
        } else if (wasUsing && lastProgress >= 0.9f) {
            startMs = System.currentTimeMillis();
            flashMedical = lastMedical;
        }
        wasUsing = using;
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiEvent.Post e) {
        if (startMs < 0) return;
        float t = (System.currentTimeMillis() - startMs) / 600f;
        if (t >= 1f) { startMs = -1; return; }
        int tier = com.provinggrounds.client.ClientArmorState.tier(1); // 現在的護甲等級（核心升級後會是新等級）
        int rgb = flashMedical ? 0xE53935 : tier > 0 ? com.provinggrounds.client.ClientArmorState.tierRgb(tier) : 0x38D8F5;
        int a = (int) (200 * (1f - t) * (1f - t));
        if (a <= 2) return;
        GuiGraphics g = e.getGuiGraphics();
        int w = e.getWindow().getGuiScaledWidth(), h = e.getWindow().getGuiScaledHeight(), s = Math.max(20, h / 6);
        // 由外往內 12 層漸淡的邊框
        int layers = 12, step = Math.max(2, s / layers);
        for (int i = 0; i < layers; i++) {
            int la = (int) (a * (1f - i / (float) layers));
            int col = (la << 24) | rgb, in = i * step, out = in + step;
            g.fill(in, in, w - in, out, col);
            g.fill(in, h - out, w - in, h - in, col);
            g.fill(in, out, out, h - out, col);
            g.fill(w - out, out, w - in, h - out, col);
        }
    }
}
