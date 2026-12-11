package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.client.ClientGunEffectsRenderer;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.client.anim.AnimPreview;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockGeoRenderer;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.PoseContinuity;
import com.provinggrounds.client.anim.WeightSlew;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.AttachmentModelIndex;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.gun.EquipLock;
import com.provinggrounds.gun.GaitPhase;
import com.provinggrounds.gun.MuzzleLine;
import com.provinggrounds.gun.MuzzleTipTracker;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.WeaponHandling;
import com.provinggrounds.gun.ReloadTimeline;
import com.provinggrounds.gun.RecoilAccumulation;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.registry.PgSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ClientGunAnim.java
 * 目的: 統一透過 WeaponTransformHelper 驅動第一人稱持槍姿態、雙手掌心握持、3D 槍口火光與世界特效起點：
 *   1. 雙手與槍身／火光／拋殼完全共用同一條矩陣鏈（animation -> applyItemArmTransform -> ItemTransform -> socket）。
 *   2. 手掌拳心基準補償（PALM_Y_OFFSET = 9.2/16）搭配精簡臂寬（widthScale 0.44~0.45），確保左右拳頭紮實握住握把與護弓下方。
 *   3. 帥氣戰術拔槍（Tactical Draw Flick，約 22° 腕部側旋與慣性頓點），且採 Non-Blocking 設計：開鏡或開火瞬間平滑融出、絕不卡手。
 */
public final class ClientGunAnim {

    /** 第一人稱方案 A 手臂截面縮放倍率（0.72x 修長前臂／手掌比例：0.25m * 0.72 = 0.18m，長度維持 1.0x 並保留原版 Skin）。 */
    public static final float ARM_CROSS_SECTION_SCALE = 0.72f;

    /** Glock 戰術換彈「L 型雙彈匣交接」的第二支彈匣骨骼（產生器 GLOCK_SPARE_MAG_BONE）。 */
    public static final String SPARE_MAGAZINE_BONE = "magazine_spare";

    /** 備用彈匣沒有姿勢（其他軌道）或縮放不是 1（藏起來／混合過渡中）就不畫。 */
    public static boolean spareMagazineHidden(@javax.annotation.Nullable java.util.Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        BedrockKeyframeAnimator.BonePose p = poses == null ? null : poses.get(SPARE_MAGAZINE_BONE);
        return p == null || p.scale == null || p.scale.x < 0.999f;
    }

    /** 有餘彈換彈時舊彈匣被左手接住（Glock L 型交接），不掉到地上；M416 側甩拋匣、空倉換彈照舊掉落。 */
    public static boolean tacticalReloadRetainsMagazine(String weaponId, boolean emptyReload) {
        return !emptyReload && "glock_17".equals(weaponId);
    }
    public static final float ARM_MODEL_SCALE = ARM_CROSS_SECTION_SCALE;

    /** 原版 PlayerModel 手臂寬度 0.25m（4px），經 0.72x 收窄後實戰寬度 0.18m、半厚度 0.090m。 */
    public static final float VANILLA_ARM_WIDTH_M = 0.25f;
    public static final float VANILLA_ARM_HALF_THICKNESS_M = VANILLA_ARM_WIDTH_M * 0.5f;
    public static final float SLIM_ARM_WIDTH_M = VANILLA_ARM_WIDTH_M * ARM_CROSS_SECTION_SCALE;
    public static final float SLIM_ARM_HALF_THICKNESS_M = SLIM_ARM_WIDTH_M * 0.5f;

    public enum HeldItemCategory {
        THROWABLE,
        MEDICAL,
        ARMOR_BATTERY,
        SPECIAL
    }

    /** PlayerModel 手臂由肩膀 (y=0) 向下延伸至 +10/16；設為 +10.0/16 讓拳頭最底端切齊接觸握把下緣，絕不讓多餘臂體凸出擋住槍身與滑套。 */
    private static final float PALM_Y_OFFSET = 10.0f / 16.0f;

    private static final Map<String, ItemStack> MODEL_STACK_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, BedrockKeyframeAnimator> BEDROCK_GUN_ANIMATORS = new ConcurrentHashMap<>();

    private static int lastSlot = -1;
    private static boolean wasHoldingGun;
    private static long drawStartMs;
    private static long drawDurationMs = 360L;
    /** 開火時間早於本次抬槍時，畫面用的「距上一發」至少視為這麼久（所有開火動畫都已播完）。 */
    private static final long DRAW_STALE_SHOT_MS = 10_000L;
    /** 已經為哪一次切槍（drawStartMs）啟動過抬槍軌道。 */
    private static long startedForDrawMs;
    private static float cantedSmooth;
    private static long lastFrameNs;

    // 連射隨機滾轉、換彈張力震動與 3D 退匣一次性觸發追蹤
    private static final java.util.Random SHOT_RNG = new java.util.Random();
    private static long lastShotMsTracked;
    private static float currentShotRollDeg;
    private static boolean reloadMagEjectDone;
    private static boolean reloadMagSeatJoltDone;
    private static boolean reloadSlideReleaseJoltDone;
    private static float lastReloadProgress;
    private static float lastCycleProgress;
    private static final PoseContinuity POSE_CONTINUITY = new PoseContinuity();
    /** 第一人稱重量感：最終輸出的最大移動／角速度與起步加速（不含開火後座、腰射脈衝、空中慣性）。 */
    private static final WeightSlew WEIGHT_SLEW = new WeightSlew();
    /** 備援路徑已經為哪一次切槍直接到位過。 */
    private static long fallbackSlewDrawMs;

    // 配件換姿平滑插值狀態
    private static float smoothOffX, smoothOffY, smoothOffZ;
    private static float smoothRotX, smoothRotY, smoothRotZ;
    private static boolean offAnchorInitialized;

    // 戰術 8 字步行與胸前衝刺狀態
    private static float moveSpeedSmooth;
    private static float sprintSmooth;
    /** 步態相位（GaitPhase：鎖定 walkDist，與腳步聲同拍；不隨時間自己跑）。 */
    private static float gaitTheta;
    /** 靜止持槍呼吸（不是步態，只在站著不動時淡入）。 */
    private static float breathPhase;

    private ClientGunAnim() {}

    /** 本機玩家目前的步態相位（渲染插值後的 walkDist，並修正爬梯造成的 moveDist 錯位）。 */
    private static float computeGaitTheta(LocalPlayer player, float partialTick) {
        var state = player.avatarState();
        float walkNow = state.getInterpolatedWalkDistance(1.0f);
        float walkLerp = state.getInterpolatedWalkDistance(partialTick);
        return GaitPhase.theta(walkLerp, player.moveDist - walkNow);
    }

    /** 即時取得目前主手方向係數（右手 +1.0f，左手 -1.0f），確保選項切換當幀即時生效。 */
    public static float mainHandSide(@Nullable Player player) {
        HumanoidArm arm = player != null && player == Minecraft.getInstance().player
            ? Minecraft.getInstance().options.mainHand().get()
            : (player != null ? player.getMainArm() : HumanoidArm.RIGHT);
        return arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
    }

    private static final com.provinggrounds.client.anim.AirInertia AIR_INERTIA = new com.provinggrounds.client.anim.AirInertia();
    private static float airTimeSec;

    private static final RedrawTrigger REDRAW = new RedrawTrigger();
    static final HandRetract HAND_RETRACT = new HandRetract();

    public static void tick(LocalPlayer player) {
        if (player == null) {
            lastSlot = -1;
            wasHoldingGun = false;
            cantedSmooth = 0.0f;
            offAnchorInitialized = false;
            WeaponTransformHelper.clearFirstPersonCache();
            return;
        }
        // 收槍過渡的切格只在 tick 開頭與 RenderFrameEvent.Pre 推進（HolsterSwitch），渲染途中不切格，
        // 切格當下已由 beginDrawAtomic 開始抬槍並同步 lastSlot，這裡不會重複觸發
        int slot = player.getInventory().getSelectedSlot();
        ItemStack held = player.getMainHandItem();
        boolean holdsGun = GunDataHelper.isNativeGun(held);
        // 身法（滑牆、窺探、攀爬、蹬牆跳、飛撲）結束恢復持槍時，重新舉槍一次
        boolean maneuver = DiveLock.maneuvering(player);
        if (maneuver && maneuverStartMs == 0L) {
            maneuverStartMs = System.currentTimeMillis();
        } else if (!maneuver) {
            maneuverStartMs = 0L;
        }
        maneuverWithGun = maneuver && holdsGun;
        // 切槍、身法結束（或特殊道具預瞄結束）恢復持槍：一律只抬槍
        boolean redraw = REDRAW.step(maneuver || DiveLock.weaponsLocked(player), holdsGun);
        long now = System.currentTimeMillis();
        if (maneuver || !holdsGun) {
            HAND_RETRACT.cancelIfActive();
        }
        if (holdsGun && (slot != lastSlot || !wasHoldingGun)) {
            HAND_RETRACT.cancel();
            beginDraw(player, held);
        } else if (holdsGun && redraw) {
            if (HAND_RETRACT.begin(now)) {
                // 先把雙手收出畫面，播完才抬槍；這段期間同樣不能開火、開鏡
                float weight = WeaponHandling.weightOf(GunDataHelper.resolveWeapon(held));
                EquipLock.CLIENT.lock(player.getUUID(), player.tickCount,
                    (int) Math.ceil(HandRetract.SEC * 20.0f) + WeaponHandling.raiseLockTicks(weight));
            } else {
                beginDraw(player, held);
            }
        } else if (!holdsGun) {
            WeaponTransformHelper.clearFirstPersonCache();
        } else if (HAND_RETRACT.takeFinished(now)) {
            beginDraw(player, held);
        }
        lastSlot = slot;
        wasHoldingGun = holdsGun;
    }

    private static long maneuverStartMs;
    private static boolean maneuverWithGun;

    /** 身法開始至今的秒數；沒在身法中回傳 -1。 */
    public static float maneuverElapsedSec() {
        return maneuverStartMs == 0L ? -1.0f : (System.currentTimeMillis() - maneuverStartMs) / 1000.0f;
    }

    /** 持槍進入身法的最初 0.15 秒：畫面上仍畫槍，播 holster_fast。 */
    public static boolean isHolstering() {
        return maneuverWithGun && maneuverStartMs != 0L && maneuverElapsedSec() < WeaponHandling.HOLSTER_CLIP_SEC;
    }

    /** 持槍身法且槍已收好：第一人稱改畫身法雙手。 */
    public static boolean isGunStowedForManeuver() {
        return maneuverWithGun && maneuverStartMs != 0L && maneuverElapsedSec() >= WeaponHandling.HOLSTER_CLIP_SEC;
    }

