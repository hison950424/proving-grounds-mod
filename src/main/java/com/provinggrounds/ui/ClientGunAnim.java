package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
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
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ClientGunAnim.java
 * 目的: 計畫書 v0.52.2 通用手掌中心握持基準點（Hand Grip Anchors）、前握把配件動態換姿覆寫、
 *   物理阻尼動畫曲線、下蹲 28° 戰術側傾與左右手即時鏡像引擎。
 *   1. 手掌拳心基準補償（PALM_Y_OFFSET = 8.5/16）：先從手臂肩膀樞紐 (0,0,0) 平移補償至拳頭掌心位置，
 *      再施加手腕三軸旋轉 rotDeg 與對齊目標握把 pos，確保雙手緊貼握把與護木絕不懸空。
 *   2. 前握把動態換姿（Attachment Grip Override）：裝卸垂直握把／斜角握把時平滑插值過渡至對應拳心與手腕角度。
 */
public final class ClientGunAnim {

    /** MC 26.3 FirstPersonHandsAndItemsRenderer 物品中心相對於相機空間的精準座標（display scale 0.75）。 */
    private static final float GUN_ORIGIN_X = 0.435f;
    private static final float GUN_ORIGIN_Y = -0.345f;
    private static final float GUN_ORIGIN_Z = -0.876f;

    /** PlayerModel 手臂模型方塊從肩膀樞紐 (y=0) 向下延伸至指尖 (+10/16)，拳心中心位於 +8.5/16。 */
    private static final float PALM_Y_OFFSET = 8.5f / 16.0f;

    private static final Map<String, ItemStack> MODEL_STACK_CACHE = new ConcurrentHashMap<>();

    private static int lastSlot = -1;
    private static boolean wasHoldingGun;
    private static long drawStartMs;
    private static long drawDurationMs = 400L;
    private static float cantedSmooth;
    private static long lastFrameNs;

    // 配件換姿平滑插值狀態（支援手動態切換握把姿勢不瞬移）
    private static float smoothOffX, smoothOffY, smoothOffZ;
    private static float smoothRotX, smoothRotY, smoothRotZ;
    private static boolean offAnchorInitialized;

    private ClientGunAnim() {}

    /** 即時取得目前主手方向係數（右手 +1.0f，左手 -1.0f），確保選項切換當幀即時生效。 */
    public static float mainHandSide(Player player) {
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
            drawDurationMs = Mth.clamp(dTicks * 50L, 350L, 450L);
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
        WeaponDefinition.WeaponSockets sockets = def != null
            ? def.sockets()
            : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, "glock_17");
        WeaponDefinition.AnimationProfile anim = def != null
            ? def.animationProfile()
            : WeaponDefinition.AnimationProfile.defaultsFor(WeaponCategory.PISTOL);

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

        // 抵銷原版殘餘下壓（開槍扣彈絕不允許重舉抽搐）
        float vanillaEquip = event.getEquipProgress();
        if (vanillaEquip > 0.001f) {
            pose.translate(0.0f, vanillaEquip * 0.6f, 0.0f);
        }

        boolean reloading = GunDataHelper.isReloading(stack);
        boolean cycling = !reloading && GunDataHelper.isCycling(stack);
        float ads = (reloading || cycling) ? 0.0f : PgWeaponRuntime.adsProgress(player);
        boolean wantCant = !reloading && !cycling && ads < 0.15f
            && player.isCrouching() && !ClientProneData.isProne(player.getUUID());
        cantedSmooth += (float) (((wantCant ? 1.0f : 0.0f) - cantedSmooth) * Math.min(1.0, dt * 14.0));

        Identifier skinTex = event.getPlayerState() != null && event.getPlayerState().avatarRenderState != null
            ? event.getPlayerState().avatarRenderState.skin.body().texturePath()
            : player.getSkin().body().texturePath();

        if (reloading) {
            int rem = GunDataHelper.getReloadRemainingTicks(stack);
            int total = Math.max(1, GunDataHelper.getReloadTotalTicks(stack));
            float p = Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f);
            boolean empty = GunDataHelper.isEmptyReload(stack);

