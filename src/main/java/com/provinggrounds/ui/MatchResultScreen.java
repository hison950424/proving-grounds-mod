package com.provinggrounds.ui;

import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.modes.br.MatchResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: MatchResultScreen.java
 * 目的: 「本場數據」畫面（計畫書 B4，只在客戶端）。
 *   上方：獲勝隊伍與獲勝玩家、本場時間；中間：亮點卡片（MVP、最高擊殺、最高助攻、最高傷害、最長存活、扶起、祭壇）；
 *   下方：全體玩家排行表（名次、玩家、隊伍、擊殺、助攻、傷害、存活、XP），自己那一列特別標示，離線的人標「離線」。
 *   回到大廳後才自動開啟（結算期間不擋畫面），Esc 或「關閉」按鈕可以關。
 *   不暫停遊戲、沒有輸入框，所以開著時仍可用 WASD 移動（A11）。客戶端保留最近一場（/pg result 也會再送一次）。
 */
public class MatchResultScreen extends Screen {

    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT = 0xFFFFFFFF,
        TEXT_DIM = 0xFFA0A8B8, SELF = 0x60E8D060, CARD = 0xFF1A2130, WIN = 0xFF4CC864;
    private static final int ROW_H = 11;

    @Nullable private static MatchResult last;

    private final MatchResult result;
    private final boolean closeWithGame; // 結算時開的：BR 狀態回到「無」就自動關
    private final List<MatchResult.Highlight> highlights; // 開畫面時算一次，不用每幀重算
    private List<MatchResult.Row> sortedRows;
    private int sortKey;
    private boolean sortDesc;
    private int scroll;
    private int left, top, w, h, tableTop, visibleRows;

    private MatchResultScreen(MatchResult result, boolean closeWithGame) {
        super(Component.literal("本場數據"));
        this.result = result;
        this.closeWithGame = closeWithGame;
        this.highlights = result.highlights();
        this.sortedRows = result.sortedRows();
        this.sortKey = 0;
        this.teams = MatchResult.teamRows(result.rows());
        this.hasGroups = teams.stream().anyMatch(t -> t.members().size() > 1);
        this.tab = lastTab >= 0 && (lastTab != 0 || hasGroups) ? lastTab : (hasGroups ? 0 : 1);
        UUID me = selfId();
        for (MatchResult.TeamRow t : teams) if (t.members().stream().anyMatch(m -> m.id().equals(me))) expanded.add(t.teamKey());
    }

