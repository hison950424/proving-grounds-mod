package com.provinggrounds.ui;

import com.provinggrounds.client.ClientArmorState;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.item.ArmorBatteryItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * 檔案: ArmorPaperDollHud.java
 * 目的: 原版飢餓值位置（快捷欄右上方）的全身護甲值（顏色隨等級）與護甲電池階段 2 第一人稱淡青色邊緣掃描光暈（純客戶端）。
 *   - 全身制：一條護盾條＋數字，皮革白／鐵深藍／鑽石深紫／獄髓深紅；歸零顯示紅框。受擊閃白 4 tick。
 *   - BR 局內另有進化進度細線；原版護甲列與左下人形面板都已取消。
 */
public final class ArmorPaperDollHud {

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, w, h) -> render(g, gui.getFont(), w, h);

    private ArmorPaperDollHud() {}

    private static void render(GuiGraphics g, Font font, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;
        if (mc.gameMode != null && mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            renderSpectateTarget(g, font, mc, w, h); // 附身別人時顯示對方血量與護盾
            return;
        }
        if (ClientBRState.isEliminatedWaitingResult()) return;

        // 護甲電池階段 2：螢幕邊緣淡青色電弧掃描光暈
        renderBatteryVignette(g, mc.player, w, h);
        renderBatteryProgressBar(g, font, mc.player, w, h);

        ClientArmorState.refreshLocalFallback();
        if (!ClientArmorState.hasAnyArmor()) return;

        if (!HudLayout.push(g, HudLayout.El.ARMOR, w, h)) return; // 自訂位置、大小、開關（HUD 介面設定）
        renderPanel(g, font, HudLayout.El.ARMOR.defaultBox(w, h));
        HudLayout.pop(g);
    }

    /**
     * 附身玩家或 AI 時：畫面下方中央顯示對方名字、血量與護盾。
     * 護盾直接讀對方胸甲上同步來的 NBT（裝備封包本來就會帶 NBT，與碎甲隱藏同一份資料），不需要另外的封包。
     */
    private static void renderSpectateTarget(GuiGraphics g, Font font, Minecraft mc, int w, int h) {
        if (!(mc.getCameraEntity() instanceof net.minecraft.world.entity.player.Player t) || t == mc.player) return;
        net.minecraft.world.item.ItemStack chest = t.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        float shield = (float) EvoShieldSystem.getShield(chest);
        float shieldMax = (float) EvoShieldSystem.maxShield(chest);
        int tier = EvoShieldSystem.tierOf(chest).level;
        float hp = Math.max(0f, t.getHealth());
        float hpMax = Math.max(1f, t.getMaxHealth());

        int bw = 150, x = (w - bw) / 2, y = h - 62;
        g.fill(x - 4, y - 14, x + bw + 4, y + 26, 0x90101622);
        g.drawString(font, t.getName().getString(), x, y - 11, 0xFFFFFFFF, true);
        String hpText = (int) Math.ceil(hp) + "/" + Math.round(hpMax);
        g.drawString(font, hpText, x + bw - font.width(hpText), y - 11, 0xFFFF6B6B, true);
        g.fill(x, y, x + bw, y + 6, 0xB01C222D);
        g.fill(x + 1, y + 1, x + 1 + Math.max(0, Math.round((bw - 2) * Math.min(1f, hp / hpMax))), y + 5, 0xFFE05252);
        DeltaBar.SPEC_HP.update(hp, hpMax, t.getId());
        drawDelta(g, DeltaBar.SPEC_HP, hp, hpMax, t.getId(), x + 1, y + 1, bw - 2, 4);
        outline(g, x, y, bw, 6, 0xB0FFFFFF);

        int sy = y + 10;
        if (tier <= 0 || shieldMax <= 0) {
            DeltaBar.SPEC_SHIELD.reset();
            drawScaledString(g, font, "沒有護甲", x, sy, 0xFF9AA4B2, 0.8f);
            return;
        }
        int color = tierColor(tier);
        boolean broken = shield <= 1e-4f;
        String text = "護盾 " + (broken ? 0 : (int) Math.ceil(shield)) + "/" + Math.round(shieldMax) + "  T" + tier;
        drawScaledString(g, font, text, x, sy, broken ? 0xFFFF4D4D : color, 0.8f);
        g.fill(x, sy + 9, x + bw, sy + 13, 0xB01C222D);
        if (!broken) g.fill(x + 1, sy + 10, x + 1 + Math.max(1, Math.round((bw - 2) * Math.min(1f, shield / shieldMax))), sy + 12, (0xFF << 24) | (color & 0x00FFFFFF));
        DeltaBar.SPEC_SHIELD.update(broken ? 0f : shield, shieldMax, t.getId() * 8 + tier);
        drawDelta(g, DeltaBar.SPEC_SHIELD, broken ? 0f : shield, shieldMax, t.getId() * 8 + tier, x + 1, sy + 10, bw - 2, 2);
        outline(g, x, sy + 9, bw, 4, broken ? 0xFFE83A3A : (0xB0 << 24) | (color & 0x00FFFFFF));
    }

    /** 全身制護甲值：畫在原版飢餓值的位置，一條護盾條＋數字，顏色隨護甲等級（皮革白、鐵深藍、鑽石深紫、獄髓深紅）。 */
    private static void renderPanel(GuiGraphics g, Font font, HudLayout.Box box) {
        int tier = ClientArmorState.tier(1);
        float cur = ClientArmorState.cur(1);
        float max = ClientArmorState.max(1);
        if (tier <= 0 || max <= 0) return;
        int x = box.x(), y = box.y(), w = box.w();
        int color = tierColor(tier);
        boolean broken = cur <= 1e-4f;
        String text = (broken ? 0 : (int) Math.ceil(cur)) + "/" + Math.round(max);
        drawScaledString(g, font, text, x, y, broken ? 0xFFFF4D4D : color, 0.85f);

        float next = ClientArmorState.evoNextThreshold();
        float dmg = ClientArmorState.evoDamage();
        if (next > 0 || dmg > 0) {
            String label = next <= 0 ? "EVO MAX" : "EVO 差 " + (int) Math.max(0, Math.ceil(next - dmg));
            int lw = (int) (font.width(label) * 0.7f);
            drawScaledString(g, font, label, x + w - lw, y + 1, 0xFF9AA4B2, 0.7f);
        }

        int barY = y + 9, barH = 4;
        g.fill(x, barY, x + w, barY + barH, 0xB01C222D);
        if (!broken) {
            int fillW = Math.max(1, Math.round((w - 2) * Math.min(1f, cur / max)));
            g.fill(x + 1, barY + 1, x + 1 + fillW, barY + barH - 1, (0xFF << 24) | (color & 0x00FFFFFF));
        }
        DeltaBar.SHIELD.update(broken ? 0f : cur, max, tier);
        drawDelta(g, DeltaBar.SHIELD, broken ? 0f : cur, max, tier, x + 1, barY + 1, w - 2, barH - 2);
        outline(g, x, barY, w, barH, broken ? 0xFFE83A3A : (0xB0 << 24) | (color & 0x00FFFFFF));
        if (ClientArmorState.isFlashing(1)) g.fill(x, barY, x + w, barY + barH, 0xC8FFFFFF);
        if (next > 0 || dmg > 0) { // 進化進度：護盾條下方一條細線
            double floor = EvoShieldSystem.currentTierFloor(dmg);
            double ratio = next <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, (dmg - floor) / Math.max(1.0, next - floor)));
            g.fill(x, barY + barH + 1, x + w, barY + barH + 2, 0xFF1F2735);
            g.fill(x, barY + barH + 1, x + (int) Math.round(w * ratio), barY + barH + 2,
                next <= 0 ? EvoShieldSystem.Tier.T4.color : EvoShieldSystem.targetTierForDamage(next).color);
        }
    }

    private static void renderBatteryVignette(GuiGraphics g, LocalPlayer player, int w, int h) {
        boolean charging = ClientArmorState.isSelfChargingBattery();
        if (!charging && player.isUsingItem() && !(player.getUseItem().getItem() instanceof com.provinggrounds.item.MedicalItem) && (player.getUseItem().getItem() instanceof ArmorBatteryItem || player.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) {
            charging = true;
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

    /** 畫面中央下方：護甲電池讀條與剩餘秒數。 */
    private static void renderBatteryProgressBar(GuiGraphics g, Font font, LocalPlayer player, int w, int h) {
        if (!player.isUsingItem() || !(player.getUseItem().getItem() instanceof ArmorBatteryItem || player.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) return;
        net.minecraft.world.item.ItemStack stack = player.getUseItem();
        net.minecraft.world.item.Item bat = stack.getItem();
        int elapsed = Math.max(0, bat.getUseDuration(stack) - player.getUseItemRemainingTicks());
        boolean starting = false;
        int total = bat.getUseDuration(stack);
        float progress = total <= 0 ? 1f : Math.min(1f, elapsed / (float) total);
        boolean heal = bat instanceof com.provinggrounds.item.MedicalItem; // 回血（紅色）與護甲（藍色）分開
        String text = String.format(heal ? "治療中  %.1fs" : "護甲充能中  %.1fs", Math.max(0, total - elapsed) / 20f);

        int barW = 116, barH = 8, bx = (w - barW) / 2, by = h / 2 + 34;
        g.fill(bx - 4, by - 14, bx + barW + 4, by + barH + 4, 0x90101622);
        outline(g, bx - 4, by - 14, barW + 8, barH + 18, heal ? 0x90F54A4A : 0x9038D9F5);
        g.drawString(font, text, (w - font.width(text)) / 2, by - 10, heal ? 0xFFFFE0E0 : 0xFFE0F7FF, true);
        g.fill(bx, by, bx + barW, by + barH, 0xB0182230);
        g.fill(bx, by, bx + Math.max(2, Math.round(barW * progress)), by + barH, heal ? 0xEEE53935 : starting ? 0xCC7DD3FC : 0xEE38D9F5);
        outline(g, bx, by, barW, barH, heal ? 0xC0FF6B6B : 0xC05CE6FF);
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

    /** 畫變化段：增加段淺藍、損失段白色；位置依 bx..bx+bw 內的比例換算（update 已在呼叫前執行）。 */
    private static void drawDelta(GuiGraphics g, DeltaBar d, float cur, float max, int key, int bx, int by, int bw, int bh) {
        if (max <= 0) return;
        int curX = bx + Math.round(bw * Math.min(1f, cur / max));
        if (!Float.isNaN(d.gainFrom())) {
            g.fill(bx + Math.round(bw * Math.min(1f, d.gainFrom() / max)), by, curX, by + bh, 0xFFC8F4FF);
        }
        if (!Float.isNaN(d.lossTop())) {
            g.fill(curX, by, bx + Math.round(bw * Math.min(1f, d.lossTop() / max)), by + bh, 0xFFFFFFFF);
        }
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private static void drawScaledString(GuiGraphics g, Font font, String text, int x, int y, int color, float scale) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1f);
        g.drawString(font, text, 0, 0, color, true);
        pose.popPose();
    }
}
