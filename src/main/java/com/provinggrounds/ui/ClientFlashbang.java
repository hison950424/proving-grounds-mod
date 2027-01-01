package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientFlashbang.java（只在客戶端）
 * 目的: 自製閃光彈對自己的效果：
 *   1. 致盲（FLASH_BLIND）：全螢幕白或黑（客戶端設定 [ui] flash_color）。最後 FADE_TICKS 內由螢幕最外圈往中心點消散
 *      （遮罩是一塊以螢幕中心縮小到 0 的矩形，邊緣漸層）。
 *   2. 耳鳴（TINNITUS）：期間所有新的聲音都不播（只放行耳鳴聲），開始那刻停掉正在播的聲音；耳鳴聲循環播放、最後 1 秒淡出。
 *   時間以效果剩餘 tick 為準（伺服器決定），所以多顆閃光、死亡清除都自然處理。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientFlashbang {
    /** 最後幾 tick 由外往內消散。 */
    private static final int FADE_TICKS = 40;
    private static final int RING_FADE_TICKS = 20;

    private static int blindMax, lastBlind;
    private static boolean deaf;
    private static RingSound ring;

    private ClientFlashbang() {}

    private static int remaining(LocalPlayer p, net.minecraft.world.effect.MobEffect e) {
        MobEffectInstance i = p.getEffect(e);
        return i == null ? 0 : i.getDuration();
    }

    public static boolean deafened() { return deaf; }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) { blindMax = 0; lastBlind = 0; deaf = false; if (ring != null) ring.stopNow(); ring = null; return; }
        int b = remaining(p, SpecialRegistry.FLASH_BLIND.get());
        if (b > lastBlind) blindMax = b; // 新的或被延長
        if (b == 0) blindMax = 0;
        lastBlind = b;
        int t = remaining(p, SpecialRegistry.TINNITUS.get());
        boolean now = t > 0;
        if (now && !deaf) { // 剛開始耳鳴：停掉正在播的聲音，換耳鳴聲
            SoundManager sm = mc.getSoundManager();
            sm.stop();
            ring = new RingSound();
            sm.play(ring);
        }
        if (!now && ring != null) { ring.stopNow(); ring = null; } // 耳鳴結束：一定要停掉循環的耳鳴聲，不然會一直響
        deaf = now;
        if (ring != null) ring.update(t);
    }

    // LOW：排在 lrtactical 等 NORMAL 監聽之後，避免我們把聲音設成 null 後它們拿到 null 報 NPE
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOW)
    public static void onSound(PlaySoundEvent e) {
        if (!deaf) return;
        SoundInstance s = e.getSound();
        if (s == null || s instanceof RingSound) return;
        e.setSound(null);
    }

    /** 0＝沒有遮罩；1＝全滿；中間＝遮罩矩形的縮放（由外往內消散）。 */
    private static float coverage(float partial) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || lastBlind <= 0) return 0f;
        float rem = Math.max(0f, lastBlind - partial);
        float fade = Math.min(FADE_TICKS, Math.max(1, blindMax));
        return Math.min(1f, rem / fade);
    }

    private static void draw(GuiGraphics g, int w, int h, float partial) {
        float s = coverage(partial);
        if (s <= 0.001f) return;
        int rgb = "black".equalsIgnoreCase(PGClientConfig.CLIENT.flashColor.get()) ? 0x000000 : 0xFFFFFF;
        if (s >= 1f) { g.fill(0, 0, w, h, 0xFF000000 | rgb); return; }
        float hw = w / 2f * s, hh = h / 2f * s;
        float cx = w / 2f, cy = h / 2f;
        // 邊緣漸層：由外往內逐層疊加，外圈最淡
        float soft = Math.min(w, h) * 0.10f * Math.min(1f, s * 3f);
        int layers = 10;
        for (int i = 0; i < layers; i++) {
            float grow = soft * (1f - i / (float) layers);
            fillRect(g, cx, cy, hw + grow * (w / (float) Math.min(w, h)), hh + grow, ((int) (255 * 0.30f) << 24) | rgb, w, h);
        }
        fillRect(g, cx, cy, hw, hh, 0xFF000000 | rgb, w, h);
    }

    private static void fillRect(GuiGraphics g, float cx, float cy, float hw, float hh, int color, int w, int h) {
        int x0 = Math.max(0, Math.round(cx - hw)), x1 = Math.min(w, Math.round(cx + hw));
        int y0 = Math.max(0, Math.round(cy - hh)), y1 = Math.min(h, Math.round(cy + hh));
        if (x1 > x0 && y1 > y0) g.fill(x0, y0, x1, y1, color);
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        if (Minecraft.getInstance().screen != null) return; // 有畫面開著時由 onScreen 畫
        draw(e.getGuiGraphics(), e.getWindow().getGuiScaledWidth(), e.getWindow().getGuiScaledHeight(), e.getPartialTick());
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Render.Post e) {
        draw(e.getGuiGraphics(), e.getScreen().width, e.getScreen().height, e.getPartialTick());
    }

    /** 耳鳴聲：循環、不隨距離衰減；音量跟著剩餘時間（開頭很快淡入、最後 1 秒淡出）。 */
    private static final class RingSound extends AbstractSoundInstance implements TickableSoundInstance {
        private boolean stopped;
        private int age;

        RingSound() {
            super(SpecialRegistry.TINNITUS_RING.get(), SoundSource.MASTER, RandomSource.create());
            this.looping = true;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.volume = 0.01f;
        }


        void update(int remainingTicks) {
            age++;
            float out = Math.min(1f, remainingTicks / (float) RING_FADE_TICKS);
            // 剛被閃到的那一拍：較大聲的「哔」（約 0.4 秒內降到平常音量），不要太大聲
            float beep = 0.40f * Math.max(0f, 1f - age / 8f);
            this.volume = Math.min(1f, (0.45f + beep) * out);
            if (remainingTicks <= 0) stopNow();
        }

        void stopNow() { stopped = true; this.looping = false; this.volume = 0f; }

        @Override public boolean isStopped() { return stopped; }
        @Override public void tick() {}
    }
}
