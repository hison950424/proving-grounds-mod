package com.provinggrounds.ui;

import com.provinggrounds.client.ClientArmorState;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.PossessClientState;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.item.ArmorBatteryItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 檔案: ArmorPaperDollHud.java
 * 目的: 畫面左側「戰術人形護甲輪廓面板」與護甲電池階段 2 第一人稱淡青色邊緣掃描光暈（純客戶端）。
 *   - 四部位：頭盔（白/藍/紫/紅）、胸甲、護腿、靴子實心等比輪廓 + 即時數值。
 *   - 破碎（0 護盾）：深灰底＋虛線紅框＋「0」警示。
 *   - 單部位受擊瞬間閃爍 4 tick 白光高亮。
 *   - BR 局內同時顯示目前 Evo 進化傷害條；完全移除右側原版小甲片條。
 */
public final class ArmorPaperDollHud {

    public static final GuiLayer OVERLAY = (g, partialTick) -> {
        Minecraft mc = Minecraft.getInstance();
        render(g, mc.font, g.guiWidth(), g.guiHeight());
    };

    private ArmorPaperDollHud() {}

    private static void render(GuiGraphicsExtractor g, Font font, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.player == null) return;
        if (mc.gameMode != null && mc.gameMode.getPlayerMode() == GameType.SPECTATOR) return;
        if (ClientBRState.isEliminatedWaitingResult()) return;

        // 護甲電池階段 2：螢幕邊緣淡青色電弧掃描光暈 + 畫面中央下方讀條進度條
        renderBatteryVignette(g, mc.player, w, h);
        renderBatteryProgressBar(g, font, mc.player, w, h);

        if (PossessClientState.isPossessing()) return;
        ClientArmorState.refreshLocalFallback();
        if (!ClientArmorState.hasAnyArmor()) return;

        int panelW = 86;
        int panelH = ClientArmorState.evoNextThreshold() > 0 || ClientArmorState.evoDamage() > 0 ? 110 : 94;
        int x = 10;
        int y = Math.max(175, h - panelH - 12);

        // 深色半透明戰術背板
        g.fill(x, y, x + panelW, y + panelH, 0xA8121722);
        outline(g, x, y, panelW, panelH, 0x8042526B);

        int dollCx = x + 22;

        // 頭盔（0）
        drawSlot(g, font, 0, dollCx - 7, y + 7, 14, 13, x + 43, y + 9);
        // 胸甲（1）
        drawSlot(g, font, 1, dollCx - 11, y + 22, 22, 21, x + 43, y + 29);
        // 護腿（2）：左右雙腿
        drawLegs(g, font, dollCx, y + 45, x + 43, y + 51);
        // 靴子（3）：左右雙靴
        drawBoots(g, font, dollCx, y + 66, x + 43, y + 67);

