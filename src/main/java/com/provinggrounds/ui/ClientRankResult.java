package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.RankTimeline;
import com.provinggrounds.modes.br.RankLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * 檔案: ClientRankResult.java（只在客戶端）
 * 目的: 競技結算的排位動畫（第 31 批）：上方目前段位、中間勳章、下方讀條與 0～99 分數（戰神顯示累積分）。
 *   先停在原本的分數，再流暢加扣；增加的那段綠色、扣掉的那段紅色；滿格或扣到底時換勳章再繼續。時間表在 client/RankTimeline。
 *   - 是畫面疊圖不是介面，不搶滑鼠鍵盤；開著介面（聊天除外）時先暫停，關掉後接著播。
 *   - 播放中收到「本場數據」畫面會等動畫播完才開（{@link #defer}）。
 *   - 新的一場開始（ClientScreenCloser）與登出時取消。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRankResult {

    private static final int BADGE = 96, BAR_W = 150, BAR_H = 8;
    private static final int GAIN = 0x5CE06A, LOSS = 0xF0483C;
    /** 各段位主色（與勳章同色系）：青銅、白銀、黃金、白金、鑽石、大師、戰神。 */
    private static final int[] TIER_RGB = { 0xE6A766, 0xD1D9E1, 0xFFDC66, 0x5FCDC2, 0x6CB1FF, 0xC77BF5, 0xFF6A48 };
    private static final ResourceLocation[] TEXTURES = new ResourceLocation[RankLevel.COUNT];

    @Nullable private static RankTimeline line;
    private static String label = "";
    private static boolean shield;
    private static int ticks;
    @Nullable private static Runnable after;
    private static int lastNumber, lastLevel, soundCooldown;
    private static boolean changePlayed;

    private ClientRankResult() {}

    public static void play(String name, int before, int afterRp, boolean shieldUsed) {
        line = new RankTimeline(before, afterRp);
        label = name;
        shield = shieldUsed;
        ticks = 0;
        soundCooldown = 0;
        changePlayed = false;
        RankTimeline.State s = line.at(0);
        lastNumber = s.number();
        lastLevel = s.level().index();
    }

    public static boolean playing() { return line != null; }

    /** 動畫播放中：把這件事留到播完再做並回傳 true；沒在播回傳 false（呼叫端自己立刻做）。 */
    public static boolean defer(Runnable r) {
        if (line == null && !ClientXpResult.playing()) return false; // 排位與經驗兩段動畫都算
        after = r;
        return true;
    }

    /**
     * 排位動畫結束（或沒有）、經驗動畫也結束後，把排隊等著開的畫面開出來。
     * 回傳 false＝還不能開（正在打字等聊天關掉），呼叫端下個 tick 再試；沒有排隊的東西回傳 true。
     */
    public static boolean flush(Minecraft mc) {
        if (after == null) return true;
        if (mc.screen != null) return false;
        Runnable r = after;
        after = null;
        r.run();
        return true;
    }

    /** 取消動畫與等著開的畫面（新的一場開始、登出）；經驗動畫一併取消。 */
    public static void clear() {
        line = null;
        after = null;
        ClientXpResult.clear();
    }

    private static boolean paused(Minecraft mc) {
        return mc.isPaused() || mc.getOverlay() != null || (mc.screen != null && !(mc.screen instanceof ChatScreen));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || line == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || paused(mc)) return;
        ticks++;
        double t = ticks / 20.0;
        if (t >= line.end()) {
            // 後面還有經驗動畫就交給它（它播完才開排隊的畫面）；否則正在打字就等聊天關掉，不要搶走輸入框
            if (!ClientXpResult.playing() && !flush(mc)) return;
            line = null;
            return;
        }
        sounds(mc, line.at(t));
    }

    private static void sounds(Minecraft mc, RankTimeline.State s) {
        if (soundCooldown > 0) soundCooldown--;
        if (s.change() >= 0) {
            if (!changePlayed && (s.change() >= 0.5f || !line.up)) { // 升階：換上新勳章那一刻；降階：舊勳章開始碎落時
                changePlayed = true;
                if (!line.up) sound(mc, s.tierChange() ? SoundEvents.BEACON_DEACTIVATE : SoundEvents.SHIELD_BREAK, s.tierChange() ? 0.8f : 0.7f, 0.6f);
                else if (s.tierChange()) sound(mc, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.6f);
                else sound(mc, SoundEvents.PLAYER_LEVELUP, 1.2f, 0.5f);
            }
        } else {
            changePlayed = false;
            if (s.number() != lastNumber && s.level().index() == lastLevel && soundCooldown == 0) {
                soundCooldown = 2;
                if (line.up) sound(mc, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f + 0.8f * s.bar(), 0.12f);
                else sound(mc, SoundEvents.NOTE_BLOCK_BASS.value(), 0.6f + 0.6f * s.bar(), 0.25f);
            }
        }
        lastNumber = s.number();
        lastLevel = s.level().index();
    }

    private static void sound(Minecraft mc, SoundEvent e, float pitch, float volume) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, volume));
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (line == null || mc.player == null || paused(mc)) return;
        double t = (ticks + e.getPartialTick()) / 20.0;
        RankTimeline.State s = line.at(t);
        if (s.alpha() <= 0.02f) return;
        draw(e.getGuiGraphics(), mc.font, s, line.settled(t), e.getWindow().getGuiScaledWidth(), e.getWindow().getGuiScaledHeight());
    }

    private static void draw(GuiGraphics g, Font font, RankTimeline.State s, boolean settled, int w, int h) {
        float a = s.alpha();
        int cx = w / 2, top = Math.max(4, h / 2 - 92);
        int rgb = TIER_RGB[s.level().tier().ordinal()];
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 200); // 蓋過其他 HUD
        // 上下漸淡的橫幅底
        g.fillGradient(0, top - 26, w, top, 0, argb(0x0A0D14, a * 0.72f));
        g.fill(0, top, w, top + 178, argb(0x0A0D14, a * 0.72f));
        g.fillGradient(0, top + 178, w, top + 204, argb(0x0A0D14, a * 0.72f), 0);

        text(g, font, label, cx, top, 1f, 0xB8C0CC, a);
        text(g, font, s.level().displayName(), cx, top + 12, 2f, rgb, a);
        drawBadge(g, s, cx, top + 34 + BADGE / 2, a);

        int barY = top + 136;
        drawBar(g, s, cx - BAR_W / 2, barY, rgb, a);
        text(g, font, String.valueOf(s.number()), cx, barY + 13, 2f, 0xFFFFFF, a);
        int half = font.width(String.valueOf(s.number())); // 兩倍大的字，一半寬度剛好等於原寬度
        if (!s.level().endless()) small(g, font, "/ 100", cx + half + 5, barY + 20, 0x98A2B0, a);
        else small(g, font, "RP", cx + half + 5, barY + 20, 0x98A2B0, a);
        if (settled) {
            int delta = line.after - line.before;
            text(g, font, (delta >= 0 ? "+" : "") + delta + " RP（共 " + line.after + " RP）" + (shield ? "　降段保護生效" : ""), cx, barY + 33, 1f,
                delta > 0 ? GAIN : delta < 0 ? LOSS : 0xB8C0CC, a);
        } else if (s.change() >= 0) {
            String word = line.up ? (s.tierChange() ? "升段！" : "升階！") : (s.tierChange() ? "降段" : "降階");
            text(g, font, word, cx, barY + 33, 1f, line.up ? 0xFFE98A : LOSS, a);
        }
        pose.popPose();
    }

    /** 讀條：原有的分數用段位色，增加的那段綠色，扣掉的那段紅色。以四分之一像素為單位畫，移動才平順。 */
    private static void drawBar(GuiGraphics g, RankTimeline.State s, int x, int y, int rgb, float a) {
        g.fill(x - 2, y - 2, x + BAR_W + 2, y + BAR_H + 2, argb(0x000000, a * 0.85f));
        g.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, argb(0x3A4454, a));
        g.fill(x, y, x + BAR_W, y + BAR_H, argb(0x151A24, a));
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(0.25f, 0.25f, 1f);
        int full = BAR_W * 4, now = Math.round(s.bar() * full), mark = Math.round(s.mark() * full), hh = BAR_H * 4;
        int solid = Math.min(now, mark), far = Math.max(now, mark);
        if (solid > 0) {
            g.fill(0, 0, solid, hh, argb(rgb, a));
            g.fill(0, 0, solid, hh / 3, argb(0xFFFFFF, a * 0.28f));
        }
        if (far > solid) {
            g.fill(solid, 0, far, hh, argb(line.up ? GAIN : LOSS, a));
            g.fill(solid, 0, far, hh / 3, argb(0xFFFFFF, a * 0.28f));
        }
        if (now > 0 && now < full) g.fill(now - 2, 0, now + 2, hh, argb(0xFFFFFF, a)); // 現在位置的亮線
        for (int i = 1; i < 4; i++) g.fill(full * i / 4, hh * 2 / 3, full * i / 4 + 2, hh, argb(0x000000, a * 0.5f));
        pose.popPose();
    }

    private static void drawBadge(GuiGraphics g, RankTimeline.State s, int cx, int cy, float a) {
        float p = s.change(), scale = 1f, alpha = a, dx = 0, dy = 0, light = 1f, flash = 0f;
        if (p >= 0 && line.up) {
            if (p < 0.5f) { float q = p * 2; scale = 1f + 0.12f * q * q; flash = q * q; }                 // 舊勳章漲大發白
            else { float q = (p - 0.5f) * 2, r = 1 - q; scale = 1f + (s.tierChange() ? 0.55f : 0.32f) * r * r * r; flash = r * r; } // 新勳章彈回原大小
        } else if (p >= 0) {
            if (p < 0.5f) { // 舊勳章發抖、變暗、往下掉並消失
                float q = p * 2;
                dx = (float) Math.sin(q * 38) * 2.5f * (1 - q);
                light = 1f - 0.65f * q;
                dy = 14 * q * q;
                alpha = a * (1 - q * q);
            } else { // 新勳章由暗轉亮浮現
                float q = (p - 0.5f) * 2;
                light = 0.45f + 0.55f * q;
                scale = 0.92f + 0.08f * q;
                alpha = a * q;
            }
        }
        if (p >= 0.5f && line.up) sparks(g, cx, cy, (p - 0.5f) * 2, s, a);
        if (alpha <= 0.01f) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx + dx, cy + dy, 1);
        pose.scale(scale, scale, 1f);
        ResourceLocation tex = texture(s.level());
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(light, light, light, alpha);
        g.blit(tex, -BADGE / 2, -BADGE / 2, 0, 0, BADGE, BADGE, BADGE, BADGE);
        if (flash > 0.01f) { // 同一張圖用加亮混色疊兩次＝發白
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            g.setColor(1f, 1f, 1f, alpha * flash);
            for (int i = 0; i < 2; i++) g.blit(tex, -BADGE / 2, -BADGE / 2, 0, 0, BADGE, BADGE, BADGE, BADGE);
            RenderSystem.defaultBlendFunc();
        }
        g.setColor(1f, 1f, 1f, 1f);
        pose.popPose();
    }

    /** 升階時從勳章往外飛散的方形光點（換大段位多一圈）。 */
    private static void sparks(GuiGraphics g, int cx, int cy, float q, RankTimeline.State s, float a) {
        int rgb = TIER_RGB[s.level().tier().ordinal()], n = s.tierChange() ? 36 : 18;
        float out = 1 - (1 - q) * (1 - q), fade = a * (1 - q);
        for (int i = 0; i < n; i++) {
            double ang = Math.PI * 2 * i / n + (i % 3) * 0.13;
            float dist = 26 + out * (s.tierChange() ? 62 : 44) * (0.7f + 0.3f * ((i * 7) % 5) / 4f);
            int x = cx + (int) Math.round(Math.cos(ang) * dist), y = cy + (int) Math.round(Math.sin(ang) * dist), r = i % 2 == 0 ? 2 : 1;
            g.fill(x - r, y - r, x + r, y + r, argb(i % 3 == 0 ? 0xFFFFFF : rgb, fade));
        }
    }

    private static ResourceLocation texture(RankLevel l) {
        ResourceLocation t = TEXTURES[l.index()];
        if (t == null) TEXTURES[l.index()] = t = new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/gui/rank/" + l.key() + ".png");
        return t;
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

    private static void small(GuiGraphics g, Font font, String s, int x, int y, int rgb, float a) {
        if (a >= 0.03f) g.drawString(font, s, x, y, argb(rgb, a), true);
    }
}
