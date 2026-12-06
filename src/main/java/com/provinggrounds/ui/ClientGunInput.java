package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.gun.FireMode;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.network.C2SCycleFireModePacket;
import com.provinggrounds.network.C2SFireWeaponPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.special.ActionLock;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Random;

/**
 * 檔案: ClientGunInput.java
 * 目的: 計畫書 47-03 原生槍枝客戶端開火輸入、全自動／三連發／半自動節拍、B 鍵切換射擊模式與平滑後座力回饋。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGunInput {

    public static final KeyMapping CYCLE_FIRE_MODE = new KeyMapping(
        "key.provinggrounds.fire_mode",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_B,
        "key.categories.provinggrounds");

    private static final Random RNG = new Random();
    private static boolean prevAttackDown;
    private static long nextAllowedShotNs;
    private static int pendingBurstShots;
    private static long lastBurstTickNs;

    private static float recoilPitchRemaining;
    private static float recoilYawRemaining;
    private static long lastRenderNs;

    private static volatile Runnable emptyTriggerReloadHook;

    private ClientGunInput() {}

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
        nextAllowedShotNs = nowNs + intervalNs;
        boolean ads = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(new C2SFireWeaponPacket(player.getYHeadRot(), player.getXRot(), ads));
        PgWeaponRuntime.markShooting(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractionTrigger(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) return;
        // 抑制原版空揮手臂與破壞方塊動作
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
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
            if (mc.screen == null && !ActionLock.blocksActions(player) && !GunDataHelper.isReloading(held)) {
                PGNetwork.sendToServer(new C2SCycleFireModePacket());
            }
        }

        boolean attackDown = mc.screen == null && mc.options.keyAttack.isDown();
        boolean risingEdge = attackDown && !prevAttackDown;
        prevAttackDown = attackDown;

        boolean locked = ActionLock.blocksActions(player)
            || DiveLock.fireLocked(player)
            || GunDataHelper.isReloading(held)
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

        nextAllowedShotNs = nowNs + intervalNs;
        lastBurstTickNs = nowNs;
        boolean isAds = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(new C2SFireWeaponPacket(player.getYHeadRot(), player.getXRot(), isAds));
        PgWeaponRuntime.markShooting(player);

        WeaponDefinition.EffectiveStats stats = def.computeEffectiveStats(GunDataHelper.resolveInstalledAttachmentDefs(held));
        float postureScale = ClientProneData.isProne(player.getUUID()) ? 0.65f : (player.isCrouching() ? 0.80f : 1.0f);
        if (isAds) postureScale *= 0.78f;

        recoilPitchRemaining += (float) (stats.recoilPitch() * postureScale);
        float yawKick = (float) ((RNG.nextDouble() * 2.0 - 1.0) * stats.recoilYaw() * postureScale);
        recoilYawRemaining += yawKick;
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        long now = System.nanoTime();
        double dtSec = lastRenderNs == 0 ? 0.016 : Math.min(0.05, (now - lastRenderNs) / 1.0e9);
        lastRenderNs = now;

        if (Math.abs(recoilPitchRemaining) < 1e-4f && Math.abs(recoilYawRemaining) < 1e-4f) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            recoilPitchRemaining = 0f;
            recoilYawRemaining = 0f;
            return;
        }
        float alpha = (float) Math.min(1.0, dtSec * 24.0);
        float dp = recoilPitchRemaining * alpha;
        float dy = recoilYawRemaining * alpha;
        recoilPitchRemaining -= dp;
        recoilYawRemaining -= dy;
        player.setXRot(Math.max(-90f, Math.min(90f, player.getXRot() - dp)));
        player.setYRot(player.getYRot() + dy);
    }

    private static void resetState() {
        prevAttackDown = false;
        pendingBurstShots = 0;
        PgWeaponRuntime.setClientTriggerHeld(false);
    }
}