    /** 收到結算資料：保存起來，open = true 時開啟畫面（開著其他畫面時不搶，改提示用 /pg result）。 */
    public static void receive(MatchResult result, boolean open) {
        last = result;
        if (!open) return;
        if (ClientRankResult.defer(() -> receive(result, true))) return; // 排位動畫播完才開
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null || mc.screen instanceof MatchResultScreen) {
            mc.setScreen(new MatchResultScreen(result, ClientBRState.active()));
        }
    }

    @Nullable
    public static MatchResult last() { return last; }

    /** 記住上次選的分頁：0＝團體、1＝個人、2＝亮點；-1＝還沒選過（依有沒有組隊決定預設）。 */
    private static int lastTab = -1;
    private int tab;
    private final List<MatchResult.TeamRow> teams;
    private final java.util.Set<String> expanded = new java.util.HashSet<>();
    private final boolean hasGroups; // 有任何一隊超過 1 人才有團體分頁
    private List<Line> lines = List.of();

    /** 團體分頁的一行：隊伍列（member = null）或展開的隊員列。 */
    private record Line(MatchResult.TeamRow team, @Nullable MatchResult.Row member) {}

    @Override
    protected void init() {
        w = Math.min(440, width - 16);
        h = Math.min(320, height - 16);
        left = (width - w) / 2;
        top = (height - h) / 2;
        addRenderableWidget(new PGButton(left + w - 58, top + h - 22, 50, 16, Component.literal("關閉"), false, false, this::onClose));
        String[] names = { "團體", "個人", "亮點" };
        int x = left + 8;
        for (int i = 0; i < 3; i++) {
            if (i == 0 && !hasGroups) continue;
            final int t = i;
            addRenderableWidget(new PGButton(x, top + 56, 44, 14, Component.literal(names[i]), false, false, () -> { tab = t; lastTab = t; scroll = 0; }));
            x += 48;
        }
    }

    @Override
    public void tick() {
        if (closeWithGame && !ClientBRState.active()) onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int total = tab == 0 ? lines.size() : result.rows().size();
        scroll = Math.max(0, Math.min(Math.max(0, total - visibleRows), scroll - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (tab == 1 && my >= tableTop - 2 && my < tableTop + 11) { // 點欄位標題排序：名次、擊殺、傷害、MVP 分
            int[] cx = colX();
            int col = -1;
            for (int i = 0; i < cx.length; i++) if (mx >= cx[i] && (i + 1 >= cx.length || mx < cx[i + 1])) col = i;
            int key = switch (col) { case 0 -> 0; case 3 -> 1; case 5 -> 2; case 7 -> 3; default -> -1; };
            if (key < 0) return false;
            sortDesc = key == sortKey ? !sortDesc : key != 0;
            sortKey = key;
            sortedRows = result.sortedRows(sortKey, sortDesc);
            scroll = 0;
            return true;
        }
        if (tab != 0 || my < tableTop + 13) return false;
        int idx = scroll + (int) ((my - (tableTop + 13)) / ROW_H);
        if (idx < 0 || idx >= lines.size() || (idx - scroll) >= visibleRows) return false;
        Line l = lines.get(idx);
        if (l.member() != null || l.team().members().size() <= 1) return false;
        if (!expanded.remove(l.team().teamKey())) expanded.add(l.team().teamKey());
        return true;
    }

    private static UUID selfId() {
        return Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        Font f = font;
        g.fill(left - 1, top - 1, left + w + 1, top + h + 1, BORDER);
        g.fill(left, top, left + w, top + h, BG);

        // 上方：結果與獲勝玩家
        g.drawCenteredString(f, Component.literal(result.winnerLabel()), width / 2, top + 8, ACCENT);
        String winners = result.winnerNames().isEmpty() ? "沒有獲勝者" : "獲勝玩家：" + String.join("、", result.winnerNames());
        g.drawCenteredString(f, Component.literal(trim(f, winners, w - 20)), width / 2, top + 20, TEXT);
        g.drawCenteredString(f, Component.literal("本場時間 " + MatchResult.mmss(result.durationSeconds())), width / 2, top + 31, TEXT_DIM);

        // 我的結果：第 N 名／共 M 隊，擊殺、傷害、XP
        UUID self = selfId();
        MatchResult.Row me = null;
        for (MatchResult.Row r : result.rows()) if (r.id().equals(self)) me = r;
        if (me != null) {
            String mine = String.format("我：第 %d 名／共 %d 隊　擊殺 %d　助攻 %d　傷害 %d　XP +%d", me.place(), teams.size(), me.kills(), me.assists(), me.damage(), me.xp())
                + (me.ranked() ? String.format("　RP %s%d", me.rp() >= 0 ? "+" : "", me.rp()) : "");
            g.fill(left + 6, top + 41, left + w - 6, top + 53, SELF);
            g.drawString(f, trim(f, mine, w - 20), left + 10, top + 43, me.winner() ? WIN : ACCENT, false);
        }
        tableTop = top + 74;
        visibleRows = Math.max(1, (top + h - 26 - (tableTop + 13)) / ROW_H);

        if (tab == 2) renderHighlights(g, f);
        else if (tab == 1) renderPlayers(g, f, self);
        else renderTeams(g, f, self);
        super.render(g, mouseX, mouseY, partial);
    }

    private void renderHighlights(GuiGraphics g, Font f) {
        List<MatchResult.Highlight> hl = highlights;
        int cols = 4, gap = 4, cardW = (w - 16 - gap * (cols - 1)) / cols, cardH = 30;
        int cardsTop = top + 74;
        for (int i = 0; i < hl.size(); i++) {
            int cx = left + 8 + (i % cols) * (cardW + gap), cy = cardsTop + (i / cols) * (cardH + gap);
            MatchResult.Highlight x = hl.get(i);
            boolean big = i == 0; // MVP 放大
            int cw = big ? w - 16 : cardW;
            if (big) { cy = cardsTop; }
            else { cx = left + 8 + ((i - 1) % cols) * (cardW + gap); cy = cardsTop + cardH + gap + ((i - 1) / cols) * (cardH + gap); }
            g.fill(cx, cy, cx + cw, cy + cardH, CARD);
            g.drawString(f, x.title(), cx + 4, cy + 3, TEXT_DIM, false);
            g.drawString(f, trim(f, x.names(), cw - 8), cx + 4, cy + 12, x.names().equals("無") ? TEXT_DIM : TEXT, false);
            if (!x.value().isEmpty()) g.drawString(f, x.value(), cx + 4, cy + 21, ACCENT, false);
            if (big) { // MVP 分數構成：擊殺／助攻／傷害／扶起／祭壇／獲勝各得幾分
                MatchResult.Row mv = result.mvp();
                if (mv != null) {
                    String parts = String.join("　", result.scoreBreakdown(mv));
                    g.drawString(f, trim(f, parts, cw - 90), cx + 80, cy + 21, TEXT_DIM, false);
                }
            }
        }
    }

    private static int placeColor(int place, int fallback) {
        return switch (place) { case 1 -> 0xFFFFD700; case 2 -> 0xFFC0C8D0; case 3 -> 0xFFCD7F32; default -> fallback; };
    }

    private void renderPlayers(GuiGraphics g, Font f, @Nullable UUID self) {
        int[] colX = colX();
        String[] head = { "名次", "玩家", "隊伍", "擊殺", "助/倒助", "傷害", "存活", "MVP分", "XP" };
        int[] sortCol = { 0, -1, -1, 1, -1, 2, -1, 3, -1 };
        for (int i = 0; i < head.length; i++) {
            boolean active = sortCol[i] == sortKey && sortCol[i] >= 0;
            String label = head[i] + (active ? (sortDesc ? "▼" : "▲") : (sortCol[i] >= 0 ? "·" : ""));
            g.drawString(f, label, colX[i], tableTop, active ? ACCENT : TEXT_DIM, false);
        }
        g.fill(left + 6, tableTop + 10, left + w - 6, tableTop + 11, BORDER);
        List<MatchResult.Row> rows = sortedRows;
        scroll = Math.min(scroll, Math.max(0, rows.size() - visibleRows));
        for (int i = 0; i < visibleRows && scroll + i < rows.size(); i++) {
            MatchResult.Row r = rows.get(scroll + i);
            int y = tableTop + 13 + i * ROW_H;
            if (r.id().equals(self)) g.fill(left + 6, y - 1, left + w - 6, y + ROW_H - 1, SELF);
            int color = r.offline() ? TEXT_DIM : TEXT;
            g.drawString(f, String.valueOf(r.place()), colX[0], y, placeColor(r.place(), r.winner() ? WIN : color), false);
            g.drawString(f, trim(f, r.name() + (r.offline() ? "（離線）" : ""), colX[2] - colX[1] - 4), colX[1], y, color, false);
            g.drawString(f, trim(f, r.team(), colX[3] - colX[2] - 4), colX[2], y, 0xFF000000 | r.color(), false);
            g.drawString(f, String.valueOf(r.kills()), colX[3], y, color, false);
            g.drawString(f, r.assistText(), colX[4], y, color, false);
            g.drawString(f, String.valueOf(r.damage()), colX[5], y, color, false);
            g.drawString(f, MatchResult.mmss(r.aliveSeconds()), colX[6], y, color, false);
            g.drawString(f, String.format("%.1f", result.score(r)), colX[7], y, color, false);
            g.drawString(f, "+" + r.xp(), colX[8], y, color, false);
        }
        scrollHint(g, f, rows.size());
    }

    /** 團體：一隊一列，點一下展開隊員；自己那一隊預設展開並高亮。 */
    private void renderTeams(GuiGraphics g, Font f, @Nullable UUID self) {
        List<Line> ls = new java.util.ArrayList<>();
        for (MatchResult.TeamRow t : teams) {
            ls.add(new Line(t, null));
            if (expanded.contains(t.teamKey())) for (MatchResult.Row m : t.members()) ls.add(new Line(t, m));
        }
        lines = ls;
        int[] colX = colX();
        String[] head = { "名次", "隊伍（點一下展開）", "", "擊殺", "助/倒助", "傷害", "存活", "", "" };
        for (int i = 0; i < head.length; i++) g.drawString(f, head[i], colX[i], tableTop, TEXT_DIM, false);
        g.fill(left + 6, tableTop + 10, left + w - 6, tableTop + 11, BORDER);
        scroll = Math.min(scroll, Math.max(0, ls.size() - visibleRows));
        for (int i = 0; i < visibleRows && scroll + i < ls.size(); i++) {
            Line l = ls.get(scroll + i);
            int y = tableTop + 13 + i * ROW_H;
            if (l.member() == null) {
                MatchResult.TeamRow t = l.team();
                boolean mine = t.members().stream().anyMatch(m -> m.id().equals(self));
                if (mine) g.fill(left + 6, y - 1, left + w - 6, y + ROW_H - 1, SELF);
                g.drawString(f, String.valueOf(t.place()), colX[0], y, placeColor(t.place(), t.winner() ? WIN : TEXT), false);
                String mark = t.members().size() > 1 ? (expanded.contains(t.teamKey()) ? "▼ " : "▶ ") : "";
                String nm = t.members().size() == 1 ? t.members().get(0).name() : t.name() + "（" + t.members().size() + " 人）";
                g.drawString(f, trim(f, mark + nm, colX[3] - colX[1] - 4), colX[1], y, 0xFF000000 | t.color(), false);
                g.drawString(f, String.valueOf(t.kills()), colX[3], y, TEXT, false);
                g.drawString(f, t.assistText(), colX[4], y, TEXT, false);
                g.drawString(f, String.valueOf(t.damage()), colX[5], y, TEXT, false);
                g.drawString(f, MatchResult.mmss(t.aliveSeconds()), colX[6], y, TEXT, false);
            } else {
                MatchResult.Row r = l.member();
                if (r.id().equals(self)) g.fill(left + 6, y - 1, left + w - 6, y + ROW_H - 1, SELF);
                int color = r.offline() ? TEXT_DIM : TEXT_DIM + 0x00202020;
                g.drawString(f, trim(f, "　" + r.name() + (r.offline() ? "（離線）" : ""), colX[3] - colX[1] - 4), colX[1], y, color, false);
                g.drawString(f, String.valueOf(r.kills()), colX[3], y, color, false);
                g.drawString(f, r.assistText(), colX[4], y, color, false);
                g.drawString(f, String.valueOf(r.damage()), colX[5], y, color, false);
                g.drawString(f, MatchResult.mmss(r.aliveSeconds()), colX[6], y, color, false);
            }
        }
        scrollHint(g, f, ls.size());
    }

    private void scrollHint(GuiGraphics g, Font f, int total) {
        if (total > visibleRows) {
            g.drawString(f, String.format("滾輪捲動（%d／%d）", Math.min(total, scroll + visibleRows), total), left + 8, top + h - 18, TEXT_DIM, false);
        }
    }

    private int[] colX() {
        // 名次、玩家（寬）、隊伍、擊殺、助攻、傷害、存活、XP
        double[] frac = { 0, 0.07, 0.29, 0.42, 0.50, 0.62, 0.71, 0.80, 0.91 };
        int[] x = new int[frac.length];
        for (int i = 0; i < frac.length; i++) x[i] = left + 8 + (int) ((w - 16) * frac[i]);
        return x;
    }

    private static String trim(Font f, String s, int maxW) {
        if (f.width(s) <= maxW) return s;
        return f.plainSubstrByWidth(s, Math.max(0, maxW - f.width("…"))) + "…";
    }
}
