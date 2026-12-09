package com.provinggrounds.special.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.ui.PgClientGunOps;
import com.provinggrounds.network.SizeSyncPacket;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ExtractBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: ClientPlan15.java
 * 目的: v0.44.0 第七項特殊道具的客戶端部分（只在客戶端載入）：
 *   高敏手感好（靈敏度倍率，不改玩家的設定值）、看地板、巨大化／縮小化的體型與畫面、暴雪、
 *   自瞄鎖頭、「欸伺服器卡了」的輸入封鎖與慣性滑行。全部看自己身上的效果，效果沒了就自動還原。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlan15 {

    /** 已經套用到實體上的體型倍率（用來知道誰要重新算碰撞箱）。 */
    private static final Map<UUID, Float> APPLIED = new HashMap<>();
    private static int aimTarget = -1;
    private static float blizzard;
    private static boolean wasLagged;
    private static Vec3 lastStep = Vec3.ZERO, drift = Vec3.ZERO;
    /** 斷線那一刻的視角。 */
    private static float lagYaw, lagPitch;
    /** 這個畫格有沒有幫某個玩家放大（RenderPlayerEvent 前後要對稱）。 */
    private static boolean scaledPose;

    private ClientPlan15() {}

    public static void clear() {
        APPLIED.clear();
        aimTarget = -1;
        blizzard = 0;
        wasLagged = false;
        lastStep = drift = Vec3.ZERO;
        SpecialHooks.CLIENT_SCALE.clear();
        SpecialHooks.clientGiant = false;
    }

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

    public static void setAimTarget(int idPlusOne) { aimTarget = idPlusOne - 1; }

    /** 高敏手感好：滑鼠轉動要乘上多少（等同把靈敏度調到 100%，但不動玩家的設定）。 */
    public static float turnScale(LocalPlayer p) {
        if (p == null || !p.hasEffect(SpecialRegistry.HYPERSENSE)) return 1f;
        double s = Minecraft.getInstance().options.sensitivity().get();
        double now = Math.pow(s * 0.6 + 0.2, 3), max = Math.pow(0.8, 3);
        return (float) (max / now);
    }

    // ── 每 tick ──────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p != null && ActionLock.lagged(p)) eatKeys(mc);
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            clear();
            return;
        }
        boolean lagged = ActionLock.lagged(p);
        if (lagged && !wasLagged) { // 剛斷線：記下最後的移動方向與速度，關掉開著的畫面
            drift = lastStep.lengthSqr() > 0.64 ? lastStep.normalize().scale(0.8) : lastStep;
            if (mc.gui.screen() != null && !allowedWhileLagged(mc.gui.screen())) p.closeContainer();
            p.stopUsingItem();
            lagYaw = p.getYRot();
            lagPitch = p.getXRot();
        } else if (!lagged && wasLagged) {
            KeyMapping.setAll(); // 還按著的鍵恢復成按下
        }
        wasLagged = lagged;
        if (!lagged) lastStep = new Vec3(p.getX() - p.xo, 0, p.getZ() - p.zo);
        if (p.tickCount % 5 == 0) refreshSizes();
        forceView(p, 1f);
        tickBlizzard(mc, p);
    }

    private static void eatKeys(Minecraft mc) {
        for (KeyMapping k : mc.options.keyMappings) {
            while (k.consumeClick()) { /* 吃掉 */ }
            k.setDown(false);
        }
    }

    private static void tickBlizzard(Minecraft mc, LocalPlayer p) {
        boolean on = p.hasEffect(SpecialRegistry.BLIZZARD);
        blizzard = on ? Math.min(1f, blizzard + 0.05f) : Math.max(0f, blizzard - 0.05f);
        if (!on || mc.isPaused()) return;
        RandomSource r = p.getRandom();
        for (int i = 0; i < 120; i++) {
            double x = p.getX() + (r.nextDouble() - 0.5) * 24, y = p.getY() - 1 + r.nextDouble() * 9, z = p.getZ() + (r.nextDouble() - 0.5) * 24;
            Particle flake = mc.particleEngine.createParticle(ParticleTypes.SNOWFLAKE, x, y, z,
                0.25 + r.nextDouble() * 0.15, -0.08, (r.nextDouble() - 0.5) * 0.2);
            if (flake != null) flake.scale(7.5f);
        }
    }

    /** 看地板與自瞄：直接把視角固定到該看的地方。 */
    private static void forceView(LocalPlayer p, float partial) {
        if (wasLagged && ActionLock.lagged(p)) { // 斷線中：視角固定（包含震盪、咳嗽這類晃動）
            p.setYRot(lagYaw);
            p.setXRot(lagPitch);
            p.yRotO = lagYaw;
            p.xRotO = lagPitch;
            return;
        }
        if (p.hasEffect(SpecialRegistry.FLOOR_LOCK)) {
            p.setXRot(90f);
            p.xRotO = 90f;
            return;
        }
        if (aimTarget < 0 || !p.hasEffect(SpecialRegistry.AIMBOT) || !aiming(p)) return;
        Entity t = p.level().getEntity(aimTarget);
        if (!(t instanceof LivingEntity l) || !l.isAlive()) return;
        Vec3 d = t.getEyePosition(partial).subtract(p.getEyePosition(partial));
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        yaw = p.getYRot() + Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
    }

    /** 開鏡中：槍械模組的開鏡，或拿弓／弩／望遠鏡舉鏡中。 */
    private static boolean aiming(LocalPlayer p) {
        if (PgClientGunOps.aiming()) return true;
        if (!p.isUsingItem()) return false;
        ItemUseAnimation a = p.getUseItem().getUseAnimation();
        return a == ItemUseAnimation.BOW || a == ItemUseAnimation.CROSSBOW || a == ItemUseAnimation.SPYGLASS;
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || Minecraft.getInstance().isPaused()) return;
        forceView(p, event.getPartialTick().getGameTimeDeltaPartialTick(true));
    }

    // ── 欸伺服器卡了：輸入封鎖 ────────────────────────────────────────────────

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer p) || !ActionLock.lagged(p)) return;
        PgClientCompat.clearMovement(event.getInput(), true, false, true);
        // 照斷線前的方向與速度一直走
        p.setDeltaMovement(drift.x, p.getDeltaMovement().y, drift.z);
    }

    private static boolean allowedWhileLagged(net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof PauseScreen || screen instanceof DeathScreen; // 仍可離開遊戲
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && event.getNewScreen() != null && ActionLock.lagged(p) && !allowedWhileLagged(event.getNewScreen())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        // 只擋按下；放開要讓原版收到，才不會卡住
        if (mc.player != null && mc.gui.screen() == null && event.getAction() == InputConstants.PRESS && ActionLock.lagged(mc.player)) event.setCanceled(true);
    }

    // ── 體型：畫面 ────────────────────────────────────────────────────────────

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre<?> event) {
        Float f = event.getRenderState().getRenderData(PgClientCompat.SCALE_KEY);
        scaledPose = f != null && f != 1f;
        if (!scaledPose) return;
        event.getPoseStack().pushPose();
        event.getPoseStack().scale(f, f, f);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post<?> event) {
        if (!scaledPose) return;
        scaledPose = false;
        event.getPoseStack().popPose();
    }

    /** 巨人的頭在方塊裡時，不要整個畫面蓋成方塊貼圖。 */
    @SubscribeEvent
    public static void onBlockOverlay(ExtractBlockScreenEffectEvent event) {
        if ((SpecialHooks.isGiant(event.getPlayer()) || SpecialHooks.isEthereal(event.getPlayer()))
                && event.getOverlayType() == ExtractBlockScreenEffectEvent.OverlayType.BLOCK) {
            event.setCanceled(true);
        }
    }

    // ── 暴雪：白茫茫的霧 ─────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        if (blizzard <= 0) return;
        float far = com.provinggrounds.ui.ClientClearView.effectBaseFar(event.getFarPlaneDistance());
        float near = com.provinggrounds.ui.ClientClearView.effectBaseNear(event.getNearPlaneDistance());
        event.setFarPlaneDistance(far + (Math.min(far, 24f) - far) * blizzard);
        event.setNearPlaneDistance(near + (Math.min(near, 1f) - near) * blizzard);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (blizzard <= 0) return;
        event.setRed(event.getRed() + (0.86f - event.getRed()) * blizzard);
        event.setGreen(event.getGreen() + (0.89f - event.getGreen()) * blizzard);
        event.setBlue(event.getBlue() + (0.93f - event.getBlue()) * blizzard);
    }
}