        // Evo 傷害累積進度條（大逃殺進化啟用時顯示）
        float next = ClientArmorState.evoNextThreshold();
        float dmg = ClientArmorState.evoDamage();
        if (next > 0 || dmg > 0) {
            int barX = x + 6, barY = y + 90, barW = panelW - 12;
            g.fill(barX, barY, barX + barW, barY + 4, 0xFF1F2735);
            String label;
            int barColor;
            double ratio;
            if (next <= 0) {
                label = "EVO MAX";
                barColor = EvoShieldSystem.Tier.T4.color;
                ratio = 1.0;
            } else {
                double floor = EvoShieldSystem.currentTierFloor(dmg);
                EvoShieldSystem.Tier nextTier = EvoShieldSystem.targetTierForDamage(next);
                ratio = Math.max(0.0, Math.min(1.0, (dmg - floor) / Math.max(1.0, next - floor)));
                barColor = nextTier.color;
                int left = (int) Math.max(0, Math.ceil(next - dmg));
                label = "EVO 差 " + left;
            }
            g.fill(barX, barY, barX + (int) Math.round(barW * ratio), barY + 4, barColor);
            drawScaledString(g, font, label, barX, barY + 7, barColor, 0.78f);
        }
    }

    private static void drawSlot(GuiGraphicsExtractor g, Font font, int idx, int rx, int ry, int rw, int rh, int tx, int ty) {
        int tier = ClientArmorState.tier(idx);
        float cur = ClientArmorState.cur(idx);
        float max = ClientArmorState.max(idx);
        drawPieceBox(g, rx, ry, rw, rh, tier, cur, max, ClientArmorState.isFlashing(idx));
        drawValueText(g, font, cur, max, tier, tx, ty);
    }

    private static void drawLegs(GuiGraphicsExtractor g, Font font, int cx, int ry, int tx, int ty) {
        int tier = ClientArmorState.tier(2);
        float cur = ClientArmorState.cur(2);
        float max = ClientArmorState.max(2);
        boolean flash = ClientArmorState.isFlashing(2);
        // 褲腰帶
        drawPieceBox(g, cx - 10, ry, 20, 4, tier, cur, max, flash);
        // 左腿 & 右腿
        drawPieceBox(g, cx - 10, ry + 4, 8, 15, tier, cur, max, flash);
        drawPieceBox(g, cx + 2, ry + 4, 8, 15, tier, cur, max, flash);
        drawValueText(g, font, cur, max, tier, tx, ty);
    }

    private static void drawBoots(GuiGraphicsExtractor g, Font font, int cx, int ry, int tx, int ty) {
        int tier = ClientArmorState.tier(3);
        float cur = ClientArmorState.cur(3);
        float max = ClientArmorState.max(3);
        boolean flash = ClientArmorState.isFlashing(3);
        drawPieceBox(g, cx - 11, ry, 9, 10, tier, cur, max, flash);
        drawPieceBox(g, cx + 2, ry, 9, 10, tier, cur, max, flash);
        drawValueText(g, font, cur, max, tier, tx, ty);
    }

    private static void drawPieceBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int tier, float cur, float max, boolean flash) {
        if (tier <= 0 || max <= 0) {
            g.fill(x, y, x + w, y + h, 0x55222834);
            outline(g, x, y, w, h, 0x66404A5A);
            return;
        }
        int baseColor = tierColor(tier);
        boolean broken = cur <= 1e-4f;
        if (broken) {
            g.fill(x, y, x + w, y + h, 0xC02A2E37); // 破碎深灰底
            dashedOutline(g, x, y, w, h, 0xFFE83A3A); // 虛線紅外框
        } else {
            g.fill(x, y, x + w, y + h, 0xB01C222D);
            int fillH = Math.max(1, (int) Math.round(h * (cur / max)));
            int tint = (0xA8 << 24) | (baseColor & 0x00FFFFFF);
            g.fill(x + 1, y + h - fillH + 1, x + w - 1, y + h - 1, tint);
            outline(g, x, y, w, h, baseColor);
        }
        if (flash) {
            g.fill(x, y, x + w, y + h, 0xC8FFFFFF);
        }
    }

    private static void drawValueText(GuiGraphicsExtractor g, Font font, float cur, float max, int tier, int x, int y) {
        if (tier <= 0 || max <= 0) {
            drawScaledString(g, font, "--", x, y, 0xFF666E7A, 0.85f);
            return;
        }
        if (cur <= 1e-4f) {
            drawScaledString(g, font, "0/" + Math.round(max), x, y, 0xFFFF4D4D, 0.85f);
            return;
        }
        int val = (int) Math.ceil(cur);
        drawScaledString(g, font, val + "/" + Math.round(max), x, y, tierColor(tier), 0.85f);
    }

    private static void renderBatteryVignette(GuiGraphicsExtractor g, LocalPlayer player, int w, int h) {
        boolean charging = ClientArmorState.isSelfChargingBattery();
        if (!charging && player.isUsingItem() && player.getUseItem().getItem() instanceof ArmorBatteryItem bat) {
            int elapsed = bat.getUseDuration(player.getUseItem(), player) - player.getUseItemRemainingTicks();
            charging = elapsed >= ArmorBatteryItem.PHASE1_TICKS;
        }
        if (!charging) return;
        float pulse = 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() / 130.0);
        int edgeAlpha = (int) (36 + 28 * pulse);
        int lineAlpha = (int) (130 + 90 * pulse);
        int soft = (edgeAlpha << 24) | 0x38D9F5;
        int rim = (lineAlpha << 24) | 0x5CE6FF;
        g.fill(0, 0, w, 6, soft);
        g.fill(0, h - 6, w, h, soft);
        g.fill(0, 6, 6, h - 6, soft);
        g.fill(w - 6, 6, w, h - 6, soft);
        outline(g, 0, 0, w, h, rim);
    }

    /** 畫面中央下方半透明護甲電池充能讀條與剩餘秒數顯示。 */
    private static void renderBatteryProgressBar(GuiGraphicsExtractor g, Font font, LocalPlayer player, int w, int h) {
        if (!player.isUsingItem()) return;
        var useStack = player.getUseItem();
        if (!(useStack.getItem() instanceof ArmorBatteryItem bat)) return;

        int duration = bat.getUseDuration(useStack, player);
        int elapsed = Math.max(0, duration - player.getUseItemRemainingTicks());
        double missing = EvoShieldSystem.totalMissingShield(player);
        double avail = ArmorBatteryItem.primaryCharge(useStack);
        double injectTotal = Math.min(ArmorBatteryItem.MAX_CHARGE, Math.max(missing, 0.0));
        // 若開始時護甲已損耗，依可充入上限估算階段 2 ticks，否則取剩餘電量比例
        int chargeTicks = injectTotal > 1e-3
            ? (int) Math.ceil(Math.min(injectTotal, Math.max(avail, 1.0)) / ArmorBatteryItem.CHARGE_PER_TICK)
            : ArmorBatteryItem.PHASE2_TICKS;
        int estTotalTicks = elapsed >= ArmorBatteryItem.PHASE1_TICKS && missing <= 1e-4
            ? elapsed + ArmorBatteryItem.PHASE3_TICKS
            : ArmorBatteryItem.PHASE1_TICKS + Math.max(1, chargeTicks);
        float progress = Math.max(0.0f, Math.min(1.0f, elapsed / (float) Math.max(1, estTotalTicks)));
        float remSec = Math.max(0.0f, (estTotalTicks - elapsed) / 20.0f);

        int barW = 116;
        int barH = 8;
        int bx = (w - barW) / 2;
        int by = h / 2 + 24;

        String phaseText = elapsed < ArmorBatteryItem.PHASE1_TICKS
            ? String.format("啟動護甲電池  %.1fs", remSec)
            : String.format("護甲充能中  %.1fs", remSec);
        int textW = font.width(phaseText);
        g.fill(bx - 4, by - 14, bx + barW + 4, by + barH + 4, 0x90101622);
        outline(g, bx - 4, by - 14, barW + 8, barH + 18, 0x9038D9F5);
        g.text(font, phaseText, (w - textW) / 2, by - 10, 0xFFE0F7FF, true);

        g.fill(bx, by, bx + barW, by + barH, 0xB0182230);
        int fillW = Math.max(2, Math.round(barW * progress));
        int fillCol = elapsed < ArmorBatteryItem.PHASE1_TICKS ? 0xCC7DD3FC : 0xEE38D9F5;
        g.fill(bx, by, bx + fillW, by + barH, fillCol);
        outline(g, bx, by, barW, barH, 0xC05CE6FF);
    }

    private static int tierColor(int tier) {
        return switch (tier) {
            case 1 -> EvoShieldSystem.Tier.T1.color;
            case 2 -> EvoShieldSystem.Tier.T2.color;
            case 3 -> EvoShieldSystem.Tier.T3.color;
            case 4 -> EvoShieldSystem.Tier.T4.color;
            default -> EvoShieldSystem.Tier.NONE.color;
        };
    }

    private static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private static void dashedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        for (int dx = 0; dx < w; dx += 4) {
            int len = Math.min(2, w - dx);
            g.fill(x + dx, y, x + dx + len, y + 1, color);
            g.fill(x + dx, y + h - 1, x + dx + len, y + h, color);
        }
        for (int dy = 0; dy < h; dy += 4) {
            int len = Math.min(2, h - dy);
            g.fill(x, y + dy, x + 1, y + dy + len, color);
            g.fill(x + w - 1, y + dy, x + w, y + dy + len, color);
        }
    }

    private static void drawScaledString(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color, float scale) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(scale, scale);
        g.text(font, text, 0, 0, color, true);
        pose.popMatrix();
    }
}
