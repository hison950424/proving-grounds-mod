package com.provinggrounds.ui;

import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.network.BRStatePacket;
import com.provinggrounds.network.KillFeedPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * 檔案: HUD.java
 * 目的: 遊戲中 overlay（只在客戶端執行）。CS2 / Valorant 深色風格。
 *   左上：小地圖（飛機、進行中），下方是縮圈階段與倒數 / 飛行剩餘 / 結算倒數（準備階段顯示登機倒數）
 *   右上：存活人數 / 隊伍數 / 復活牌，下方是擊殺資訊（最新的在最上面，淡出）
 *   中上：在圈外時紅字警告與距離
 *   中下：跳傘提示、淘汰提示
 */
public final class HUD {

    // 配色（ARGB）
    private static final int BG        = 0xEB0F141E; // #0F141E，透明度 92%
    private static final int ACCENT    = 0xFFE8D060; // 金黃強調色
    private static final int TEXT      = 0xFFFFFFFF;
    private static final int TEXT_DIM  = 0xFFA0A8B8;
    private static final int DANGER    = 0xFFE04848;
    private static final int PAD = 6;

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> render(g, width, height);

    private HUD() {}

    private static void render(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;
        Font font = mc.font;
        renderTaskProgress(g, font, w);
        BRStatePacket s = ClientBRState.get();
        if (s.phase() != ClientBRState.PHASE_PLANE && s.phase() != ClientBRState.PHASE_ACTIVE && !com.provinggrounds.client.ClientArenaState.active()) ClientTeamStatus.clear(); // 隊友資料只在大逃殺進行中有效
        if (s.phase() == ClientBRState.PHASE_NONE) return;

        // 每個元件照原本的位置畫，HudLayout 負責玩家自訂的位置、大小、開關（主選單「HUD 介面設定」）
        renderMinimap(g, font, s, mc, w, h);
        // 效能（spark 實測）：其他元件只有色塊與文字，合成一次繪圖送給顯示卡（drawManaged）
        g.drawManaged(() -> renderPanels(g, font, s, mc, w, h));
    }

    private static void renderPanels(GuiGraphics g, Font font, BRStatePacket s, Minecraft mc, int w, int h) {
        if (HudLayout.push(g, HudLayout.El.ZONE, w, h)) { renderZone(g, font, s, 82); HudLayout.pop(g); }
        if ((s.phase() == ClientBRState.PHASE_PLANE || s.phase() == ClientBRState.PHASE_ACTIVE) && HudLayout.push(g, HudLayout.El.TEAM_STATUS, w, h)) {
            ClientTeamStatus.render(g, font, HudLayout.El.TEAM_STATUS.defaultBox(w, h).x(), HudLayout.El.TEAM_STATUS.defaultBox(w, h).y(), ClientTeamStatus.mates());
            HudLayout.pop(g);
        }
        if (HudLayout.push(g, HudLayout.El.ALIVE, w, h)) { renderAlive(g, font, s, w); HudLayout.pop(g); }
        if (HudLayout.push(g, HudLayout.El.BR_FEED, w, h)) { renderKillFeed(g, font, w, 36); HudLayout.pop(g); }
        if (HudLayout.push(g, HudLayout.El.OUTSIDE, w, h)) { renderOutsideWarning(g, font, s, mc.player, w); HudLayout.pop(g); }
        if (HudLayout.push(g, HudLayout.El.HINT, w, h)) { renderHint(g, font, s, mc.player, w, h); HudLayout.pop(g); }
    }

    // ── 右上：存活人數 ──────────────────────────────────────────────────────

    /** 存活與隊伍指示器的縮放（原本的 65%，也就是縮小 35%）。 */
    private static final float ALIVE_SCALE = 0.65f;

