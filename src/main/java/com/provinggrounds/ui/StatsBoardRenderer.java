package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.block.StatsBoardBlockEntity;
import com.provinggrounds.network.StatsLeaderboardPacket;
import com.provinggrounds.network.StatsPersonalPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: StatsBoardRenderer.java
 * 目的: 畫數據看板上方的浮空文字（計畫書 B5，只在客戶端）。文字永遠面向看的人，只在 32 格內繪製。
 *   個人數據用伺服器送給本人的那一份；全服排行用附近同步來的排行，依本機選的欄位排序，顯示前 10 名，
 *   自己不在前 10 名時最下面多一行自己的名次。每個人看到的都是自己的畫面。
 */
public class StatsBoardRenderer implements BlockEntityRenderer<StatsBoardBlockEntity, StatsBoardRenderer.StatsBoardRenderState> {

    private static final double MAX_DIST = 32;
    private static final float SCALE = 0.025f;
    private static final int LINE_H = 10;
    private static final int GOLD = 0xFFE8D060, WHITE = 0xFFFFFFFF, DIM = 0xFFA0A8B8, BLUE = 0xFF80D0FF;
    /** 排行表各欄的 x 位移：名次、玩家、勝場、場數、擊殺、K/D、等級。 */
    private static final int[] COLS = { 0, 26, 120, 150, 180, 210, 245 };

    /** 一行文字：cells 依 xs 的位移排開，整行同色。 */
    private record Line(String[] cells, int[] xs, int color) {
        static Line of(String text, int color) { return new Line(new String[] { text }, new int[] { 0 }, color); }
        static Line row(String[] cells, int color) { return new Line(cells, COLS, color); }
    }

    private final Font font;
    // 文字只在資料或顯示狀態改變時重組（所有看板共用；每幀只畫，不重新排版）
    private int cachedVersion = -1;
    private List<Line> cachedLines = List.of();
    private int cachedWidth;

    public StatsBoardRenderer(BlockEntityRendererProvider.Context ctx) {
        this.font = ctx.font();
    }

    @Override
    public boolean shouldRenderOffScreen() { return true; }

    @Override
    public int getViewDistance() { return (int) MAX_DIST; }

    @Override
    public StatsBoardRenderState createRenderState() {
        return new StatsBoardRenderState();
    }

