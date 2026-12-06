package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.modes.br.RankSystem;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ServerStatsRequestPacket;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/**
 * 檔案: ServerStatsScreen.java
 * 目的: 主選單「查看伺服器數據」。兩個分頁：
 *   個人數據：自己在每一個模式的所有累計數據（可捲動）。
 *   全服排行榜：選一個模式與排序欄位，列出所有玩家（可捲動；自己用黃色，另外在底部固定顯示）。
 *   資料開啟時向伺服器要一次（按「重新整理」可再要一次）。
 */
public final class ServerStatsScreen extends Screen {

    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT = 0xFFFFFFFF,
        DIM = 0xFFA0A8B8, HEAD = 0xFF80D0FF;

    /** 模式：資料鍵、名稱、類型（0 一般、1 排位、2 迷你死鬥、3 跑庫塔）。 */
    private record Mode(String key, String name, int type) {}

    private static final List<Mode> MODES = List.of(
        new Mode("br", "大逃殺（合計）", 0), new Mode("br_casual", "大逃殺娛樂", 0),
        new Mode("solo", "大逃殺競技・單排", 1), new Mode("duo", "大逃殺競技・雙排", 1),
        new Mode("trio", "大逃殺競技・三排", 1), new Mode("squad", "大逃殺競技・四排", 1),
        new Mode("tdm", "團隊死鬥", 0), new Mode("dom", "據點爭奪", 0), new Mode("gk", "槍王之王", 0),
        new Mode("minidm", "迷你死鬥", 2), new Mode("parkour", "跑庫塔", 3));

    /** 排行表的一欄：標題、取值（也用來排序）、顯示文字、是否越小越好。 */
    private record Col(String title, ToDoubleFunction<CompoundTag> value, java.util.function.Function<CompoundTag, String> text, boolean ascending) {}

    private static List<CompoundTag> players = List.of();
    private static boolean loaded;
    private static int version;

    private final Screen parent;
    private boolean ranking;
    private int mode, sortCol, scroll, seen = -1;
    private int left, top, panelW, panelH;

    public ServerStatsScreen(Screen parent) {
        super(Component.literal("伺服器數據"));
        this.parent = parent;
        loaded = false;
        PGNetwork.sendToServer(new ServerStatsRequestPacket());
    }

    public static void receive(CompoundTag data) {
        ListTag l = data.getListOrEmpty("players");
        List<CompoundTag> list = new ArrayList<>(l.size());
        for (int i = 0; i < l.size(); i++) list.add(l.getCompoundOrEmpty(i));
        players = list;
        loaded = true;
        version++;
    }

