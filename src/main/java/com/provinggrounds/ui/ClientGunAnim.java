package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.client.ClientGunEffectsRenderer;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.registry.PgSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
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

    /** 強制黃金規範：第一人稱手臂 100% 鎖定 Minecraft 原版 PlayerModel 等比縮放 1.0，禁止任何寬度壓細或長度拉長。 */
    public static final float ARM_MODEL_SCALE = 1.0f;

    /** PlayerModel 手臂由肩膀 (y=0) 向下延伸至 +10/16；設為 +10.0/16 讓拳頭最底端切齊接觸握把下緣，絕不讓多餘臂體凸出擋住槍身與滑套。 */
    private static final float PALM_Y_OFFSET = 10.0f / 16.0f;

    private static final Map<String, ItemStack> MODEL_STACK_CACHE = new ConcurrentHashMap<>();

    private static int lastSlot = -1;
    private static boolean wasHoldingGun;
    private static long drawStartMs;
    private static long drawDurationMs = 360L;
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

    // 配件換姿平滑插值狀態
    private static float smoothOffX, smoothOffY, smoothOffZ;
    private static float smoothRotX, smoothRotY, smoothRotZ;
    private static boolean offAnchorInitialized;

    // 戰術 8 字步行與胸前衝刺狀態
    private static float moveSpeedSmooth;
    private static float sprintSmooth;
    private static float movePhase;

    private ClientGunAnim() {}

    /** 即時取得目前主手方向係數（右手 +1.0f，左手 -1.0f），確保選項切換當幀即時生效。 */
    public static float mainHandSide(@Nullable Player player) {
        HumanoidArm arm = player != null && player == Minecraft.getInstance().player
            ? Minecraft.getInstance().options.mainHand().get()
            : (player != null ? player.getMainArm() : HumanoidArm.RIGHT);
        return arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
    }

    public static void tick(LocalPlayer player) {
        if (player == null) {
            lastSlot = -1;
            wasHoldingGun = false;
            cantedSmooth = 0.0f;
            offAnchorInitialized = false;
            WeaponTransformHelper.clearFirstPersonCache();
            return;
        }
        int slot = player.getInventory().getSelectedSlot();
        ItemStack held = player.getMainHandItem();
        boolean holdsGun = GunDataHelper.isNativeGun(held);
        if (holdsGun && (slot != lastSlot || !wasHoldingGun)) {
            drawStartMs = System.currentTimeMillis();
            offAnchorInitialized = false;
            WeaponDefinition def = GunDataHelper.resolveWeapon(held);
            int dTicks = def != null ? def.animationProfile().drawTicks() : 8;
            drawDurationMs = Mth.clamp(dTicks * 45L, 320L, 420L);
            player.playSound(PgSounds.WEAPON_ADS_IN.get(), 0.28f, 1.18f);
            ClientGunInput.triggerCameraMicroShake(-0.35f, 0.22f * mainHandSide(player), 0.78f * mainHandSide(player));
        } else if (!holdsGun) {
            WeaponTransformHelper.clearFirstPersonCache();
        }
        lastSlot = slot;
        wasHoldingGun = holdsGun;
    }

    public static float cantedFactor() {
        return cantedSmooth;
    }

    public static void onRenderMainHand(RenderHandEvent event, LocalPlayer player) {
        ItemStack stack = event.getItemStack();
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
            reloadP = Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f);
            emptyReload = GunDataHelper.isEmptyReload(stack);
            if (reloadP < lastReloadProgress - 0.2f) {
                reloadMagEjectDone = false;
                reloadMagSeatJoltDone = false;
                reloadSlideReleaseJoltDone = false;
            }
            lastReloadProgress = reloadP;
            if (!reloadMagEjectDone && reloadP >= 0.10f) {
                reloadMagEjectDone = true;
                ClientGunEffectsRenderer.onLocalMagEject(player, def, sockets.magWellPos());
            }
            if (!reloadMagSeatJoltDone && reloadP >= 0.64f) {
                reloadMagSeatJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(-0.55f, 0.16f * side, 0.70f * side);
                player.playSound(PgSounds.WEAPON_RELOAD_COMPLETE.get(), 0.50f, 1.14f);
            }
            if (emptyReload && !reloadSlideReleaseJoltDone && reloadP >= 0.80f) {
                reloadSlideReleaseJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(0.52f, -0.18f * side, -0.78f * side);
                player.playSound(PgSounds.WEAPON_PRESS_CHECK.get(), 0.45f, 1.18f);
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
            cycleP = Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f);
        }

        long nowMs = System.currentTimeMillis();
        long drawElapsed = Math.max(0L, nowMs - drawStartMs);
        float drawP = drawElapsed < drawDurationMs ? Mth.clamp(drawElapsed / (float) drawDurationMs, 0.0f, 1.0f) : 1.0f;
        long lastShotAt = PgWeaponRuntime.clientLastShootTimeMs();
        if (lastShotAt != lastShotMsTracked && lastShotAt > 0L) {
            lastShotMsTracked = lastShotAt;
            currentShotRollDeg = (SHOT_RNG.nextFloat() * 2.0f - 1.0f) * 1.2f;
        }
        long sinceShot = Math.max(0L, nowMs - lastShotAt);
        float adsAtten = 1.0f - Mth.clamp(ads * 1.6f, 0.0f, 1.0f);
        float shotAtten = sinceShot < 180L ? Mth.clamp(sinceShot / 180.0f, 0.15f, 1.0f) : 1.0f;
        float drawBlend = adsAtten * shotAtten;

        float rawHorizSpeed = player.onGround()
            ? Mth.clamp((float) player.getDeltaMovement().horizontalDistance() * 5.2f, 0.0f, 1.25f)
            : 0.0f;
        moveSpeedSmooth += (float) ((rawHorizSpeed - moveSpeedSmooth) * Math.min(1.0, dt * 10.0));
        boolean wantSprint = player.isSprinting() && !reloading && !cycling && ads < 0.12f && !wantCant && sinceShot >= 180L;
        sprintSmooth += (float) (((wantSprint ? 1.0f : 0.0f) - sprintSmooth) * Math.min(1.0, dt * 12.0));
        movePhase = (movePhase + (float) (dt * (4.6f + moveSpeedSmooth * 6.8f))) % (Mth.TWO_PI * 16.0f);

        WeaponDefinition.Vec3f adsEyeOffset = sockets.adsEyeOffset();
        if ("red_dot".equals(GunDataHelper.getAttachment(stack, AttachmentSlot.SCOPE))) {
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
            movePhase, moveSpeedSmooth, sprintSmooth, currentShotRollDeg
        );

        // 取消原版 RenderHandEvent 並停用 vanillaEquip 分離補償：從切槍第 0 幀起，槍身與雙手就掛載於完全同一條 Gun-Root 父節點矩陣一起抬起甩槍
        event.setCanceled(true);

        WeaponTransformHelper.TransformSink poseSink = poseSink(pose);
        WeaponTransformHelper.applyAnimationTo(poseSink, disp, motion);
        Matrix4f camGunRoot = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, motion);
        WeaponTransformHelper.recordFirstPersonGunRoot(weaponId, camGunRoot);
        Matrix4f invCamGunRoot = new Matrix4f(camGunRoot).invert();

        Identifier skinTex = event.getPlayerState() != null && event.getPlayerState().avatarRenderState != null
            ? event.getPlayerState().avatarRenderState.skin.body().texturePath()
            : player.getSkin().body().texturePath();

        int handLight = resolveEyeAirPackedLight(player, event.getPackedLight());

        // 1. 先於統一父節點繪製槍身本體（與雙手同步跟隨切槍／甩槍／後座／換彈矩陣，第 0 幀手槍合一）
        pose.pushPose();
        pose.translate(side * WeaponTransformHelper.ARM_ANCHOR_X, WeaponTransformHelper.ARM_ANCHOR_Y, WeaponTransformHelper.ARM_ANCHOR_Z);
        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, pose, event.getSubmitNodeCollector(), handLight);
        pose.popPose();

        // 2. TACZ 不對稱雙手握姿（右手主握槍把正下方 ＋ 左手從左下以 ~38° 內轉前探包覆護弓與右指）：
        //    於 hudFov=70° 下維持原版 1.0 手臂等比尺寸，將手臂沉入底緣外僅露出不對稱前探雙拳。
        float mainShX = Mth.lerp(ads, side * 0.34f, side * 0.14f);
        float mainShY = Mth.lerp(ads, -0.78f, -0.92f);
        float mainShZ = Mth.lerp(ads, 0.14f, 0.06f);
        float offShX = Mth.lerp(ads, -side * 0.68f, -side * 1.02f);
        float offShY = Mth.lerp(ads, -0.94f, -1.06f);
        float offShZ = Mth.lerp(ads, 0.06f, -0.14f);
        Vector3f mainShoulderLocal = new Vector3f(mainShX, mainShY, mainShZ).mulPosition(invCamGunRoot);
        Vector3f offShoulderLocal = new Vector3f(offShX, offShY, offShZ).mulPosition(invCamGunRoot);
        Vector3f offPouchLocal = new Vector3f(-side * 0.38f, -0.82f, -0.78f).mulPosition(invCamGunRoot);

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
            renderSupportGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), handLight, side, effectiveOffAnchor, ads, offShoulderLocal);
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

    private static void renderMainGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                          SubmitNodeCollector collector, int light, float side, float ads,
                                          WeaponDefinition.HandGripAnchor gripAnchor, Vector3f shoulderOrigin) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm mainArm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        WeaponDefinition.Vec3f p = gripAnchor.pos();
        // 右手（主握槍手）：對準 grip_core 下半部（local Y ≈ -0.13..-0.26）右後側主握，拳頂低於滑套下緣（+0.0317）約 0.16m，絕不夾住滑套
        Vector3f palmTarget = new Vector3f(
            p.x() * side + side * Mth.lerp(ads, 0.032f, 0.042f),
            p.y() - Mth.lerp(ads, 0.080f, 0.395f),
            p.z() + 0.025f
        );
        drawGunSpaceArm(player, skinTex, renderer, mainArm, gunOriginPose, collector, light,
            palmTarget, gripAnchor.rotDeg(), shoulderOrigin, side);
    }

    private static void renderSupportGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                             SubmitNodeCollector collector, int light, float side,
                                             WeaponDefinition.HandGripAnchor holdAnchor, float ads, Vector3f shoulderOrigin) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        WeaponDefinition.Vec3f p = holdAnchor.pos();
        // 左手（輔助托護手）：較右手更靠前（-0.045 Z 對齊 guard_bottom 與下握把前緣），自左下以 ~38° 內轉斜向托護
        Vector3f palmTarget = new Vector3f(
            p.x() * side - side * Mth.lerp(ads, 0.055f, 0.065f),
            p.y() - Mth.lerp(ads, 0.135f, 0.495f),
            p.z() - 0.045f
        );
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, new WeaponDefinition.Vec3f(holdAnchor.rotDeg().x(), 26.0f, 14.0f), shoulderOrigin, offSide);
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
        float restX = hp.x() * side - side * Mth.lerp(ads, 0.055f, 0.065f);
        float restY = hp.y() - Mth.lerp(ads, 0.135f, 0.495f);
        float restZ = hp.z() - 0.045f;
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

        float restX = hp.x() * mainSide - mainSide * 0.055f;
        float restY = hp.y() - 0.135f;
        float restZ = hp.z() - 0.045f;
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
        // 僅繞前臂骨軸（Y 軸）微幅轉腕，維持原版 1.0 等比尺寸（自動相容 Classic 4px / Slim 3px）
        float axialTwist = rotDeg.y() * 0.35f + rotDeg.z() * 0.35f;
        if (Math.abs(axialTwist) > 0.01f) ps.rotate(Axis.YP.rotationDegrees(armSide * axialTwist));
        ps.translate(-centerX, -PALM_Y_OFFSET, 0.0f);

        ModelPart armPart = right ? model.rightArm : model.leftArm;
        ModelPart sleevePart = right ? model.rightSleeve : model.leftSleeve;
        boolean showSleeve = player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        drawArmWithOptionalSleeve(armPart, sleevePart, showSleeve, ps, collector, skinTex, light);
        ps.popPose();
    }

    /** 供近戰武器系統（ClientMeleeAnim）於共同父節點座標系繪製 1.0 原版比例主手臂，拳心直接鎖定刀柄中段。 */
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

    private static WeaponTransformHelper.TransformSink poseSink(PoseStack pose) {
        return new WeaponTransformHelper.TransformSink() {
            @Override public void translate(float x, float y, float z) { pose.translate(x, y, z); }
            @Override public void rotateX(float deg) { pose.rotate(Axis.XP.rotationDegrees(deg)); }
            @Override public void rotateY(float deg) { pose.rotate(Axis.YP.rotationDegrees(deg)); }
            @Override public void rotateZ(float deg) { pose.rotate(Axis.ZP.rotationDegrees(deg)); }
        };
    }

    private static void drawArmWithOptionalSleeve(ModelPart armPart, ModelPart sleevePart, boolean showSleeve,
                                                  PoseStack ps, SubmitNodeCollector collector, Identifier skin, int light) {
        PartPose savedArm = armPart.storePose();
        boolean savedArmVis = armPart.visible;
        PartPose savedSleeve = sleevePart.storePose();
        boolean savedSleeveVis = sleevePart.visible;

        armPart.loadPose(PartPose.ZERO);
        armPart.visible = true;
        sleevePart.loadPose(PartPose.ZERO);
        sleevePart.visible = showSleeve;

        collector.submitModelPart(armPart, ps, RenderTypes.entityTranslucent(skin), light, OverlayTexture.NO_OVERLAY, null);

        armPart.loadPose(savedArm);
        armPart.visible = savedArmVis;
        sleevePart.loadPose(savedSleeve);
        sleevePart.visible = savedSleeveVis;
    }
}