    /** 右上角（貼齊）：存活人數 / 隊伍數 / 身上的復活牌。回傳下方可用的 y（擊殺資訊接在下面）。 */
    private static int renderAlive(GuiGraphics g, Font font, BRStatePacket s, int w) {
        if (s.phase() == ClientBRState.PHASE_PREPARING) return 8;
        boolean cards = s.cardsHeld() > 0;
        int boxW = 96, boxH = cards ? 47 : 34;
        // 以右上角為原點縮小，畫在 (-boxW, 0) ～ (0, boxH)，整塊貼齊螢幕右上角
        g.pose().pushPose();
        g.pose().translate(w, 0, 0);
        g.pose().scale(ALIVE_SCALE, ALIVE_SCALE, 1);
        int x = -boxW, y = 0;
        panel(g, x, y, boxW, boxH);
        g.drawString(font, Tr.t("hud.alive"), x + PAD + 2, y + PAD, TEXT_DIM, false);
        g.drawString(font, String.valueOf(s.alivePlayers()), x + PAD + 30, y + PAD, TEXT, false);
        g.drawString(font, Tr.t("hud.teams"), x + PAD + 2, y + PAD + 13, TEXT_DIM, false);
        g.drawString(font, String.valueOf(s.aliveTeams()), x + PAD + 30, y + PAD + 13, TEXT, false);
        if (cards) {
            g.drawString(font, Tr.t("hud.cards"), x + PAD + 2, y + PAD + 26, TEXT_DIM, false);
            g.drawString(font, "×" + s.cardsHeld(), x + PAD + 42, y + PAD + 26, ACCENT, false);
        }
        g.pose().popPose();
        return Math.round(boxH * ALIVE_SCALE) + 4;
    }

    // ── 左上：小地圖 ────────────────────────────────────────────────────────

    private static final int MINIMAP = 72;          // 小地圖邊長（GUI 像素；原本 96，縮小 25%）
    private static final double MINIMAP_SPAN = 192; // 小地圖顯示的範圍（格）

    /** 遊戲中（飛機、進行中）在左上角畫小地圖，北方朝上、自己在中間。回傳下方可用的 y。 */
    private static void renderMinimap(GuiGraphics g, Font font, BRStatePacket s, Minecraft mc, int sw, int sh) {
        if (s.phase() != ClientBRState.PHASE_PLANE && s.phase() != ClientBRState.PHASE_ACTIVE) return;
        if (!HudLayout.enabled(HudLayout.El.MINIMAP)) return;
        net.minecraft.world.entity.Entity cam = mc.getCameraEntity();
        if (cam == null) return;
        // 小地圖用了裁切範圍（scissor，不吃平移縮放），所以直接用自訂後的方框算出位置與邊長
        HudLayout.Box box = HudLayout.box(HudLayout.El.MINIMAP, sw, sh);
        int x = box.x() + 2, y = box.y() + 2; // 外框 2 像素：預設整塊貼齊螢幕左上角
        int size = Math.max(16, box.w() - 4);
        HudLayout.beginAlpha(g, HudLayout.El.MINIMAP); // 文字／背景透明度（HUD 介面設定）
        g.fill(x - 2, y - 2, x + size + 2, y + size + 2, BG);
        MapRender.View v = new MapRender.View(x, y, size, size,
            cam.getX() - MINIMAP_SPAN / 2, cam.getZ() - MINIMAP_SPAN / 2, MINIMAP_SPAN);
        g.enableScissor(x, y, x + size, y + size);
        MapRender.drawTerrain(g, v);
        if (s.nextRadius() >= 0) MapRender.drawCircle(g, v, s.nextCx(), s.nextCz(), s.nextRadius(), MapRender.NEXT_ZONE, 0.65f, true); // 下一圈 = 白圈粗度的 65%（計畫書 6 A11）
        ClientBRState.SmoothCircle sc = ClientBRState.smoothCircle();
        MapRender.drawCircle(g, v, sc.cx(), sc.cz(), sc.radius(), MapRender.ZONE, 1, false);
        MapRender.drawMarkers(g, font, v, false);
        if (s.selfState() != ClientBRState.SELF_DEAD && s.selfState() != ClientBRState.SELF_NONE) {
            MapRender.drawSelf(g, font, v, cam.getX(), cam.getZ(), cam.getYRot());
        }
        g.disableScissor();
        String north = Tr.t("hud.north");
        g.drawString(font, north, x + (size - font.width(north)) / 2, y + 2, ACCENT, true);
        g.flush();
        HudLayout.endAlpha(g);
    }

