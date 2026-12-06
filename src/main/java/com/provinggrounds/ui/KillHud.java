package com.provinggrounds.ui;

import com.provinggrounds.client.ClientArenaState;
import com.provinggrounds.client.ClientModeAudio;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.core.KillBannerLogic;
import com.provinggrounds.network.KillNoticePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.neoforge.client.gui.GuiLayer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 檔案: KillHud.java
 * 目的: Phase 4 [P4-01][P4-02][P4-03] 擊殺提示系統（只在客戶端）：
 *   (a) 畫面中下方原生擊殺旗幟 HUD（仿 Apex／三角洲／gd656killicon 純粹高辨識度戰術徽章）：
 *       - 1～5+ 連殺階級徽章切換 ＋ 爆頭／近戰處決／投擲物與特殊道具特殊圖標疊加
 *       - 彈入 3 ticks (1.25x -> 1.0x) → 停留 40 ticks (2.0s) → 平滑淡出 10 ticks，連續擊殺即時刷新無殘影
 *   (b) 右上角統一詳細擊殺名單（DetailedKillfeedRenderer，最多 5 條、5 秒淡出）
 *   (c) 擊殺音效轉交 ClientModeAudio 進行 100ms 同幀防疊加鎖與 <= 0.78 音量控管
 */
public final class KillHud {

    private static final Deque<DetailedKillfeedRenderer.Row> FEED = new ArrayDeque<>();
    private static KillNoticePacket banner;
    private static long bannerTimeMs;

    public static final GuiLayer OVERLAY = (g, partialTick) -> render(g, g.guiWidth(), g.guiHeight());

    private KillHud() {}

    public static void receive(KillNoticePacket p) {
        long now = System.currentTimeMillis();
        if (p.feed()) {
            FEED.addFirst(new DetailedKillfeedRenderer.Row(
                p.killer(), p.killerColor(), p.victim(), p.victimColor(),
                p.weapon(), p.weaponLabel(), p.flags(), now));
            while (FEED.size() > 5) FEED.removeLast();
        }
        if (p.mine()) {
            // 連續擊殺立刻覆寫計時與階級；助攻不覆蓋 600ms 內剛跳出的擊殺／擊倒旗幟
            if (!p.assist() || banner == null || banner.assist() || now - bannerTimeMs > 600L) {
                banner = p;
                bannerTimeMs = now;
            }
            ClientModeAudio.queueKillAudio(p);
        }
    }

    public static void clear() {
        FEED.clear();
        banner = null;
        bannerTimeMs = 0L;
    }

