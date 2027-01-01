package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 檔案: ClientDirectionalAudio.java（只在客戶端）
 * 目的: 強化聲音的方向感，只動「聲源位置」，不改音量值、音高、音檔（不加重低音）：
 *   ① 左右分離：把聲源相對你的水平角度往左右拉開（正前／正後不變，側面更偏向單邊聲道）；
 *   ② 後方更遠：聲源在你背後時，位置往外推（原版距離衰減自然讓它變小聲）；
 *   ③ 隔牆更遠：你的眼睛到聲源之間被方塊擋住時，位置再往外推。
 *   ④ 上下方向：把聲源的仰角／俯角放大（HRTF 開啟時聽得出樓上樓下），並讓上方音高微升、下方微降（最多 ±5%）。
 *   自己發出的聲音（聲源離自己眼睛或腳 directional_audio_self_radius 格內）完全不處理。
 *   只處理「不會移動的」聲音實例（TickableSoundInstance 如跟著實體的循環聲不動，TaCZ 追蹤實體的槍聲同理）；
 *   做法是在播放前直接改實例的座標欄位（Forge PlaySoundEvent），不換掉實例，所以 TaCZ 自己管理的槍聲實例照常運作。
 *   座標欄位用「AbstractSoundInstance 裡依序宣告的三個 double」反射取得，不依賴混淆名稱；取不到就整個功能關閉。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientDirectionalAudio {

    private static Field fx, fy, fz, fpitch;
    private static boolean broken, inited;
    private static int failures;
    private static final Set<SoundInstance> DONE = Collections.newSetFromMap(new WeakHashMap<>());

    private ClientDirectionalAudio() {}

    private static void init() {
        inited = true;
        try {
            Field[] ds = new Field[3]; int n = 0;
            for (Field f : AbstractSoundInstance.class.getDeclaredFields()) {
                if (f.getType() == double.class && !Modifier.isStatic(f.getModifiers())) { if (n < 3) ds[n] = f; n++; }
            }
            if (n != 3) throw new IllegalStateException("座標欄位數量不是 3：" + n);
            for (Field f : ds) f.setAccessible(true);
            fx = ds[0]; fy = ds[1]; fz = ds[2];
            Field[] fs = new Field[2]; int m = 0;
            for (Field f : AbstractSoundInstance.class.getDeclaredFields()) {
                if (f.getType() == float.class && !Modifier.isStatic(f.getModifiers())) { if (m < 2) fs[m] = f; m++; }
            }
            if (m == 2) { fs[1].setAccessible(true); fpitch = fs[1]; } // 依宣告順序：volume、pitch；對不上就只是不做音色提示
        } catch (Throwable t) {
            broken = true;
            ProvingGroundsMod.LOGGER.warn("方向感強化無法啟用（取不到聲音座標欄位）：{}", t.toString());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance s = event.getSound();
        if (s == null || broken || !(s instanceof AbstractSoundInstance) || s instanceof TickableSoundInstance
            || s.isRelative() || s.isLooping()) return;
        double pan, rear, occ, selfR, vert, tint;
        try {
            if (!PGClientConfig.CLIENT.dirAudioEnabled.get()) return;
            pan = PGClientConfig.CLIENT.dirAudioPan.get(); rear = PGClientConfig.CLIENT.dirAudioRear.get();
            occ = PGClientConfig.CLIENT.dirAudioOccluded.get(); selfR = PGClientConfig.CLIENT.dirAudioSelfRadius.get();
            vert = PGClientConfig.CLIENT.dirAudioVertical.get(); tint = PGClientConfig.CLIENT.dirAudioVertTint.get();
        } catch (IllegalStateException e) { return; }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (!inited) init();
        if (broken || !DONE.add(s)) return;
        try {
            Camera cam = mc.gameRenderer.getMainCamera();
            Vec3 eye = cam.getPosition();
            Vec3 src = new Vec3(s.getX(), s.getY(), s.getZ());
            double selfSq = selfR * selfR;
            if (src.distanceToSqr(eye) < selfSq || src.distanceToSqr(mc.player.position()) < selfSq) return; // 自己發出的聲音
            Vec3 rel = src.subtract(eye);
            // 水平基底：正前方與左方（相機）
            var lk = cam.getLookVector(); var lf = cam.getLeftVector();
            double fxv = lk.x(), fzv = lk.z(), fl = Math.hypot(fxv, fzv);
            if (fl < 1e-4) return; // 正看天或地：不處理
            fxv /= fl; fzv /= fl;
            double lxv = lf.x(), lzv = lf.z(), ll = Math.hypot(lxv, lzv);
            lxv /= ll; lzv /= ll;
            double hf = rel.x * fxv + rel.z * fzv, hl = rel.x * lxv + rel.z * lzv;
            double hlen = Math.hypot(hf, hl);
            double nf = hf, nl = hl;
            if (hlen > 1e-3 && pan > 1.0001) {
                double theta = Math.atan2(hl, hf);                          // 0＝正前，+＝左
                double a = Math.min(Math.abs(theta), Math.PI - Math.abs(theta)); // 離前後軸的角度 0..90°
                double a2 = (Math.PI / 2) * Math.pow(a / (Math.PI / 2), 1.0 / pan);
                double t2 = Math.abs(theta) <= Math.PI / 2 ? a2 : Math.PI - a2;
                t2 = Math.signum(theta) * t2;
                nf = hlen * Math.cos(t2); nl = hlen * Math.sin(t2);
            }
            double scale = 1.0;
            double dist = rel.length();
            boolean linear = s.getAttenuation() == SoundInstance.Attenuation.LINEAR; // 衰減交給自己曲線的聲音（腳步聲）不做距離推開
            if (linear && hlen > 1e-3) scale += rear * Math.max(0.0, -hf / hlen);      // 背後越正越遠
            if (linear && occ > 0 && dist > 4.0 && mc.level.clip(new ClipContext(eye, src, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.MISS) scale += occ;
            Vec3 out = eye.add(new Vec3(nf * fxv + nl * lxv, rel.y * vert, nf * fzv + nl * lzv).scale(scale));
            if (tint > 0 && fpitch != null && dist > 1.5) {
                double e = Math.max(-1.0, Math.min(1.0, rel.y / dist));
                fpitch.setFloat(s, (float) (fpitch.getFloat(s) * (1.0 + tint * e))); // 讀欄位原值：getPitch() 要先解析過聲音，未解析時會 NPE
            }
            fx.setDouble(s, out.x); fy.setDouble(s, out.y); fz.setDouble(s, out.z);
        } catch (Throwable t) {
            // 單一聲音處理失敗只略過這一個，不關掉整個功能（只有取不到欄位時才整個關，見 init）；只記前 3 次避免洗版
            if (failures++ < 3) ProvingGroundsMod.LOGGER.warn("方向感強化略過一個聲音：{}", t.toString());
        }
    }
}