    /** 左上、小地圖下方：縮圈時間（準備階段顯示登機倒數）。 */
    private static void renderZone(GuiGraphics g, Font font, BRStatePacket s, int topY) {
        String title, line;
        int lineColor = TEXT;
        switch (s.phase()) {
            case ClientBRState.PHASE_PREPARING -> {
                title = Tr.t("mode.br");
                line = Tr.t("hud.boarding", s.seconds());
            }
            case ClientBRState.PHASE_PLANE -> {
                title = Tr.t("hud.flying");
                line = Tr.t("hud.remaining", s.seconds());
            }
            case ClientBRState.PHASE_ACTIVE -> {
                title = s.stage() > s.totalStages() ? Tr.t("hud.final_circle") : Tr.t("hud.stage", s.stage(), s.totalStages());
                if (s.nextRadius() < 0) {
                    line = Tr.t("hud.final_zone");
                    lineColor = DANGER;
                } else if (s.shrinking()) {
                    line = Tr.t("hud.shrinking", mmss(s.seconds()));
                    lineColor = DANGER;
                } else {
                    line = Tr.t("hud.shrink_in", mmss(s.seconds()));
                }
            }
            case ClientBRState.PHASE_ENDING -> {
                title = Tr.t("hud.ended");
                line = Tr.t("hud.return_in", s.seconds());
            }
            default -> { return; }
        }
        int boxW = Math.max(MINIMAP, Math.max(font.width(title), font.width(line)) + PAD * 2 + 4);
        int x = 0, y = topY; // 跟小地圖一樣貼齊左邊
        panel(g, x, y, boxW, 34);
        g.drawString(font, title, x + PAD + 2, y + PAD, ACCENT, false);
        g.drawString(font, line, x + PAD + 2, y + PAD + 13, lineColor, false);
    }

    // ── 中上：圈外警告 ──────────────────────────────────────────────────────

    private static void renderOutsideWarning(GuiGraphics g, Font font, BRStatePacket s, LocalPlayer player, int w) {
        if (s.phase() != ClientBRState.PHASE_ACTIVE || s.radius() < 0) return; // -1 = 沒有圈；最終圈半徑可以是 0
        if (s.selfState() == ClientBRState.SELF_DEAD || s.selfState() == ClientBRState.SELF_NONE) return;
        double dist = Math.hypot(player.getX() - s.cx(), player.getZ() - s.cz()) - s.radius();
        if (dist <= 0) return;
        String msg = Tr.t("hud.outside", (int) Math.ceil(dist));
        int boxW = font.width(msg) + PAD * 2;
        int x = (w - boxW) / 2, y = 36; // 指北針下方
        // 閃爍的紅色邊條
        boolean blink = (System.currentTimeMillis() / 400) % 2 == 0;
        g.fill(x, y, x + boxW, y + 20, BG);
        g.fill(x, y + 18, x + boxW, y + 20, blink ? DANGER : 0x80E04848);
        g.drawString(font, msg, x + PAD, y + 6, DANGER, false);
    }

    // ── 中下：提示 ──────────────────────────────────────────────────────────

    /** 登機的時間（客戶端時鐘），用來顯示「幾秒後可跳傘」。 */
    private static long planeSinceMs;
    private static int lastSelfState = -1;

