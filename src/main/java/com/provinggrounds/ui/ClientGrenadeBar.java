package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.GrenadeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientGrenadeBar.java（只在客戶端，計畫書 44、47）
 * 目的: 拿著自製手榴彈時：準心上下兩段圓弧（上＝高拋、下＝低拋，選中的實白、另一條淡白）；按住右鍵時準心左側直立進度條
 *   （長 30、寬 3、無黑框、由下往上）：白色半透明＝拔銷進度（prepareTicks），拔完後紅色從底部往上蓋，蓋滿＝爆炸。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeBar {
    private ClientGrenadeBar() {}

    @SubscribeEvent
    public static void onOverlay(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.screen != null) return;
        GuiGraphics gg = event.getGuiGraphics();
        int cx = event.getWindow().getGuiScaledWidth() / 2, cy = event.getWindow().getGuiScaledHeight() / 2;
        boolean low = ClientGrenadeMode.low();
        if (!(p.getMainHandItem().getItem() instanceof GrenadeItem g)) {
            // 特殊道具丟出類拿在手上：同樣的高拋／低拋圓弧
            if (p.getMainHandItem().getItem() instanceof com.provinggrounds.item.RopeLadderItem
                || com.provinggrounds.special.SpecialPreviewSpec.isThrowable(com.provinggrounds.special.client.SpecialPreviewClient.localType())) {
                arc(gg, cx, cy, true, low ? 0x50FFFFFF : 0xFFFFFFFF);
                arc(gg, cx, cy, false, low ? 0xFFFFFFFF : 0x50FFFFFF);
            }
            return;
        }
        arc(gg, cx, cy, true, low ? 0x50FFFFFF : 0xFFFFFFFF);
        arc(gg, cx, cy, false, low ? 0xFFFFFFFF : 0x50FFFFFF);
        if (!p.isUsingItem() || !(p.getUseItem().getItem() instanceof GrenadeItem)) return;
        float t = p.getTicksUsingItem() + event.getPartialTick();
        int len = 30, w = 3;
        int x = cx - 15 - w, bottom = cy + len / 2;
        float prep = Math.min(1f, t / g.prepareTicks());
        gg.fill(x, bottom - Math.round(len * prep), x + w, bottom, 0x80FFFFFF);
        if (g.cookable() && t > g.prepareTicks()) {
            float fuse = Math.min(1f, (t - g.prepareTicks()) / g.fuseTicks());
            gg.fill(x, bottom - Math.round(len * fuse), x + w, bottom, fuse > 0.8f ? 0xFFFF3030 : 0xFFE04848);
        }
    }

    /** 準心上方（up）或下方的一段圓弧。 */
    private static void arc(GuiGraphics gg, int cx, int cy, boolean up, int color) {
        int r = 11;
        for (int a = 35; a <= 145; a += 3) {
            double rad = Math.toRadians(a);
            int px = cx + (int) Math.round(Math.cos(rad) * r);
            int py = cy + (int) Math.round((up ? -1 : 1) * Math.sin(rad) * r);
            gg.fill(px, py, px + 2, py + 2, color); // 0.88.26：線條由 1 像素加粗為 2 像素
        }
    }
}
