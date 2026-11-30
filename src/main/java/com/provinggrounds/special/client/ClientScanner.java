package com.provinggrounds.special.client;

import com.mojang.math.Axis;
import com.provinggrounds.network.ScanSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.List;

/**
 * 檔案: ClientScanner.java
 * 目的: 敵人偵測器的 HUD（只在客戶端）：畫面上方一排箭頭指向目標（箭頭朝上 = 在正前方），
 *   依等級在下面寫水平距離、高度差。爆破系列用橘色。超過 0.75 秒沒收到更新就自動消失。
 */
public final class ClientScanner {

    private static volatile List<ScanSyncPacket.Entry> entries = List.of();
    private static volatile long receivedAt;

    private ClientScanner() {}

    public static void set(ScanSyncPacket p) {
        entries = p.entries();
        receivedAt = System.currentTimeMillis();
    }

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> render(g, partialTick, width);

    private static void render(GuiGraphics g, float partialTick, int width) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        List<ScanSyncPacket.Entry> list = entries;
        if (p == null || mc.options.hideGui || list.isEmpty() || System.currentTimeMillis() - receivedAt > 750) return;
        int n = Math.min(list.size(), 5);
        int gap = 84;
        int x = width / 2 - (n - 1) * gap / 2;
        for (int i = 0; i < n; i++) draw(g, mc.font, p, partialTick, list.get(i), x + i * gap, 62);
    }

    private static void draw(GuiGraphics g, Font font, LocalPlayer p, float partialTick, ScanSyncPacket.Entry e, int cx, int cy) {
        double dx = e.x() - Mth.lerp(partialTick, p.xo, p.getX());
        double dz = e.z() - Mth.lerp(partialTick, p.zo, p.getZ());
        double dy = e.y() - Mth.lerp(partialTick, p.yo, p.getY());
        // 目標的世界方向角（與玩家 yaw 同一套：0 = +Z），減掉目前視角 = 螢幕上要轉的角度
        float bearing = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float rel = Mth.wrapDegrees(bearing - p.getViewYRot(partialTick));
        int color = e.blast() ? 0xFFFF9030 : 0xFF40E0FF;

        g.fill(cx - 38, cy - 16, cx + 38, cy + (e.tier() >= 3 ? 34 : e.tier() >= 2 ? 24 : 14), 0x80000000);
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(rel));
        // 箭頭：由上往下越來越寬的三角形＋箭桿
        for (int row = 0; row < 8; row++) g.fill(-row, -12 + row, row + 1, -11 + row, color);
        g.fill(-2, -4, 3, 10, color);
        g.pose().popPose();

        if (e.tier() >= 2) {
            String h = "水平 " + Math.round(Math.hypot(dx, dz)) + " 格";
            g.drawString(font, h, cx - font.width(h) / 2, cy + 14, 0xFFFFFFFF, true);
        }
        if (e.tier() >= 3) {
            long up = Math.round(dy);
            String v = up == 0 ? "同高度" : (up > 0 ? "上方 " : "下方 ") + Math.abs(up) + " 格";
            g.drawString(font, v, cx - font.width(v) / 2, cy + 24, 0xFFFFE070, true);
        }
    }
}
