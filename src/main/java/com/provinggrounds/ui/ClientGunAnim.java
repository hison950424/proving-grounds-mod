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
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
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

    /** PlayerModel 手臂由肩膀 (y=0) 向下延伸至 +10/16；將拳頭指關節基準定在 +9.2/16，避免指尖突出超過掌心刺穿滑套。 */
    private static final float PALM_Y_OFFSET = 9.2f / 16.0f;

    private static final Map<String, ItemStack> MODEL_STACK_CACHE = new ConcurrentHashMap<>();

    private static int lastSlot = -1;
    private static boolean wasHoldingGun;
    private static long drawStartMs;
    private static long drawDurationMs = 360L;
    private static float cantedSmooth;
    private static long lastFrameNs;

    // 換彈張力震動一次性觸發追蹤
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
                reloadMagSeatJoltDone = false;
                reloadSlideReleaseJoltDone = false;
            }
            lastReloadProgress = reloadP;
            if (!reloadMagSeatJoltDone && reloadP >= (emptyReload ? 0.58f : 0.64f)) {
                reloadMagSeatJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(-0.46f, 0.16f * side, 0.68f * side);
            }
            if (emptyReload && !reloadSlideReleaseJoltDone && reloadP >= 0.83f) {
                reloadSlideReleaseJoltDone = true;
                ClientGunInput.triggerCameraMicroShake(0.60f, -0.22f * side, -0.90f * side);
            }
        } else {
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
        long sinceShot = Math.max(0L, nowMs - PgWeaponRuntime.clientLastShootTimeMs());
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
            adsEyeOffset = new WeaponDefinition.Vec3f(adsEyeOffset.x(), adsEyeOffset.y() - 0.018f, adsEyeOffset.z() + 0.010f);
        }

        WeaponTransformHelper.FirstPersonMotionState motion = new WeaponTransformHelper.FirstPersonMotionState(
            side,
            reloading, reloadP, emptyReload,
            cycling, cycleP, anim.requiresBoltCycle(),
            drawP, drawBlend,
            cantedSmooth, sockets.cantedAngleDeg(),
            ads, adsEyeOffset,
            sinceShot / 1000.0f, anim.recoilDamping(), anim.slideBackZ(),
            movePhase, moveSpeedSmooth, sprintSmooth
        );

        // 與槍械模型共用同一條變換鏈（開鏡時抑制額外切槍起伏以保持準心穩定）
        float vanillaEquip = event.getEquipProgress() * (1.0f - Mth.clamp(ads * 2.5f, 0.0f, 1.0f));
        if (vanillaEquip > 0.001f) {
            pose.translate(0.0f, vanillaEquip * 0.6f, 0.0f);
        }
        WeaponTransformHelper.TransformSink poseSink = poseSink(pose);
        WeaponTransformHelper.applyAnimationTo(poseSink, disp, motion);
        Matrix4f camGunRoot = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, motion);
        WeaponTransformHelper.recordFirstPersonGunRoot(weaponId, camGunRoot);

        Identifier skinTex = event.getPlayerState() != null && event.getPlayerState().avatarRenderState != null
            ? event.getPlayerState().avatarRenderState.skin.body().texturePath()
            : player.getSkin().body().texturePath();

        pose.pushPose();
        WeaponTransformHelper.applyGunRootTo(poseSink, side, disp);
        if (reloading) {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
            renderReloadSupportAndMag(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, reloadP, emptyReload, sockets, effectiveOffAnchor);
        } else if (cycling) {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
            renderCycleSupportHand(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, cycleP, sockets, effectiveOffAnchor);
        } else {
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
            renderSupportGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, effectiveOffAnchor, ads);
            ClientGunEffectsRenderer.renderFirstPersonMuzzleFlashInHandPose(
                pose, event.getSubmitNodeCollector(), event.getPackedLight(), sockets.muzzlePos());
        }
        pose.popPose();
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
                                          SubmitNodeCollector collector, int light, float side, WeaponDefinition.HandGripAnchor gripAnchor) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm mainArm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        WeaponDefinition.Vec3f p = gripAnchor.pos();
        Vector3f palmTarget = new Vector3f(p.x() * side, p.y(), p.z());
        Vector3f shoulderOrigin = new Vector3f(side * 0.42f, -0.64f, 0.46f);
        drawGunSpaceArm(player, skinTex, renderer, mainArm, gunOriginPose, collector, light,
            palmTarget, gripAnchor.rotDeg(), shoulderOrigin, side, 0.43f, 1.18f);
    }

    private static void renderSupportGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                             SubmitNodeCollector collector, int light, float side,
                                             WeaponDefinition.HandGripAnchor holdAnchor, float ads) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        WeaponDefinition.Vec3f p = holdAnchor.pos();
        Vector3f palmTarget = new Vector3f(p.x() * side - side * (0.008f * ads), p.y(), p.z());
        Vector3f shoulderOrigin = new Vector3f(offSide * 0.58f, -0.66f, 0.44f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, holdAnchor.rotDeg(), shoulderOrigin, offSide, 0.42f, 1.22f);
    }

    private static void renderCycleSupportHand(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                               SubmitNodeCollector collector, int light, float side, float p,
                                               WeaponDefinition.WeaponSockets sockets,
                                               WeaponDefinition.HandGripAnchor holdAnchor) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        WeaponDefinition.Vec3f hp = holdAnchor.pos();
        WeaponDefinition.Vec3f sg = sockets.slideGripPos();
        float x, y, z;
        if (p < 0.26f) {
            float u = WeaponTransformHelper.snappyStep(p / 0.26f);
            x = Mth.lerp(u, hp.x() * side, sg.x() * side);
            y = Mth.lerp(u, hp.y(), sg.y());
            z = Mth.lerp(u, hp.z(), sg.z());
        } else if (p < 0.34f) {
            // 捏握停頓施力（40~60ms Hold）
            x = sg.x() * side;
            y = sg.y();
            z = sg.z();
        } else if (p < 0.62f) {
            float pull = WeaponTransformHelper.bell(p, 0.49f, 0.14f) * 0.115f;
            x = sg.x() * side;
            y = sg.y() - pull * 0.08f;
            z = sg.z() + pull;
        } else {
            float u = WeaponTransformHelper.smooth((p - 0.62f) / 0.38f);
            x = Mth.lerp(u, sg.x() * side, hp.x() * side);
            y = Mth.lerp(u, sg.y(), hp.y());
            z = Mth.lerp(u, sg.z(), hp.z());
        }
        Vector3f palmTarget = new Vector3f(x, y, z);
        Vector3f shoulderOrigin = new Vector3f(offSide * 0.58f, -0.66f, 0.44f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, holdAnchor.rotDeg(), shoulderOrigin, offSide, 0.42f, 1.22f);
    }

    private static void renderReloadSupportAndMag(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                                  SubmitNodeCollector collector, int light, float mainSide, float p,
                                                  boolean empty, WeaponDefinition.WeaponSockets sockets,
                                                  WeaponDefinition.HandGripAnchor holdAnchor) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = mainSide >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -mainSide;

        WeaponDefinition.Vec3f mw = sockets.magWellPos();
        WeaponDefinition.Vec3f sg = sockets.slideGripPos();
        WeaponDefinition.Vec3f hp = holdAnchor.pos();

        float mwX = mw.x() * mainSide;
        float mwY = mw.y();
        float mwZ = mw.z();
        float alignY = mwY - 0.068f;
        float alignZ = mwZ + 0.018f;
        float pouchX = offSide * 0.25f;
        float pouchY = -0.50f;
        float pouchZ = 0.26f;

        float x, y, z;
        boolean showMag = false;
        boolean useEmptyMagModel = false;
        if (!empty) {
            if (p < 0.09f) {
                float u = WeaponTransformHelper.snappyStep(p / 0.09f);
                x = Mth.lerp(u, hp.x() * mainSide, mwX);
                y = Mth.lerp(u, hp.y(), mwY);
                z = Mth.lerp(u, hp.z(), mwZ);
            } else if (p < 0.14f) {
                // 彈匣釋放接觸停頓（~50ms Hold）
                x = mwX; y = mwY; z = mwZ;
            } else if (p < 0.38f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.14f) / 0.24f);
                x = Mth.lerp(u, mwX, pouchX);
                y = Mth.lerp(u, mwY, pouchY);
                z = Mth.lerp(u, mwZ, pouchZ);
                showMag = u < 0.85f;
            } else if (p < 0.56f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.38f) / 0.18f);
                x = Mth.lerp(u, pouchX, mwX);
                y = Mth.lerp(u, pouchY, alignY);
                z = Mth.lerp(u, pouchZ, alignZ);
                showMag = true;
            } else if (p < 0.62f) {
                // 彈匣井入口對位停頓（~60ms Align Hold）
                x = mwX; y = alignY; z = alignZ;
                showMag = true;
            } else if (p < 0.67f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.62f) / 0.05f);
                x = mwX;
                y = Mth.lerp(u, alignY, mwY);
                z = Mth.lerp(u, alignZ, mwZ);
                showMag = u < 0.72f;
            } else if (p < 0.73f) {
                // 卡榫咬合確認停頓（~50ms Seat Hold）
                x = mwX; y = mwY; z = mwZ;
            } else {
                float u = WeaponTransformHelper.smooth((p - 0.73f) / 0.27f);
                x = Mth.lerp(u, mwX, hp.x() * mainSide);
                y = Mth.lerp(u, mwY, hp.y());
                z = Mth.lerp(u, mwZ, hp.z());
            }
        } else {
            if (p < 0.09f) {
                float u = WeaponTransformHelper.snappyStep(p / 0.09f);
                x = Mth.lerp(u, hp.x() * mainSide, mwX);
                y = Mth.lerp(u, hp.y(), mwY);
                z = Mth.lerp(u, hp.z(), mwZ);
                useEmptyMagModel = true;
            } else if (p < 0.14f) {
                // 退匣接觸停頓（~50ms Hold）
                x = mwX; y = mwY; z = mwZ;
                useEmptyMagModel = true;
            } else if (p < 0.28f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.14f) / 0.14f);
                x = Mth.lerp(u, mwX, pouchX);
                y = Mth.lerp(u, mwY, pouchY);
                z = Mth.lerp(u, mwZ, pouchZ);
                showMag = u < 0.85f;
                useEmptyMagModel = true;
            } else if (p < 0.48f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.28f) / 0.20f);
                x = Mth.lerp(u, pouchX, mwX);
                y = Mth.lerp(u, pouchY, alignY);
                z = Mth.lerp(u, pouchZ, alignZ);
                showMag = true;
            } else if (p < 0.54f) {
                // 彈匣井入口對位停頓（~60ms Align Hold）
                x = mwX; y = alignY; z = alignZ;
                showMag = true;
            } else if (p < 0.59f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.54f) / 0.05f);
                x = mwX;
                y = Mth.lerp(u, alignY, mwY);
                z = Mth.lerp(u, alignZ, mwZ);
                showMag = u < 0.72f;
            } else if (p < 0.64f) {
                // 卡榫鎖定停頓（~50ms Seat Hold）
                x = mwX; y = mwY; z = mwZ;
            } else if (p < 0.72f) {
                float u = WeaponTransformHelper.snappyStep((p - 0.64f) / 0.08f);
                x = Mth.lerp(u, mwX, sg.x() * mainSide);
                y = Mth.lerp(u, mwY, sg.y());
                z = Mth.lerp(u, mwZ, sg.z());
            } else if (p < 0.76f) {
                // 滑套鋸齒捏緊停頓（~45ms Pinch Hold）
                x = sg.x() * mainSide; y = sg.y(); z = sg.z();
            } else if (p < 0.85f) {
                float pull = WeaponTransformHelper.bell(p, 0.805f, 0.045f) * 0.115f;
                x = sg.x() * mainSide;
                y = sg.y() - pull * 0.10f;
                z = sg.z() + pull;
            } else {
                float u = WeaponTransformHelper.smooth((p - 0.85f) / 0.15f);
                x = Mth.lerp(u, sg.x() * mainSide, hp.x() * mainSide);
                y = Mth.lerp(u, sg.y(), hp.y());
                z = Mth.lerp(u, sg.z(), hp.z());
            }
        }

        Vector3f palm = new Vector3f(x, y, z);
        Vector3f shoulder = new Vector3f(offSide * 0.58f, -0.66f, 0.44f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palm, new WeaponDefinition.Vec3f(0.0f, 0.0f, 12.0f), shoulder, offSide, 0.42f, 1.22f);

        if (showMag) {
            String modelId = useEmptyMagModel ? sockets.emptyMagItemId() : sockets.magItemId();
            if (modelId == null || modelId.isBlank()) {
                modelId = useEmptyMagModel ? "glock_17_mag_empty" : "glock_17_mag";
            }
            ItemStack magStack = resolvePureModelStack(modelId);
            gunOriginPose.pushPose();
            gunOriginPose.translate(palm.x, palm.y + 0.045f, palm.z - 0.02f);
            gunOriginPose.rotate(Axis.XP.rotationDegrees(-22.5f));
            gunOriginPose.scale(0.55f, 0.55f, 0.55f);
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
                                        Vector3f palmPos, WeaponDefinition.Vec3f rotDeg, Vector3f shoulder, float armSide,
                                        float widthScale, float lengthScale) {
        PlayerModel model = renderer.getModel();
        Vector3f axis = new Vector3f(palmPos).sub(shoulder);
        if (axis.lengthSquared() < 1e-5f) axis.set(0.0f, 0.0f, -1.0f);
        else axis.normalize();

        Vector3f up = new Vector3f(armSide * 0.45f, 0.88f, 0.14f);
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
        if (Math.abs(rotDeg.y()) > 0.01f) ps.rotate(Axis.YP.rotationDegrees(armSide * rotDeg.y()));
        if (Math.abs(rotDeg.x()) > 0.01f) ps.rotate(Axis.XP.rotationDegrees(rotDeg.x()));
        if (Math.abs(rotDeg.z()) > 0.01f) ps.rotate(Axis.ZP.rotationDegrees(armSide * rotDeg.z()));
        ps.scale(widthScale, lengthScale, widthScale);
        ps.translate(-centerX, -PALM_Y_OFFSET, 0.0f);

        ModelPart armPart = right ? model.rightArm : model.leftArm;
        ModelPart sleevePart = right ? model.rightSleeve : model.leftSleeve;
        boolean showSleeve = player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        drawArmWithOptionalSleeve(armPart, sleevePart, showSleeve, ps, collector, skinTex, light);
        ps.popPose();
    }

    /** 供近戰武器系統（ClientMeleeAnim）共用同一套 MC 26.3 玩家皮膚手臂＋袖口渲染管線，避免重複實作。 */
    static void renderMeleeGripArm(LocalPlayer player, PoseStack ps, SubmitNodeCollector collector, int light,
                                   float side, Vector3f palmLocal, WeaponDefinition.Vec3f wristRotDeg) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        Identifier skinTex = player.getSkin().body().texturePath();
        HumanoidArm arm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        Vector3f shoulder = new Vector3f(side * 0.42f, -0.64f, 0.46f);
        drawGunSpaceArm(player, skinTex, renderer, arm, ps, collector, light,
            palmLocal, wristRotDeg, shoulder, side, 0.43f, 1.18f);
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