            applyGunReloadTransform(pose, side, p, empty);
            pose.pushPose();
            pose.translate(side * GUN_ORIGIN_X, GUN_ORIGIN_Y, GUN_ORIGIN_Z);
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
            renderReloadSupportAndMag(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, p, empty, sockets, effectiveOffAnchor);
            pose.popPose();
            return;
        }

        if (cycling) {
            int rem = GunDataHelper.getCycleRemainingTicks(stack);
            int total = Math.max(1, GunDataHelper.getCycleTotalTicks(stack));
            float p = Mth.clamp((total - rem + event.getPartialTick()) / (float) total, 0.0f, 1.0f);
            boolean isBolt = def != null && def.animationProfile().requiresBoltCycle();

            applyGunCycleTransform(pose, side, p, isBolt);
            pose.pushPose();
            pose.translate(side * GUN_ORIGIN_X, GUN_ORIGIN_Y, GUN_ORIGIN_Z);
            renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
            renderCycleSupportHand(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, p, effectiveOffAnchor);
            pose.popPose();
            return;
        }

        // 1. 阻尼舉槍動畫（Draw，0.35s–0.45s）
        long drawElapsed = Math.max(0L, System.currentTimeMillis() - drawStartMs);
        if (drawElapsed < drawDurationMs) {
            float t = Mth.clamp(drawElapsed / (float) drawDurationMs, 0.0f, 1.0f);
            float spring = 1.0f - (float) (Math.exp(-8.5 * t) * (Math.cos(9.5 * t) + 0.45 * Math.sin(9.5 * t)));
            float inv = Mth.clamp(1.0f - spring, -0.06f, 1.0f);
            pose.translate(side * (0.09f * inv), -0.36f * inv, 0.11f * inv);
            pose.rotate(Axis.XP.rotationDegrees(-44.0f * inv));
            pose.rotate(Axis.ZP.rotationDegrees(side * -20.0f * inv));
            pose.rotate(Axis.YP.rotationDegrees(side * 12.0f * inv));
        }

        // 2. 下蹲戰術側傾（Canted Tactical Stance）
        if (cantedSmooth > 0.005f) {
            pose.translate(side * (-0.09f * cantedSmooth), 0.045f * cantedSmooth, -0.02f * cantedSmooth);
            pose.rotate(Axis.ZP.rotationDegrees(side * sockets.cantedAngleDeg() * cantedSmooth));
        }

        // 3. ADS 開鏡精準對齊
        if (ads > 0.001f) {
            float baseX = -GUN_ORIGIN_X;
            float baseY = 0.050f + sockets.adsEyeOffset().y();
            pose.translate(side * (baseX * ads), baseY * ads, (0.02f + sockets.adsEyeOffset().z()) * ads);
        }

        // 4. 剛性快速後座 + 指數衰減回正曲線
        long sinceShot = Math.max(0L, System.currentTimeMillis() - PgWeaponRuntime.clientLastShootTimeMs());
        float sec = sinceShot / 1000.0f;
        if (sec < 0.24f) {
            float attack = Mth.clamp(sec / 0.020f, 0.0f, 1.0f);
            float decayRate = Math.max(8.0f, anim.recoilDamping() * 0.95f);
            float kick = attack * (float) Math.exp(-decayRate * Math.max(0.0f, sec - 0.020f));
            if (kick > 0.002f) {
                float kScale = ads > 0.4f ? 0.68f : 1.0f;
                pose.translate(side * (-0.006f * kick * kScale), 0.018f * kick * kScale, anim.slideBackZ() * 0.85f * kick * kScale);
                pose.rotate(Axis.XP.rotationDegrees(7.2f * kick * kScale));
                pose.rotate(Axis.ZP.rotationDegrees(side * -2.6f * kick * kScale));
            }
        }

        // 5. 雙手拳心基準握持（推入槍枝物件原點座標系，與開鏡／側傾／慣用手鏡像／後座同步）
        pose.pushPose();
        pose.translate(side * GUN_ORIGIN_X, GUN_ORIGIN_Y, GUN_ORIGIN_Z);
        renderMainGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, sockets.mainHandGrip());
        renderSupportGripArm(player, skinTex, pose, event.getSubmitNodeCollector(), event.getPackedLight(), side, effectiveOffAnchor, ads);
        pose.popPose();
    }

    /** 計算第一人稱或第三人稱武器 Socket 在真實世界座標中的精準點位（同步支援 ADS、28° 下蹲側傾與左右手鏡像）。 */
    public static Vec3 computeWorldSocket(Player player, WeaponDefinition.Vec3f socket, float partialTick, boolean firstPerson) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick).normalize();
        Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        Vec3 up = right.cross(look).normalize();

        float side = mainHandSide(player);
        float ads = firstPerson ? PgWeaponRuntime.adsProgress(player) : 0.0f;
        float cant = firstPerson ? cantedSmooth : 0.0f;

        if (!firstPerson) {
            return eye
                .add(right.scale(side * 0.24 + socket.x() * side))
                .add(up.scale(-0.22 + socket.y()))
                .add(look.scale(0.58 - socket.z()));
        }

        // 依照與 onRenderMainHand 完全等價的 3D 矩陣順序計算本地槍管末端座標：
        // 本地 socket -> 加上 GUN_ORIGIN -> 套用 ADS / Canted 位移與旋轉
        double px = side * GUN_ORIGIN_X + socket.x() * side;
        double py = GUN_ORIGIN_Y + socket.y();
        double pz = GUN_ORIGIN_Z + socket.z(); // socket.z 為負值代表朝前（與相機 -Z 一致）

        if (ads > 0.001f) {
            px += side * (-GUN_ORIGIN_X * ads);
            py += 0.215 * ads;
            pz += 0.02 * ads;
        }
        if (cant > 0.005f) {
            double ang = Math.toRadians(28.0 * side * cant);
            double c = Math.cos(ang);
            double s = Math.sin(ang);
            double rx = px * c - py * s;
            double ry = px * s + py * c;
            px = rx + side * (-0.09 * cant);
            py = ry + 0.045 * cant;
            pz += -0.02 * cant;
        }

        // 相機空間 (right=+X, up=+Y, look=-Z) 轉換為世界座標
        return eye
            .add(right.scale(px))
            .add(up.scale(py))
            .add(look.scale(-pz));
    }

    private static void applyGunReloadTransform(PoseStack pose, float side, float p, boolean empty) {
        float rampIn = smooth(p / 0.16f);
        float rampOut = smooth((1.0f - p) / 0.18f);
        float env = rampIn * rampOut;
        float seatImpulse = bell(p, 0.64f, 0.07f) * 0.030f;
        float slideSnap = empty ? bell(p, 0.84f, 0.055f) * 0.036f : 0.0f;

        pose.translate(side * (-0.095f * env), -0.058f * env + seatImpulse - slideSnap * 0.4f, 0.048f * env + slideSnap);
        pose.rotate(Axis.YP.rotationDegrees(side * (24.0f * env)));
        pose.rotate(Axis.ZP.rotationDegrees(side * (-32.0f * env)));
        pose.rotate(Axis.XP.rotationDegrees(15.0f * env + slideSnap * 145.0f));
    }

    private static void applyGunCycleTransform(PoseStack pose, float side, float p, boolean isBolt) {
        float env = smooth(p / 0.18f) * smooth((1.0f - p) / 0.20f);
        float pullSnap = bell(p, 0.52f, 0.18f) * (isBolt ? 0.042f : 0.032f);
        pose.translate(side * (-0.08f * env), -0.035f * env - pullSnap * 0.3f, 0.055f * env + pullSnap);
        pose.rotate(Axis.YP.rotationDegrees(side * (22.0f * env)));
        pose.rotate(Axis.ZP.rotationDegrees(side * (-28.0f * env)));
        pose.rotate(Axis.XP.rotationDegrees(10.0f * env + pullSnap * 130.0f));
    }

    /** 繪製主手（拳心緊扣聚合物握把 pos，按 rotDeg 微調手腕傾角）。 */
    private static void renderMainGripArm(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                          SubmitNodeCollector collector, int light, float side, WeaponDefinition.HandGripAnchor gripAnchor) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm mainArm = side >= 0 ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        WeaponDefinition.Vec3f p = gripAnchor.pos();
        Vector3f palmTarget = new Vector3f(p.x() * side, p.y(), p.z());
        Vector3f shoulderOrigin = new Vector3f(side * 0.24f, -0.38f, 0.62f);
        drawGunSpaceArm(player, skinTex, renderer, mainArm, gunOriginPose, collector, light,
            palmTarget, gripAnchor.rotDeg(), shoulderOrigin, side, 0.56f, 1.18f);
    }

    /** 繪製支援手（支援武器預設托槍與垂直／斜角前握把配件動態覆寫姿勢）。 */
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
        Vector3f palmTarget = new Vector3f(p.x() * side - side * (0.01f * ads), p.y(), p.z());
        Vector3f shoulderOrigin = new Vector3f(offSide * 0.54f, -0.40f, 0.60f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, holdAnchor.rotDeg(), shoulderOrigin, offSide, 0.54f, 1.24f);
    }

    /** 繪製補拉滑套／拉栓動作的輔助副手（防切槍取消接續動畫）。 */
    private static void renderCycleSupportHand(LocalPlayer player, Identifier skinTex, PoseStack gunOriginPose,
                                               SubmitNodeCollector collector, int light, float side, float p,
                                               WeaponDefinition.HandGripAnchor holdAnchor) {
        if (!player.getOffhandItem().isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        HumanoidArm offArm = side >= 0 ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        float offSide = -side;
        float reach = bell(p, 0.48f, 0.46f);
        float pullBack = bell(p, 0.56f, 0.22f) * 0.14f;
        WeaponDefinition.Vec3f hp = holdAnchor.pos();
        Vector3f palmTarget = new Vector3f(
            Mth.lerp(reach, hp.x() * side, 0.01f * side),
            Mth.lerp(reach, hp.y(), 0.06f),
            Mth.lerp(reach, hp.z(), -0.02f + pullBack)
        );
        Vector3f shoulderOrigin = new Vector3f(offSide * 0.54f, -0.40f, 0.60f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palmTarget, holdAnchor.rotDeg(), shoulderOrigin, offSide, 0.54f, 1.24f);
    }

    /** 繪製換彈過程的輔助副手與純動畫專用 3D 彈匣模型（不佔用任何實體物品註冊）。 */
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

        WeaponDefinition.Vec3f gp = sockets.mainHandGrip().pos();
        WeaponDefinition.Vec3f hp = holdAnchor.pos();

        float x, y, z;
        boolean showMag = false;
        boolean useEmptyMagModel = false;
        if (!empty) {
            if (p < 0.16f) {
                float u = smooth(p / 0.16f);
                x = Mth.lerp(u, hp.x() * mainSide, gp.x() * mainSide);
                y = Mth.lerp(u, hp.y(), -0.21f);
                z = Mth.lerp(u, hp.z(), 0.16f);
            } else if (p < 0.44f) {
                float u = smooth((p - 0.16f) / 0.28f);
                x = Mth.lerp(u, gp.x() * mainSide, offSide * 0.18f);
                y = Mth.lerp(u, -0.21f, -0.46f);
                z = Mth.lerp(u, 0.16f, 0.24f);
                showMag = u < 0.85f;
            } else if (p < 0.78f) {
                float u = smooth((p - 0.44f) / 0.34f);
                x = Mth.lerp(u, offSide * 0.18f, gp.x() * mainSide);
                y = Mth.lerp(u, -0.46f, -0.19f);
                z = Mth.lerp(u, 0.24f, 0.16f);
                showMag = u < 0.82f;
            } else {
                float u = smooth((p - 0.78f) / 0.22f);
                x = Mth.lerp(u, gp.x() * mainSide, hp.x() * mainSide);
                y = Mth.lerp(u, -0.19f, hp.y());
                z = Mth.lerp(u, 0.16f, hp.z());
            }
        } else {
            if (p < 0.32f) {
                float u = smooth(p / 0.32f);
                x = Mth.lerp(u, gp.x() * mainSide, offSide * 0.22f);
                y = Mth.lerp(u, -0.19f, -0.50f);
                z = Mth.lerp(u, 0.16f, 0.26f);
                showMag = u > 0.15f && u < 0.85f;
                useEmptyMagModel = true;
            } else if (p < 0.66f) {
                float u = smooth((p - 0.32f) / 0.34f);
                x = Mth.lerp(u, offSide * 0.22f, gp.x() * mainSide);
                y = Mth.lerp(u, -0.50f, -0.19f);
                z = Mth.lerp(u, 0.26f, 0.16f);
                showMag = u < 0.88f;
            } else if (p < 0.88f) {
                float u = smooth((p - 0.66f) / 0.22f);
                x = Mth.lerp(u, gp.x() * mainSide, 0.01f * mainSide);
                y = Mth.lerp(u, -0.19f, 0.06f);
                z = Mth.lerp(u, 0.16f, -0.02f + bell(p, 0.82f, 0.06f) * 0.12f);
            } else {
                float u = smooth((p - 0.88f) / 0.12f);
                x = Mth.lerp(u, 0.01f * mainSide, hp.x() * mainSide);
                y = Mth.lerp(u, 0.06f, hp.y());
                z = Mth.lerp(u, -0.02f, hp.z());
            }
        }

        Vector3f palm = new Vector3f(x, y, z);
        Vector3f shoulder = new Vector3f(offSide * 0.54f, -0.40f, 0.60f);
        drawGunSpaceArm(player, skinTex, renderer, offArm, gunOriginPose, collector, light,
            palm, new WeaponDefinition.Vec3f(0.0f, 0.0f, 12.0f), shoulder, offSide, 0.54f, 1.24f);

        if (showMag) {
            String modelId = useEmptyMagModel ? sockets.emptyMagItemId() : sockets.magItemId();
            if (modelId == null || modelId.isBlank()) {
                modelId = useEmptyMagModel ? "glock_17_mag_empty" : "glock_17_mag";
            }
            ItemStack magStack = resolvePureModelStack(modelId);
            gunOriginPose.pushPose();
            gunOriginPose.translate(palm.x, palm.y + 0.05f, palm.z - 0.02f);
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

        Vector3f up = new Vector3f(armSide * 0.28f, 1.0f, 0.16f);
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
        // 手腕三軸局部旋轉角（支援各類前握把配件如垂直握把直立環握與斜角握把 45° 斜握）
        if (Math.abs(rotDeg.y()) > 0.01f) ps.rotate(Axis.YP.rotationDegrees(armSide * rotDeg.y()));
        if (Math.abs(rotDeg.x()) > 0.01f) ps.rotate(Axis.XP.rotationDegrees(rotDeg.x()));
        if (Math.abs(rotDeg.z()) > 0.01f) ps.rotate(Axis.ZP.rotationDegrees(armSide * rotDeg.z()));
        ps.scale(widthScale, lengthScale, widthScale);
        // 補償手臂模型從肩膀樞紐到拳頭掌心的位移 (centerX, +8.5/16, 0)
        ps.translate(-centerX, -PALM_Y_OFFSET, 0.0f);

        ModelPart armPart = right ? model.rightArm : model.leftArm;
        ModelPart sleevePart = right ? model.rightSleeve : model.leftSleeve;
        boolean showSleeve = player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        drawArmWithOptionalSleeve(armPart, sleevePart, showSleeve, ps, collector, skinTex, light);
        ps.popPose();
    }

    /** 依 MC 26.3 AvatarRenderer 方式繪製單手及其外袖層，確保不殘留模型姿勢污染第三人稱渲染。 */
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

    private static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    private static float bell(float x, float center, float radius) {
        float d = Math.abs(x - center) / Math.max(0.001f, radius);
        if (d >= 1.0f) return 0.0f;
        return 0.5f * (1.0f + Mth.cos(d * (float) Math.PI));
    }
}