    /** 登機後還要等幾秒才能跳（0 = 可以跳）。秒數來自伺服器同步的 board_lock_seconds。 */
    private static int boardLockLeft() {
        int lock;
        try { lock = com.provinggrounds.config.PGConfig.SERVER.boardLockSeconds.get(); }
        catch (IllegalStateException e) { lock = 5; }
        long left = lock * 1000L - (System.currentTimeMillis() - planeSinceMs);
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    private static void renderHint(GuiGraphics g, Font font, BRStatePacket s, LocalPlayer player, int w, int h) {
        if (s.selfState() != lastSelfState) {
            if (s.selfState() == ClientBRState.SELF_PLANE) planeSinceMs = System.currentTimeMillis();
            lastSelfState = s.selfState();
        }
        String hint = switch (s.selfState()) {
            case ClientBRState.SELF_PLANE -> boardLockLeft() > 0
                ? Tr.t("hud.hint.plane_locked", boardLockLeft())
                : Tr.t("hud.hint.plane", jumpKey());
            case ClientBRState.SELF_GLIDE -> Tr.t("hud.hint.glide", jumpKey());
            case ClientBRState.SELF_FREEFALL -> Tr.t("hud.hint.freefall", jumpKey());
            case ClientBRState.SELF_CHUTE -> Tr.t("hud.hint.chute", jumpKey());
            case ClientBRState.SELF_DOWNED -> Tr.t("hud.hint.downed", mmss(s.timerSeconds()));
            case ClientBRState.SELF_DEAD -> switch (s.timerKind()) {
                case ClientBRState.TIMER_CARD_GROUND -> s.timerSeconds() >= 0
                    ? Tr.t("hud.hint.card_ground", mmss(s.timerSeconds()))
                    : Tr.t("hud.hint.card_ground_nolimit");
                case ClientBRState.TIMER_FINAL -> Tr.t("hud.hint.final");
                case ClientBRState.TIMER_CARD_HELD -> Tr.t("hud.hint.card_held");
                default -> Tr.t("hud.hint.dead");
            };
            default -> null;
        };
        if (player != null && ClientSkydive.isLocallyLanded(player)
                && (s.selfState() == ClientBRState.SELF_GLIDE || s.selfState() == ClientBRState.SELF_FREEFALL
                    || s.selfState() == ClientBRState.SELF_CHUTE)) {
            hint = null; // 腳剛落地立即隱藏跳傘提示
        }
        // 高於原版 ActionBar（h - 68）與切換物品名稱（h - 59），避免上下提示文字重疊堆疊
        int y = h - 92;
        if (hint != null) {
            boolean downed = s.selfState() == ClientBRState.SELF_DOWNED;
            int color = downed ? DANGER : s.selfState() == ClientBRState.SELF_DEAD ? TEXT_DIM : TEXT;
            int boxW = font.width(hint) + PAD * 2 + 4;
            int x = (w - boxW) / 2;
            panel(g, x, y, boxW, 20);
            g.drawString(font, hint, x + PAD + 2, y + 6, color, false);
        }
        renderProgress(g, font, s, w, y - 26);
    }

    /** 讀條：扶起隊友 / 被扶起 / 啟動祭壇。 */
    private static void renderProgress(GuiGraphics g, Font font, BRStatePacket s, int w, int y) {
        String label = switch (s.progressKind()) {
            case ClientBRState.PROGRESS_REVIVING -> Tr.t("hud.progress.reviving");
            case ClientBRState.PROGRESS_BEING_REVIVED -> Tr.t("hud.progress.being_revived");
            case ClientBRState.PROGRESS_ALTAR -> Tr.t("hud.progress.altar");
            default -> null;
        };
        if (label == null) return;
        int boxW = 160, x = (w - boxW) / 2;
        panel(g, x, y, boxW, 22);
        g.drawString(font, label, x + PAD + 2, y + 3, TEXT, false);
        int barX = x + PAD + 2, barW = boxW - PAD * 2 - 4, barY = y + 15;
        float p = Math.max(0f, Math.min(1f, s.progress()));
        g.fill(barX, barY, barX + barW, barY + 3, 0xFF2A3344);
        g.fill(barX, barY, barX + (int) (barW * p), barY + 3, ACCENT);
    }

    // ── 右上、存活人數下方：擊殺資訊（最新的在最上面） ──────────────────────

    private static void renderKillFeed(GuiGraphics g, Font font, int w, int topY) {
        ClientBRState.KillEntry[] kills = ClientBRState.kills();
        long now = System.currentTimeMillis();
        int y = topY;
        for (ClientBRState.KillEntry k : kills) {
            long age = now - k.timeMs();
            float alpha = age > ClientBRState.KILL_SHOW_MS - 1000
                ? Math.max(0f, (ClientBRState.KILL_SHOW_MS - age) / 1000f) : 1f;
            if (alpha <= 0.05f) continue;
            KillFeedPacket d = k.data();
            // 淘汰：「擊殺者 ▸ 被殺者」（非玩家致死：「☠ 被殺者」）；擊倒：「擊倒者 擊倒 被擊倒者」（非玩家：「倒地 被擊倒者」）
            String sep = d.knock()
                ? (d.killer().isEmpty() ? Tr.t("hud.feed.downed") + " " : " " + Tr.t("hud.feed.knock") + " ")
                : (d.killer().isEmpty() ? "☠ " : "  ▸  ");
            String marks = d.headshot() ? " ◎" : ""; // 爆頭
            String killer = AiTierLabel.decorate(d.killer()), victim = AiTierLabel.decorate(d.victim());
            int wKiller = font.width(killer);
            int wSep = font.width(sep);
            int wVictim = font.width(victim + marks);
            int boxW = wKiller + wSep + wVictim + PAD * 2;
            int x = w - boxW - 8;
            g.fill(x, y, x + boxW, y + 14, withAlpha(BG, alpha * 0.92f));
            int tx = x + PAD;
            if (!d.killer().isEmpty()) {
                g.drawString(font, killer, tx, y + 3, withAlpha(0xFF000000 | ClientTeamColors.colorFor(d.killer(), d.killerColor()), alpha), false);
                tx += wKiller;
            }
            g.drawString(font, sep, tx, y + 3, withAlpha(TEXT_DIM, alpha), false);
            tx += wSep;
            g.drawString(font, victim, tx, y + 3, withAlpha(0xFF000000 | ClientTeamColors.colorFor(d.victim(), d.victimColor()), alpha), false);
            if (!marks.isEmpty()) g.drawString(font, marks, tx + font.width(victim), y + 3, withAlpha(0xFFFFD040, alpha), false);
            y += 16;
        }
    }

    // ── 繪圖小工具 ──────────────────────────────────────────────────────────

    // ── 血條（取代原版愛心，由 ClientForgeEvents 呼叫）

    private static final int HP_BG   = 0xC0101018;
    private static final int HP_HIGH = 0xFF4CC864; // 綠
    private static final int HP_MID  = 0xFFE8C040; // 黃
    private static final int HP_LOW  = 0xFFE04848; // 紅
    private static final int HP_ABSORB = 0xFFF0D030; // 黃：額外生命值

    /**
     * 在原版愛心的位置（快捷欄左上方）畫數字血條：寬 81、高 9，中間顯示「目前 / 最大」。
     * @param leftHeight 原版左側元素目前的高度（離畫面底部的距離）
     */
    public static void renderHealthBar(GuiGraphics g, Font font, LocalPlayer player, int w, int h, int leftHeight) {
        int x = w / 2 - 91, y = h - leftHeight, bw = 81, bh = 9;
        float max = Math.max(1f, player.getMaxHealth());
        float hp = Math.max(0f, Math.min(player.getHealth(), max));
        float ratio = hp / max;
        int color = ratio > 0.5f ? HP_HIGH : ratio > 0.25f ? HP_MID : HP_LOW;
        if (ClientBRState.get().selfState() == ClientBRState.SELF_DOWNED) color = HP_LOW;

        g.fill(x - 1, y - 1, x + bw + 1, y + bh + 1, HP_BG);
        g.fill(x, y, x + Math.round(bw * ratio), y + bh, color);
        DeltaBar.HP.update(hp, max, 0);
        if (!Float.isNaN(DeltaBar.HP.gainFrom())) {
            g.fill(x + Math.round(bw * DeltaBar.HP.gainFrom() / max), y, x + Math.round(bw * ratio), y + bh, 0xFFB8FFC8);
        }
        if (!Float.isNaN(DeltaBar.HP.lossTop())) {
            g.fill(x + Math.round(bw * ratio), y, x + Math.round(bw * Math.min(max, DeltaBar.HP.lossTop()) / max), y + bh, 0xFFFFFFFF);
        }
        float absorb = player.getAbsorptionAmount();
        if (absorb > 0) { // 額外生命值（護盾泡泡等）：黃色，接在血量後面；超出的部分從頭疊上去
            int start = Math.round(bw * ratio);
            int len = Math.round(bw * Math.min(1f, absorb / max));
            int end = Math.min(bw, start + len);
            g.fill(x + start, y, x + end, y + bh, HP_ABSORB);
            int over = start + len - bw;
            if (over > 0) g.fill(x, y, x + Math.min(bw, over), y + bh, HP_ABSORB);
        }
        String text = (int) Math.ceil(hp) + (absorb > 0 ? "+" + (int) Math.ceil(absorb) : "") + " / " + (int) Math.ceil(max);
        g.drawString(font, text, x + (bw - font.width(text)) / 2, y + 1, TEXT, true);
    }

    /** 畫面上方中央的耗時背景作業進度條（大逃殺／團隊地圖生成、光照修復、俯視圖、掃描共用）。 */
    private static void renderTaskProgress(GuiGraphics g, Font font, int w) {
        var snap = com.provinggrounds.client.ClientTaskProgress.snapshot();
        if (snap == null) return;
        float a = snap.alpha();
        if (a <= 0.04f) return;
        int boxW = Math.min(250, w - 24);
        int boxH = 30;
        int x = (w - boxW) / 2;
        int y = 8;

        g.fill(x - 1, y - 1, x + boxW + 1, y + boxH + 1, withAlpha(0xFF2A3344, a));
        g.fill(x, y, x + boxW, y + boxH, withAlpha(BG, a * 0.94f));
        int titleColor = snap.done() ? 0xFF4CC864 : ACCENT;
        g.fill(x, y, x + 2, y + boxH, withAlpha(titleColor, a));

        String pctText = Math.round(snap.progress() * 100f) + "%";
        g.drawString(font, snap.title(), x + 6, y + 4, withAlpha(titleColor, a), false);
        g.drawString(font, pctText, x + boxW - font.width(pctText) - 6, y + 4, withAlpha(TEXT, a), false);

        int barX = x + 6, barY = y + 15, barW = boxW - 12, barH = 4;
        g.fill(barX, barY, barX + barW, barY + barH, withAlpha(0xFF1F2736, a));
        int fillW = Math.max(2, Math.round(barW * snap.progress()));
        g.fill(barX, barY, barX + fillW, barY + barH, withAlpha(snap.done() ? 0xFF4CC864 : 0xFF4AB8FF, a));

        String stage = font.width(snap.stage()) > barW
            ? font.plainSubstrByWidth(snap.stage(), Math.max(0, barW - font.width("…"))) + "…"
            : snap.stage();
        g.drawString(font, stage, x + 6, y + 21, withAlpha(TEXT_DIM, a), false);
    }

    /** 深色面板 + 左側金黃強調條。 */
    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BG);
        g.fill(x, y, x + 2, y + h, ACCENT);
    }

    private static int withAlpha(int argb, float alpha) {
        int a = (int) (((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, alpha)));
        a = Math.max(a, 5); // 字型繪製時 alpha < 4 會被當成不透明，保留下限
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** 跳躍鍵的名稱（玩家改過按鍵時跟著變，預設「空白鍵」）。 */
    private static String jumpKey() {
        return " " + Minecraft.getInstance().options.keyJump.getTranslatedKeyMessage().getString() + " ";
    }

    private static String mmss(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
