package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.gun.AdsOpticTier;
import com.provinggrounds.gun.AdsTickTrigger;
import com.provinggrounds.gun.FireMode;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgBulletBallistics;
import com.provinggrounds.gun.PgReloadManager;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.network.C2SSetAdsPacket;
import com.provinggrounds.gun.EquipLock;
import com.provinggrounds.gun.HoldKeyGate;
import com.provinggrounds.gun.WeaponHandling;
import com.provinggrounds.network.C2SStartReloadPacket;
import com.provinggrounds.network.C2SStartUnloadPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * 檔案: ClientGunHudAndAds.java
 * 目的: 計畫書 47-05 / 47-06 客戶端換彈按鍵(R)、配件改裝快捷鍵(Z)、開鏡平滑 FOV 縮放、
 *   動態身法準心與右下角槍枝彈藥 HUD（高倍鏡準心只在瞄具模型上，HUD 不另畫）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGunHudAndAds {

    public static final KeyMapping RELOAD_KEY = new KeyMapping(
        "key.provinggrounds.reload",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_R,
        PgClientCompat.KEY_CATEGORY);

    private static final HoldKeyGate RELOAD_GATE = new HoldKeyGate();

    public static final KeyMapping ATTACH_MENU_KEY = new KeyMapping(
        "key.provinggrounds.attachments",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_Z,
        PgClientCompat.KEY_CATEGORY);

    private static float adsSmooth;
    private static float adsAnimStart;
    private static float adsAnimTarget;
    private static float adsLinearPhase = 1.0f;
    private static boolean prevServerAdsSent;
    private static long lastAdsRefreshMs;
    private static long lastRenderNs;
    private static float crosshairBloom;
    private static float meleeForwardFovDip;
    /** 本幀要套用的高倍鏡周邊模糊後處理（null＝不套用），由 GameRendererAdsBlurMixin 讀取。 */
    private static Identifier adsBlurEffect;
    private static final Identifier[] ADS_BLUR_EFFECTS = buildAdsBlurEffects();

    // 2026-12：高倍鏡動態視差殘影（Scope Shadow）已整套移除——它是 GUI 層的 2D 螢幕空間貼圖，
    // 只能以固定畫面圓裁切，跟著後座彈簧、開鏡頂點、步態與橫移晃動的 3D 鏡框對不齊，快速轉視角時會飛出鏡框外。

    private ClientGunHudAndAds() {}

    /** 目前開鏡進度（已套 Ease-Out；ClientGunAnim 用來決定何時換成開鏡薄框模型）。 */
    public static float adsProgress() {
        return adsSmooth;
    }

    private static Identifier[] buildAdsBlurEffects() {
        Identifier[] out = new Identifier[AdsOpticTier.BLUR_LEVELS + 1];
        for (int i = 1; i <= AdsOpticTier.BLUR_LEVELS; i++) {
            out[i] = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, AdsOpticTier.postEffectPath(i));
        }
        return out;
    }

    /** 高倍鏡開鏡到位時回傳 provinggrounds:ads_blur_N；1 倍瞄具、未開鏡、設定關閉時回傳 null。 */
    public static Identifier currentAdsBlurEffect() {
        return adsBlurEffect;
    }

    private static boolean adsPeripheralBlurEnabled() {
        try {
            return com.provinggrounds.config.PGClientConfig.CLIENT.adsPeripheralBlur.get();
        } catch (IllegalStateException ignored) {
            return true;
        }
    }

    /** 開鏡喀噠聲的觸發判斷（按鍵意圖與實際開鏡同 tick 上升才響）。 */
    private static final AdsTickTrigger ADS_TICK = new AdsTickTrigger();

    public static void triggerForwardCameraPulse(float dipDeg) {
        meleeForwardFovDip = Mth.clamp(meleeForwardFovDip + dipDeg, 0.0f, 3.8f);
    }

    public static void onShotFired(double recoilPitch) {
        crosshairBloom = Math.min(4.2f, crosshairBloom + (float) Math.max(0.45, recoilPitch * 0.55));
    }

    public static void requestReloadFromTrigger() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && GunDataHelper.isNativeGun(mc.player.getMainHandItem())) {
            PGNetwork.sendToServer(new C2SStartReloadPacket());
        }
    }

    public static void cancelForClimb(Player player) {
        adsSmooth = 0f;
        adsAnimStart = 0f;
        adsAnimTarget = 0f;
        adsLinearPhase = 1.0f;
        ClientGunInput.clearAdsToggle(); // 翻爬強制收鏡：點一下開鏡一併解除，翻完不會自己再開鏡
        if (prevServerAdsSent) {
            prevServerAdsSent = false;
            PGNetwork.sendToServer(new C2SSetAdsPacket(false));
        }
        PgWeaponRuntime.setClientAdsProgress(0f);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            adsSmooth = 0f;
            adsAnimStart = 0f;
            adsAnimTarget = 0f;
            adsLinearPhase = 1.0f;
            if (prevServerAdsSent) prevServerAdsSent = false;
            ClientGunInput.clearAdsToggle();
            ADS_TICK.reset();
            PgWeaponRuntime.setClientAdsProgress(0f);
            return;
        }

        if (player instanceof net.minecraft.client.player.LocalPlayer lp) {
            ClientGunAnim.tick(lp); // 先偵測切槍，同一 tick 就鎖住開鏡
        }
        ItemStack held = player.getMainHandItem();
        boolean holdsGun = GunDataHelper.isNativeGun(held);
        boolean equipping = ClientGunAnim.isWeaponNotReady(player);

        boolean reloadClicked = false;
        while (RELOAD_KEY.consumeClick()) reloadClicked = true;
        if (mc.gui.screen() == null && holdsGun && !equipping && !ActionLock.blocksActions(player) && !DiveLock.weaponsLocked(player)) {
            // 短按（放開時）換彈；按住超過 0.4 秒退彈
            switch (RELOAD_GATE.update(RELOAD_KEY.isDown(), reloadClicked, System.currentTimeMillis())) {
                case TAP -> PGNetwork.sendToServer(new C2SStartReloadPacket());
                case HOLD -> PGNetwork.sendToServer(new C2SStartUnloadPacket());
                case NONE -> {}
            }
        } else {
            RELOAD_GATE.reset();
        }

        while (ATTACH_MENU_KEY.consumeClick()) {
            if (mc.gui.screen() == null && holdsGun && !ActionLock.blocksActions(player)) {
                mc.gui.setScreen(new PgAttachmentScreen());
            }
        }

        // 開鏡按鍵：按住開鏡／點一下開鏡（按鍵設定二選一；點一下開鏡在衝刺、換彈、切槍時自動解除）
        boolean adsInput = ClientGunInput.pollAdsInput(player, holdsGun, equipping,
            holdsGun && GunDataHelper.isReloading(held));
        boolean wantAds = holdsGun
            && !equipping
            && mc.gui.screen() == null
            && adsInput
            && !ActionLock.blocksActions(player)
            && !DiveLock.weaponsLocked(player)
            && !GunDataHelper.isReloading(held)
            && !GunDataHelper.isCycling(held)
            && !player.hasEffect(SpecialRegistry.NO_ADS)
            && !com.provinggrounds.client.anim.WallRaise.LOCAL.blocksAds();   // 貼牆大幅舉槍時不能開鏡

        // 開鏡瞬間金屬輕碰：只在玩家親手開鏡的那一 tick 響一次（換彈結束自動回鏡、連射都不算），只在本機播放
        if (ADS_TICK.update(holdsGun && adsInput, wantAds)) {
            com.provinggrounds.client.ClientSpatialAudio.playOwnWeaponSound(PgSounds.WEAPON_ADS_TICK.get(), 1.0f, 1.0f);
        }

        long nowMs = System.currentTimeMillis();
        // 舊的開鏡／收鏡布料摩擦聲（weapon.ads_in／ads_out）已依使用者要求移除，開鏡只剩上面的金屬喀噠聲
        if (wantAds != prevServerAdsSent || (wantAds && (nowMs - lastAdsRefreshMs) >= 150L)) {
            prevServerAdsSent = wantAds;
            lastAdsRefreshMs = nowMs;
            PGNetwork.sendToServer(new C2SSetAdsPacket(wantAds));
        }
        if (!holdsGun) {
            adsSmooth = 0f;
            adsAnimStart = 0f;
            adsAnimTarget = 0f;
            adsLinearPhase = 1.0f;
            crosshairBloom = 0f;
            PgWeaponRuntime.setClientAdsProgress(0f);
        }
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        double dtSec = lastRenderNs == 0 ? 0.016 : Math.min(0.05, (now - lastRenderNs) / 1.0e9);
        lastRenderNs = now;

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) {
            adsSmooth = 0f;
            adsAnimStart = 0f;
            adsAnimTarget = 0f;
            adsLinearPhase = 1.0f;
            adsBlurEffect = null;
            PgWeaponRuntime.setClientAdsProgress(0f);
            return;
        }
        ItemStack held = player.getMainHandItem();
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        int adsTicks = stats != null ? stats.adsTicks() : 5;
        float speed = WeaponHandling.adsSpeedPerSec(adsTicks,
            WeaponHandling.weightOf(GunDataHelper.resolveWeapon(player.getMainHandItem())));
        float target = prevServerAdsSent ? 1.0f : 0.0f;
        if (Math.abs(target - adsAnimTarget) > 0.01f) {
            adsAnimStart = adsSmooth;
            adsAnimTarget = target;
            adsLinearPhase = 0.0f;
        }
        if (adsLinearPhase < 1.0f) {
            adsLinearPhase = Math.min(1.0f, adsLinearPhase + speed * (float) dtSec);
            adsSmooth = stepAdsEaseOut(adsLinearPhase, adsAnimStart, adsAnimTarget);
        } else {
            adsSmooth = adsAnimTarget;
        }
        if (crosshairBloom > 0f) {
            crosshairBloom = Math.max(0f, crosshairBloom - (float) (dtSec * 6.5));
        }
        if (meleeForwardFovDip > 0f) {
            meleeForwardFovDip = Math.max(0f, meleeForwardFovDip * (float) Math.exp(-16.0 * dtSec) - (float) (dtSec * 3.0));
        }
        PgWeaponRuntime.setClientAdsProgress(adsSmooth);
        // 開鏡分級：1 倍瞄具只縮放；2 倍以上開鏡到位後逐段淡入周邊模糊＋暗角（可在客戶端設定關閉）
        int blurLevel = stats != null
            ? AdsOpticTier.peripheralBlurLevel(stats.adsFovMultiplier(), adsSmooth, adsPeripheralBlurEnabled())
            : 0;
        adsBlurEffect = ADS_BLUR_EFFECTS[blurLevel];
    }

    /** 以非線性三次方減速度曲線（Cubic Ease-Out: 1 - (1 - t)^3）計算開鏡目標進度。 */
    public static float stepAdsEaseOut(float linearPhase, float start, float target) {
        return Mth.lerp(WeaponTransformHelper.easeOutCubic(linearPhase), start, target);
    }

    /** 正在算第一人稱手持物 FOV（由 mixin/CameraHudFovMixin 設定；只在渲染執行緒用）。 */
    private static boolean computingHudFov;

    public static void setComputingHudFov(boolean value) {
        computingHudFov = value;
    }

    /** 目前這次 ComputeFov 是不是在算第一人稱手持物 FOV（client/CompetitiveFov 只鎖世界 FOV）。 */
    public static boolean isComputingHudFov() {
        return computingHudFov;
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) return;
        float fov = (float) event.getFOV();
        if (adsSmooth > 0.001f) {
            ItemStack held = player.getMainHandItem();
            WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
            if (stats != null) {
                // adsSmooth 已套用遞減式 Ease-Out Cubic 曲線，使 FOV 縮放與開鏡位移呈現 TACZ 式快啟柔停節奏
                double target = stats.adsFovMultiplier();
                if (computingHudFov) {
                    // 第一人稱槍身：瞄具有專屬倍率就用它（瞄具視窗放大到畫面目標大小），世界縮放不變
                    WeaponDefinition def = GunDataHelper.resolveWeapon(held);
                    float vm = def != null
                        ? def.sockets().viewmodelFovFor(GunDataHelper.getAttachment(held, com.provinggrounds.gun.AttachmentSlot.SCOPE))
                        : Float.NaN;
                    if (!Float.isNaN(vm)) target = vm;
                }
                double fovMult = Mth.lerp(adsSmooth, 1.0, target);
                fov = (float) (fov * fovMult);
            }
        }
        if (meleeForwardFovDip > 0.01f) {
            fov = Math.max(Math.min(30.0f, fov), fov - meleeForwardFovDip);
        }
        event.setFOV(fov);
    }

    /** 開鏡靈敏度依真實放大倍率等比例降低（只對倍鏡；1 倍瞄具與機瞄不變）。 */
    @SubscribeEvent
    public static void onPlayerTurn(net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent event) {
        Player player = Minecraft.getInstance().player;
        if (player == null || adsSmooth <= 0.001f) return;
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(player.getMainHandItem());
        if (stats == null || !AdsOpticTier.isHighPower(stats.adsFovMultiplier())) return;
        double turnScale = Mth.lerp(adsSmooth, 1.0, 1.0 / AdsOpticTier.magnification(stats.adsFovMultiplier()));
        event.setMouseSensitivity(AdsOpticTier.scaledSensitivity(event.getMouseSensitivity(), turnScale));
    }

    /** 倍鏡開鏡權重 0..1（開鏡進度 0.5 起淡入、0.9 到滿）；沒拿倍鏡槍回傳 0。 */
    public static float highPowerAdsWeight() {
        Player player = Minecraft.getInstance().player;
        if (player == null || adsSmooth <= 0.5f) return 0.0f;
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(player.getMainHandItem());
        if (stats == null || !AdsOpticTier.isHighPower(stats.adsFovMultiplier())) return 0.0f;
        return Mth.clamp((adsSmooth - 0.5f) / 0.4f, 0.0f, 1.0f);
    }

    public static final GuiLayer OVERLAY = (gfx, partialTick) -> {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (mc.gui.hud.isHidden() || player == null || player.hasEffect(SpecialRegistry.HUD_JAM)) return;
        int sw = gfx.guiWidth(), sh = gfx.guiHeight();
        renderThrowableFuseBar(gfx, player, sw, sh);
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (def == null || stats == null) return;

        // 1. 高倍鏡（2 倍以上）：HUD 不再疊任何圓環或分劃（2026-12 去除雙準心重疊），
        //    只看瞄具模型本體上的單一自發光刻度準心；鏡框外由後處理周邊模糊＋暗角處理
        boolean highPowerAds = adsSmooth > 0.72f && AdsOpticTier.isHighPower(stats.adsFovMultiplier());
        // 2. 腰射實際著彈點：沿槍管彈道線找第一個方塊／目標並投影到畫面；槍口受阻時主準心移到牆上的著彈點
        boolean hip = !highPowerAds && adsSmooth < 0.75f;
        ImpactState impact = hip ? updateImpactCrosshair(player, sw, sh, partialTick) : null;
        if (!hip) impactShown = null;
        boolean blocked = impact != null && impact.obstructed();
        int cx = impact != null ? Math.round(impact.x()) : sw / 2;
        int cy = impact != null ? Math.round(impact.y()) : sh / 2;
        if (hip && shouldShowScreenCrosshair(player)) {
            // 動態散布準心（受 showCrosshair 與 showCrosshairWithLaser 雙開關控制），畫在實際著彈點
            renderDynamicCrosshair(gfx, player, def, stats, cx, cy);
        }
        if (blocked) {
            // 槍口受阻：不論準心開關都提示（子彈會打在牆上）；中心留極細半透明定位點
            renderBlockedMarker(gfx, cx, cy, sw, sh);
        }

        // 3. 右下角武器狀態 HUD
        renderWeaponStatusPanel(gfx, mc.font, player, held, def, stats, sw, sh);
    };

    /** 準心下方 14px 處繪製 72×3px 投擲物引信讀條（可掐雷：白底＋左至右紅條；不可掐雷：僅純白蓄力條）。 */
    private static void renderThrowableFuseBar(GuiGraphicsExtractor gfx, Player player, int sw, int sh) {
        if (!player.isUsingItem()) return;
        ItemStack useStack = player.getUseItem();
        int heldTicks = Math.max(0, useStack.getUseDuration(player) - player.getUseItemRemainingTicks());
        var fuseState = com.provinggrounds.item.PgThrowableItem.computeFuseHudState(useStack, heldTicks);
        if (!fuseState.visible()) return;

        int barW = 72;
        int barH = 3;
        int x = sw / 2 - barW / 2;
        int y = sh / 2 + 14;
        // 白色半透明底條
        gfx.fill(x, y, x + barW, y + barH, 0x70FFFFFF);
        int fillW = Math.round(barW * Mth.clamp(fuseState.progress(), 0.0f, 1.0f));
        if (fillW > 0) {
            int fillColor = fuseState.cookable() ? 0xCCFF3333 : 0xE6FFFFFF;
            gfx.fill(x, y, x + fillW, y + barH, fillColor);
        }
    }

    /** v0.52.15：全域準心開關與啟用紅外線時準心顯示開關的純判定邏輯。 */
    public static boolean shouldShowCrosshair(boolean globalShowCrosshair, boolean showCrosshairWithLaser,
                                              boolean holdingGun, boolean laserActive) {
        if (!globalShowCrosshair) return false;
        if (holdingGun && laserActive && !showCrosshairWithLaser) return false;
        return true;
    }

    public static boolean shouldShowScreenCrosshair(@javax.annotation.Nullable Player player) {
        boolean globalShow = false;
        boolean withLaser = false;
        try {
            globalShow = com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshair.get();
            withLaser = com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshairWithLaser.get();
        } catch (IllegalStateException ignored) {}
        if (player == null) return globalShow;
        ItemStack held = player.getMainHandItem();
        boolean holdingGun = GunDataHelper.isNativeGun(held);
        boolean laserActive = holdingGun && GunDataHelper.isLaserActive(held);
        return shouldShowCrosshair(globalShow, withLaser, holdingGun, laserActive);
    }

    /** 這一幀的實際著彈點準心（GUI 座標）與是否受阻。 */
    record ImpactState(float x, float y, boolean obstructed) {}

    private static float[] impactShown;
    private static long impactLastNs;

    /**
     * 沿伺服器同一條腰射彈道線（ClientGunAnim.currentMuzzleLine，穿過第一人稱 3D 槍口）找第一個方塊或目標，
     * 投影到畫面並平滑跟隨；沒被擋就回到中心。
     */
    private static ImpactState updateImpactCrosshair(Player player, int sw, int sh, net.minecraft.client.DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        float cx = sw * 0.5f, cy = sh * 0.5f;
        long now = System.nanoTime();
        float dtSec = impactLastNs == 0L ? 0.016f : Math.min(0.1f, (now - impactLastNs) / 1.0e9f);
        impactLastNs = now;
        if (mc.level == null || !(player instanceof net.minecraft.client.player.LocalPlayer lp)) return null;
        net.minecraft.client.Camera cam = mc.gameRenderer.mainCamera();
        org.joml.Vector3fc f = cam.forwardVector(), u = cam.upVector();
        if (f.lengthSquared() < 1.0e-6f) return null;
        net.minecraft.world.phys.Vec3 eye = cam.position();
        org.joml.Vector3f r = new org.joml.Vector3f(f).cross(u).normalize();
        double[] eyeA = {eye.x, eye.y, eye.z}, fA = {f.x(), f.y(), f.z()}, uA = {u.x(), u.y(), u.z()}, rA = {r.x, r.y, r.z};

        com.provinggrounds.gun.MuzzleLine line = ClientGunAnim.currentMuzzleLine(lp);
        float pt = dt.getGameTimeDeltaPartialTick(false);
        net.minecraft.world.phys.Vec3 start = player.getEyePosition(pt).add(line.offset());
        double range = 256.0;
        net.minecraft.world.phys.Vec3 barrelHit = rayHit(player, start, line.dir(), range);
        boolean hitSomething = barrelHit != null;
        net.minecraft.world.phys.Vec3 point = hitSomething ? barrelHit : start.add(line.dir().scale(range));
        net.minecraft.world.phys.Vec3 look = new net.minecraft.world.phys.Vec3(f.x(), f.y(), f.z());
        net.minecraft.world.phys.Vec3 viewHit = rayHit(player, eye, look, range);
        double viewDist = viewHit != null ? viewHit.distanceTo(eye) : Double.POSITIVE_INFINITY;

        float[] p = com.provinggrounds.gun.ImpactCrosshair.project(eyeA, fA, uA, rA,
            new double[]{point.x, point.y, point.z}, WeaponTransformHelper.latestWorldFovDeg(), sw, sh);
        // 衝刺時槍收在胸前（High-Ready），不提示受阻；貼牆舉槍除外
        float raise = com.provinggrounds.client.anim.WallRaise.LOCAL.value();
        boolean blocked = (!player.isSprinting() || raise > com.provinggrounds.gun.ImpactCrosshair.OBSTRUCT_RAISE)
            && com.provinggrounds.gun.ImpactCrosshair.obstructed(
                hitSomething ? point.distanceTo(eye) : Double.POSITIVE_INFINITY, viewDist, hitSomething, raise);
        float tx = blocked && p[2] > 0f ? Mth.clamp(p[0], 4f, sw - 4f) : cx;
        float ty = blocked && p[2] > 0f ? Mth.clamp(p[1], 4f, sh - 4f) : cy;
        if (impactShown == null) impactShown = new float[]{cx, cy};
        impactShown = com.provinggrounds.gun.ImpactCrosshair.follow(impactShown, tx, ty, cx, cy, dtSec);
        return new ImpactState(impactShown[0], impactShown[1], blocked);
    }

    /** 從 start 沿 dir 找第一個方塊或可命中的實體，回傳命中點；都沒有回傳 null。 */
    @javax.annotation.Nullable
    private static net.minecraft.world.phys.Vec3 rayHit(Player player, net.minecraft.world.phys.Vec3 start,
                                                         net.minecraft.world.phys.Vec3 dir, double range) {
        net.minecraft.world.phys.Vec3 end = start.add(dir.scale(range));
        net.minecraft.world.phys.BlockHitResult block = player.level().clip(new net.minecraft.world.level.ClipContext(
            start, end, net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        net.minecraft.world.phys.Vec3 best = block.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? null : block.getLocation();
        net.minecraft.world.phys.Vec3 limit = best != null ? best : end;
        net.minecraft.world.phys.EntityHitResult ent = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
            player, start, limit, new net.minecraft.world.phys.AABB(start, limit).inflate(1.0),
            e -> !e.isSpectator() && e.isPickable() && e != player, start.distanceToSqr(limit));
        return ent != null ? ent.getLocation() : best;
    }

    /** 槍口受阻提示：著彈點四角紅色括號＋中心極細半透明定位點。 */
    private static void renderBlockedMarker(GuiGraphicsExtractor gfx, int x, int y, int sw, int sh) {
        int red = 0xE6FF4A3A, shade = 0x8C000000;
        int g = 5, l = 3;
        int[][] corners = {{-1, -1}, {1, -1}, {-1, 1}, {1, 1}};
        for (int[] c : corners) {
            int ox = x + c[0] * g, oy = y + c[1] * g;
            int hx0 = Math.min(ox, ox - c[0] * l), hx1 = Math.max(ox, ox - c[0] * l) + 1;
            int vy0 = Math.min(oy, oy - c[1] * l), vy1 = Math.max(oy, oy - c[1] * l) + 1;
            gfx.fill(hx0 - 1, oy - 1, hx1 + 1, oy + 2, shade);
            gfx.fill(ox - 1, vy0 - 1, ox + 2, vy1 + 1, shade);
            gfx.fill(hx0, oy, hx1, oy + 1, red);
            gfx.fill(ox, vy0, ox + 1, vy1, red);
        }
        gfx.fill(x - 1, y, x + 2, y + 1, red);
        gfx.fill(x, y - 1, x + 1, y + 2, red);
        // 畫面中心的極細半透明定位點（防迷失）
        int mx = sw / 2, my = sh / 2;
        gfx.fill(mx, my, mx + 1, my + 1, 0x70FFFFFF);
    }

    private static void renderDynamicCrosshair(GuiGraphicsExtractor gfx, Player player, WeaponDefinition def,
                                               WeaponDefinition.EffectiveStats stats, int centerX, int centerY) {
        ItemStack held = player.getMainHandItem();
        double spreadDeg = PgBulletBallistics.computeSpreadDeg(
            def, stats,
            adsSmooth > 0.4f,
            player.isCrouching(),
            ClientProneData.isProne(player.getUUID()),
            player.isSprinting(),
            !player.onGround(),
            WallClimb.isSliding(player),
            GunDataHelper.isLaserActive(held)
        );
        if (adsSmooth <= 0.4f) { // 腰射準心跟著後座累積張開
            spreadDeg = com.provinggrounds.gun.RecoilAccumulation.hipSpreadDeg(def, stats, spreadDeg,
                com.provinggrounds.gun.RecoilAccumulation.current(held, def, player.level().getGameTime()));
        }
        CrosshairConfig.renderAt(gfx, centerX, centerY, spreadDeg, crosshairBloom, CrosshairConfig.get());
    }

    private static void renderWeaponStatusPanel(GuiGraphicsExtractor gfx, Font font, Player player, ItemStack held,
                                                WeaponDefinition def, WeaponDefinition.EffectiveStats stats, int sw, int sh) {
        int ammo = GunDataHelper.getAmmoCount(held);
        int maxMag = Math.max(1, stats.magazineSize());
        int reserve = PgReloadManager.countReserveAmmo(player.getInventory(), def.ammoType());
        FireMode mode = GunDataHelper.getFireMode(held);
        if (mode == null) mode = def.defaultFireMode();
        boolean reloading = GunDataHelper.isReloading(held);
        boolean cycling = !reloading && GunDataHelper.isCycling(held);
        boolean showBar = reloading || cycling;

        int boxW = 148;
        int boxH = showBar ? 48 : 36;
        // 相對螢幕四邊的動態錨點（ui/HudAnchors）：貼右下角、邊距依畫面大小縮放；窄螢幕會撞到快捷欄時自動抬到快捷欄上方
        int[] at = HudAnchors.weaponPanel(sw, sh, boxW, boxH);
        int x = at[0];
        int y = at[1];

        // 低對比霧面半透明背景，無厚重刺眼亮框
        gfx.fill(x, y, x + boxW, y + boxH, 0x5510141A);

        int textSoft = 0xE6F0F4F8;
        int textDim = 0xB8C4CFD9;
        String name = held.getHoverName().getString();
        if (font.width(name) > boxW - 12) {
            name = font.plainSubstrByWidth(name, boxW - 16) + "..";
        }
        gfx.text(font, name, x + 6, y + 4, textSoft, false);

        // 僅當彈匣存量低於上限 10%（含 0 發）時，當前彈數才亮起警告紅光；創造模式備彈顯示 ∞
        boolean infinite = player.isCreative() || player.hasInfiniteMaterials();
        boolean lowAmmo = ammo == 0 || (ammo * 10 < maxMag);
        String curStr = String.valueOf(ammo);
        String resStr = infinite ? " / ∞" : (" / " + reserve);
        gfx.text(font, curStr, x + 6, y + 16, lowAmmo ? 0xFFFF3838 : textSoft, false);
        gfx.text(font, resStr, x + 6 + font.width(curStr), y + 16, textDim, false);

        String modeTag = "[" + mode.zhLabel + "]";
        int modeW = font.width(modeTag);
        gfx.text(font, modeTag, x + boxW - modeW - 6, y + 16, textDim, false);

        if (GunDataHelper.hasLaserSight(held) && !showBar) {
            boolean laserOn = GunDataHelper.isLaserEnabled(held);
            String lTag = laserOn ? "[IR 開]" : "[IR 關]";
            int lw = font.width(lTag);
            gfx.text(font, lTag, x + boxW - modeW - lw - 10, y + 16, laserOn ? 0xFFE66868 : 0x998492A4, false);
        }

        if (showBar) {
            int rem = reloading ? GunDataHelper.getReloadRemainingTicks(held) : GunDataHelper.getCycleRemainingTicks(held);
            int total = Math.max(1, reloading ? GunDataHelper.getReloadTotalTicks(held) : GunDataHelper.getCycleTotalTicks(held));
            float pct = Mth.clamp(1.0f - (rem / (float) total), 0.0f, 1.0f);
            String label = reloading
                ? (GunDataHelper.isUnloading(held) ? "退彈中..." : GunDataHelper.isEmptyReload(held) ? "空倉換彈..." : "戰術換彈...")
                : (def.animationProfile().requiresBoltCycle() ? "拉栓上膛..." : "上膛中...");
            gfx.text(font, label, x + 6, y + 29, textSoft, false);
            int barX = x + 6;
            int barY = y + 40;
            int barW = boxW - 12;
            gfx.fill(barX, barY, barX + barW, barY + 2, 0x40FFFFFF);
            gfx.fill(barX, barY, barX + Math.round(barW * pct), barY + 2, 0xE6F0F4F8);
        }
    }
}
