package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.GrenadeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientGrenadeBar.java（只在客戶端，計畫書 44）
 * 目的: 拿著自製手榴彈按住右鍵時，在準心下方畫引信進度條（紅色由左往右填滿，滿了＝爆炸），讓玩家看得出掐雷還剩多久。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeBar {
    private ClientGrenadeBar() {}

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay() != VanillaGuiOverlay.CROSSHAIR.type()) return;
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || !p.isUsingItem() || !(p.getUseItem().getItem() instanceof GrenadeItem g)) return;
        int held = p.getTicksUsingItem();
        float prog = Math.min(1f, (held + event.getPartialTick()) / g.fuseTicks());
        GuiGraphics gg = event.getGuiGraphics();
        int w = 60, h = 5;
        int x = event.getWindow().getGuiScaledWidth() / 2 - w / 2;
        int y = event.getWindow().getGuiScaledHeight() / 2 + 24;
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xC0000000);
        gg.fill(x, y, x + w, y + h, 0xFF303030);
        boolean ready = held >= g.prepareTicks();
        gg.fill(x, y, x + (int) (w * prog), y + h, prog > 0.8f ? 0xFFFF3030 : ready ? 0xFFE04848 : 0xFF909090);
    }
}