    /**
     * 收槍過渡切格同一瞬間（早於該幀渲染）呼叫：新武器立刻開始抬槍、同步 lastSlot，
     * 讓該幀 RenderHandEvent 不必再偵測換格，第一幀就是抬槍軌道時間 0（正下方起手點）。
     */
    public static void beginDrawAtomic(LocalPlayer player) {
        if (player == null) return;
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) return;
        HAND_RETRACT.cancel();
        beginDraw(player, held);
        lastSlot = player.getInventory().getSelectedSlot();
        wasHoldingGun = true;
    }

    /**
     * 抬槍：重置軌道時間、鎖住開火與開鏡直到播完；只出一聲輕的握把就位聲。
     * 首幀原子級重置：上一把槍殘留的彈簧後座、開鏡頂點、腰射飄移角、換彈／拉機柄進度一律歸零，
     * 開火時間早於這次抬槍的後座／滑套動畫不再套到新槍（見 onRenderMainHand 的 visualSinceShot）。
     */
    private static void beginDraw(LocalPlayer player, ItemStack held) {
        com.provinggrounds.client.anim.ViewmodelRecoilSpring.LOCAL.reset();
        com.provinggrounds.client.anim.AdsLockPunch.LOCAL.reset();
        com.provinggrounds.client.anim.SprayView.LOCAL.reset();
        lastReloadProgress = 0.0f;
        lastCycleProgress = 0.0f;
        long now = System.currentTimeMillis();
        drawStartMs = now == drawStartMs ? now + 1L : now;
        offAnchorInitialized = false;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        int dTicks = def != null ? def.animationProfile().drawTicks() : 8;
        drawDurationMs = Mth.clamp(dTicks * 45L, 320L, 420L);
        EquipLock.CLIENT.lock(player.getUUID(), player.tickCount, WeaponHandling.raiseLockTicks(WeaponHandling.weightOf(def)));
        com.provinggrounds.client.ClientSpatialAudio.playOwnWeaponSound(PgSounds.WEAPON_ADS_IN.get(), 0.28f, 1.18f);
        ClientGunInput.triggerCameraMicroShake(-0.35f, 0.22f * mainHandSide(player), 0.78f * mainHandSide(player));
    }

    public static float cantedFactor() {
        return cantedSmooth;
    }

    private static float renderPartialTick;
    private static Vector3f muzzleCamPos, muzzleCamDir;
    private static long muzzleFrameMs, drawFrameMs;
    private static boolean drawClipPlaying;

    /** 最近一幀槍管的實際指向；超過 0.25 秒沒畫第一人稱槍模（第三人稱視角）就沿視線。 */
    public static MuzzleLine currentMuzzleLine(net.minecraft.world.entity.player.Player player) {
        if (muzzleCamPos == null || System.currentTimeMillis() - muzzleFrameMs > 250L) {
            return MuzzleLine.alongView(player.getYHeadRot(), player.getXRot());
        }
        return MuzzleLine.fromCameraSpace(muzzleCamPos, muzzleCamDir, player.getYHeadRot(), player.getXRot());
    }

    /** 槍還沒舉好（切槍或身法後抬槍中）：不能開火、開鏡、換彈。 */
    public static boolean isWeaponNotReady(net.minecraft.world.entity.player.Player player) {
        boolean animating = drawClipPlaying && System.currentTimeMillis() - drawFrameMs < 250L;
        return !WeaponHandling.weaponReady(EquipLock.CLIENT.isLocked(player.getUUID(), player.tickCount), animating)
            || com.provinggrounds.client.HolsterSwitch.locked(); // 收槍過渡中（含切回原槍的收回）
    }

    public static void onRenderMainHand(RenderHandEvent event, LocalPlayer player) {
        tick(player);
        renderPartialTick = event.getPartialTick();
        // 原版第一人稱的「可見物品」在切格後會慢一兩個 tick 才換；主手已經是另一把槍就直接畫主手那把
        ItemStack stack = GunDataHelper.isNativeGun(player.getMainHandItem()) ? player.getMainHandItem() : event.getItemStack();
        PoseStack pose = event.getPoseStack();
        float side = mainHandSide(player);

        WeaponDefinition def = GunDataHelper.resolveWeapon(stack);
        String weaponId = def != null ? def.id() : GunDataHelper.getGunId(stack);
        WeaponDefinition.WeaponSockets sockets = def != null
            ? def.sockets()
            : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, "glock_17");
        WeaponDefinition.AnimationProfile anim = def != null
            ? def.animationProfile()
            : WeaponDefinition.AnimationProfile.defaultsFor(WeaponCategory.PISTOL);
        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform(weaponId);

        long nowNs = System.nanoTime();
        double dt = lastFrameNs == 0L ? 0.016 : Math.min(0.05, (nowNs - lastFrameNs) / 1.0e9);
        lastFrameNs = nowNs;

        // 解析目前有效配件之支援手握姿（含垂直／斜角前握把覆寫與平滑過渡）
        List<AttachmentDefinition> activeAtts = GunDataHelper.resolveActiveAttachmentDefs(stack);
        WeaponDefinition.HandGripAnchor targetOff = def != null
            ? def.resolveOffHandAnchor(activeAtts)
            : sockets.offHandHold();
        if (!offAnchorInitialized) {
            smoothOffX = targetOff.pos().x();
            smoothOffY = targetOff.pos().y();
            smoothOffZ = targetOff.pos().z();
            smoothRotX = targetOff.rotDeg().x();
            smoothRotY = targetOff.rotDeg().y();
            smoothRotZ = targetOff.rotDeg().z();
            offAnchorInitialized = true;
        } else {
            float blend = (float) Math.min(1.0, dt * 16.0);
            smoothOffX = Mth.lerp(blend, smoothOffX, targetOff.pos().x());
            smoothOffY = Mth.lerp(blend, smoothOffY, targetOff.pos().y());
            smoothOffZ = Mth.lerp(blend, smoothOffZ, targetOff.pos().z());
            smoothRotX = Mth.lerp(blend, smoothRotX, targetOff.rotDeg().x());
            smoothRotY = Mth.lerp(blend, smoothRotY, targetOff.rotDeg().y());
            smoothRotZ = Mth.lerp(blend, smoothRotZ, targetOff.rotDeg().z());
        }
        WeaponDefinition.HandGripAnchor effectiveOffAnchor = new WeaponDefinition.HandGripAnchor(
            new WeaponDefinition.Vec3f(smoothOffX, smoothOffY, smoothOffZ),
            new WeaponDefinition.Vec3f(smoothRotX, smoothRotY, smoothRotZ),
            targetOff.preset()
        );

        boolean reloading = GunDataHelper.isReloading(stack);
        boolean cycling = !reloading && GunDataHelper.isCycling(stack);
        float ads = (reloading || cycling) ? 0.0f : PgWeaponRuntime.adsProgress(player);
        boolean wantCant = !reloading && !cycling && ads < 0.15f
            && player.isCrouching() && !ClientProneData.isProne(player.getUUID());
        cantedSmooth += (float) (((wantCant ? 1.0f : 0.0f) - cantedSmooth) * Math.min(1.0, dt * 14.0));

        float reloadP = 0.0f;
        boolean emptyReload = false;
        if (reloading) {
            int rem = GunDataHelper.getReloadRemainingTicks(stack);
            int total = Math.max(1, GunDataHelper.getReloadTotalTicks(stack));
            reloadP = ReloadTimeline.monotonicProgress(lastReloadProgress,
                Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f));
            boolean unloading = GunDataHelper.isUnloading(stack);
            // 退彈時 emptyReload 欄位代表「要拉滑套」，換彈專用的事件不觸發
            emptyReload = !unloading && GunDataHelper.isEmptyReload(stack);
            if (reloadP < lastReloadProgress - 0.2f) {
                reloadMagEjectDone = false;
                reloadMagSeatJoltDone = false;
                reloadSlideReleaseJoltDone = false;
            }
            // M416 換彈逐段音效：依第一人稱換彈動畫進度跨過關鍵幀時播放（退匣→抽新匣→碰井口輕刮→鎖定→拍卡榫閉鎖）
            if (!unloading && com.provinggrounds.gun.M416ReloadCues.handlesLocally(def)) {
                float pitch = com.provinggrounds.gun.WeaponHandling.actionSoundPitch(com.provinggrounds.gun.WeaponHandling.weightOf(def));
                String[] segs = com.provinggrounds.gun.M416ReloadCues.segments(emptyReload);
                for (int i : com.provinggrounds.gun.M416ReloadCues.crossed(emptyReload, lastReloadProgress, reloadP)) {
                    com.provinggrounds.client.ClientSpatialAudio.playLocalShooterFireSound(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("provinggrounds",
                            com.provinggrounds.gun.M416ReloadCues.soundKey(emptyReload, segs[i])), 1.0f, pitch);
                }
            }
            lastReloadProgress = reloadP;
            if (unloading) {
                float len = GunDataHelper.isEmptyReload(stack) ? ReloadTimeline.UNLOAD_LENGTH_SEC : ReloadTimeline.UNLOAD_MAG_ONLY_LENGTH_SEC;
                if (!reloadMagEjectDone && reloadP * len >= ReloadTimeline.UNLOAD_MAG_RELEASE_SEC) {
                    reloadMagEjectDone = true; // 彈匣收回身上，不掉到地上
                    ClientGunInput.triggerCameraMicroShake(0.30f, -0.10f * side, -0.40f * side);
                }
                reloadMagSeatJoltDone = true;
                reloadSlideReleaseJoltDone = true;
            }
            if (!reloadMagEjectDone && reloadP >= ReloadTimeline.MAG_RELEASE) {
                reloadMagEjectDone = true;
                if (tacticalReloadRetainsMagazine(def.id(), emptyReload)) {
                    ClientGunInput.triggerCameraMicroShake(0.18f, -0.06f * side, -0.22f * side);   // 只按卡榫，彈匣留在左手
                } else {
                    ClientGunEffectsRenderer.onLocalMagEject(player, def, sockets.magWellPos());
                    ClientGunInput.triggerCameraMicroShake(0.42f, -0.14f * side, -0.58f * side);
                }
            }
            if (!reloadMagSeatJoltDone && reloadP >= ReloadTimeline.MAG_SLAP) {
                reloadMagSeatJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(-0.68f, 0.18f * side, -0.75f * side);
            }
            if (emptyReload && !reloadSlideReleaseJoltDone && reloadP >= ReloadTimeline.SLIDE_SLAM) {
                reloadSlideReleaseJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(0.62f, -0.18f * side, 0.72f * side);
            }
        } else {
            reloadMagEjectDone = false;
            reloadMagSeatJoltDone = false;
            reloadSlideReleaseJoltDone = false;
            lastReloadProgress = 0.0f;
        }

        float cycleP = 0.0f;
        if (cycling) {
            int rem = GunDataHelper.getCycleRemainingTicks(stack);
            int total = Math.max(1, GunDataHelper.getCycleTotalTicks(stack));
            cycleP = ReloadTimeline.monotonicProgress(lastCycleProgress,
                Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f));
        }
        lastCycleProgress = cycleP;

        long nowMs = System.currentTimeMillis();
        long drawElapsed = Math.max(0L, nowMs - drawStartMs);
        float drawP = drawElapsed < drawDurationMs ? Mth.clamp(drawElapsed / (float) drawDurationMs, 0.0f, 1.0f) : 1.0f;
        long lastShotAt = PgWeaponRuntime.clientLastShootTimeMs();
        if (lastShotAt != lastShotMsTracked && lastShotAt > 0L) {
            lastShotMsTracked = lastShotAt;
            currentShotRollDeg = 0.0f; // 全武器通用規則：不再有每發隨機橫滾（高頻顫抖來源）
        }
        long sinceShot = Math.max(0L, nowMs - lastShotAt);
        if (lastShotAt < drawStartMs) {
            sinceShot = Math.max(sinceShot, DRAW_STALE_SHOT_MS); // 上一把槍（或抬槍前）的開火：後座、滑套、回位頓點都不套到新槍
        }
        float adsAtten = 1.0f - Mth.clamp(ads * 1.6f, 0.0f, 1.0f);
        float shotAtten = sinceShot < 180L ? Mth.clamp(sinceShot / 180.0f, 0.15f, 1.0f) : 1.0f;
        float drawBlend = adsAtten * shotAtten;

        float rawHorizSpeed = player.onGround()
            ? Mth.clamp((float) player.getDeltaMovement().horizontalDistance() * 5.2f, 0.0f, 1.25f)
            : 0.0f;
        moveSpeedSmooth += (float) ((rawHorizSpeed - moveSpeedSmooth) * Math.min(1.0, dt * 10.0));
        // 離地（跳躍或掉落超過 0.08 秒）：不播步伐軌道，改用穩定持槍姿態＋垂直慣性
        float vy = (float) player.getDeltaMovement().y;
        airTimeSec = player.onGround() ? 0.0f : airTimeSec + (float) dt;
        boolean airborne = !player.onGround() && (airTimeSec > 0.08f || vy > 0.1f);
        AIR_INERTIA.update(vy, !airborne, (float) dt);
        boolean wantSprint = player.isSprinting() && !airborne && !reloading && !cycling && ads < 0.12f && !wantCant && sinceShot >= 180L;
        sprintSmooth += (float) (((wantSprint ? 1.0f : 0.0f) - sprintSmooth) * Math.min(1.0, dt * 12.0));
        // 步態相位只跟著實際走過的距離走（停下或騰空就不前進），幅度由 moveSpeedSmooth／sprintSmooth 平滑歸零
        gaitTheta = computeGaitTheta(player, event.getPartialTick());
        breathPhase = (breathPhase + (float) (dt * 4.6f)) % (Mth.TWO_PI * 16.0f);

        // 開鏡眼點：長槍每個瞄具有自己的眼點（準心中心對到螢幕正中央，sockets.optic_eye_offsets），沒有的用機瞄
        String scopeId = GunDataHelper.getAttachment(stack, AttachmentSlot.SCOPE);
        WeaponDefinition.Vec3f adsEyeOffset = sockets.adsEyeOffsetFor(scopeId);
        if ("red_dot".equals(scopeId) && !sockets.opticEyeOffsets().containsKey("red_dot")) {
            adsEyeOffset = new WeaponDefinition.Vec3f(adsEyeOffset.x(), adsEyeOffset.y() - 0.022f, adsEyeOffset.z() - 0.015f);
        }

        WeaponTransformHelper.FirstPersonMotionState motion = new WeaponTransformHelper.FirstPersonMotionState(
            side,
            reloading, reloadP, emptyReload,
            cycling, cycleP, anim.requiresBoltCycle(),
            drawP, drawBlend,
            cantedSmooth, sockets.cantedAngleDeg(),
            ads, adsEyeOffset,
            sinceShot / 1000.0f, anim.recoilDamping(), anim.slideBackZ(),
            gaitTheta, moveSpeedSmooth, sprintSmooth, currentShotRollDeg, breathPhase
        );

        // 取消原版 RenderHandEvent 並停用 vanillaEquip 分離補償：從切槍第 0 幀起，槍身與雙手就掛載於完全同一條 Gun-Root 父節點矩陣一起抬起甩槍
        event.setCanceled(true);

        int handLight = resolveEyeAirPackedLight(player, event.getPackedLight());
        BedrockGeoModel bedrockGeo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + weaponId + ".geo.json");
        BedrockKeyframeAnimator bedrockAnim = resolveGunBedrockAnimator(weaponId);
        if (bedrockGeo != null && bedrockAnim != null && !cycling) {
            renderWithBedrockPipeline(
                bedrockGeo, bedrockAnim, player, stack, weaponId, disp, sockets, anim,
                pose, event.getSubmitNodeCollector(), handLight, side, (float) dt,
                reloading, reloadP, emptyReload, drawP, drawBlend, wantSprint,
                ads, adsEyeOffset, sinceShot, currentShotRollDeg
            );
            return;
        }

        WeaponTransformHelper.TransformSink poseSink = poseSink(pose);
        // 重量感限速（備援路徑）：只限動作鏈本身，開火後座以相對量疊回去
        Matrix4f motionMat = WeaponTransformHelper.buildMotionMatrix(disp, motion);
        Matrix4f stillMat = WeaponTransformHelper.buildMotionMatrix(disp, motion.withoutRecoil());
        boolean slewSnap = isHolstering() || drawStartMs != fallbackSlewDrawMs;
        fallbackSlewDrawMs = drawStartMs;
        Matrix4f shownMotion = WEIGHT_SLEW.apply(stillMat, (float) dt, System.currentTimeMillis(), slewSnap)
            .mul(new Matrix4f(stillMat).invert().mul(motionMat));
        pose.translate(shownMotion.m30(), shownMotion.m31(), shownMotion.m32());
        pose.rotate(shownMotion.getUnnormalizedRotation(new org.joml.Quaternionf()).normalize());
        Matrix4f camGunRoot = new Matrix4f(shownMotion).mul(WeaponTransformHelper.buildGunRootMatrix(side, disp));
        WeaponTransformHelper.recordFirstPersonGunRoot(weaponId, camGunRoot);
        Matrix4f invCamGunRoot = new Matrix4f(camGunRoot).invert();

        Identifier skinTex = event.getPlayerState() != null && event.getPlayerState().avatarRenderState != null
            ? event.getPlayerState().avatarRenderState.skin.body().texturePath()
            : player.getSkin().body().texturePath();

        // 1. 先於統一父節點繪製槍身本體（與雙手同步跟隨切槍／甩槍／後座／換彈矩陣，第 0 幀手槍合一）
        pose.pushPose();
        pose.translate(side * WeaponTransformHelper.ARM_ANCHOR_X, WeaponTransformHelper.ARM_ANCHOR_Y, WeaponTransformHelper.ARM_ANCHOR_Z);
        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, pose, event.getSubmitNodeCollector(), handLight);
        pose.popPose();

        // 2. 方案 A（0.72x 修長手臂，寬 0.18m / 半徑 0.09m）：雙肩基準壓低置於胸前正下方，
        //    確保從肩至拳整條手臂包圍盒在腰射與開鏡全程嚴格低於滑套底緣與護弓底緣。
        Vector3f mainShoulderLocal = computeCameraSpaceShoulder(ads, side, true).mulPosition(invCamGunRoot);
        Vector3f offShoulderLocal = computeCameraSpaceShoulder(ads, side, false).mulPosition(invCamGunRoot);
        Vector3f offPouchLocal = new Vector3f(-side * 0.34f, -0.82f, -0.78f).mulPosition(invCamGunRoot);

        // 3. 於同一條 Gun-Root 空間繪製原版 1.0 比例雙手與 3D 槍口火光
        pose.pushPose();
        WeaponTransformHelper.applyGunRootTo(poseSink, side, disp);
        if (reloading) {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, 0.0f, sockets.mainHandGrip(), mainShoulderLocal);
            renderReloadSupportAndMag(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, reloadP, emptyReload, sockets, effectiveOffAnchor, offShoulderLocal, offPouchLocal);
        } else if (cycling) {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, ads, sockets.mainHandGrip(), mainShoulderLocal);
            renderCycleSupportHand(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, ads, cycleP, sockets, effectiveOffAnchor, offShoulderLocal);
        } else {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, ads, sockets.mainHandGrip(), mainShoulderLocal);
            renderSupportGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, sockets.mainHandGrip(), effectiveOffAnchor, ads, offShoulderLocal);
            ClientGunEffectsRenderer.renderFirstPersonMuzzleFlashInHandPose(
                pose, event.getSubmitNodeCollector(), handLight, sockets.muzzlePos());
        }
        pose.popPose();
    }

    /** 統一以玩家眼睛所在空氣位置為基準採樣環境光照並保留最低環境光保底，徹底防止貼牆時手部／槍身變純黑。 */
    public static int resolveEyeAirPackedLight(LocalPlayer player, int fallbackLight) {
        if (player == null || player.level() == null) {
            return applyAmbientLightFloor(fallbackLight, 5, 6);
        }
        var level = player.level();
        BlockPos eyePos = BlockPos.containing(player.getEyePosition());
        BlockPos samplePos = eyePos;
        if (level.getBlockState(eyePos).isSolidRender()) {
            Vec3 look = player.getLookAngle();
            BlockPos stepBack = BlockPos.containing(player.getEyePosition().subtract(look.scale(0.65)));
            if (!level.getBlockState(stepBack).isSolidRender()) {
                samplePos = stepBack;
            } else if (!level.getBlockState(eyePos.above()).isSolidRender()) {
                samplePos = eyePos.above();
            }
        }
        int eyeLight = LightCoordsUtil.getLightCoords(level, samplePos);
        int merged = LightCoordsUtil.pack(
            Math.max(LightCoordsUtil.block(eyeLight), LightCoordsUtil.block(fallbackLight)),
            Math.max(LightCoordsUtil.sky(eyeLight), LightCoordsUtil.sky(fallbackLight))
        );
        return applyAmbientLightFloor(merged, 5, 6);
    }

    public static int applyAmbientLightFloor(int packedLight, int minBlock, int minSky) {
        int b = Math.min(15, Math.max(minBlock, LightCoordsUtil.block(packedLight)));
        int s = Math.min(15, Math.max(minSky, LightCoordsUtil.sky(packedLight)));
        return LightCoordsUtil.pack(b, s);
    }

    public record WorldRay(Vec3 origin, Vec3 dir) {}

    /** 取得下掛紅外線發射器 (pg_mounted_laser_sight) 在槍身局部空間的二極體出口座標。 */
    public static WeaponDefinition.Vec3f laserEmitterSocket(@Nullable WeaponDefinition def) {
        if (def == null || "glock_17".equals(def.id())) {
            // 對齊 pg_mounted_laser_sight 模型的 mnt_lsr_diode 前端中心 (8.0, 6.58, 1.70) * 0.78
            return new WeaponDefinition.Vec3f(0.0f, -0.0692f, -0.3071f);
        }
        WeaponDefinition.Vec3f muzzle = def.sockets().muzzlePos();
        return new WeaponDefinition.Vec3f(muzzle.x(), muzzle.y() - 0.133f, muzzle.z() + 0.018f);
    }

    /**
     * 計算武器紅外線發射器在世界空間的真實起始位置與「實際槍管前向方向向量」，
     * 確保奔跑側舉擺動、換彈傾斜與後座力上跳時雷射真實隨槍口偏移，不再偽對準準心。
     */
    public static WorldRay computeWorldLaserRay(Player player, @Nullable WeaponDefinition def,
                                                float partialTick, boolean firstPerson) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick).normalize();
        Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        Vec3 up = right.cross(look).normalize();

        float side = mainHandSide(player);
        WeaponDefinition.Vec3f emitter = laserEmitterSocket(def);
        String weaponId = def != null ? def.id() : "glock_17";

        if (!firstPerson) {
            Vec3 origin = eye
                .add(right.scale(side * 0.24 + emitter.x()))
                .add(up.scale(-0.22 + emitter.y()))
                .add(look.scale(0.58 - emitter.z()));
            return new WorldRay(origin, look); // 衝刺時槍也是朝前端持
        }

        Vector3f hudCam = WeaponTransformHelper.tryResolveLatestHudSocket(weaponId, emitter, 1.0f);
        Vector3f hudDir = WeaponTransformHelper.tryResolveLatestHudDirection(weaponId);
        if (hudCam == null || hudDir == null) {
            WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform(weaponId);
            WeaponDefinition.WeaponSockets sockets = def != null
                ? def.sockets()
                : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, weaponId);
            WeaponDefinition.AnimationProfile anim = def != null
                ? def.animationProfile()
                : WeaponDefinition.AnimationProfile.defaultsFor(WeaponCategory.PISTOL);
            float ads = PgWeaponRuntime.adsProgress(player);
            float sinceSec = Math.max(0L, System.currentTimeMillis() - PgWeaponRuntime.clientLastShootTimeMs()) / 1000.0f;
            WeaponTransformHelper.FirstPersonMotionState fallback = new WeaponTransformHelper.FirstPersonMotionState(
                side,
                false, 0.0f, false,
                false, 0.0f, anim.requiresBoltCycle(),
                1.0f, 1.0f,
                cantedSmooth, sockets.cantedAngleDeg(),
                ads, sockets.adsEyeOffset(),
                sinceSec, anim.recoilDamping(), anim.slideBackZ()
            );
            Matrix4f rootMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, fallback);
            hudCam = WeaponTransformHelper.transformSocketToHudCamera(rootMat, emitter, 1.0f);
            hudDir = WeaponTransformHelper.transformDirectionToHudCamera(rootMat);
        }

        float fovScale = WeaponTransformHelper.currentHudToWorldScale();
        Vec3 worldOrigin = eye
            .add(right.scale(hudCam.x * fovScale))
            .add(up.scale(hudCam.y * fovScale))
            .add(look.scale(-hudCam.z));
        Vec3 worldDir = right.scale(hudDir.x * fovScale)
            .add(up.scale(hudDir.y * fovScale))
            .add(look.scale(-hudDir.z));
        if (worldDir.lengthSqr() > 1.0e-8) worldDir = worldDir.normalize();
        else worldDir = look;
        return new WorldRay(worldOrigin, worldDir);
    }

    /** 相容呼叫介面：依物理槍械掛點 (不鏡像 X) 計算世界座標。 */
    public static Vec3 computeWorldSocket(Player player, WeaponDefinition.Vec3f socket, float partialTick, boolean firstPerson) {
        return computeWorldSocket(player, null, socket, partialTick, firstPerson);
    }

    /**
     * 透過統一的 WeaponTransformHelper 矩陣鏈與 HUD->World FOV 等比投影校正，
     * 計算武器掛點（槍口、拋殼窗等）在真實世界座標中的精準位置。
     */
    public static Vec3 computeWorldSocket(Player player, @Nullable String weaponId,
                                          WeaponDefinition.Vec3f socket, float partialTick, boolean firstPerson) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick).normalize();
        Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        Vec3 up = right.cross(look).normalize();

        float side = mainHandSide(player);
        if (!firstPerson) {
            return eye
                .add(right.scale(side * 0.24 + socket.x()))
                .add(up.scale(-0.22 + socket.y()))
                .add(look.scale(0.58 - socket.z()));
        }

        Vector3f hudCam = WeaponTransformHelper.tryResolveLatestHudSocket(weaponId, socket, 1.0f);
        if (hudCam == null) {
            ItemStack held = player.getMainHandItem();
            WeaponDefinition def = GunDataHelper.resolveWeapon(held);
            String wid = weaponId != null ? weaponId : (def != null ? def.id() : "glock_17");
            WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform(wid);
            WeaponDefinition.WeaponSockets sockets = def != null
                ? def.sockets()
                : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, wid);
            WeaponDefinition.AnimationProfile anim = def != null
                ? def.animationProfile()
                : WeaponDefinition.AnimationProfile.defaultsFor(WeaponCategory.PISTOL);
            float ads = PgWeaponRuntime.adsProgress(player);
            float sinceSec = Math.max(0L, System.currentTimeMillis() - PgWeaponRuntime.clientLastShootTimeMs()) / 1000.0f;
            WeaponTransformHelper.FirstPersonMotionState fallback = new WeaponTransformHelper.FirstPersonMotionState(
                side,
                false, 0.0f, false,
                false, 0.0f, anim.requiresBoltCycle(),
                1.0f, 1.0f,
                cantedSmooth, sockets.cantedAngleDeg(),
                ads, sockets.adsEyeOffset(),
                sinceSec, anim.recoilDamping(), anim.slideBackZ()
            );
            Matrix4f rootMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, fallback);
            hudCam = WeaponTransformHelper.transformSocketToHudCamera(rootMat, socket, 1.0f);
        }

        // 補償 GameRenderer.render3dHud (70° hudFov) 與 renderLevel (實際 World FOV) 之視錐投影差異
        float fovScale = WeaponTransformHelper.currentHudToWorldScale();
        return eye
            .add(right.scale(hudCam.x * fovScale))
            .add(up.scale(hudCam.y * fovScale))
            .add(look.scale(-hudCam.z));
    }

    /** 計算第一人稱 HUD 相機空間之主／副手肩膀起點座標（供渲染與單元測試視錐包圍盒檢核共用）。 */
    public static Vector3f computeCameraSpaceShoulder(float ads, float side, boolean isMain) {
        if (isMain) {
            return new Vector3f(
                Mth.lerp(ads, side * 0.22f, side * 0.12f),
                Mth.lerp(ads, -0.86f, -0.56f), // 開鏡抬到胸肩據槍高度
                Mth.lerp(ads, 0.16f, 0.12f)
            );
        }
        return new Vector3f(
            Mth.lerp(ads, -side * 0.24f, -side * 0.19f),
            Mth.lerp(ads, -0.90f, -0.60f),
            Mth.lerp(ads, 0.10f, 0.06f)
        );
    }

    /** 驗證從肩膀到拳頭之整條 3D 手臂線段（含 armRadius 圓柱半徑）是否全段嚴格低於滑套底緣與瞄準視線。 */
    public static boolean isArmSegmentClearOfSlideAndSights(Vector3f shoulderCam, Vector3f palmCam,
                                                            float armRadius, float slideBottomCamY,
                                                            float sightLineCamY) {
        for (int i = 0; i <= 20; i++) {
            float t = i / 20.0f;
            float y = Mth.lerp(t, shoulderCam.y, palmCam.y);
            float topY = y + armRadius;
            if (topY >= slideBottomCamY || topY >= sightLineCamY) {
                return false;
            }
        }
        return true;
    }

    /**
     * 單一座標真相讀取：直接沿用 WeaponDefinition（由 generate_gun_models.py／glock_17.json 依真實幾何與 0.090m 半徑算定）
     * 之 main_hand_grip 座標，不於 Java 端另行硬編碼覆寫補丁。
     */
    public static Vector3f computeMainGripPalmTarget(WeaponDefinition.HandGripAnchor gripAnchor,
                                                     float side, float ads) {
        WeaponDefinition.Vec3f p = gripAnchor.pos();
        return new Vector3f(p.x() * side, p.y(), p.z());
    }

    private static void renderMainGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                          SubmitNodeCollector collector, int light, float side, float ads,
                                          WeaponDefinition.HandGripAnchor gripAnchor, Vector3f shoulderOrigin) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm mainArm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        Vector3f palmTarget = computeMainGripPalmTarget(gripAnchor, side, ads);
        drawGunSpaceArm(player, skinTex, renderer, mainArm, gunOriginPose, collector, light,
            palmTarget, gripAnchor.rotDeg(), shoulderOrigin, side);
    }

    /** 單一座標真相讀取與前握把計算：手槍副手直接沿用 off_hand_hold（緊密 Thumbs-Forward 交疊），護木／握把以 0.090m 半徑包覆。 */
    public static Vector3f computeSupportTargetWithGoldenRule(WeaponDefinition.HandGripAnchor mainGripAnchor,
                                                             WeaponDefinition.HandGripAnchor holdAnchor,
                                                             float ads, float side) {
        WeaponDefinition.Vec3f p = holdAnchor.pos();
        float clipWrap = 0.020f;
        return switch (holdAnchor.preset()) {
            case VERTICAL_GRIP, ANGLED_GRIP -> new Vector3f(
                p.x() * side,
                p.y() - SLIM_ARM_HALF_THICKNESS_M + clipWrap - 0.10f * ads,
                p.z()
            );
            case RIFLE_HANDGUARD -> {
                boolean sideGrip = Math.abs(p.x()) > 0.020f;
                yield new Vector3f(
                    sideGrip ? p.x() * side - side * (SLIM_ARM_HALF_THICKNESS_M - clipWrap) : p.x() * side,
                    p.y() - SLIM_ARM_HALF_THICKNESS_M + clipWrap - 0.09f * ads,
                    p.z()
                );
            }
            default -> new Vector3f(p.x() * side, p.y(), p.z());
        };
    }

    private static void renderSupportGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                             SubmitNodeCollector collector, int light, float side,
                                             WeaponDefinition.HandGripAnchor mainGripAnchor,
                                             WeaponDefinition.HandGripAnchor holdAnchor, float ads, Vector3f shoulderOrigin) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        Vector3f palmTarget = computeSupportTargetWithGoldenRule(mainGripAnchor, holdAnchor, ads, side);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, new WeaponDefinition.Vec3f(holdAnchor.rotDeg().x(), 12.0f, 8.0f), shoulderOrigin, offSide);
    }

    private static void renderCycleSupportHand(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                               SubmitNodeCollector collector, int light, float side, float ads, float p,
                                               WeaponDefinition.WeaponSockets sockets,
                                               WeaponDefinition.HandGripAnchor holdAnchor, Vector3f shoulderOrigin) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        WeaponDefinition.Vec3f hp = holdAnchor.pos();
        float restX = hp.x() * side;
        float restY = hp.y();
        float restZ = hp.z();
        WeaponDefinition.Vec3f sg = sockets.slideGripPos();
        float sgX = sg.x() * side - side * 0.055f;
        float sgY = sg.y() - 0.065f;
        float x, y, z;
        if (p < 0.26f) {
            float u = WeaponTransformHelper.snappyStep(p / 0.26f);
            x = Mth.lerp(u, restX, sgX) + offSide * 0.055f * WeaponTransformHelper.bell(u, 0.5f, 0.5f);
            y = Mth.lerp(u, restY, sgY);
            z = Mth.lerp(u, restZ, sg.z());
        } else if (p < 0.34f) {
            x = sgX;
            y = sgY;
            z = sg.z();
        } else if (p < 0.62f) {
            float pull = WeaponTransformHelper.bell(p, 0.49f, 0.14f) * 0.110f;
            x = sgX;
            y = sgY - pull * 0.08f;
            z = sg.z() + pull;
        } else {
            float u = WeaponTransformHelper.smooth((p - 0.62f) / 0.38f);
            x = Mth.lerp(u, sgX, restX) + offSide * 0.055f * WeaponTransformHelper.bell(u, 0.5f, 0.5f);
            y = Mth.lerp(u, sgY, restY);
            z = Mth.lerp(u, sg.z(), restZ);
        }
        Vector3f palmTarget = new Vector3f(x, y, z);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, holdAnchor.rotDeg(), shoulderOrigin, offSide);
    }

    private static void renderReloadSupportAndMag(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                                  SubmitNodeCollector collector, int light, float mainSide, float p,
                                                  boolean empty, WeaponDefinition.WeaponSockets sockets,
                                                  WeaponDefinition.HandGripAnchor holdAnchor,
                                                  Vector3f shoulderOrigin, Vector3f pouchLocal) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = mainSide >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -mainSide;

        WeaponDefinition.Vec3f mw = sockets.magWellPos();
        WeaponDefinition.Vec3f sr = sockets.slideReleasePos();
        WeaponDefinition.Vec3f hp = holdAnchor.pos();

        float restX = hp.x() * mainSide;
        float restY = hp.y();
        float restZ = hp.z();
        float mwX = mw.x() * mainSide - mainSide * 0.055f;
        float mwY = mw.y() - 0.135f;
        float mwZ = mw.z() + 0.022f;
        float srX = sr.x() * mainSide - mainSide * 0.085f;
        float srY = sr.y() - 0.145f;
        float srZ = sr.z() + 0.018f;
        float alignY = mwY - 0.115f;
        float alignZ = mwZ + 0.025f;
        float pouchX = pouchLocal.x;
        float pouchY = pouchLocal.y;
        float pouchZ = pouchLocal.z;

        float x, y, z;
        boolean showMag = false;
        // TACZ 級三段獨立換彈關鍵幀：
        //   Phase 1 (0%~30%): 退匣，左手離開握把水平向前收落至視錐左下底緣外，空彈匣從握把底部物理掉落
        //   Phase 2 (30%~72%): 左手獨立托新彈匣（glock_17_mag）從左下角升起，對準彈匣井向上推入觸發卡榫頓挫
        //   Phase 3 (72%~100%): 空倉時左手上移以拇指撥動滑套釋放鈕（slide_release_pos）使滑套彈回閉鎖
        if (p < 0.30f) {
            float u = WeaponTransformHelper.snappyStep(p / 0.30f);
            x = Mth.lerp(u, restX, pouchX);
            y = Mth.lerp(u, restY, pouchY);
            z = Mth.lerp(u, restZ, pouchZ);
        } else if (p < 0.52f) {
            float u = WeaponTransformHelper.snappyStep((p - 0.30f) / 0.22f);
            x = Mth.lerp(u, pouchX, mwX);
            y = Mth.lerp(u, pouchY, alignY);
            z = Mth.lerp(u, pouchZ, alignZ);
            showMag = true;
        } else if (p < 0.58f) {
            x = mwX; y = alignY; z = alignZ;
            showMag = true;
        } else if (p < 0.65f) {
            float u = WeaponTransformHelper.snappyStep((p - 0.58f) / 0.07f);
            x = mwX;
            y = Mth.lerp(u, alignY, mwY);
            z = Mth.lerp(u, alignZ, mwZ);
            showMag = u < 0.78f;
        } else if (p < 0.72f) {
            x = mwX; y = mwY; z = mwZ;
        } else if (empty && p < 0.78f) {
            // 沿槍身左側弧線上移觸及滑套釋放鈕，不穿模下槍身
            float u = WeaponTransformHelper.snappyStep((p - 0.72f) / 0.06f);
            x = Mth.lerp(u, mwX, srX) + offSide * 0.060f * WeaponTransformHelper.bell(u, 0.5f, 0.5f);
            y = Mth.lerp(u, mwY, srY);
            z = Mth.lerp(u, mwZ, srZ);
        } else if (empty && p < 0.84f) {
            // 拇指下壓撥動滑套釋放鈕（峰值於 p=0.80 與 SlideLockedProperty 解鎖同步！）
            float press = WeaponTransformHelper.bell(p, 0.80f, 0.032f);
            x = srX + mainSide * 0.010f * press;
            y = srY - 0.024f * press;
            z = srZ;
        } else if (empty) {
            float u = WeaponTransformHelper.smooth((p - 0.84f) / 0.16f);
            x = Mth.lerp(u, srX, restX) + offSide * 0.040f * WeaponTransformHelper.bell(u, 0.45f, 0.45f);
            y = Mth.lerp(u, srY, restY);
            z = Mth.lerp(u, srZ, restZ);
        } else {
            float u = WeaponTransformHelper.smooth((p - 0.72f) / 0.28f);
            x = Mth.lerp(u, mwX, restX);
            y = Mth.lerp(u, mwY, restY);
            z = Mth.lerp(u, mwZ, restZ);
        }

        Vector3f palm = new Vector3f(x, y, z);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palm, new WeaponDefinition.Vec3f(0.0f, 0.0f, 6.0f), shoulderOrigin, offSide);

        if (showMag) {
            String modelId = sockets.magItemId();
            if (modelId == null || modelId.isBlank()) {
                modelId = "glock_17_mag";
            }
            ItemStack magStack = resolvePureModelStack(modelId);
            gunOriginPose.pushPose();
            // 彈匣露出於左拳上方（+0.135m），讓頂端黃銅子彈清晰對準握把底部彈匣井推進，不被 1.0 手臂遮住
            gunOriginPose.translate(palm.x, palm.y + 0.135f, palm.z - 0.024f);
            gunOriginPose.rotate(Axis.XP.rotationDegrees(-22.5f));
            gunOriginPose.scale(0.65f, 0.65f, 0.65f);
            PgClientCompat.submitLivingItem(magStack, ItemDisplayContext.FIXED, player, gunOriginPose, collector, light);
            gunOriginPose.popPose();
        }
    }

    private static ItemStack resolvePureModelStack(String modelId) {
        return MODEL_STACK_CACHE.computeIfAbsent(modelId, key -> {
            ItemStack st = new ItemStack(Items.BRICK);
            Identifier rl = key.contains(":") ? Identifier.parse(key) : Identifier.fromNamespaceAndPath("provinggrounds", key);
            st.set(DataComponents.ITEM_MODEL, rl);
            return st;
        });
    }

    private static void drawGunSpaceArm(LocalPlayer player, Identifier skinTex, AvatarRenderer<?> renderer, HumanoidArm arm,
                                        PoseStack ps, SubmitNodeCollector collector, int light,
                                        Vector3f palmPos, WeaponDefinition.Vec3f rotDeg, Vector3f shoulder, float armSide) {
        PlayerModel model = renderer.getModel();
        Vector3f axis = new Vector3f(palmPos).sub(shoulder);
        if (axis.lengthSquared() < 1e-5f) axis.set(0.0f, 0.0f, -1.0f);
        else axis.normalize();

        Vector3f up = new Vector3f(armSide * 0.26f, 0.94f, 0.14f);
        up.sub(new Vector3f(axis).mul(up.dot(axis)));
        if (up.lengthSquared() < 1e-5f) up.set(0.0f, 1.0f, 0.0f);
        else up.normalize();

        Vector3f bx = new Vector3f(up).mul(-armSide);
        Vector3f bz = new Vector3f(bx).cross(axis).normalize();
        bx = new Vector3f(axis).cross(bz).normalize();
        Matrix3f basis = new Matrix3f().setColumn(0, bx).setColumn(1, axis).setColumn(2, bz);

        boolean right = arm == HumanoidArm.RIGHT;
        boolean slim = player.getSkin().model() == PlayerModelType.SLIM;
        float centerX = -armSide * (slim ? 0.5f : 1.0f) / 16.0f;

        ps.pushPose();
        ps.translate(palmPos.x, palmPos.y, palmPos.z);
        ps.rotate(new Quaternionf().setFromNormalized(basis));
        // 繞前臂骨軸（Y 軸）微幅轉腕
        float axialTwist = rotDeg.y() * 0.35f + rotDeg.z() * 0.35f;
        if (Math.abs(axialTwist) > 0.01f) ps.rotate(Axis.YP.rotationDegrees(armSide * axialTwist));
        // 方案 A：第一人稱手臂截面收窄為原版 0.72x（0.18m 修長比例），長度保持 1.0x 並完整保留玩家 Skin 與袖口
        ps.scale(ARM_CROSS_SECTION_SCALE, 1.0f, ARM_CROSS_SECTION_SCALE);
        ps.translate(-centerX, -PALM_Y_OFFSET, 0.0f);

        boolean showSleeve = player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        ModelPart cleanArm = resolveFirstPersonArmPart(slim, right, showSleeve);
        collector.submitModelPart(cleanArm, ps, RenderTypes.entityTranslucent(skinTex), light, OverlayTexture.NO_OVERLAY, null);
        ps.popPose();
    }

    /** 供近戰武器系統（ClientMeleeAnim）於共同父節點座標系繪製 1.0 原版比例主手臂，並遵循 0.125m 半徑補償＋適度穿模包覆刀柄。 */
    static void renderMeleeGripArm(LocalPlayer player, PoseStack ps, SubmitNodeCollector collector, int light,
                                   float side, Vector3f palmLocal, Vector3f shoulderLocal) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        Identifier skinTex = player.getSkin().body().texturePath();
        HumanoidArm arm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        drawGunSpaceArm(player, skinTex, renderer, arm, ps, collector, light,
            palmLocal, new WeaponDefinition.Vec3f(0.0f, 0.0f, 0.0f), shoulderLocal, side);
    }

    /** 依通用黃金握持法則計算非槍械手持物（投擲物／繩梯／醫療／電池／特殊道具）拳心位置：預扣 0.125m 手臂半徑並向內穿模 0.020m 包覆物體。 */
    public static Vector3f computeHeldItemPalmTarget(HeldItemCategory cat, float side, float useProgress) {
        float clipWrap = 0.020f;
        float yComp = -SLIM_ARM_HALF_THICKNESS_M + clipWrap;
        return switch (cat) {
            case THROWABLE -> new Vector3f(side * (0.34f - 0.04f * useProgress), -0.44f + yComp + 0.05f * useProgress, -0.58f + 0.08f * useProgress);
            case MEDICAL, ARMOR_BATTERY -> new Vector3f(side * (0.36f - 0.08f * useProgress), -0.46f + yComp + 0.10f * useProgress, -0.56f - 0.04f * useProgress);
            case SPECIAL -> new Vector3f(side * 0.36f, -0.45f + yComp + 0.06f * useProgress, -0.60f + 0.04f * useProgress);
        };
    }

    /** 統一以方案 A 0.72x 修長手臂＋0.090m 半徑補償＋適度穿模包覆握持渲染投擲物（含伸縮繩梯）、醫療用品、護甲電池與特殊道具。 */
    public static void renderHeldItemWithGoldenArmRule(RenderHandEvent event, LocalPlayer player,
                                                       ItemStack stack, HeldItemCategory cat, float useProgress) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        event.setCanceled(true);
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND || player.isInvisible()) return;

        float side = mainHandSide(player);
        PoseStack ps = event.getPoseStack();
        int handLight = resolveEyeAirPackedLight(player, event.getPackedLight());
        Identifier skinTex = player.getSkin().body().texturePath();
        HumanoidArm arm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;

        float bob = Mth.sin((player.tickCount + event.getPartialTick()) * 0.14f) * 0.010f;
        Vector3f palm = computeHeldItemPalmTarget(cat, side, useProgress);
        palm.y += bob;
        Vector3f shoulder = new Vector3f(side * 0.36f, -0.96f, 0.22f);

        // 1. 先以共用父空間繪製 0.72x 修長手臂
        drawGunSpaceArm(player, skinTex, renderer, arm, ps, event.getSubmitNodeCollector(), handLight,
            palm, new WeaponDefinition.Vec3f(0.0f, 0.0f, 0.0f), shoulder, side);

        // 2. 於拳心正上方（+0.070m，適度與拳頂交疊 0.02m）擺放 3D 道具本體
        ps.pushPose();
        ps.translate(palm.x - side * 0.010f, palm.y + SLIM_ARM_HALF_THICKNESS_M - 0.020f, palm.z - 0.015f);
        if (cat == HeldItemCategory.THROWABLE && useProgress > 0.01f) {
            ps.rotate(Axis.XP.rotationDegrees(-18.0f * useProgress));
            ps.rotate(Axis.ZP.rotationDegrees(side * -14.0f * useProgress));
        } else if ((cat == HeldItemCategory.MEDICAL || cat == HeldItemCategory.ARMOR_BATTERY) && useProgress > 0.01f) {
            ps.rotate(Axis.ZP.rotationDegrees(side * 20.0f * useProgress));
            ps.rotate(Axis.XP.rotationDegrees(-14.0f * useProgress));
        }
        ps.scale(0.68f, 0.68f, 0.68f);
        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, ps, event.getSubmitNodeCollector(), handLight);
        ps.popPose();
    }

    private static WeaponTransformHelper.TransformSink poseSink(PoseStack pose) {
        return new WeaponTransformHelper.TransformSink() {
            @Override public void translate(float x, float y, float z) { pose.translate(x, y, z); }
            @Override public void rotateX(float deg) { pose.rotate(Axis.XP.rotationDegrees(deg)); }
            @Override public void rotateY(float deg) { pose.rotate(Axis.YP.rotationDegrees(deg)); }
            @Override public void rotateZ(float deg) { pose.rotate(Axis.ZP.rotationDegrees(deg)); }
        };
    }

    private static final ModelPart[] ZERO_ARMS = new ModelPart[8];

    /**
     * 取得專屬於第一人稱延遲渲染（SubmitNodeCollector）的獨立零姿態手臂 ModelPart：
     * MC 26.3 FeatureRenderer 會在框架結尾才讀取 ModelPart 的 PartPose 與 visible，
     * 絕不可共用實體 PlayerModel 並立即 loadPose 還原，否則雙手會被覆寫回第三人稱座標系！
     */
    public static ModelPart resolveFirstPersonArmPart(boolean slim, boolean right, boolean showSleeve) {
        int key = (slim ? 4 : 0) | (right ? 2 : 0) | (showSleeve ? 1 : 0);
        ModelPart cached = ZERO_ARMS[key];
        if (cached != null) return cached;
        ModelPart baked = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
        ModelPart arm = baked.getChild(right ? "right_arm" : "left_arm");
        ModelPart sleeve = arm.getChild(right ? "right_sleeve" : "left_sleeve");
        arm.loadPose(PartPose.ZERO);
        arm.setInitialPose(PartPose.ZERO);
        arm.visible = true;
        sleeve.loadPose(PartPose.ZERO);
        sleeve.setInitialPose(PartPose.ZERO);
        sleeve.visible = showSleeve;
        ZERO_ARMS[key] = arm;
        return arm;
    }

    /** 丟棄已建立的槍械動畫播放器，下一幀重新載入（F3+T）。 */
    public static void clearBedrockAnimators() {
        BEDROCK_GUN_ANIMATORS.clear();
    }

    @Nullable
    public static BedrockKeyframeAnimator resolveGunBedrockAnimator(String weaponId) {
        return BEDROCK_GUN_ANIMATORS.computeIfAbsent(weaponId,
            id -> BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/" + id + ".animation.json"));
    }

    private static void renderWithBedrockPipeline(
            BedrockGeoModel geo,
            BedrockKeyframeAnimator animPlayer,
            LocalPlayer player,
            ItemStack stack,
            String weaponId,
            WeaponTransformHelper.FirstPersonDisplayTransform disp,
            WeaponDefinition.WeaponSockets sockets,
            WeaponDefinition.AnimationProfile anim,
            PoseStack pose,
            SubmitNodeCollector collector,
            int handLight,
            float side,
            float dtSec,
            boolean reloading,
            float reloadP,
            boolean emptyReload,
            float drawP,
            float drawBlend,
            boolean wantSprint,
            float ads,
            WeaponDefinition.Vec3f adsEyeOffset,
            long sinceShot,
            float shotRollDeg) {

        // /pganim 預覽：指定軌道與時間點，略過狀態機、開火後座與空倉滑套鎖定
        float weight = WeaponHandling.weightOf(GunDataHelper.resolveWeapon(stack));
        boolean gaitSynced = false;
        boolean drawJustStarted = false;
        BedrockKeyframeAnimator.AnimationClip previewClip =
            AnimPreview.isActive() ? animPlayer.getClip(AnimPreview.clip()) : null;
        boolean previewing = previewClip != null;
        if (previewing) {
            reloading = previewClip.name().startsWith("reload") || previewClip.name().startsWith("unload");
        } else if (isHolstering()) {
            animPlayer.transitionTo("holster_fast", 0.03f, false);
            animPlayer.setTimeSec(maneuverElapsedSec());
        } else if (drawStartMs != startedForDrawMs) {
            // 舉槍最高優先：衝刺、開鏡、開槍、換彈都不能打斷
            startedForDrawMs = drawStartMs;
            drawJustStarted = true;
            if (System.currentTimeMillis() - drawStartMs < 1500L) {
                animPlayer.transitionTo(WeaponHandling.DRAW_CLIP, 0.0f, true); // 起點在畫面外，不從中央混成
                EquipLock.CLIENT.lock(player.getUUID(), player.tickCount, WeaponHandling.raiseLockTicks(weight));
            }
        } else if (drawStillPlaying(animPlayer)) {
            // 續跑抬槍軌道直到播完
        } else if (reloading) {
            String reloadClip = GunDataHelper.isUnloading(stack)
                ? (GunDataHelper.isEmptyReload(stack) ? "unload" : "unload_mag")
                : (emptyReload ? BedrockKeyframeAnimator.State.RELOAD_EMPTY : BedrockKeyframeAnimator.State.RELOAD_TACTICAL).clipName;
            animPlayer.transitionTo(reloadClip, 0.08f, false);
            BedrockKeyframeAnimator.AnimationClip clip = animPlayer.getClip(reloadClip);
            if (clip != null) {
                animPlayer.setTimeSec(reloadP * clip.animationLength());
            }
        } else if (wantSprint && ads < 0.12f) {
            animPlayer.transitionTo(BedrockKeyframeAnimator.State.SPRINT.clipName, WeaponHandling.sprintInSec(weight), false, true);
            BedrockKeyframeAnimator.AnimationClip sprintClip = animPlayer.getClip(BedrockKeyframeAnimator.State.SPRINT.clipName);
            if (sprintClip != null) { // 時間點鎖定步態相位（walkDist），與腳步聲同拍，不自己跑
                gaitSynced = true;
                animPlayer.setTimeSec(GaitPhase.clipTime(gaitTheta, sprintClip.animationLength()));
            }
        } else {
            BedrockKeyframeAnimator.State hold = moveSpeedSmooth > 0.08f && airTimeSec <= 0.08f && ads < 0.12f
                ? BedrockKeyframeAnimator.State.WALK
                : BedrockKeyframeAnimator.State.IDLE;
            // 開槍打斷衝刺時縮短混成，讓槍立刻舉回射擊姿勢
            boolean fireOutOfSprint = sinceShot < 100L
                && BedrockKeyframeAnimator.State.SPRINT.clipName.equals(animPlayer.currentState());
            if (fireOutOfSprint) {
                animPlayer.transitionTo(hold.clipName, 0.05f, false);
            } else if (BedrockKeyframeAnimator.State.SPRINT.clipName.equals(animPlayer.currentState())) {
                animPlayer.settleTo(hold.clipName, WeaponHandling.sprintOutSec(weight));
            } else {
                animPlayer.transitionTo(hold);
            }
            // 走路軌道同樣鎖定步態相位：一個迴圈＝左右各一步（兩聲腳步）
            if (BedrockKeyframeAnimator.State.WALK.clipName.equals(animPlayer.currentState())) {
                BedrockKeyframeAnimator.AnimationClip walkClip = animPlayer.getClip(BedrockKeyframeAnimator.State.WALK.clipName);
                if (walkClip != null) {
                    gaitSynced = true;
                    animPlayer.setTimeSec(GaitPhase.clipTime(gaitTheta, walkClip.animationLength()));
                }
            }
        }

        Map<String, BedrockKeyframeAnimator.BonePose> keyPoses = previewing
            ? animPlayer.evaluateClip(previewClip.name(), AnimPreview.advance(dtSec, previewClip.animationLength()))
            : reloading
                ? animPlayer.advanceCrossFadeOnly(dtSec)
                : isHolstering() || gaitSynced
                    ? animPlayer.advanceCrossFadeOnly(dtSec)
                    : animPlayer.advance(WeaponHandling.drawAdvanceSec(drawJustStarted,
                        isDrawClip(animPlayer.currentState()), dtSec, weight)); // 重武器舉槍較慢；抬槍首幀固定在時間 0

        // 握持鎖定：手跟著槍走（含軌道混成期間）
        Map<String, BedrockKeyframeAnimator.BonePose> idleRest = animPlayer.evaluateClip("idle", 0.0f);
        // 換彈軌道的右手握姿（手腕吸收側翻、前臂留在右下）取自軌道本身，混成期間仍以目前槍身為準
        keyPoses = ProceduralBlendLayer.lockHandsToWeapon(keyPoses, idleRest,
            previewing ? previewClip.name() : animPlayer.currentState(),
            previewing ? keyPoses : animPlayer.evaluateClip(animPlayer.currentState(), animPlayer.currentTimeSec()));
        // 動態副手握把錨點：裝垂直／斜握把時左手從護木移到握把（support_<握把 id> 軌道是相對腰射槍身的握姿）
        String gripId = GunDataHelper.getAttachment(stack, AttachmentSlot.GRIP);
        if (gripId != null && !gripId.isBlank() && animPlayer.hasClip("support_" + gripId)) {
            keyPoses = ProceduralBlendLayer.retargetSupportHand(keyPoses, idleRest,
                animPlayer.evaluateClip("support_" + gripId, 0.0f));
        }

        // 空倉狀態滑套鎖定於後方（含剛進入空倉換彈的混成期間，避免滑套先彈回再後退）
        boolean enteringEmptyReload = reloading && emptyReload && animPlayer.isTransitioning();
        if (!previewing && (enteringEmptyReload || (!reloading && GunDataHelper.getAmmoCount(stack) <= 0))) {
            keyPoses = new java.util.LinkedHashMap<>(keyPoses);
            BedrockKeyframeAnimator.BonePose s = keyPoses.computeIfAbsent("slide", k -> new BedrockKeyframeAnimator.BonePose()).copy();
            s.position.z = lockedSlidePx(animPlayer);
            keyPoses.put("slide", s);
        }

        // 全武器通用後座（2026-12）：整把槍的開火後座一律由臨界阻尼彈簧 ViewmodelRecoilSpring 驅動（無隨機顫抖），
        // fire 軌道只保留滑套／槍機／機柄等子骨骼的往復；沒有 fire 軌道的槍滑套用內建 slideBlowback
        Map<String, BedrockKeyframeAnimator.BonePose> fireDelta = Map.of();
        float fireSec = sinceShot / 1000.0f;
        if (!previewing && !reloading) {
            if (animPlayer.hasClip("fire")) {
                String fireClip = GunDataHelper.getAmmoCount(stack) <= 0 && animPlayer.hasClip("fire_last") ? "fire_last" : "fire";
                fireDelta = new java.util.LinkedHashMap<>(ProceduralBlendLayer.fireDelta(animPlayer, fireClip, fireSec));
                fireDelta.remove("weapon_anchor");
            } else if (fireSec < 0.24f) {
                BedrockKeyframeAnimator.BonePose s = new BedrockKeyframeAnimator.BonePose();
                s.position.z = ProceduralBlendLayer.slideBlowback(fireSec, GunDataHelper.getAmmoCount(stack) <= 0);
                fireDelta = Map.of("slide", s);
            }
        }
        shotRollDeg = 0.0f;
        if (reloading || previewing) com.provinggrounds.client.anim.ViewmodelRecoilSpring.LOCAL.reset();

        ProceduralBlendLayer.Params params = new ProceduralBlendLayer.Params(
            ads,
            sinceShot / 1000.0f,
            anim.recoilDamping(),
            shotRollDeg,
            adsEyeOffset.x(),
            adsEyeOffset.y(),
            adsEyeOffset.z(),
            reloading,
            cantedSmooth > 0.005f,
            cantedSmooth,
            sockets.cantedAngleDeg(),
            side,
            anim.recoilClass().adsViewmodelPitchKeep
        );
        // visual＝含開火後座；still＝同一幀扣掉開火後座（重量限速只作用在 still，後座是刻意的瞬間衝擊）
        Map<String, BedrockKeyframeAnimator.BonePose> visualPoses = ProceduralBlendLayer.apply(keyPoses, params, fireDelta);
        // 槍身彈簧後座：沿槍軸往後抵肩（腰射與開鏡完整）＋單向槍口上跳（開鏡依 RecoilClass 壓到 12%／保留 100%）
        com.provinggrounds.client.anim.ViewmodelRecoilSpring.Offset kick =
            com.provinggrounds.client.anim.ViewmodelRecoilSpring.LOCAL.update(dtSec);
        // 後座樞軸＝後方身體支點（長槍槍托抵肩點、手槍握把掌心），槍口前端擺最大（腰射、開鏡同一支點）
        WeaponDefinition pivotDef = GunDataHelper.resolveWeapon(stack);
        org.joml.Vector3f recoilPivotPx = pivotDef != null
            ? com.provinggrounds.client.anim.RecoilPivot.pivotPx(geo, pivotDef) : new org.joml.Vector3f();
        if (!previewing && !kick.isZero()) {
            visualPoses = ProceduralBlendLayer.applyRecoilSpring(visualPoses, kick, ads,
                anim.recoilClass().adsViewmodelPitchKeep, recoilPivotPx);
        }
        // 2026-12 張力升級：滑套／槍機復進撞回閉鎖時整把槍往前一頓（只給畫面，彈道用 still）
        if (!previewing && !reloading && PgWeaponRuntime.clientLastShootTimeMs() > 0L) {
            visualPoses = ProceduralBlendLayer.applyReturnJolt(visualPoses, fireSec,
                GunDataHelper.getAmmoCount(stack) <= 0, ads, anim.recoilClass().adsViewmodelPitchKeep, recoilPivotPx);
        }
        // 開鏡舉槍鎖定頓點：開鏡進度衝到位那一刻沿槍軸往肩膀一頂再沉穩收回（純 Z 軸＝光軸方向，鏡框與準心不偏）
        if (previewing || reloading || ads < com.provinggrounds.client.anim.AdsLockPunch.REARM_BELOW) {
            com.provinggrounds.client.anim.AdsLockPunch.LOCAL.rearm();
        }
        float adsLockPx = com.provinggrounds.client.anim.AdsLockPunch.LOCAL.update(ads, dtSec);
        if (!previewing && Math.abs(adsLockPx) > 1e-4f) {
            visualPoses = ProceduralBlendLayer.applyWeaponOffset(visualPoses, new org.joml.Vector3f(0f, 0f, adsLockPx),
                new org.joml.Vector3f());
        }
        Map<String, BedrockKeyframeAnimator.BonePose> rawStill = ProceduralBlendLayer.apply(keyPoses, params, Map.of());
        Map<String, BedrockKeyframeAnimator.BonePose> stillPoses = rawStill;
        long frameMs = System.currentTimeMillis();
        // 換彈開始／結束：從上一幀實際姿態接續，槍身與左手不瞬移
        stillPoses = POSE_CONTINUITY.apply(stillPoses, reloading, dtSec, frameMs,
            previewing || isDrawClip(animPlayer.currentState()));

        // 彈道用的槍身姿勢：不限速、不含腰射彈簧脈衝（畫面的重量延遲與震動都不偏子彈）。
        // 有 fire 軌道的槍扣掉開火後座；沒有的保留內建後座（與先前相同）
        BedrockKeyframeAnimator.BonePose aimBase = null;
        BedrockKeyframeAnimator.BonePose stillWeapon = stillPoses.get("weapon_anchor");
        if (stillWeapon != null) {
            aimBase = stillWeapon.copy();
            BedrockKeyframeAnimator.BonePose vw = visualPoses.get("weapon_anchor"), sw0 = rawStill.get("weapon_anchor");
            if (fireDelta == null && vw != null && sw0 != null) {
                aimBase.position.add(vw.position).sub(sw0.position);
                aimBase.rotationDeg.add(vw.rotationDeg).sub(sw0.rotationDeg);
            }
        }

        // 重量感：槍身與雙手的最大移動／角速度與起步加速；抬槍起手、收槍、預覽直接到位
        Map<String, BedrockKeyframeAnimator.BonePose> finalPoses = WEIGHT_SLEW.apply(stillPoses, dtSec, frameMs,
            previewing || drawJustStarted || isHolstering());
        finalPoses = ProceduralBlendLayer.reapplyTransient(finalPoses, rawStill, visualPoses);
        if (!previewing) {
            float airScale = 1.0f - 0.7f * Mth.clamp(ads, 0.0f, 1.0f);
            float airY = AIR_INERTIA.offsetPx() * airScale, airPitch = AIR_INERTIA.pitchDeg() * airScale;
            finalPoses = ProceduralBlendLayer.applyAirInertia(finalPoses, airY, airPitch);
            if (aimBase != null) {
                aimBase.position.y += airY;
                aimBase.rotationDeg.x += airPitch;
            }
        }
        // 倍鏡開鏡射擊：鏡身與槍身只沿光軸撞擊／前頓（機械後座），上下左右與旋轉收回靜止開鏡姿勢，分劃線鎖心
        float scoped = previewing || reloading ? 0.0f : ClientGunHudAndAds.highPowerAdsWeight();
        if (scoped > 0.0f && PgWeaponRuntime.clientLastShootTimeMs() > 0L) {
            float lock = scoped * Mth.clamp((0.40f - fireSec) / 0.10f, 0.0f, 1.0f);
            if (lock > 0.0f) {
                BedrockKeyframeAnimator.BonePose rest = ProceduralBlendLayer.apply(keyPoses,
                    new ProceduralBlendLayer.Params(ads, 10.0f, anim.recoilDamping(), 0.0f, adsEyeOffset.x(), adsEyeOffset.y(),
                        adsEyeOffset.z(), false, false, 0.0f, sockets.cantedAngleDeg(), side,
                        anim.recoilClass().adsViewmodelPitchKeep), Map.of()).get("weapon_anchor");
                BedrockKeyframeAnimator.BonePose now = finalPoses.get("weapon_anchor");
                if (rest != null && now != null && cantedSmooth <= 0.005f) {
                    BedrockKeyframeAnimator.BonePose locked = now.copy();
                    locked.position.x = Mth.lerp(lock, now.position.x, rest.position.x);
                    locked.position.y = Mth.lerp(lock, now.position.y, rest.position.y);
                    locked.rotationDeg.lerp(rest.rotationDeg, lock);
                    finalPoses = new java.util.LinkedHashMap<>(finalPoses);
                    finalPoses.put("weapon_anchor", locked);
                }
                float bolt = com.provinggrounds.client.anim.AdsBoltKick.offsetPx(fireSec,
                    GunDataHelper.getAmmoCount(stack) <= 0) * scoped;
                finalPoses = ProceduralBlendLayer.applyWeaponOffset(finalPoses,
                    new org.joml.Vector3f(0f, 0f, bolt), new org.joml.Vector3f());
            }
        }
        // 貼牆避讓（Wall Collision High-Ready）：槍口前方碰到方塊就繞後方支點把槍連雙手往上舉，不插進牆；
        // 彈道用的槍身（aimBase）一起舉：子彈真的沿舉起的槍管走，實際著彈點準心會顯示在哪裡
        float wallRaise;
        if (previewing) {
            com.provinggrounds.client.anim.WallRaise.LOCAL.reset();
            wallRaise = 0.0f;
        } else {
            float trigger = com.provinggrounds.client.anim.WallRaise.triggerDistance(
                restMuzzleDepth(idleRest.get("weapon_anchor"), geo, sockets.muzzlePos(), side));
            float target = reloading || isHolstering() || drawJustStarted ? 0.0f
                : com.provinggrounds.client.anim.WallRaise.targetFor(wallProbeDistance(player, side, trigger + 0.3f), trigger);
            wallRaise = com.provinggrounds.client.anim.WallRaise.LOCAL.update(target, dtSec);
        }
        if (Math.abs(wallRaise) > 1.0e-4f) {
            Vector3f raisePos = com.provinggrounds.client.anim.WallRaise.offsetPx(wallRaise);
            Vector3f raiseRot = com.provinggrounds.client.anim.WallRaise.rotationDeg(wallRaise);
            finalPoses = ProceduralBlendLayer.applyWeaponOffsetAbout(finalPoses, raisePos, raiseRot, recoilPivotPx);
            if (aimBase != null) {
                aimBase = ProceduralBlendLayer.applyWeaponOffsetAbout(Map.of("weapon_anchor", aimBase), raisePos, raiseRot,
                    recoilPivotPx).get("weapon_anchor");
            }
        }
        // 收槍過渡（HolsterSwitch）：整把槍連雙手繞後方支點（槍托抵肩點／握把掌心）下壓沉出畫面下緣，
        // 共用爆發曲線、不經重量限速；收槍中不能開火，所以不動彈道用的 aimBase
        float[] holster = previewing ? null : com.provinggrounds.client.HolsterSwitch.poseOffset();
        if (holster != null) {
            finalPoses = ProceduralBlendLayer.applyWeaponOffsetAbout(finalPoses,
                new org.joml.Vector3f(holster[0], holster[1], holster[2]),
                new org.joml.Vector3f(holster[3], holster[4], holster[5]), recoilPivotPx);
        }

        // 右手臂＝槍身矩陣的子節點：握姿取自 visualPoses（換彈握姿、開鏡前臂微調都在裡面），套到最終槍身矩陣上；
        // 渲染層（BedrockGeoRenderer）也把右手臂掛在 weapon_anchor 底下畫
        finalPoses = ProceduralBlendLayer.rebindRightArmToWeapon(finalPoses, visualPoses);
        // 紀錄純 HUD 相機空間槍身根矩陣，供拋殼、曳光與紅外線 1:1 對齊
        BedrockKeyframeAnimator.BonePose weaponPose = finalPoses.get("weapon_anchor");
        // 腰射彈道飄移的槍身跟隨（彈道 100%、槍身 40%＋側傾）：整把槍連雙手繞後方支點（槍托／握把掌心）轉，
        // 側傾繞槍管軸，滑套等子骨骼自然沿偏轉後的槍軸運動
        Matrix4f sprayMat = new Matrix4f();
        if (weaponPose != null) {
            Matrix4f camGunRoot = camSpaceRoot(weaponPose, side);
            if (!previewing) {
                // 彈道不跟著畫面後座：扣掉開火動畫再算槍口線（腰射散射由伺服器 RecoilAccumulation 決定）
                // 這裡是未含飄移的基準槍管線；飄移由伺服器（權威）依同一套狀態機轉上去
                Matrix4f ballisticRoot = aimBase != null ? camSpaceRoot(aimBase, side) : camGunRoot;
                var socket = sockets.muzzlePos();
                muzzleCamPos = ballisticRoot.transformPosition(new Vector3f(socket.x() * side, socket.y(), socket.z()));
                muzzleCamDir = ballisticRoot.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f));
                muzzleFrameMs = System.currentTimeMillis();
                // 40% 彈道跟隨同樣繞後方支點（不再繞眼睛整把平移），後端穩、槍口擺
                Vector3f pivotCam = camGunRoot.transformPosition(
                    new Vector3f(recoilPivotPx.x / 16.0f * side, recoilPivotPx.y / 16.0f, recoilPivotPx.z / 16.0f));
                sprayMat = sprayFollowMatrix(player, stack, dtSec, ads, reloading, muzzleCamPos, muzzleCamDir, pivotCam);
            }
            WeaponTransformHelper.recordFirstPersonGunRoot(weaponId, new Matrix4f(sprayMat).mul(camGunRoot));
        }
        // 這一幀 PoseStack 的起點（含原版視角晃動）：用來把畫出來的槍口矩陣換回 HUD 相機空間
        Matrix4f eventBase = new Matrix4f(pose.last().pose());
        pose.pushPose();
        pose.mulPose(sprayMat);
        // 抬槍／切槍軌道還在播：開火與開鏡維持鎖定
        drawClipPlaying = !previewing && drawStillPlaying(animPlayer);
        drawFrameMs = System.currentTimeMillis();

        Identifier gunTex = Identifier.fromNamespaceAndPath("provinggrounds", "textures/item/" + weaponId + ".png");

        boolean hideFlash = reloading || previewing;
        // 長槍通用規則：頂部導軌裝上任何光學瞄具（紅點／全息／倍鏡，含之後新增的瞄具）就放平前後照門
        // （隱藏 sights_up），沒裝豎起（隱藏 sights_folded）；任何有 sights_up 骨骼的長槍都適用
        java.util.Set<String> hiddenBones = new java.util.HashSet<>();
        if (geo.getBone("sights_up") != null) hiddenBones.add(opticMounted(stack) ? "sights_up" : "sights_folded");
        // 戰術換彈 L 型雙彈匣交接的備用彈匣：只有軌道給了它姿勢、且縮放為 1 時才畫（其他軌道、混合過渡中一律不畫）
        if (spareMagazineHidden(finalPoses)) hiddenBones.add(SPARE_MAGAZINE_BONE);
        // 槍口火光畫在 muzzle_point 骨骼（3D 槍口尖端）上；沒有這根骨骼的槍退回武器 JSON 的掛點
        WeaponDefinition.Vec3f flashAt = muzzleBoneSocket(geo, sockets.muzzlePos(), side);
        BedrockGeoRenderer.RenderResult rendered = BedrockGeoRenderer.renderFirstPersonRig(
            geo, finalPoses, player, gunTex, pose, collector, handLight, side, hiddenBones,
            () -> {
                if (!hideFlash) {
                    ClientGunEffectsRenderer.renderFirstPersonMuzzleFlashInHandPose(
                        pose, collector, handLight, flashAt);
                }
                submitMountedAttachmentOverlays(stack, weaponId, player, pose, collector, handLight, disp, false);
            },
            // 彈匣類配件綁 magazine 骨骼：換彈拔匣／插匣時跟著彈匣走
            () -> submitMountedAttachmentOverlays(stack, weaponId, player, pose, collector, handLight, disp, true)
        );
        pose.popPose();
        // 每幀記下實際畫出的 3D 槍口尖端（含所有疊加層），本人曳光與世界空間槍口特效從這裡出發
        if (geo.getBone("muzzle_point") != null && !previewing) {
            MuzzleTipTracker.record(weaponId, eventBase, rendered.muzzleMatrix(), System.currentTimeMillis());
        }
    }

    /** 腰射靜止時槍口離鏡頭的深度（公尺）＝這把槍實際伸多長，貼牆避讓的觸發距離由它決定。 */
    public static float restMuzzleDepth(@Nullable BedrockKeyframeAnimator.BonePose restWeapon, BedrockGeoModel geo,
                                 WeaponDefinition.Vec3f fallbackSocket, float side) {
        WeaponDefinition.Vec3f tip = muzzleBoneSocket(geo, fallbackSocket, side);
        if (restWeapon == null || tip == null) return 0.6f;
        Vector3f p = camSpaceRoot(restWeapon, side).transformPosition(new Vector3f(tip.x(), tip.y(), tip.z()));
        return Math.max(0.2f, -p.z);
    }

    /**
     * 從胸口／肩膀（與眼睛）沿視線往前找方塊，回傳最近的距離（公尺；沒碰到回傳無限大）。
     * 用這一幀的相機位置與朝向，跟畫面一致。
     */
    static float wallProbeDistance(LocalPlayer player, float side, float maxDist) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level == null || player.isSpectator()) return Float.POSITIVE_INFINITY;
        net.minecraft.client.Camera cam = mc.gameRenderer.mainCamera();
        Vec3 eye = cam.position();
        org.joml.Vector3fc f = cam.forwardVector(), u = cam.upVector();
        if (f.lengthSquared() < 1.0e-6f) return Float.POSITIVE_INFINITY;
        Vec3 fwd = new Vec3(f.x(), f.y(), f.z()).normalize();
        Vec3 up = new Vec3(u.x(), u.y(), u.z());
        Vec3 right = fwd.cross(up).normalize();
        Vec3[] starts = {
            eye,
            eye.add(up.scale(-0.16)).add(right.scale(0.12 * side)),   // 肩膀（持槍手側、略低）
            eye.add(up.scale(-0.30)).add(right.scale(0.06 * side)),   // 胸口
        };
        float best = Float.POSITIVE_INFINITY;
        for (Vec3 start : starts) {
            Vec3 end = start.add(fwd.scale(maxDist));
            net.minecraft.world.phys.BlockHitResult hit = mc.level.clip(new net.minecraft.world.level.ClipContext(
                start, end, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
                best = Math.min(best, (float) hit.getLocation().subtract(start).dot(fwd));
            }
        }
        return best;
    }

    /** muzzle_point 骨骼的樞紐（槍身座標，公尺；左手持槍鏡像 X）＝3D 槍口尖端；沒有這根骨骼回傳 fallback。 */
    public static WeaponDefinition.Vec3f muzzleBoneSocket(BedrockGeoModel geo, WeaponDefinition.Vec3f fallback, float side) {
        BedrockGeoModel.Bone b = geo == null ? null : geo.getBone("muzzle_point");
        if (b == null) return fallback;
        Vector3f p = new Vector3f(b.pivot()).mul(1.0f / 16.0f);
        return new WeaponDefinition.Vec3f(p.x * side, p.y, p.z);
    }

    /**
     * 本人第一人稱的世界空間槍口尖端：取最近一幀實際畫出的 3D 槍口（MuzzleTipTracker），用這一幀的相機位置與朝向
     * （渲染用的插值 partialTick，不是 tick 結束時的位置）換到世界座標；沒有記錄時退回舊的掛點推算。
     */
    public static Vec3 computeWorldMuzzleTip(Player player, @Nullable String weaponId, WeaponDefinition.Vec3f fallbackSocket) {
        Vector3f tip = MuzzleTipTracker.latestTip(weaponId, System.currentTimeMillis());
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (tip == null || player != mc.player) {
            return computeWorldSocket(player, weaponId, fallbackSocket, renderPartialTick, true);
        }
        net.minecraft.client.Camera cam = mc.gameRenderer.mainCamera();
        Vec3 eye = cam.position();
        org.joml.Vector3fc f = cam.forwardVector(), u = cam.upVector();
        if (f.lengthSquared() < 1.0e-6f || u.lengthSquared() < 1.0e-6f) {
            return computeWorldSocket(player, weaponId, fallbackSocket, renderPartialTick, true);
        }
        Vector3f r = new Vector3f(f).cross(u).normalize();
        double[] w = MuzzleTipTracker.hudToWorld(
            new double[]{eye.x, eye.y, eye.z}, new double[]{f.x(), f.y(), f.z()},
            new double[]{u.x(), u.y(), u.z()}, new double[]{r.x, r.y, r.z},
            tip, WeaponTransformHelper.currentHudToWorldScale());
        return new Vec3(w[0], w[1], w[2]);
    }

    /**
     * 腰射彈道飄移的第一人稱跟隨矩陣（相機空間）：rotateY(-yaw)·rotateX(pitch)（與伺服器 SprayPattern.rotateInView 同一套轉法），
     * 再繞槍管軸側傾。角度已是 40% 且經限速；開鏡、換彈、收槍時權重為 0，阻尼回正。
     */
    private static Matrix4f sprayFollowMatrix(LocalPlayer player, ItemStack stack, float dtSec, float ads, boolean reloading,
                                              Vector3f muzzlePos, Vector3f muzzleDir, Vector3f pivotCam) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(stack);
        if (def == null) return new Matrix4f();
        float hipMix = (reloading || isHolstering()) ? 0.0f : 1.0f - Mth.clamp(ads * 1.6f, 0.0f, 1.0f);
        com.provinggrounds.client.anim.SprayView.Pose sp = com.provinggrounds.client.anim.SprayView.LOCAL.update(
            ClientGunInput.sprayKey(player, def), stack.get(com.provinggrounds.registry.PgDataComponents.SPRAY_STATE.get()),
            player.level().getGameTime(), System.currentTimeMillis(), dtSec,
            def.ballisticsProfile().spray(), def.fireIntervalMs(), hipMix);
        // 繞後方支點（槍托抵肩點／握把掌心，相機空間）轉：支點不動，槍口前端偏最多
        Matrix4f m = new Matrix4f()
            .translate(pivotCam)
            .rotateY((float) Math.toRadians(-sp.yawDeg()))
            .rotateX((float) Math.toRadians(sp.pitchDeg()))
            .translate(-pivotCam.x, -pivotCam.y, -pivotCam.z);
        if (Math.abs(sp.rollDeg()) > 1.0e-4f && muzzleDir.lengthSquared() > 1.0e-8f) {
            // 繞槍管軸（指向前方 -Z）正角度＝槍頂往右傾
            Vector3f axis = new Vector3f(muzzleDir).normalize();
            m.translate(muzzlePos)
                .rotate((float) Math.toRadians(sp.rollDeg()), axis)
                .translate(-muzzlePos.x, -muzzlePos.y, -muzzlePos.z);
        }
        return m;
    }

    /** Bedrock 骨骼姿勢（px、度，右手座標）→ HUD 相機空間矩陣。 */
    private static Matrix4f camSpaceRoot(BedrockKeyframeAnimator.BonePose pose, float side) {
        return new Matrix4f()
            .translate(pose.position.x / 16.0f * side, pose.position.y / 16.0f, pose.position.z / 16.0f)
            .rotateZ((float) Math.toRadians(pose.rotationDeg.z * side))
            .rotateY((float) Math.toRadians(pose.rotationDeg.y * side))
            .rotateX((float) Math.toRadians(pose.rotationDeg.x));
    }

    /** 本人手上這把槍目前（含冷卻）的後座累積值；不是原生槍為 0。 */
    public static float localRecoilAccumulation(@Nullable Player player) {
        if (player == null) return 0.0f;
        ItemStack held = player.getMainHandItem();
        WeaponDefinition def = GunDataHelper.isNativeGun(held) ? GunDataHelper.resolveWeapon(held) : null;
        return def != null ? RecoilAccumulation.current(held, def, player.level().getGameTime()) : 0.0f;
    }

    private static String scopeOf(ItemStack stack) {
        return GunDataHelper.getAttachment(stack, AttachmentSlot.SCOPE);
    }

    /** 瞄具槽裝了任何瞄具（不限已知 id）。 */
    static boolean opticMounted(ItemStack stack) {
        String sid = scopeOf(stack);
        return sid != null && !sid.isBlank();
    }

    /** 空倉時滑套／槍機停在後方的位置：取 fire_last 軌道最後一幀（長槍槍機行程比手槍滑套短），沒有就用手槍值。 */
    private static float lockedSlidePx(BedrockKeyframeAnimator animPlayer) {
        BedrockKeyframeAnimator.AnimationClip last = animPlayer.getClip("fire_last");
        if (last != null) {
            BedrockKeyframeAnimator.BonePose s = animPlayer.evaluateClip("fire_last", last.animationLength()).get("slide");
            if (s != null && s.position.z > 0.01f) return s.position.z;
        }
        return ProceduralBlendLayer.SLIDE_BLOWBACK_PX;
    }

    private static boolean isDrawClip(String clip) {
        return WeaponHandling.DRAW_CLIP.equals(clip);
    }

    private static boolean drawStillPlaying(BedrockKeyframeAnimator animPlayer) {
        if (!isDrawClip(animPlayer.currentState())) return false;
        BedrockKeyframeAnimator.AnimationClip clip = animPlayer.getClip(animPlayer.currentState());
        return clip != null && animPlayer.currentTimeSec() < clip.animationLength() - 0.02f;
    }

    /**
     * 疊加掛載配件模型。magazineGroup＝true 只畫彈匣類（在 magazine 骨骼座標系呼叫），false 畫其餘部位（gun_body）。
     * magazine 骨骼靜止時與 gun_body 原點重合，所以同一個掛載模型兩邊位置一致。
     */
    private static void submitMountedAttachmentOverlays(
            ItemStack gunStack, String weaponId, LocalPlayer player, PoseStack pose, SubmitNodeCollector collector,
            int light, WeaponTransformHelper.FirstPersonDisplayTransform disp, boolean magazineGroup) {
        List<String> models = new ArrayList<>(4);
        for (AttachmentSlot slot : AttachmentSlot.values()) {
            if (AttachmentModelIndex.followsMagazineBone(slot) != magazineGroup) continue;
            String aid = GunDataHelper.getAttachment(gunStack, slot);
            String model = AttachmentModelIndex.mountedModel(weaponId, aid);
            // 高倍鏡開鏡到位：整支倍鏡換成只剩目鏡薄框＋分劃的開鏡變體（不畫長鏡筒隧道，框外直接是外景）
            if (model != null && slot == AttachmentSlot.SCOPE && com.provinggrounds.gun.AdsOpticTier.hasAdsRim(weaponId, aid)
                && com.provinggrounds.gun.AdsOpticTier.rimActive(ClientGunHudAndAds.adsProgress())) {
                model = com.provinggrounds.gun.AdsOpticTier.rimModel(model);
            }
            if (model != null) models.add(model);
        }
        if (models.isEmpty()) return;
        pose.pushPose();
        // 抵消 firstperson_righthand display.translation，使掛載配件模型與 gun_body 原點 1:1 吻合
        // 左右手一律用右手情境：原版會把左手的 display 位移 X 反向，左右混用會讓配件橫向偏移
        pose.translate(-disp.transX(), -disp.transY(), -disp.transZ());
        ItemDisplayContext ctx = ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        for (String model : models) {
            PgClientCompat.submitLivingItem(resolvePureModelStack(model), ctx, player, pose, collector, light);
        }
        pose.popPose();
    }
}