    @Override
    protected void init() {
        panelW = Math.min(460, width - 16);
        panelH = Math.min(280, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        addRenderableWidget(new PGButton(left + 10, top + 22, 80, 16, Component.literal("個人數據"), !ranking, false,
            () -> { ranking = false; scroll = 0; rebuildWidgets(); }));
        addRenderableWidget(new PGButton(left + 94, top + 22, 80, 16, Component.literal("全服排行榜"), ranking, false,
            () -> { ranking = true; scroll = 0; rebuildWidgets(); }));
        if (ranking) {
            List<String> names = MODES.stream().map(Mode::name).toList();
            int bx = left + 182, by = top + 22;
            addRenderableWidget(new PGButton(bx, by, 130, 16, Component.literal(MODES.get(mode).name() + " ▾"), false, false,
                () -> Dropdown.open(bx, by + 16, 130, names, mode, i -> { mode = i; sortCol = 0; scroll = 0; rebuildWidgets(); })));
            List<String> cols = columns(MODES.get(mode)).stream().map(Col::title).toList();
            if (sortCol >= cols.size()) sortCol = 0;
            int sx = left + 316;
            addRenderableWidget(new PGButton(sx, by, 90, 16, Component.literal("排序：" + cols.get(sortCol) + " ▾"), false, false,
                () -> Dropdown.open(sx, by + 16, 90, cols, sortCol, i -> { sortCol = i; scroll = 0; rebuildWidgets(); })));
        }
        addRenderableWidget(new PGButton(left + 10, top + panelH - 22, 64, 16, Component.literal("返回"), false, false, this::onClose));
        addRenderableWidget(new PGButton(left + 80, top + panelH - 22, 64, 16, Component.literal("重新整理"), false, false,
            () -> PGNetwork.sendToServer(new ServerStatsRequestPacket())));
    }

    // ── 資料 ────────────────────────────────────────────────────────────────

    private static CompoundTag stats(CompoundTag p, Mode m) {
        return m.type() == 1 ? p.getCompoundOrEmpty("ranks").getCompoundOrEmpty(m.key()) : p.getCompoundOrEmpty("modes").getCompoundOrEmpty(m.key());
    }

    /** 競技排位的擊殺等數據存在 modes 的 br_ranked_<鍵>。 */
    private static CompoundTag combat(CompoundTag p, Mode m) {
        return p.getCompoundOrEmpty("modes").getCompoundOrEmpty(m.type() == 1 ? "br_ranked_" + m.key() : m.key());
    }

    private static double kd(CompoundTag s) {
        int d = s.getIntOr("deaths", 0);
        return d == 0 ? s.getIntOr("kills", 0) : (double) s.getIntOr("kills", 0) / d;
    }

    private static double winRate(CompoundTag s) {
        int g = s.getIntOr("games", 0);
        return g == 0 ? 0 : 100.0 * s.getIntOr("wins", 0) / g;
    }

    private static Col num(String title, java.util.function.Function<CompoundTag, CompoundTag> src, String key) {
        return new Col(title, p -> src.apply(p).getDoubleOr(key, 0.0), p -> String.valueOf(Math.round(src.apply(p).getDoubleOr(key, 0.0))), false);
    }

    private static List<Col> columns(Mode m) {
        List<Col> out = new ArrayList<>();
        if (m.type() == 3) {
            out.add(new Col("最佳秒數", p -> p.contains("parkour_best") ? p.getLongOr("parkour_best", 0L) : Double.MAX_VALUE,
                p -> p.contains("parkour_best") ? String.format("%.2f", p.getLongOr("parkour_best", 0L) / 20.0) : "-", true));
            out.add(num("完成次數", p -> stats(p, m), "games"));
            return out;
        }
        if (m.type() == 1) {
            out.add(num("積分", p -> stats(p, m), "rp"));
            out.add(new Col("段位", p -> stats(p, m).getIntOr("rp", 0), p -> RankSystem.Tier.forRp(stats(p, m).getIntOr("rp", 0)).displayName, false));
            out.add(num("最高分", p -> stats(p, m), "peak_rp"));
            out.add(num("場數", p -> stats(p, m), "games"));
            out.add(num("勝場", p -> stats(p, m), "wins"));
        } else if (m.type() == 0) {
            out.add(num("勝場", p -> combat(p, m), "wins"));
            out.add(num("場數", p -> combat(p, m), "games"));
        }
        if (m.type() != 2) out.add(new Col("勝率%", p -> winRate(stats(p, m)), p -> String.format("%.0f", winRate(stats(p, m))), false));
        out.add(num("擊殺", p -> combat(p, m), "kills"));
        out.add(num("死亡", p -> combat(p, m), "deaths"));
        if (m.type() != 2) out.add(num("助攻", p -> combat(p, m), "assists"));
        out.add(new Col("K/D", p -> kd(combat(p, m)), p -> String.format("%.2f", kd(combat(p, m))), false));
        out.add(num("傷害", p -> combat(p, m), "damage"));
        if (m.type() != 2) out.add(num("單場最高", p -> combat(p, m), "best_kills"));
        return out;
    }

    private static boolean played(CompoundTag p, Mode m) {
        if (m.type() == 3) return p.contains("parkour_best") || stats(p, m).getIntOr("games", 0) > 0;
        CompoundTag c = combat(p, m);
        return stats(p, m).getIntOr("games", 0) > 0 || c.getIntOr("kills", 0) > 0 || c.getIntOr("deaths", 0) > 0;
    }

    private UUID selfId() { return minecraft != null && minecraft.player != null ? minecraft.player.getUUID() : null; }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    private record Row(String[] cells, int color) {}

    private List<Row> personalRows() {
        List<Row> out = new ArrayList<>();
        CompoundTag me = null;
        UUID self = selfId();
        for (CompoundTag p : players) if (java.util.Objects.equals(p.read("id", UUIDUtil.CODEC).orElse(null), self)) me = p;
        if (me == null) return out;
        out.add(new Row(new String[] { me.getStringOr("name", "") + "　等級 " + me.getIntOr("level", 0) + "　XP " + me.getLongOr("xp", 0L)
            + "　總擊殺 " + me.getIntOr("kills", 0) + "／死亡 " + me.getIntOr("deaths", 0) + "／助攻 " + me.getIntOr("assists", 0) + "／勝場 " + me.getIntOr("wins", 0) }, ACCENT));
        for (Mode m : MODES) {
            out.add(new Row(new String[] { "◆ " + m.name() }, HEAD));
            StringBuilder line = new StringBuilder();
            int n = 0;
            for (Col c : columns(m)) {
                line.append(c.title()).append(' ').append(c.text().apply(me)).append("　");
                if (++n % 5 == 0) { out.add(new Row(new String[] { "　" + line }, TEXT)); line.setLength(0); }
            }
            if (line.length() > 0) out.add(new Row(new String[] { "　" + line }, TEXT));
        }
        return out;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.text(font, "伺服器數據", left + 10, top + 8, ACCENT, false);
        int x = left + 10, y = top + 44, h = panelH - 44 - 28;
        if (!loaded) {
            g.text(font, "資料讀取中…", x, y, DIM, false);
        } else if (ranking) {
            renderRanking(g, x, y, h);
        } else {
            List<Row> rows = personalRows();
            scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - h / 10)));
            for (int i = scroll; i < rows.size() && (i - scroll) < h / 10; i++) {
                g.text(font, rows.get(i).cells()[0], x, y + (i - scroll) * 10, rows.get(i).color(), false);
            }
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        Dropdown.render(g, font, mouseX, mouseY, height);
    }

    private void renderRanking(GuiGraphicsExtractor g, int x, int y, int h) {
        Mode m = MODES.get(mode);
        List<Col> cols = columns(m);
        if (sortCol >= cols.size()) sortCol = 0;
        Col sort = cols.get(sortCol);
        Comparator<CompoundTag> order = Comparator.comparingDouble(sort.value());
        if (!sort.ascending()) order = order.reversed();
        List<CompoundTag> list = new ArrayList<>(players.stream().filter(p -> played(p, m)).toList());
        list.sort(order);

        int nameX = x + 22, colX = x + 108, colW = (panelW - 128) / Math.max(1, cols.size());
        g.text(font, "名次", x, y, DIM, false);
        g.text(font, "玩家", nameX, y, DIM, false);
        for (int c = 0; c < cols.size(); c++) g.text(font, cols.get(c).title(), colX + c * colW, y, c == sortCol ? ACCENT : DIM, false);
        if (list.isEmpty()) {
            g.text(font, "這個模式還沒有任何數據", x, y + 14, DIM, false);
            return;
        }
        UUID self = selfId();
        int visible = Math.max(1, h / 10 - 3);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, list.size() - visible)));
        for (int i = scroll; i < list.size() && i - scroll < visible; i++) {
            drawPlayer(g, list.get(i), i + 1, cols, x, y + 12 + (i - scroll) * 10, nameX, colX, colW, self);
        }
        for (int i = 0; i < list.size(); i++) {
            if (java.util.Objects.equals(list.get(i).read("id", UUIDUtil.CODEC).orElse(null), self)) { // 自己的名次固定顯示在底部
                int by = y + h - 10;
                g.fill(x, by - 3, left + panelW - 10, by - 2, BORDER);
                drawPlayer(g, list.get(i), i + 1, cols, x, by, nameX, colX, colW, self);
                break;
            }
        }
    }

    private void drawPlayer(GuiGraphicsExtractor g, CompoundTag p, int rank, List<Col> cols, int x, int y, int nameX, int colX, int colW, UUID self) {
        int color = java.util.Objects.equals(p.read("id", UUIDUtil.CODEC).orElse(null), self) ? ACCENT : TEXT;
        g.text(font, rank + ".", x, y, color, false);
        g.text(font, font.plainSubstrByWidth(p.getStringOr("name", ""), 82), nameX, y, color, false);
        for (int c = 0; c < cols.size(); c++) {
            g.text(font, font.plainSubstrByWidth(cols.get(c).text().apply(p), colW - 2), colX + c * colW, y, color, false);
        }
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    @Override
    public void tick() {
        if (seen != version) { seen = version; }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (Dropdown.mouseClicked(event.x(), event.y(), height)) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double delta) {
        if (Dropdown.isOpen()) return Dropdown.mouseScrolled(delta);
        scroll = Math.max(0, scroll - (int) Math.signum(delta) * 3);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE && Dropdown.isOpen()) { Dropdown.close(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Dropdown.close();
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
