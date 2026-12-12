package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientGunEffectsRenderer;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.gun.AdsRecoil;
import com.provinggrounds.gun.AdsInputState;
import com.provinggrounds.gun.AdsKeyExclusivity;
import com.provinggrounds.gun.FireMode;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.gun.WeaponHandling;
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
 * 目的: 計畫書 47-03 原生槍枝客戶端開火輸入、切換射擊模式(B)、雷射開關(V)、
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

    /** 按住開鏡（預設滑鼠右鍵）；與「點一下開鏡」互斥，最多一個有綁定。 */
    public static final KeyMapping ADS_HOLD = new KeyMapping(
        "key.provinggrounds.ads_hold",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.MOUSE,
        InputConstants.MOUSE_BUTTON_RIGHT,
        PgClientCompat.KEY_CATEGORY);

    /** 點一下開鏡（預設未綁定）；與「按住開鏡」互斥。 */
    public static final KeyMapping ADS_TOGGLE = new KeyMapping(
        "key.provinggrounds.ads_toggle",
        KeyConflictContext.IN_GAME,
        InputConstants.UNKNOWN,
        PgClientCompat.KEY_CATEGORY);

    private static final AdsInputState ADS_INPUT = new AdsInputState();
    private static final AdsKeyExclusivity.Tracker ADS_KEYS = new AdsKeyExclusivity.Tracker();
    private static boolean prevSprinting;
    private static int prevSelectedSlot = -1;

    private static final Random RNG = new Random();
    private static boolean prevAttackDown;
    private static long nextAllowedShotNs;
    private static int pendingBurstShots;
    private static long lastBurstTickNs;

    private static final AdsRecoil ADS_RECOIL = new AdsRecoil((int) System.nanoTime());
    private static float microCamPitch, microCamYaw, microCamRoll;
    private static long lastRenderNs;

    private static volatile Runnable emptyTriggerReloadHook;

    private ClientGunInput() {}

    public static void triggerCameraMicroShake(float pitchDeg, float yawDeg, float rollDeg) {
        microCamPitch = Math.max(-3.5f, Math.min(3.5f, microCamPitch + pitchDeg));
        microCamYaw = Math.max(-3.5f, Math.min(3.5f, microCamYaw + yawDeg));
        microCamRoll = Math.max(-4.5f, Math.min(4.5f, microCamRoll + rollDeg));
    }

    /**
     * 開鏡按鍵輸入（每個客戶端 tick 由 {@link ClientGunHudAndAds} 呼叫一次，選單開著也要呼叫以丟掉殘留點擊）。
     * 按住開鏡：按著才開；點一下開鏡：切換，開始衝刺、換彈、切槍或沒拿槍時自動解除。
     */
    public static boolean pollAdsInput(Player player, boolean holdsGun, boolean equipping, boolean reloading) {
        int clicks = 0;
        while (ADS_TOGGLE.consumeClick()) clicks++;
        boolean sprinting = player.isSprinting();
        boolean sprintStarted = sprinting && !prevSprinting;
        prevSprinting = sprinting;
        int slot = player.getInventory().getSelectedSlot();
        boolean switched = prevSelectedSlot >= 0 && slot != prevSelectedSlot;
        prevSelectedSlot = slot;
        boolean cancel = !holdsGun || equipping || reloading || sprintStarted || switched;
        return ADS_INPUT.update(ADS_HOLD.isDown(), clicks, cancel);
    }

    /** 解除「點一下開鏡」的持續開鏡（翻爬、離開世界等）。 */
    public static void clearAdsToggle() {
        ADS_INPUT.reset();
        prevSprinting = false;
        prevSelectedSlot = -1;
    }

    /**
     * 「按住開鏡」與「點一下開鏡」只能二選一：玩家改了其中一個，另一個自動清成未綁定。
     * 按鍵設定畫面開著時同步刷新按鈕文字。
     */
    private static void enforceAdsKeyExclusivity(Minecraft mc) {
        String hold = ADS_HOLD.getKey().getName() + "|" + ADS_HOLD.getKeyModifier();
        String toggle = ADS_TOGGLE.getKey().getName() + "|" + ADS_TOGGLE.getKeyModifier();
        AdsKeyExclusivity.Clear clear = ADS_KEYS.update(hold, !ADS_HOLD.isUnbound(), toggle, !ADS_TOGGLE.isUnbound());
        if (clear == AdsKeyExclusivity.Clear.NONE) return;
        KeyMapping target = clear == AdsKeyExclusivity.Clear.HOLD ? ADS_HOLD : ADS_TOGGLE;
        target.setKeyModifierAndCode(net.neoforged.neoforge.client.settings.KeyModifier.NONE, InputConstants.UNKNOWN);
        KeyMapping.resetMapping();
        ADS_INPUT.reset();
        ADS_KEYS.accept(ADS_HOLD.getKey().getName() + "|" + ADS_HOLD.getKeyModifier(),
            ADS_TOGGLE.getKey().getName() + "|" + ADS_TOGGLE.getKeyModifier());
        if (mc.options != null) mc.options.save();
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.options.controls.KeyBindsScreen keyBinds) {
            keyBinds.refreshKeybindLabels();
        }
    }

    public static void setEmptyTriggerReloadHook(Runnable hook) {
        emptyTriggerReloadHook = hook;
    }

    /** 走火詛咒或強制開火：以目前視角朝伺服器發射單發開火請求。 */
    public static void forceSingleShot(Player player) {
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) return;
        if (ActionLock.blocksActions(player) || DiveLock.fireLocked(player) || GunDataHelper.isReloading(player.getMainHandItem())) return;
        if (ClientGunAnim.isWeaponNotReady(player)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(player.getMainHandItem());
        if (def == null) return;
        long nowNs = System.nanoTime();
        long intervalNs = Math.round(def.fireIntervalMs() * 1_000_000.0);
        if (nowNs < nextAllowedShotNs) return;
        nextAllowedShotNs = nowNs + intervalNs;
        boolean ads = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(firePacket(player, ads));
        PgWeaponRuntime.markShooting(player);
        if (GunDataHelper.getAmmoCount(player.getMainHandItem()) > 0) playOwnGunshot(player.getMainHandItem(), def);
    }

    /** 第一人稱上跳／晃動倍率＝口徑視覺等級 × 配件與姿勢的最終後座倍率。 */
    static float visualRecoilScale(Player player, ItemStack held, WeaponDefinition def) {
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
        float posture = WeaponHandling.recoilPostureScale(ClientProneData.isProne(player.getUUID()), player.isCrouching());
        return WeaponHandling.finalRecoilScale(stats.recoilMultiplier(), posture)
            * def.animationProfile().recoilClass().visualShakeScale;
    }

    /** 腰射每發槍口左右擺峰值相對上跳的比例。 */
    public static final float HIP_YAW_KICK_RATIO = 0.6f;

    private static C2SFireWeaponPacket firePacket(Player player, boolean ads) {
        C2SFireWeaponPacket pkt = new C2SFireWeaponPacket(player.getYRot(), player.getXRot(), ads, ClientGunAnim.currentMuzzleLine(player));
        // 空槍扣扳機沒有火藥反作用力：不給槍身後座、不推進彈道飄移
        boolean live = GunDataHelper.getAmmoCount(player.getMainHandItem()) > 0;
        ItemStack held = player.getMainHandItem();
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (live && def != null) {
            // 腰射與開鏡同一套視角後座（同一個 AdsRecoil：垂直上跳、水平飄移、蓄力、冷卻），中途切換開鏡不重置
            WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
            if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
            float posture = WeaponHandling.recoilPostureScale(ClientProneData.isProne(player.getUUID()), player.isCrouching());
            // 配件×姿勢（下限 35%）同時作用在垂直、水平與第一人稱動畫
            float recoil = WeaponHandling.finalRecoilScale(stats.recoilMultiplier(), posture);
            float visual = recoil * def.animationProfile().recoilClass().visualShakeScale;
            ADS_RECOIL.onShot(System.currentTimeMillis(), (float) def.recoilPitch() * recoil,
                def.ballisticsProfile().spray(), recoil, def.fireIntervalMs());
            // 腰射槍口前端左右擺：方向＝目前後座飄移方向、幅度隨蓄力（未滿 10%），決定性、無隨機
            float yawKick = ads ? 0.0f
                : def.animationProfile().hipKickPitchDeg() * visual * HIP_YAW_KICK_RATIO * ADS_RECOIL.yawKickDirection();
            // 全武器通用槍身後座：臨界阻尼彈簧衝量（繞後方支點，無隨機顫抖；開鏡上揚由 RecoilClass 壓制、左右歸零）
            com.provinggrounds.client.anim.ViewmodelRecoilSpring.LOCAL.onShot(
                def.animationProfile().hipKickPitchDeg() * visual, def.animationProfile().kickBackPx() * recoil,
                yawKick, def.fireIntervalMs());
        }
        return pkt;
    }



    /** 本人槍聲：每發建立獨立的音效實例，不等伺服器回應；音高與音量微幅隨機。 */
    private static void playOwnGunshot(ItemStack held, WeaponDefinition def) {
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
        boolean suppressed = com.provinggrounds.compat.GunCompat.isSilenced(held) || stats.soundRangeMultiplier() < 0.62;
        var soundId = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(
            com.provinggrounds.gun.PgWeaponFireService.fireSound(def, suppressed));
        if (soundId == null) return;
        float volume = (suppressed ? 0.80f : 1.0f) * (0.94f + RNG.nextFloat() * 0.06f);
        float pitch = 0.97f + RNG.nextFloat() * 0.06f;
        com.provinggrounds.client.ClientSpatialAudio.playLocalShooterFireSound(soundId, volume, pitch);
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
        enforceAdsKeyExclusivity(mc);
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

        boolean attackDown = mc.gui.screen() == null && mc.options.keyAttack.isDown();
        boolean risingEdge = attackDown && !prevAttackDown;
        prevAttackDown = attackDown;

        boolean locked = ActionLock.blocksActions(player)
            || DiveLock.fireLocked(player)
            || GunDataHelper.isReloading(held)
            || GunDataHelper.isCycling(held)
            || ClientGunAnim.isWeaponNotReady(player)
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
            PGNetwork.sendToServer(firePacket(player, PgWeaponRuntime.adsProgress(player) > 0.4f));
            return;
        }
        if (!GunDataHelper.canFireState(held)) {
            return;
        }

        nextAllowedShotNs = nowNs + intervalNs;
        lastBurstTickNs = nowNs;
        boolean isAds = PgWeaponRuntime.adsProgress(player) > 0.4f;
        PGNetwork.sendToServer(firePacket(player, isAds));
        PgWeaponRuntime.markShooting(player);
        playOwnGunshot(held, def);

        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
        ClientGunHudAndAds.onShotFired(stats.recoilPitch());
        float roll = (RNG.nextFloat() * 2.0f - 1.0f) * 0.42f * visualRecoilScale(player, held, def);
        // 鏡頭震動只留橫滾（繞畫面中心轉，不移動準心）：俯仰／偏擺的震動會讓畫面與子彈方向錯開
        triggerCameraMicroShake(0.0f, 0.0f, isAds ? roll * 0.5f : roll);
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
            ADS_RECOIL.reset();
            return;
        }

        AdsRecoil.Delta kick = ADS_RECOIL.frame(System.currentTimeMillis(), (float) dtSec);
        if (kick != AdsRecoil.Delta.ZERO) {
            // 與滑鼠轉動（Entity.turn）同一種寫法：本幀與上一幀的角度一起加，畫面插值不抖
            float dp = -kick.pitchUpDeg();
            float dy = kick.yawRightDeg();
            float x = Math.max(-90.0f, Math.min(90.0f, player.getXRot() + dp));
            dp = x - player.getXRot();
            player.setXRot(x);
            player.xRotO = Math.max(-90.0f, Math.min(90.0f, player.xRotO + dp));
            player.setYRot(player.getYRot() + dy);
            player.yRotO += dy;
            player.setYHeadRot(player.getYHeadRot() + dy);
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
        ADS_RECOIL.reset();
        microCamPitch = 0f;
        microCamYaw = 0f;
        microCamRoll = 0f;
        PgWeaponRuntime.setClientTriggerHeld(false);
    }
}
