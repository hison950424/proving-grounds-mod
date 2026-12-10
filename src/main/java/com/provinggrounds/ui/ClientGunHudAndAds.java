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

    /** 高倍鏡動態視差殘影（Scope Shadow）狀態，只在開鏡薄框變體啟用時更新與繪製。 */
    private static final com.provinggrounds.gun.ScopeShadow SCOPE_SHADOW = new com.provinggrounds.gun.ScopeShadow();
    private static final Identifier SCOPE_SHADOW_TEX =
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/gui/scope_shadow.png");
    /** scope_shadow.png：16 格橫排、每格 256 px，格子半寬＝鏡框內緣半徑 × 1.04（見 scripts/generate_scope_shadow.py）。 */
    private static final int SHADOW_FRAMES = 16;
    private static final int SHADOW_CELL = 256;
    private static final float SHADOW_CELL_SPAN = 1.04f;
    private static boolean rimWasActive;
    private static float prevYawDeg = Float.NaN;
    private static float prevPitchDeg = Float.NaN;
    /** 本幀殘影強度（倍率分級）與目前薄框內緣半徑（畫面半高的比例）。 */
    private static float scopeShadowStrength;
    private static float rimInnerFracNow;
    /** 上一幀插值後的玩家位置（每幀算移動速度，不用 20Hz 的 getDeltaMovement 階梯）。 */
    private static double prevPosX = Double.NaN, prevPosY, prevPosZ;
    /**
     * 本幀薄框在畫面上的實際位置（ClientGunAnim 畫第一人稱槍身時用目前槍身矩陣投影寫入）：
     * 中心與內緣半徑都是 tan 值（x 向右、y 向上），繪製時除以手持 FOV 半角換成畫面半高比例。
     */
    private static float rimCamTanX, rimCamTanY, rimInnerTan;
    private static long rimPoseFrameNs;
    private static float rimViewmodelFov = 1.0f;
    /** 投影結果離畫面中心最多這麼遠（畫面半高比例），防止資料異常時殘影飄到鏡框外。 */
    private static final float RIM_CENTER_CLAMP = 0.35f;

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
            && !player.hasEffect(SpecialRegistry.NO_ADS);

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
            resetScopeShadow();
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
        updateScopeShadow(player, held, stats, (float) dtSec, event.getPartialTick().getGameTimeDeltaPartialTick(true));
    }

    /**
     * 記錄本幀開鏡薄框的實際畫面位置：薄框中心在光軸上、瞄具後端（眼前 {@link AdsOpticTier#rimReliefM} 公尺），
     * 槍身局部座標＝(-眼點x, 0.224-眼點y, 1.1575-眼距-眼點z)（與產生器 long_gun_optic_eye_offsets 同一套），
     * 經含後座、晃動、彈道跟隨的相機空間槍身矩陣投影。視差殘影用它做圓形裁切，跟著鏡框走、不會跑到框外。
     */
    public static void recordScopeRimPose(org.joml.Matrix4f camGunRoot, WeaponDefinition.Vec3f eye, String scopeId,
                                          float side, float viewmodelFov) {
        float relief = AdsOpticTier.rimReliefM(scopeId);
        if (Float.isNaN(relief) || Float.isNaN(viewmodelFov) || eye == null) {
            rimPoseFrameNs = 0L;
            return;
        }
        org.joml.Vector3f p = camGunRoot.transformPosition(
            new org.joml.Vector3f(-eye.x() * side, 0.224f - eye.y(), 1.1575f - relief - eye.z()));
        float depth = -p.z;
        if (!(depth > 0.02f) || !Float.isFinite(p.x) || !Float.isFinite(p.y)) {
            rimPoseFrameNs = 0L;
            return;
        }
        float restInnerTan = AdsOpticTier.RIM_INNER_FRAC * (float) Math.tan(Math.toRadians(35.0 * viewmodelFov));
        rimCamTanX = p.x / depth;
        rimCamTanY = p.y / depth;
        rimInnerTan = restInnerTan * relief / depth;
        rimPoseFrameNs = System.nanoTime();
    }

    private static void resetScopeShadow() {
        SCOPE_SHADOW.reset();
        rimWasActive = false;
        scopeShadowStrength = 0f;
        prevYawDeg = Float.NaN;
        prevPitchDeg = Float.NaN;
        prevPosX = Double.NaN;
    }

    /**
     * 高倍鏡動態視差殘影：開鏡薄框變體啟用時，依視角角速度與橫移速度推動月牙；剛換到薄框的那一幀給一次開鏡衝量。
     * 停穩後 150 ms 內消退（ScopeShadow.RELEASE_TAU_MS）。
     * 每個渲染幀用 partialTick 插值後的視角與位置算角速度與移動速度（不是 20Hz 遊戲刻），ScopeShadow 內再做連續阻尼。
     */
    private static void updateScopeShadow(Player player, ItemStack held, @javax.annotation.Nullable WeaponDefinition.EffectiveStats stats,
                                          float dtSec, float partialTick) {
        WeaponDefinition wdef = GunDataHelper.resolveWeapon(held);
        String weaponId = wdef != null ? wdef.id() : GunDataHelper.getGunId(held);
        String scope = GunDataHelper.getAttachment(held, com.provinggrounds.gun.AttachmentSlot.SCOPE);
        boolean rim = stats != null && AdsOpticTier.hasAdsRim(weaponId, scope) && AdsOpticTier.rimActive(adsSmooth);
        float yaw = player.getViewYRot(partialTick);
        float pitch = player.getViewXRot(partialTick);
        net.minecraft.world.phys.Vec3 pos = player.getPosition(partialTick);
        if (!rim) {
            resetScopeShadow();
            prevYawDeg = yaw;
            prevPitchDeg = pitch;
            prevPosX = pos.x;
            prevPosY = pos.y;
            prevPosZ = pos.z;
            return;
        }
        float dt = Math.max(1.0e-3f, dtSec);
        float yawRate = Float.isNaN(prevYawDeg) ? 0f : Mth.wrapDegrees(yaw - prevYawDeg) / dt;
        float pitchRate = Float.isNaN(prevPitchDeg) ? 0f : (pitch - prevPitchDeg) / dt;
        prevYawDeg = yaw;
        prevPitchDeg = pitch;
        // 朝視角右方與上方的移動速度（格／秒）：插值位置的逐幀差分；MC 面向 yaw＝0 時前方 +Z、右方 -X
        double vx = Double.isNaN(prevPosX) ? 0.0 : (pos.x - prevPosX) / dt;
        double vy = Double.isNaN(prevPosX) ? 0.0 : (pos.y - prevPosY) / dt;
        double vz = Double.isNaN(prevPosX) ? 0.0 : (pos.z - prevPosZ) / dt;
        prevPosX = pos.x;
        prevPosY = pos.y;
        prevPosZ = pos.z;
        double yr = Math.toRadians(yaw);
        float strafe = (float) Mth.clamp(vx * -Math.cos(yr) + vz * -Math.sin(yr), -20.0, 20.0);
        float up = (float) Mth.clamp(vy, -20.0, 20.0);
        if (player.onGround()) up = 0f;
        if (!rimWasActive) SCOPE_SHADOW.kickAdsEntry();
        rimWasActive = true;
        SCOPE_SHADOW.update(dt, yawRate, pitchRate, strafe, up);
        scopeShadowStrength = com.provinggrounds.gun.ScopeShadow.strengthFor(stats.adsFovMultiplier());
        // 開鏡最後 5% 槍身 FOV 還在收：薄框半徑依目前槍身 FOV 換算（第一人稱手持 FOV 基準固定 70 度）
        float vm = wdef != null ? wdef.sockets().viewmodelFovFor(scope) : Float.NaN;
        rimViewmodelFov = Float.isNaN(vm) ? 1.0f : vm;
        float scale = 1.0f;
        if (!Float.isNaN(vm)) {
            double full = Math.tan(Math.toRadians(35.0 * vm));
            double now = Math.tan(Math.toRadians(35.0 * Mth.lerp(adsSmooth, 1.0, vm)));
            scale = (float) (full / Math.max(1.0e-4, now));
        }
        rimInnerFracNow = AdsOpticTier.RIM_INNER_FRAC * scale;
    }

    /** 在鏡框內緣畫羽化黑色月牙（兩格交叉淡入淡出、依方向旋轉）。 */
    private static void renderScopeShadow(GuiGraphicsExtractor gfx, int sw, int sh) {
        if (!rimWasActive || scopeShadowStrength <= 0f) return;
        float m = SCOPE_SHADOW.displayOffset(scopeShadowStrength);
        if (m < 0.01f) return;
        float pos = m * SHADOW_FRAMES - 1.0f;       // 第 0 格＝位移 1/16
        int f0 = Mth.clamp((int) Math.floor(pos), 0, SHADOW_FRAMES - 1);
        int f1 = Math.min(SHADOW_FRAMES - 1, f0 + 1);
        float w1 = pos < 0f ? 0f : Mth.clamp(pos - f0, 0f, 1f);
        float a0 = pos < 0f ? Mth.clamp(m * SHADOW_FRAMES, 0f, 1f) : 1.0f - w1;
        // 圓形裁切：貼圖本身只在半徑 1.03 的圓內有月牙，圓心與半徑對到本幀薄框實際投影位置（跟著槍身晃動與後座），
        // 所以月牙永遠在鏡框內緣、不會飄到框外；沒有本幀投影時退回畫面中心
        float half = sh * 0.5f;
        float cx = sw * 0.5f, cy = half, innerFrac = rimInnerFracNow;
        if (rimPoseFrameNs != 0L && System.nanoTime() - rimPoseFrameNs < 100_000_000L) {
            float tanHalf = (float) Math.tan(Math.toRadians(35.0 * Mth.lerp(adsSmooth, 1.0, rimViewmodelFov)));
            if (tanHalf > 1.0e-4f && !Float.isNaN(tanHalf)) {
                cx += Mth.clamp(rimCamTanX / tanHalf, -RIM_CENTER_CLAMP, RIM_CENTER_CLAMP) * half;
                cy -= Mth.clamp(rimCamTanY / tanHalf, -RIM_CENTER_CLAMP, RIM_CENTER_CLAMP) * half;
                innerFrac = Mth.clamp(rimInnerTan / tanHalf, 0.3f, 1.0f);
            }
        }
        float radius = innerFrac * half * SHADOW_CELL_SPAN;
        gfx.pose().pushMatrix();
        gfx.pose().translate(cx, cy);
        gfx.pose().rotate(SCOPE_SHADOW.angleRad());
        gfx.pose().scale(radius / (SHADOW_CELL * 0.5f), radius / (SHADOW_CELL * 0.5f));
        blitShadowFrame(gfx, f0, a0);
        if (f1 != f0 && w1 > 0.002f) blitShadowFrame(gfx, f1, w1);
        gfx.pose().popMatrix();
    }

    private static void blitShadowFrame(GuiGraphicsExtractor gfx, int frame, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255f), 0, 255);
        if (a == 0) return;
        gfx.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, SCOPE_SHADOW_TEX,
            -SHADOW_CELL / 2, -SHADOW_CELL / 2, (float) (frame * SHADOW_CELL), 0f, SHADOW_CELL, SHADOW_CELL,
            SHADOW_CELL, SHADOW_CELL, SHADOW_CELL * SHADOW_FRAMES, SHADOW_CELL, (a << 24) | 0xFFFFFF);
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
            fov = Math.max(30.0f, fov - meleeForwardFovDip);
        }
        event.setFOV(fov);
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

        // 0. 高倍鏡開鏡薄框內的動態視差黑色月牙（剛開鏡、甩槍、橫移時出現，停穩 150 ms 內消退）
        renderScopeShadow(gfx, sw, sh);

        // 1. 高倍鏡（2 倍以上）：HUD 不再疊任何圓環或分劃（2026-12 去除雙準心重疊），
        //    只看瞄具模型本體上的單一自發光刻度準心；鏡框外由後處理周邊模糊＋暗角處理
        boolean highPowerAds = adsSmooth > 0.72f && AdsOpticTier.isHighPower(stats.adsFovMultiplier());
        if (!highPowerAds && adsSmooth < 0.75f && shouldShowScreenCrosshair(player)) {
            // 2. 動態散布準心（受 showCrosshair 與 showCrosshairWithLaser 雙開關控制）
            renderDynamicCrosshair(gfx, player, def, stats, sw, sh);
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

    private static void renderDynamicCrosshair(GuiGraphicsExtractor gfx, Player player, WeaponDefinition def,
                                               WeaponDefinition.EffectiveStats stats, int sw, int sh) {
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
        CrosshairConfig.renderAt(gfx, sw / 2, sh / 2, spreadDeg, crosshairBloom, CrosshairConfig.get());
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
        int x = sw - boxW - 10;
        int y = sh - boxH - 10;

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
