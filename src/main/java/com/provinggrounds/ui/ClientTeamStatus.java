package com.provinggrounds.ui;

import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.network.TeamStatusPacket;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/**
 * 檔案: ClientTeamStatus.java
 * 目的: 隊友血量與護甲抬頭顯示（大逃殺；只在客戶端）。
 *   資料由伺服器 TeamStatusPacket 每 0.5 秒送來（隊友，不含自己，依隊內編號由小到大，由上到下排）。
 *   位置、大小、透明度：HudLayout.El.TEAM_STATUS（HUD 介面設定「版面」分頁）；
 *   顯示哪些資訊：客戶端設定 [ui] team_hud_*（HUD 介面設定「其他」分頁）。預設在左上小地圖右側緊貼，
 *   但位置是獨立的（小地圖調大小時不會自動跟著移）。
 */
public final class ClientTeamStatus {

    private static List<TeamStatusPacket.Entry> mates = List.of();

    private ClientTeamStatus() {}

    public static void receive(List<TeamStatusPacket.Entry> list) {
        mates = List.copyOf(list);
    }

    public static void clear() {
        mates = List.of();
    }

    public static List<TeamStatusPacket.Entry> mates() {
        return mates;
    }

    static final int ROW_H = 12, ROW_GAP = 1;
    private static final int BG = 0xB00F141E, TEXT = 0xFFFFFFFF, DIM = 0xFFA0A8B8, DANGER = 0xFFE04848;
    private static final int HP_OK = 0xFF58D068;
    static final int NAME_W = 52, BAR_W = 30, SHIELD_W = 24, TAG_W = 40;
    private static final int CMD_COLOR = 0xFF40E0FF;

    /** 畫隊友列；(x, y) 是左上角（HUD 套用位置與縮放後的原始座標）。回傳畫了幾列。 */
    public static int render(GuiGraphics g, Font font, int x, int y, List<TeamStatusPacket.Entry> list) {
        PGClientConfig c = PGClientConfig.CLIENT;
        boolean num = c.teamHudNumber.get(), name = c.teamHudName.get(), hpText = c.teamHudHpText.get(), armor = c.teamHudArmor.get();
        int n = 0;
        boolean tag = list.stream().anyMatch(e -> e.cmd() > 0); // 團隊模式：有自己指揮的 AI 才多一欄「你指揮」
        for (TeamStatusPacket.Entry e : list) {
            int ry = y + n * (ROW_H + ROW_GAP);
            n++;
            int cx = x + 2;
            int w = rowWidth(num, name, armor) + (tag ? TAG_W : 0);
            g.fill(x, ry, x + w, ry + ROW_H, BG);
            boolean ok = e.state() == TeamStatusPacket.ALIVE;
            boolean downed = e.state() == TeamStatusPacket.DOWNED;
            int nameColor = ok ? TEXT : downed ? DANGER : DIM;
            if (tag && e.cmd() > 0) g.drawString(font, "你指揮" + e.cmd(), x + w - TAG_W + 2, ry + 2, CMD_COLOR, false);
            if (num) {
                if (e.number() > 0) g.drawString(font, String.valueOf(e.number()), cx, ry + 2, nameColor, false);
                cx += 8;
            }
            if (name) {
                g.drawString(font, font.plainSubstrByWidth(e.name(), NAME_W), cx, ry + 2, e.cmd() > 0 && ok ? CMD_COLOR : nameColor, false);
                cx += NAME_W + 2;
            }
            if (e.state() == TeamStatusPacket.DEAD || e.state() == TeamStatusPacket.OFFLINE) {
                g.drawString(font, e.state() == TeamStatusPacket.DEAD ? "待復活" : "離線", cx, ry + 2, DIM, false);
                continue;
            }
            // 血量條（滿＝綠、一半以下黃、四分之一以下紅；倒地全紅）
            float ratio = e.maxHp() <= 0 ? 0 : Math.max(0f, Math.min(1f, e.hp() / e.maxHp()));
            int hpColor = downed ? DANGER : ratio > 0.5f ? HP_OK : ratio > 0.25f ? 0xFFE8D060 : DANGER;
            bar(g, cx, ry + 3, BAR_W, 6, ratio, hpColor);
            if (hpText) {
                String t = String.valueOf((int) e.hp());
                g.drawString(font, t, cx + BAR_W + 3, ry + 2, downed ? DANGER : TEXT, false);
                cx += BAR_W + 3 + font.width("000") + 2;
            } else {
                cx += BAR_W + 4;
            }
            if (armor && e.shieldMax() > 0) {
                float sr = Math.max(0f, Math.min(1f, e.shield() / e.shieldMax()));
                int rgb = 0xFF000000 | com.provinggrounds.client.ClientArmorState.tierRgb(e.tier());
                bar(g, cx, ry + 3, SHIELD_W, 6, sr, rgb);
            } else if (armor) {
                g.drawString(font, "-", cx + SHIELD_W / 2 - 2, ry + 2, DIM, false);
            }
        }
        return n;
    }

    /** 一列的寬度（背景色塊用；血量數字與血量條固定預留位置）。 */
    static int rowWidth(boolean num, boolean name, boolean armor) {
        PGClientConfig c = PGClientConfig.CLIENT;
        int w = 2 + (num ? 8 : 0) + (name ? NAME_W + 2 : 0) + BAR_W + 4;
        if (c.teamHudHpText.get()) w += net.minecraft.client.Minecraft.getInstance().font.width("000") + 1;
        if (armor) w += SHIELD_W + 2;
        return w;
    }

    private static void bar(GuiGraphics g, int x, int y, int w, int h, float ratio, int color) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF000000);
        g.fill(x, y, x + w, y + h, 0xFF30343C);
        int fw = Math.round(w * ratio);
        if (fw > 0) g.fill(x, y, x + fw, y + h, color);
    }
}