    @Override
    public void extractRenderState(StatsBoardBlockEntity be, StatsBoardRenderState state, float partialTicks,
                                   Vec3 cameraPos, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTicks, cameraPos, breakProgress);
        state.inRange = cameraPos.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) <= MAX_DIST * MAX_DIST;
        if (!state.inRange) return;
        Minecraft mc = Minecraft.getInstance();
        if (cachedVersion != ClientStatsBoard.version()) {
            cachedLines = ClientStatsBoard.showRanking() ? ranking(mc) : personal();
            int w = 0;
            for (Line l : cachedLines) w = Math.max(w, lineWidth(l));
            cachedWidth = w;
            cachedVersion = ClientStatsBoard.version();
        }
        state.lines = cachedLines;
        state.width = cachedWidth;
        state.bg = (int) (mc.options.getBackgroundOpacity(0.35f) * 255) << 24;
    }

    @Override
    public void submit(StatsBoardRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.inRange || state.lines.isEmpty()) return;
        pose.pushPose();
        pose.translate(0.5, 1.4 + state.lines.size() * LINE_H * SCALE, 0.5);
        pose.rotate(camera.orientation);
        pose.scale(-SCALE, -SCALE, SCALE);
        int x0 = -state.width / 2;
        for (int i = 0; i < state.lines.size(); i++) {
            Line l = state.lines.get(i);
            for (int c = 0; c < l.cells().length; c++) {
                collector.submitText(pose, x0 + l.xs()[c], i * LINE_H,
                    FormattedCharSequence.forward(l.cells()[c], Style.EMPTY),
                    false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, l.color(), c == 0 ? state.bg : 0, 0);
            }
        }
        pose.popPose();
    }

    public static class StatsBoardRenderState extends BlockEntityRenderState {
        public boolean inRange;
        public List<Line> lines = List.of();
        public int width;
        public int bg;
    }

    private int lineWidth(Line l) {
        int last = l.cells().length - 1;
        return l.xs()[last] + font.width(l.cells()[last]);
    }

    private static List<Line> personal() {
        List<Line> out = new ArrayList<>();
        StatsPersonalPacket p = ClientStatsBoard.personal();
        out.add(Line.of("大逃殺數據｜個人", GOLD));
        if (p == null) {
            out.add(Line.of("資料讀取中…", DIM));
        } else {
            double rate = p.games() == 0 ? 0 : 100.0 * p.wins() / p.games();
            out.add(Line.of(p.name(), WHITE));
            out.add(Line.of(String.format("等級 %d（距離下一級還差 %d XP）", p.level(), p.xpToNext()), WHITE));
            out.add(Line.of(String.format("場數 %d｜勝場 %d｜勝率 %.1f%%", p.games(), p.wins(), rate), WHITE));
            out.add(Line.of(String.format("擊殺 %d｜死亡 %d｜助攻 %d｜K/D %.2f", p.kills(), p.deaths(), p.assists(), p.kd()), WHITE));
            out.add(Line.of("單場最高擊殺 " + p.bestKills(), WHITE));
            out.add(Line.of(String.format("全服名次：勝場 第 %s 名｜擊殺 第 %s 名", rankText(p.rankWins()), rankText(p.rankKills())), BLUE));
        }
        out.add(Line.of("右鍵：切換到全服排行", DIM));
        return out;
    }

    private static String rankText(int r) { return r <= 0 ? "-" : String.valueOf(r); }

    private static List<Line> ranking(Minecraft mc) {
        List<Line> out = new ArrayList<>();
        int queue = ClientStatsBoard.sort().queue;
        out.add(Line.of("大逃殺數據｜全服排行（依" + ClientStatsBoard.sort().label + "）", GOLD));
        out.add(Line.row(queue >= 0 ? new String[] { "名次", "玩家", "段位", "積分", "場數", "勝場", "" }
            : new String[] { "名次", "玩家", "勝場", "場數", "擊殺", "K/D", "等級" }, DIM));
        List<StatsLeaderboardPacket.Entry> list = ClientStatsBoard.sorted();
        UUID self = mc.player != null ? mc.player.getUUID() : null;
        boolean selfShown = false;
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            StatsLeaderboardPacket.Entry e = list.get(i);
            boolean me = e.id().equals(self);
            selfShown |= me;
            out.add(Line.row(cells(i + 1, e), me ? GOLD : WHITE));
        }
        if (list.isEmpty()) out.add(Line.of("還沒有任何數據（站在看板附近幾秒後會更新）", DIM));
        if (!selfShown && self != null) {
            for (int i = 10; i < list.size(); i++) {
                if (list.get(i).id().equals(self)) {
                    out.add(Line.of("⋯", DIM));
                    out.add(Line.row(cells(i + 1, list.get(i)), GOLD));
                    break;
                }
            }
        }
        if (queue >= 0 && !selfShown && list.stream().noneMatch(e -> e.id().equals(self))) out.add(Line.of("你還沒打過這個排位", DIM));
        out.add(Line.of("右鍵：個人數據｜蹲下＋右鍵：換排序（含四種競技牌位）", DIM));
        return out;
    }

    private static String[] cells(int rank, StatsLeaderboardPacket.Entry e) {
        String name = e.name().length() > 16 ? e.name().substring(0, 16) : e.name();
        int queue = ClientStatsBoard.sort().queue;
        if (queue >= 0) {
            int rp = e.ranks()[queue * 3];
            return new String[] { rank + ".", name, com.provinggrounds.modes.br.RankSystem.Tier.forRp(rp).displayName, String.valueOf(rp),
                String.valueOf(e.ranks()[queue * 3 + 1]), String.valueOf(e.ranks()[queue * 3 + 2]), "" };
        }
        return new String[] { rank + ".", name, String.valueOf(e.wins()), String.valueOf(e.games()), String.valueOf(e.kills()),
            String.format("%.2f", e.kd()), String.valueOf(e.level()) };
    }
}
