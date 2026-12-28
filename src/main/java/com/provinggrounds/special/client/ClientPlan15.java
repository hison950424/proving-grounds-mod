package com.provinggrounds.special.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.SizeSyncPacket;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: ClientPlan15.java
 * 目的: 巨大化／縮小化的客戶端部分（只在客戶端載入）：套用伺服器同步的體型倍率到碰撞箱與模型、巨人不顯示卡在方塊裡的畫面；
 *   以及 DASH 衝刺期間的旗標（空中操控的限速要讓開，見 ui/ClientAirStrafe）；批 14 加上螢幕震盪與暴雪的白霧。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlan15 {

    /** 已經套用到實體上的體型倍率（用來知道誰要重新算碰撞箱）。 */
    private static final Map<UUID, Float> APPLIED = new HashMap<>();
    /** 這個畫格有沒有幫某個玩家縮放（RenderPlayerEvent 前後要對稱）。 */
    private static boolean scaledPose;
    /** DASH 還剩幾個客戶端 tick。 */
    private static int dashTicks;
    /** 螢幕震盪剩幾個 tick（震盪聲波彈）。 */
    private static int shakeTicks;
    /** 暴雪濃度 0～1（逐漸變濃、逐漸散開）。 */
    private static float blizzard;

    private ClientPlan15() {}

    public static void clear() {
        APPLIED.clear();
        dashTicks = 0;
        shakeTicks = 0;
        blizzard = 0;
        SpecialHooks.CLIENT_SCALE.clear();
        SpecialHooks.clientGiant = false;
    }

    static void shake(int ticks) { shakeTicks = ticks; }

    public static void startDash(int ticks) { dashTicks = ticks; }

    /** 本地玩家正在 DASH。 */
    public static boolean dashing() { return dashTicks > 0; }

    public static void applySizes(SizeSyncPacket packet) {
        SpecialHooks.CLIENT_SCALE.clear();
        SpecialHooks.CLIENT_SCALE.putAll(packet.scales());
        boolean giant = false;
        for (float f : packet.scales().values()) if (f > 1.5f) giant = true;
        SpecialHooks.clientGiant = giant;
        refreshSizes();
    }

    private static void refreshSizes() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (Player p : mc.level.players()) {
            float want = SpecialHooks.CLIENT_SCALE.getOrDefault(p.getUUID(), 1f);
            float have = APPLIED.getOrDefault(p.getUUID(), 1f);
            // 倍率變了，或重新進入視野的實體（碰撞箱大小對不上）
            if (want != have || (want != 1f && Math.abs(p.getBbHeight() - 1.8f) < 0.35f)) {
                p.refreshDimensions();
                APPLIED.put(p.getUUID(), want);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (dashTicks > 0) dashTicks--;
        Player p = Minecraft.getInstance().player;
        if (shakeTicks > 0) shakeTicks--;
        if (p == null) return;
        if (p.tickCount % 5 == 0) refreshSizes();
        tickBlizzard(p);
    }

    // ── 震盪聲波彈：鏡頭抖動；暴雪：大片雪花與白霧 ────────────────────────────────

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shakeTicks <= 0 || Minecraft.getInstance().level == null) return;
        float k = Math.min(1f, shakeTicks / 20f) * 3f;
        RandomSource r = Minecraft.getInstance().level.random;
        event.setYaw(event.getYaw() + (r.nextFloat() - 0.5f) * k);
        event.setPitch(event.getPitch() + (r.nextFloat() - 0.5f) * k);
        event.setRoll(event.getRoll() + (r.nextFloat() - 0.5f) * k * 2f);
    }

    private static void tickBlizzard(Player p) {
        Minecraft mc = Minecraft.getInstance();
        boolean on = p.hasEffect(SpecialRegistry.BLIZZARD.get());
        blizzard = on ? Math.min(1f, blizzard + 0.05f) : Math.max(0f, blizzard - 0.05f);
        if (!on || mc.isPaused()) return;
        RandomSource r = p.getRandom();
        for (int i = 0; i < 60; i++) {
            Particle flake = mc.particleEngine.createParticle(ParticleTypes.SNOWFLAKE, p.getX() + (r.nextDouble() - 0.5) * 24,
                p.getY() - 1 + r.nextDouble() * 9, p.getZ() + (r.nextDouble() - 0.5) * 24, 0.25 + r.nextDouble() * 0.15, -0.08, (r.nextDouble() - 0.5) * 0.2);
            if (flake != null) flake.scale(7.5f);
        }
    }

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        if (blizzard <= 0) return;
        float far = event.getFarPlaneDistance(), near = event.getNearPlaneDistance();
        event.setFarPlaneDistance(far + (Math.min(far, 24f) - far) * blizzard);
        event.setNearPlaneDistance(near + (Math.min(near, 1f) - near) * blizzard);
        event.setCanceled(true); // Forge 要取消事件，改過的霧距離才會生效
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (blizzard <= 0) return;
        event.setRed(event.getRed() + (0.86f - event.getRed()) * blizzard);
        event.setGreen(event.getGreen() + (0.89f - event.getGreen()) * blizzard);
        event.setBlue(event.getBlue() + (0.93f - event.getBlue()) * blizzard);
    }

    // 縮放放在最後一個 Pre：別的處理取消繪製時不會走到這裡，pushPose 與 popPose 才會成對
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        float f = SpecialHooks.scaleOf(event.getEntity());
        scaledPose = f != 1f;
        if (!scaledPose) return;
        event.getPoseStack().pushPose();
        // 蹲下時原版在外面先往下移 0.125 格，沒有跟著體型縮放（縮小化會整個沉進地面），這裡補成同比例
        if (event.getEntity().isCrouching()) event.getPoseStack().translate(0f, 0.125f * (1f - f), 0f);
        event.getPoseStack().scale(f, f, f);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (!scaledPose) return;
        scaledPose = false;
        event.getPoseStack().popPose();
    }

    @SubscribeEvent
    public static void onBlockOverlay(RenderBlockScreenEffectEvent event) {
        if (SpecialHooks.isGiant(event.getPlayer()) && event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.BLOCK) {
            event.setCanceled(true);
        }
    }
}
