package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientGunEffectsRenderer;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.gun.FireMode;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.network.C2SCycleFireModePacket;
import com.provinggrounds.network.C2SFireWeaponPacket;
import com.provinggrounds.network.C2SToggleLaserPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.special.ActionLock;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

import java.util.Random;

/**
 * 檔案: ClientGunInput.java
 * 目的: 計畫書 47-03 / v0.52.3 原生槍枝客戶端開火輸入、檢視快捷鍵(I)、切換射擊模式(B)、雷射開關(V)、
 *   平滑後座力與第一人稱微幅機械震動（Micro Camera Shake）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGunInput {

    public static final KeyMapping CYCLE_FIRE_MODE = new KeyMapping(
        "key.provinggrounds.fire_mode",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_B,
        PgClientCompat.KEY_CATEGORY);

    public static final KeyMapping TOGGLE_LASER = new KeyMapping(
        "key.provinggrounds.toggle_laser",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_V,
        PgClientCompat.KEY_CATEGORY);

    public static final KeyMapping INSPECT_KEY = new KeyMapping(
        "key.provinggrounds.inspect",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_I,
        PgClientCompat.KEY_CATEGORY);

    private static final Random RNG = new Random();
    private static boolean prevAttackDown;
    private static long nextAllowedShotNs;
    private static int pendingBurstShots;
    private static long lastBurstTickNs;

    private static float recoilPitchRemaining;
    private static float recoilYawRemaining;
    private static float recoilRecoverPitch;
    private static float recoilRecoverYaw;
    private static float microCamPitch, microCamYaw, microCamRoll;
    private static long lastShotClientNs;
    private static long lastRenderNs;

    private static volatile Runnable emptyTriggerReloadHook;

    private ClientGunInput() {}

    public static void triggerCameraMicroShake(float pitchDeg, float yawDeg, float rollDeg) {
        microCamPitch = Math.max(-3.5f, Math.min(3.5f, microCamPitch + pitchDeg));
        microCamYaw = Math.max(-3.5f, Math.min(3.5f, microCamYaw + yawDeg));
        microCamRoll = Math.max(-4.5f, Math.min(4.5f, microCamRoll + rollDeg));
    }

    public static void setEmptyTriggerReloadHook(Runnable hook) {
        emptyTriggerReloadHook = hook;
    }

    /** 走火詛咒或強制開火：以目前視角朝伺服器發射單發開火請求。 */
    public static void forceSingleShot(Player player) {
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) return;
        if (ActionLock.blocksActions(player) || DiveLock.fireLocked(player) || GunDataHelper.isReloading(player.getMainHandItem())) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(player.getMainHandItem());
        if (def == null) return;
        long nowNs = System.nanoTime();
        long intervalNs = Math.round(def.fireIntervalMs() * 1_000_000.0);
        if (nowNs < nextAllowedShotNs) return;
        ClientGunAnim.cancelPressCheck();
        nextAllowedShotNs = nowNs + intervalNs;
        boolean ads = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(new C2SFireWeaponPacket(player.getYHeadRot(), player.getXRot(), ads));
        PgWeaponRuntime.markShooting(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractionTrigger(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() && !event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) return;
        // 抑制原版空揮手臂、敲擊方塊與無效互動音效
        event.setSwingHand(false);
        if (event.isAttack() || mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.BLOCK) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player instanceof net.minecraft.client.player.LocalPlayer lp) {
            ClientGunAnim.tick(lp);
        }
        if (player == null) {
            resetState();
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) {
            resetState();
            return;
        }

        while (CYCLE_FIRE_MODE.consumeClick()) {
            if (mc.gui.screen() == null && !ActionLock.blocksActions(player)
                    && !GunDataHelper.isReloading(held) && !GunDataHelper.isCycling(held)) {
                PGNetwork.sendToServer(new C2SCycleFireModePacket());
            }
        }

        while (TOGGLE_LASER.consumeClick()) {
            if (mc.gui.screen() == null && !ActionLock.blocksActions(player) && GunDataHelper.hasLaserSight(held)) {
                PGNetwork.sendToServer(new C2SToggleLaserPacket());
            }
        }

        while (INSPECT_KEY.consumeClick()) {
            if (mc.gui.screen() == null && !ActionLock.blocksActions(player)
                    && !GunDataHelper.isReloading(held) && !GunDataHelper.isCycling(held)
                    && PgWeaponRuntime.adsProgress(player) < 0.2f
                    && player instanceof net.minecraft.client.player.LocalPlayer lp) {
                ClientGunAnim.startPressCheck(lp);
            }
        }

        boolean attackDown = mc.gui.screen() == null && mc.options.keyAttack.isDown();
        boolean risingEdge = attackDown && !prevAttackDown;
        prevAttackDown = attackDown;

        boolean locked = ActionLock.blocksActions(player)
            || DiveLock.fireLocked(player)
            || GunDataHelper.isReloading(held)
            || GunDataHelper.isCycling(held)
            || PendingWheelSwitchManager.hasClientPending();

        if (locked) {
            pendingBurstShots = 0;
            PgWeaponRuntime.setClientTriggerHeld(false);
            return;
        }

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) {
            PgWeaponRuntime.setClientTriggerHeld(false);
            return;
        }

        FireMode mode = GunDataHelper.getFireMode(held);
        if (mode == null) mode = def.defaultFireMode();
        boolean holdingTrigger = (mode == FireMode.AUTO && attackDown) || pendingBurstShots > 0;
        PgWeaponRuntime.setClientTriggerHeld(holdingTrigger);

        long nowNs = System.nanoTime();
        long intervalNs = Math.round(def.fireIntervalMs() * 1_000_000.0);

        boolean shouldFire = false;
        if (risingEdge) {
            if (mode == FireMode.BURST) {
                pendingBurstShots = 3;
            } else if (mode == FireMode.SEMI && nowNs >= nextAllowedShotNs) {
                shouldFire = true;
            }
        }
        if (mode == FireMode.AUTO && attackDown && nowNs >= nextAllowedShotNs) {
            shouldFire = true;
        } else if (mode == FireMode.BURST && pendingBurstShots > 0 && nowNs >= nextAllowedShotNs) {
            shouldFire = true;
            pendingBurstShots--;
        }

        if (pendingBurstShots > 0 && (nowNs - lastBurstTickNs) > 750_000_000L) {
            pendingBurstShots = 0;
        }

        if (!shouldFire) return;

        int ammo = GunDataHelper.getAmmoCount(held);
        if (ammo <= 0) {
            pendingBurstShots = 0;
            if (risingEdge && emptyTriggerReloadHook != null) {
                emptyTriggerReloadHook.run();
            }
            nextAllowedShotNs = nowNs + Math.max(intervalNs, 200_000_000L);
            PGNetwork.sendToServer(new C2SFireWeaponPacket(player.getYHeadRot(), player.getXRot(), PgWeaponRuntime.adsProgress(player) > 0.4f));
            return;
        }
        if (!GunDataHelper.canFireState(held)) {
            return;
        }

        ClientGunAnim.cancelPressCheck();
        nextAllowedShotNs = nowNs + intervalNs;
        lastBurstTickNs = nowNs;
        lastShotClientNs = nowNs;
        boolean isAds = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(new C2SFireWeaponPacket(player.getYHeadRot(), player.getXRot(), isAds));
        PgWeaponRuntime.markShooting(player);

        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
        float postureScale = ClientProneData.isProne(player.getUUID()) ? 0.65f : (player.isCrouching() ? 0.80f : 1.0f);
        if (isAds) postureScale *= 0.78f;

        float side = ClientGunAnim.mainHandSide(player);
        float kickP = (float) (stats.recoilPitch() * postureScale);
        float kickY = (float) ((RNG.nextDouble() * 2.0 - 1.0 + 0.18 * side) * stats.recoilYaw() * postureScale);
        recoilPitchRemaining += kickP;
        recoilYawRemaining += kickY;
        recoilRecoverPitch = Math.min(10.0f, recoilRecoverPitch + kickP * 0.52f);
        recoilRecoverYaw += kickY * 0.45f;
        ClientGunHudAndAds.onShotFired(stats.recoilPitch());
        ClientGunEffectsRenderer.onLocalMuzzleTrigger(player, def, stats.soundRangeMultiplier() < 0.62);
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        double dtSec = lastRenderNs == 0 ? 0.016 : Math.min(0.05, (now - lastRenderNs) / 1.0e9);
        lastRenderNs = now;

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player instanceof net.minecraft.client.player.LocalPlayer lp) {
            ClientGunAnim.tick(lp);
        }
        if (player == null) {
            recoilPitchRemaining = 0f;
            recoilYawRemaining = 0f;
            recoilRecoverPitch = 0f;
            recoilRecoverYaw = 0f;
            return;
        }

        if (Math.abs(recoilPitchRemaining) > 1e-4f || Math.abs(recoilYawRemaining) > 1e-4f) {
            float alpha = (float) Math.min(1.0, dtSec * 26.0);
            float dp = recoilPitchRemaining * alpha;
            float dy = recoilYawRemaining * alpha;
            recoilPitchRemaining -= dp;
            recoilYawRemaining -= dy;
            player.setXRot(Math.max(-90f, Math.min(90f, player.getXRot() - dp)));
            player.setYRot(player.getYRot() + dy);
        } else if ((now - lastShotClientNs) > 130_000_000L
                && (Math.abs(recoilRecoverPitch) > 1e-4f || Math.abs(recoilRecoverYaw) > 1e-4f)) {
            float recAlpha = (float) Math.min(1.0, dtSec * 7.5);
            float rp = recoilRecoverPitch * recAlpha;
            float ry = recoilRecoverYaw * recAlpha;
            recoilRecoverPitch -= rp;
            recoilRecoverYaw -= ry;
            player.setXRot(Math.max(-90f, Math.min(90f, player.getXRot() + rp)));
            player.setYRot(player.getYRot() - ry);
        }

        float decay = (float) Math.exp(-14.0 * dtSec);
        microCamPitch = Math.abs(microCamPitch) < 1e-3f ? 0f : microCamPitch * decay;
        microCamYaw = Math.abs(microCamYaw) < 1e-3f ? 0f : microCamYaw * decay;
        microCamRoll = Math.abs(microCamRoll) < 1e-3f ? 0f : microCamRoll * decay;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (Math.abs(microCamPitch) > 1e-3f) event.setPitch(event.getPitch() + microCamPitch);
        if (Math.abs(microCamYaw) > 1e-3f) event.setYaw(event.getYaw() + microCamYaw);
        if (Math.abs(microCamRoll) > 1e-3f) event.setRoll(event.getRoll() + microCamRoll);
    }

    private static void resetState() {
        prevAttackDown = false;
        pendingBurstShots = 0;
        recoilRecoverPitch = 0f;
        recoilRecoverYaw = 0f;
        microCamPitch = 0f;
        microCamYaw = 0f;
        microCamRoll = 0f;
        PgWeaponRuntime.setClientTriggerHeld(false);
    }
}
