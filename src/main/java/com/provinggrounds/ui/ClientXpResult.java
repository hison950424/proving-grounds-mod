package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.XpTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * 檔案: ClientXpResult.java（只在客戶端）
 * 目的: 對局結束的經驗值動畫：上方等級、中間讀條（本場加的那段是金色）、下方 +XP；升級時閃一下並從 0 繼續。
 *   風格與排位結算動畫（ClientRankResult）一致，時間表在 client/XpTimeline。
 *   - 同一場有排位動畫時，一律等排位動畫播完才開始（兩者不重疊）：排位的封包先到，這裡只要看 {@link ClientRankResult#playing()}。
 *   - 是畫面疊圖不是介面，不搶滑鼠鍵盤；開著介面（聊天除外）時先暫停。
 *   - 「本場數據」畫面與成就通知由 {@link ClientRankResult#defer} 排隊，等排位與經驗兩段都播完才出現。
 *   - 新的一場開始（ClientScreenCloser）與登出時取消（ClientRankResult.clear 一併清）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientXpResult {

    private static final int BAR_W = 150, BAR_H = 8;
    private static final int GAIN = 0xFFD54A, BASE = 0x6CB1FF;

    @Nullable private static XpTimeline line;
    private static String label = "";
    private static int ticks, soundCooldown, lastLevel;
    private static long lastXp;
    private static boolean changePlayed;

    private ClientXpResult() {}

    public static void play(String name, long before, long after, int startLevel, long[] thresholds) {
        if (thresholds == null || thresholds.length < 2) return;
        line = new XpTimeline(before, after, startLevel, thresholds);
        label = name;
        ticks = 0;
        soundCooldown = 0;
        changePlayed = false;
        XpTimeline.State s = line.at(0);
        lastXp = s.xpInLevel();
        lastLevel = s.level();
    }

    /** 動畫排隊中或播放中（包含還在等排位動畫的時候）。 */
    public static boolean playing() { return line != null; }

    public static void clear() { line = null; }

    private static boolean paused(Minecraft mc) {
        return mc.isPaused() || mc.getOverlay() != null || (mc.screen != null && !(mc.screen instanceof ChatScreen));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || line == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || ClientRankResult.playing() || paused(mc)) return;
        ticks++;
        double t = ticks / 20.0;
        if (t >= line.end()) {
            // 排隊等著開的畫面（本場數據）在經驗動畫之後才開；正在打字就等聊天關掉
            if (!ClientRankResult.flush(mc)) return;
            line = null;
            return;
        }
        sounds(mc, line.at(t));
    }

    private static void sounds(Minecraft mc, XpTimeline.State s) {
        if (soundCooldown > 0) soundCooldown--;
        if (s.change() >= 0) {
            if (!changePlayed && s.change() >= 0.5f) {
                changePlayed = true;
                sound(mc, SoundEvents.PLAYER_LEVELUP, 1f, 0.6f);
            }
        } else {
            changePlayed = false;
            if (s.level() == lastLevel && s.xpInLevel() != lastXp && soundCooldown == 0) {
                soundCooldown = 2;
                sound(mc, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f + 0.8f * s.bar(), 0.12f);
            }
        }
        lastXp = s.xpInLevel();
        lastLevel = s.level();
    }

    private static void sound(Minecraft mc, SoundEvent e, float pitch, float volume) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, volume));
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (line == null || mc.player == null || ClientRankResult.playing() || paused(mc)) return;
        double t = (ticks + e.getPartialTick()) / 20.0;
        XpTimeline.State s = line.at(t);
        if (s.alpha() <= 0.02f) return;
        draw(e.getGuiGraphics(), mc.font, s, line.settled(t), e.getWindow().getGuiScaledWidth(), e.getWindow().getGuiScaledHeight());
    }

    private static void draw(GuiGraphics g, Font font, XpTimeline.State s, boolean settled, int w, int h) {
        float a = s.alpha();
        int cx = w / 2, top = Math.max(4, h / 2 - 60);
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 200); // 蓋過其他 HUD
        g.fillGradient(0, top - 26, w, top, 0, argb(0x0A0D14, a * 0.72f));
        g.fill(0, top, w, top + 108, argb(0x0A0D14, a * 0.72f));
        g.fillGradient(0, top + 108, w, top + 134, argb(0x0A0D14, a * 0.72f), 0);

        text(g, font, label, cx, top, 1f, 0xB8C0CC, a);
        float p = s.change(), pulse = 0f;
        if (p >= 0) pulse = p < 0.5f ? p * 2 : 2 - p * 2; // 升級那一刻等級數字彈大發亮
        int levelRgb = p >= 0 && p >= 0.5f ? 0xFFE98A : 0xFFFFFF;
        text(g, font, "等級 " + s.level(), cx, top + 14, 2f + 0.8f * pulse * pulse, levelRgb, a);
        int barY = top + 52;
        drawBar(g, s, cx - BAR_W / 2, barY, a, pulse);
        text(g, font, s.xpInLevel() + " / " + s.need() + " XP", cx, barY + 13, 1f, 0xD8DEE8, a);
        if (p >= 0) {
            text(g, font, "升級！", cx, barY + 27, 1f, 0xFFE98A, a);
            sparks(g, cx, top + 24, p, a);
        } else if (settled || s.gained() > 0) {
            text(g, font, "+" + s.gained() + " XP", cx, barY + 27, 1f, GAIN, a);
        }
        pose.popPose();
    }

    /** 讀條：原有的經驗用藍色，本場增加的那段金色；以四分之一像素為單位畫，移動才平順。 */
    private static void drawBar(GuiGraphics g, XpTimeline.State s, int x, int y, float a, float pulse) {
        g.fill(x - 2, y - 2, x + BAR_W + 2, y + BAR_H + 2, argb(0x000000, a * 0.85f));
        g.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, argb(0x3A4454, a));
        g.fill(x, y, x + BAR_W, y + BAR_H, argb(0x151A24, a));
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(0.25f, 0.25f, 1f);
        int full = BAR_W * 4, now = Math.round(s.bar() * full), mark = Math.min(now, Math.round(s.mark() * full)), hh = BAR_H * 4;
        if (mark > 0) {
            g.fill(0, 0, mark, hh, argb(BASE, a));
            g.fill(0, 0, mark, hh / 3, argb(0xFFFFFF, a * 0.28f));
        }
        if (now > mark) {
            g.fill(mark, 0, now, hh, argb(GAIN, a));
            g.fill(mark, 0, now, hh / 3, argb(0xFFFFFF, a * 0.28f));
        }
        if (pulse > 0.01f) g.fill(0, 0, full, hh, argb(0xFFFFFF, a * 0.5f * pulse)); // 升級時整條發白
        if (now > 0 && now < full) g.fill(now - 2, 0, now + 2, hh, argb(0xFFFFFF, a)); // 現在位置的亮線
        for (int i = 1; i < 4; i++) g.fill(full * i / 4, hh * 2 / 3, full * i / 4 + 2, hh, argb(0x000000, a * 0.5f));
        pose.popPose();
    }

    /** 升級時從等級數字往外飛散的方形光點（與排位升階相同的畫法）。 */
    private static void sparks(GuiGraphics g, int cx, int cy, float p, float a) {
        float q = Math.max(0, (p - 0.5f) * 2);
        if (q <= 0) return;
        float out = 1 - (1 - q) * (1 - q), fade = a * (1 - q);
        for (int i = 0; i < 20; i++) {
            double ang = Math.PI * 2 * i / 20 + (i % 3) * 0.13;
            float dist = 22 + out * 50 * (0.7f + 0.3f * ((i * 7) % 5) / 4f);
            int x = cx + (int) Math.round(Math.cos(ang) * dist * 1.6), y = cy + (int) Math.round(Math.sin(ang) * dist * 0.7), r = i % 2 == 0 ? 2 : 1;
            g.fill(x - r, y - r, x + r, y + r, argb(i % 3 == 0 ? 0xFFFFFF : GAIN, fade));
        }
    }

    private static int argb(int rgb, float alpha) {
        return (Math.max(0, Math.min(255, Math.round(alpha * 255))) << 24) | (rgb & 0xFFFFFF);
    }

    /** 置中文字；透明度太低時不畫（原版字型把低於 4 的透明度當成不透明）。 */
    private static void text(GuiGraphics g, Font font, String s, int cx, int y, float scale, int rgb, float a) {
        if (a < 0.03f) return;
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, s, -font.width(s) / 2, 0, argb(rgb, a), true);
        g.pose().popPose();
    }
}
