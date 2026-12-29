package com.provinggrounds.ui;

import com.provinggrounds.achieve.AchCatalog;
import com.provinggrounds.achieve.AchMode;
import com.provinggrounds.achieve.AchProgress;
import com.provinggrounds.network.AchievementRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AchievementScreen.java
 * 目的: 成就畫面（第 35 批）：八個分頁（五個模式、三種競技），每個系列一列：目前這一階的名稱、條件、進度條與階數點。
 *   滑鼠移上去列出全部階級。隱藏成就名稱看得到、解鎖前條件顯示 ???。資料開啟時向伺服器要一次。
 */
public final class AchievementScreen extends Screen {

    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT = 0xFFFFFFFF, DIM = 0xFFA0A8B8,
        ROW = 0x40FFFFFF, ROW_DONE = 0x40E8D060, BAR = 0xFF3A4558, GREEN = 0xFF6FD08C;
    private static final int ROW_H = 26, LIST_Y = 62;

    @Nullable private static AchProgress progress;
    private static int level;
    private static long xp, next;
    private static AchMode tab = AchMode.BR;

    @Nullable private final Screen parent;
    private int left, top, panelW, panelH;
    private double scroll;

    public AchievementScreen(@Nullable Screen parent) {
        super(Component.literal("成就"));
        this.parent = parent;
        PGNetwork.sendToServer(new AchievementRequestPacket());
    }

    public static void receive(CompoundTag t) {
        progress = AchProgress.load(t);
        level = t.getInt("level");
        xp = t.getLong("xp");
        next = t.getLong("next");
    }

    /** 登出：不要把上一個伺服器的進度帶過去。 */
    public static void clear() { progress = null; }

    @Override
    protected void init() {
        panelW = Math.min(440, width - 16);
        panelH = Math.min(300, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        AchMode[] all = AchMode.values();
        int bw = (panelW - 20 - 4 * 4) / 5;
        for (int i = 0; i < all.length; i++) {
            AchMode m = all[i];
            int col = i < 5 ? i : i - 5, y = top + (i < 5 ? 22 : 41);
            addRenderableWidget(new PGButton(left + 10 + col * (bw + 4), y, bw, 16, Component.literal(m.title), m == tab, false, () -> {
                tab = m;
                scroll = 0;
                rebuildWidgets();
            }));
        }
        addRenderableWidget(new PGButton(left + 10, top + panelH - 22, 64, 16, Component.literal("返回"), false, false, this::onClose));
    }

    private int listHeight() { return panelH - LIST_Y - 28; }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, Math.max(0, AchCatalog.of(tab).size() * ROW_H - listHeight())));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.drawString(font, "成就", left + 10, top + 8, ACCENT, false);
        AchProgress p = progress;
        AchCatalog.Series hovered = null;
        if (p == null) {
            g.drawString(font, "資料讀取中…", left + 10, top + LIST_Y + 4, DIM, false);
        } else {
            String info = "等級 " + level + "　經驗 " + xp + " / " + next + "　已解鎖 " + p.unlockedCount() + " / " + AchCatalog.all().size();
            g.drawString(font, info, left + panelW - 10 - font.width(info), top + 8, DIM, false);
            clampScroll();
            int x = left + 10, w = panelW - 20, y0 = top + LIST_Y, h = listHeight();
            g.enableScissor(x, y0, x + w, y0 + h);
            List<AchCatalog.Series> list = AchCatalog.of(tab);
            for (int i = 0; i < list.size(); i++) {
                int y = y0 + i * ROW_H - (int) scroll;
                if (y + ROW_H < y0 || y > y0 + h) continue;
                drawRow(g, p, list.get(i), x, y, w - 6);
                if (mouseX >= x && mouseX < x + w && mouseY >= Math.max(y, y0) && mouseY < Math.min(y + ROW_H - 2, y0 + h)) hovered = list.get(i);
            }
            g.disableScissor();
            int total = list.size() * ROW_H;
            if (total > h) { // 捲軸
                int bar = Math.max(12, h * h / total), by = y0 + (int) ((h - bar) * scroll / (total - h));
                g.fill(x + w - 3, y0, x + w, y0 + h, 0x30FFFFFF);
                g.fill(x + w - 3, by, x + w, by + bar, 0xFF8090A8);
            }
        }
        super.render(g, mouseX, mouseY, partialTick);
        if (hovered != null) g.renderComponentTooltip(font, tooltip(p, hovered), mouseX, mouseY);
    }

    /** 目前要顯示的那一階：還沒解鎖的最低一階；全部解鎖就是最後一階。 */
    private static AchCatalog.Tier current(AchProgress p, AchCatalog.Series s) {
        for (AchCatalog.Tier t : s.tiers()) if (!p.unlocked(t)) return t;
        return s.tiers().get(s.tiers().size() - 1);
    }

    private static String condition(AchProgress p, AchCatalog.Series s, AchCatalog.Tier t) {
        return s.hidden() && !p.unlocked(t) ? "???" : s.describe(t);
    }

    private void drawRow(GuiGraphics g, AchProgress p, AchCatalog.Series s, int x, int y, int w) {
        AchCatalog.Tier t = current(p, s);
        boolean done = p.unlocked(t), secret = s.hidden() && !done;
        g.fill(x, y, x + w, y + ROW_H - 2, done ? ROW_DONE : ROW);
        g.drawString(font, t.name(), x + 6, y + 3, done ? ACCENT : TEXT, false);
        int right = x + w - 6, barW = 96, bx = right - barW;
        g.drawString(font, font.plainSubstrByWidth(condition(p, s, t), bx - x - 14), x + 6, y + 14, DIM, false);
        // 右側：數字（或已完成）、進度條、階數點
        String num = done ? "已完成" : secret ? "???" : String.format("%,d / %,d", Math.min(p.value(s), t.goal()), t.goal());
        g.drawString(font, num, right - font.width(num), y + 3, done ? GREEN : TEXT, false);
        if (s.tiers().size() > 1) {
            int dots = right - barW - 6 - s.tiers().size() * 5;
            for (int i = 0; i < s.tiers().size(); i++) {
                g.fill(dots + i * 5, y + 5, dots + i * 5 + 4, y + 9, p.unlocked(s.tiers().get(i)) ? ACCENT : BAR);
            }
        }
        g.fill(bx, y + 16, right, y + 20, BAR);
        float f = done ? 1f : secret ? 0f : Math.min(1f, p.value(s) / (float) t.goal());
        g.fill(bx, y + 16, bx + Math.round(barW * f), y + 20, done ? ACCENT : GREEN);
    }

    private List<Component> tooltip(AchProgress p, AchCatalog.Series s) {
        List<Component> out = new ArrayList<>();
        for (AchCatalog.Tier t : s.tiers()) {
            boolean ok = p.unlocked(t);
            out.add(Component.literal((ok ? "§a✔ §e" : "§7✘ §f") + t.name() + "§7　" + condition(p, s, t) + "　§b+" + t.xp() + " 經驗"));
        }
        if (s.hidden()) out.add(Component.literal("§8隱藏成就：解鎖後才會顯示條件"));
        return out;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll -= delta * ROW_H;
        clampScroll();
        return true;
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