    private static void render(GuiGraphicsExtractor g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.player == null) return;
        long now = System.currentTimeMillis();
        float scale = PGClientConfig.CLIENT.hudScale.get().floatValue();
        if (banner != null && now - bannerTimeMs < KillBannerLogic.TOTAL_MS && HudLayout.push(g, HudLayout.El.KILL_ICON, w, h)) {
            renderBanner(g, mc.font, w, h, now, scale);
            HudLayout.pop(g);
        }
        if (HudLayout.push(g, HudLayout.El.KILL_FEED, w, h)) {
            renderFeed(g, mc.font, w, now, scale);
            HudLayout.pop(g);
        }
    }

    private static void renderBanner(GuiGraphicsExtractor g, Font font, int w, int h, long now, float scale) {
        long elapsed = now - bannerTimeMs;
        float alphaF = KillBannerLogic.alphaAt(elapsed);
        int alpha = (int) (255 * alphaF);
        if (alpha < 8) return;
        float popScale = KillBannerLogic.scaleAt(elapsed);

        boolean isAssist = banner.assist();
        boolean isKnock = banner.knock();
        int tier = KillBannerLogic.badgeTier(banner.streak());

        int baseRgb = isAssist ? 0x56DDFC
            : isKnock ? (banner.headshot() ? 0xFFB830 : 0xFF8830)
            : switch (tier) {
                case 2 -> 0xFF6B3D;
                case 3 -> 0x3FD6FF;
                case 4 -> 0xC66BFF;
                case 5 -> 0xFFD840;
                default -> banner.headshot() ? 0xFFE050 : 0xFF4747;
            };

        int c = (alpha << 24) | baseRgb;
        int rim = (alpha << 24) | 0xFFF4D4;
        int dark = ((int) (alpha * 0.62f) << 24) | 0x0B0F17;

        g.pose().pushMatrix();
        // 準星正下方與快捷欄上方之間（絕不遮擋準星）
        g.pose().translate(w / 2f, h / 2f + 29);
        g.pose().scale(scale * popScale, scale * popScale);

        // 純粹幾何戰術底座（不顯示冗長文字）
        g.fill(-16, -9, 16, 9, dark);
        g.fill(-16, -9, 16, -8, c);
        g.fill(-16, 8, 16, 9, (alpha << 24) | 0x222A38);

        if (isAssist) {
            // 青藍色戰術十字徽章（＋）
            g.fill(-5, -1, 6, 2, c);
            g.fill(-1, -5, 2, 6, c);
        } else if (isKnock) {
            // 橘金向下擊倒箭徽（▼）＋雙側斜翼
            g.fill(-7, -5, 8, -3, c);
            g.fill(-5, -3, 6, -1, c);
            g.fill(-3, -1, 4, 1, c);
            g.fill(-1, 1, 2, 4, c);
            g.fill(-11, -2, -8, 0, rim);
            g.fill(9, -2, 12, 0, rim);
        } else {
            // 擊殺連殺階級徽章（1～5+）
            // 側翼階層羽條：2 連殺起逐階擴張外翼與王冠點
            for (int wIdx = 1; wIdx < tier; wIdx++) {
                int offset = 8 + wIdx * 3;
                int wingH = Math.max(1, 5 - wIdx);
                g.fill(-offset - 2, -wingH, -offset, wingH, (wIdx >= 4 ? rim : c));
                g.fill(offset + 1, -wingH, offset + 3, wingH, (wIdx >= 4 ? rim : c));
            }
            if (tier >= 3) {
                g.fill(-4, -12, 5, -10, rim); // 三連殺以上頂部榮譽額冠
            }
            if (tier >= 5) {
                g.fill(-2, -15, 3, -12, c); // 五連殺以上中心尖峰
            }
            // 核心雙刃交叉（╳）
            for (int i = -4; i <= 4; i++) {
                g.fill(i - 1, i - 1, i + 1, i + 1, c);
                g.fill(i - 1, -i - 1, i + 1, -i + 1, c);
            }
            g.fill(-1, -1, 2, 2, rim);

            // 2 連殺以上僅顯示極簡階級數字（「×2」..「×5+」）
            if (banner.streak() >= 2) {
                String badgeNum = banner.streak() >= 5 ? "5+" : String.valueOf(banner.streak());
                g.pose().pushMatrix();
                g.pose().translate(11f, 2f);
                g.pose().scale(0.68f, 0.68f);
                g.text(font, badgeNum, 0, 0, rim, true);
                g.pose().popMatrix();
            }
        }

        // 特殊擊殺標記疊加（無文字純圖示）
        if (!isAssist && banner.headshot()) {
            // 紅色準星圓環（爆頭）
            int red = (alpha << 24) | 0xE62828;
            g.fill(-4, -5, 5, -4, red);
            g.fill(-4, 4, 5, 5, red);
            g.fill(-5, -4, -4, 5, red);
            g.fill(4, -4, 5, 5, red);
            g.fill(-1, -1, 2, 2, (alpha << 24) | 0xFFF2D0);
        }
        if (banner.melee()) {
            // 左側近戰斜刃處決標記
            int blade = (alpha << 24) | 0xE8F2FF;
            for (int i = 0; i < 5; i++) g.fill(-15 + i, 4 - i, -13 + i, 6 - i, blade);
        }
        if (banner.throwable() || banner.special()) {
            // 左下／右側爆破／特殊星芒標記
            int spark = (alpha << 24) | (banner.special() ? 0x5CE6FF : 0xFFAA33);
            g.fill(-15, -6, -12, -3, spark);
            g.fill(-14, -7, -13, -2, spark);
        }

        g.pose().popMatrix();
    }

    private static void renderFeed(GuiGraphicsExtractor g, Font font, int w, long now, float scale) {
        FEED.removeIf(e -> now - e.timeMs() > DetailedKillfeedRenderer.SHOW_MS);
        if (FEED.isEmpty()) return;
        int y = ClientArenaState.active() ? 4 : 40;
        List<DetailedKillfeedRenderer.Row> list = new ArrayList<>(FEED);
        DetailedKillfeedRenderer.render(g, font, w, y, now, scale, list);
    }
}
