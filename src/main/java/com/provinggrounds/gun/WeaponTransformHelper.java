package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: WeaponTransformHelper.java
 * 目的: 通用武器模板統一座標變換鏈（Single Source of Truth）：
 *   1. 由 models/item/<weapon_id>.json 讀取 display.firstperson_righthand 的 translation / rotation / scale。
 *   2. 提供 Blockbench 0..16 網格座標 <-> 槍械局部公尺座標 (bbToGunSpace) 統一換算。
 *   3. 強制讓第一人稱雙手 (ClientGunAnim)、3D 槍口火光、拋殼起點與曳光起點 (ClientGunEffectsRenderer)
 *      走過完全同一套「動畫姿態 -> applyItemArmTransform -> ItemTransform -> 局部掛點」矩陣鏈，
 *      並於世界空間切換時進行 HUD FOV (70°) <-> World FOV 透視等比校正。
 */
public final class WeaponTransformHelper {

    /** Minecraft FirstPersonHandsAndItemsRenderer.applyItemArmTransform 基準平移。 */
    public static final float ARM_ANCHOR_X = 0.56f;
    public static final float ARM_ANCHOR_Y = -0.52f;
    public static final float ARM_ANCHOR_Z = -0.72f;

    /** 腰射槍管內傾角，與 generate_gun_models.py 的 GLOCK_WEAPON_REST 偏航一致。 */
    public static final float HIP_TOE_IN_DEG = 0.42f;

    public static final FirstPersonDisplayTransform DEFAULT_GLOCK17 = new FirstPersonDisplayTransform(
        0.0f, 0.0f, 0.0f,
        -6.0f / 16.0f, 3.92f / 16.0f, -3.8f / 16.0f,
        0.78f, 0.78f, 0.78f
    );

    private static final Map<String, FirstPersonDisplayTransform> DISPLAY_CACHE = new ConcurrentHashMap<>();

    // 最近一幀第一人稱 HUD 相機空間下之武器掛點快照（供 World-Space 拋殼與曳光精確銜接）
    private static volatile Matrix4f latestFirstPersonGunRoot = new Matrix4f();
    private static volatile boolean hasLatestFirstPersonMatrix;
    private static volatile String latestFirstPersonWeaponId = "";
    private static volatile float latestHudFovDeg = 70.0f;
    private static volatile float latestWorldFovDeg = 70.0f;

    private WeaponTransformHelper() {}

    /** Item model JSON display.firstperson_righthand（translation 已除 16 換算為世界公尺）。 */
    public record FirstPersonDisplayTransform(
        float rotX, float rotY, float rotZ,
        float transX, float transY, float transZ,
        float scaleX, float scaleY, float scaleZ
    ) {}

    /** 單幀第一人稱動畫控制參數（供 PoseStack 與 Matrix4f 共用同一組計算）。 */
    public record FirstPersonMotionState(
        float side,
        boolean reloading,
        float reloadProgress,
        boolean emptyReload,
        boolean cycling,
        float cycleProgress,
        boolean isBolt,
        float drawProgress,
        float drawNonBlockingBlend,
        float cantedSmooth,
        float cantedAngleDeg,
        float adsProgress,
        WeaponDefinition.Vec3f adsEyeOffset,
        float recoilSec,
        float recoilDamping,
        float slideBackZ,
        float movePhase,
        float moveSpeed,
        float sprintBlend,
        float shotRollDeg,
        float breathPhase
    ) {
        /** 舊呼叫端：呼吸沿用 movePhase。movePhase＝步態相位 θ（{@link GaitPhase}，鎖定 walkDist）。 */
        public FirstPersonMotionState(
            float side,
            boolean reloading,
            float reloadProgress,
            boolean emptyReload,
            boolean cycling,
            float cycleProgress,
            boolean isBolt,
            float drawProgress,
            float drawNonBlockingBlend,
            float cantedSmooth,
            float cantedAngleDeg,
            float adsProgress,
            WeaponDefinition.Vec3f adsEyeOffset,
            float recoilSec,
            float recoilDamping,
            float slideBackZ,
            float movePhase,
            float moveSpeed,
            float sprintBlend,
            float shotRollDeg
        ) {
            this(side, reloading, reloadProgress, emptyReload, cycling, cycleProgress, isBolt,
                drawProgress, drawNonBlockingBlend, cantedSmooth, cantedAngleDeg,
                adsProgress, adsEyeOffset, recoilSec, recoilDamping, slideBackZ,
                movePhase, moveSpeed, sprintBlend, shotRollDeg, movePhase);
        }

        public FirstPersonMotionState(
            float side,
            boolean reloading,
            float reloadProgress,
            boolean emptyReload,
            boolean cycling,
            float cycleProgress,
            boolean isBolt,
            float drawProgress,
            float drawNonBlockingBlend,
            float cantedSmooth,
            float cantedAngleDeg,
            float adsProgress,
            WeaponDefinition.Vec3f adsEyeOffset,
            float recoilSec,
            float recoilDamping,
            float slideBackZ
        ) {
            this(side, reloading, reloadProgress, emptyReload, cycling, cycleProgress, isBolt,
                drawProgress, drawNonBlockingBlend, cantedSmooth, cantedAngleDeg,
                adsProgress, adsEyeOffset, recoilSec, recoilDamping, slideBackZ,
                0.0f, 0.0f, 0.0f, 0.0f);
        }

        public FirstPersonMotionState(
            float side,
            boolean reloading,
            float reloadProgress,
            boolean emptyReload,
            boolean cycling,
            float cycleProgress,
            boolean isBolt,
            float drawProgress,
            float drawNonBlockingBlend,
            float cantedSmooth,
            float cantedAngleDeg,
            float adsProgress,
            WeaponDefinition.Vec3f adsEyeOffset,
            float recoilSec,
            float recoilDamping,
            float slideBackZ,
            float movePhase,
            float moveSpeed,
            float sprintBlend
        ) {
            this(side, reloading, reloadProgress, emptyReload, cycling, cycleProgress, isBolt,
                drawProgress, drawNonBlockingBlend, cantedSmooth, cantedAngleDeg,
                adsProgress, adsEyeOffset, recoilSec, recoilDamping, slideBackZ,
                movePhase, moveSpeed, sprintBlend, 0.0f);
        }

        /** 同一幀但不含開火後座（重量限速只作用在這份上，後座是刻意的瞬間衝擊）。 */
        public FirstPersonMotionState withoutRecoil() {
            return new FirstPersonMotionState(side, reloading, reloadProgress, emptyReload, cycling, cycleProgress, isBolt,
                drawProgress, drawNonBlockingBlend, cantedSmooth, cantedAngleDeg,
                adsProgress, adsEyeOffset, -1.0f, recoilDamping, slideBackZ,
                movePhase, moveSpeed, sprintBlend, shotRollDeg, breathPhase);
        }
    }

    public interface TransformSink {
        void translate(float x, float y, float z);
        void rotateX(float deg);
        void rotateY(float deg);
        void rotateZ(float deg);
    }

    /** 從 classpath 讀取 models/item/<weaponId>.json 的 display.firstperson_righthand 並快取。 */
    public static FirstPersonDisplayTransform resolveDisplayTransform(@Nullable String weaponId) {
        String key = (weaponId != null && !weaponId.isBlank()) ? weaponId : "glock_17";
        return DISPLAY_CACHE.computeIfAbsent(key, WeaponTransformHelper::loadDisplayFromResources);
    }

    private static FirstPersonDisplayTransform loadDisplayFromResources(String weaponId) {
        String path = "assets/provinggrounds/models/item/" + weaponId + ".json";
        try (InputStream is = WeaponTransformHelper.class.getClassLoader().getResourceAsStream(path)) {
            if (is != null) {
                JsonObject root = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject display = root.has("display") ? root.getAsJsonObject("display") : null;
                JsonObject fp = display != null && display.has("firstperson_righthand")
                    ? display.getAsJsonObject("firstperson_righthand")
                    : null;
                if (fp != null) {
                    float[] rot = readVec3(fp, "rotation", 0f, 0f, 0f);
                    float[] tr = readVec3(fp, "translation", -2f, 2.8f, -2.5f);
                    float[] sc = readVec3(fp, "scale", 0.75f, 0.75f, 0.75f);
                    return new FirstPersonDisplayTransform(
                        rot[0], rot[1], rot[2],
                        tr[0] / 16.0f, tr[1] / 16.0f, tr[2] / 16.0f,
                        sc[0], sc[1], sc[2]
                    );
                }
            }
        } catch (Exception ignored) {
        }
        return DEFAULT_GLOCK17;
    }

    private static float[] readVec3(JsonObject obj, String key, float dx, float dy, float dz) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return new float[]{dx, dy, dz};
        JsonArray arr = obj.getAsJsonArray(key);
        if (arr.size() < 3) return new float[]{dx, dy, dz};
        return new float[]{arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat()};
    }

    /** Blockbench 0..16 網格座標（以 (8,8,8) 為中心）精確轉換為槍身局部公尺座標（含 item scale）。 */
    public static Vector3f blockbenchToGunSpace(float bbX, float bbY, float bbZ, FirstPersonDisplayTransform disp) {
        return new Vector3f(
            ((bbX - 8.0f) / 16.0f) * disp.scaleX(),
            ((bbY - 8.0f) / 16.0f) * disp.scaleY(),
            ((bbZ - 8.0f) / 16.0f) * disp.scaleZ()
        );
    }

    /** 將第一人稱動畫套用至任意 TransformSink（如 RenderHandEvent PoseStack 或 Matrix4f）。 */
    public static void applyAnimationTo(TransformSink sink, FirstPersonDisplayTransform disp, FirstPersonMotionState st) {
        emitMotionChain(sink, disp, st);
    }

    /** 將武器根節點座標（applyItemArmTransform + ItemTransform）套用至任意 TransformSink。 */
    public static void applyGunRootTo(TransformSink sink, float side, FirstPersonDisplayTransform disp) {
        emitGunRoot(sink, side, disp);
    }

    /** 只有第一人稱動作鏈（applyAnimationTo 那一段）的矩陣，供重量限速使用。 */
    public static Matrix4f buildMotionMatrix(FirstPersonDisplayTransform disp, FirstPersonMotionState st) {
        Matrix4f mat = new Matrix4f();
        emitMotionChain(matrixSink(mat), disp, st);
        return mat;
    }

    /** 只有武器根節點（applyGunRootTo 那一段）的矩陣。 */
    public static Matrix4f buildGunRootMatrix(float side, FirstPersonDisplayTransform disp) {
        Matrix4f mat = new Matrix4f();
        emitGunRoot(matrixSink(mat), side, disp);
        return mat;
    }

    /** 計算第一人稱 HUD 相機空間（+X右、+Y上、-Z前）下的武器根節點變換矩陣（與 PoseStack 完全同一條鏈）。 */
    public static Matrix4f buildFirstPersonGunRootMatrix(FirstPersonDisplayTransform disp, FirstPersonMotionState st) {
        Matrix4f mat = new Matrix4f();
        TransformSink sink = matrixSink(mat);
        emitMotionChain(sink, disp, st);
        emitGunRoot(sink, st.side(), disp);
        return mat;
    }

    /** 透過同一條矩陣鏈將槍身局部 Socket 座標換算為 HUD 相機空間座標。 */
    public static Vector3f transformSocketToHudCamera(Matrix4f gunRootMat, WeaponDefinition.Vec3f socket, float mirrorX) {
        return new Vector3f(socket.x() * mirrorX, socket.y(), socket.z()).mulPosition(gunRootMat);
    }

    /** 將槍身局部前向方向 (0, 0, -1) 經同一條矩陣鏈換算為 HUD 相機空間單位方向向量。 */
    public static Vector3f transformDirectionToHudCamera(Matrix4f gunRootMat) {
        Vector3f dir = new Vector3f(0.0f, 0.0f, -1.0f).mulDirection(gunRootMat);
        if (dir.lengthSquared() > 1.0e-8f) dir.normalize();
        else dir.set(0.0f, 0.0f, -1.0f);
        return dir;
    }

    @Nullable
    public static Vector3f tryResolveLatestHudDirection(String weaponId) {
        if (!hasLatestFirstPersonMatrix) return null;
        if (weaponId != null && !weaponId.equals(latestFirstPersonWeaponId)) return null;
        return transformDirectionToHudCamera(latestFirstPersonGunRoot);
    }

    /** 記錄當幀第一人稱 HUD 相機空間槍根矩陣，供 World VFX 精準銜接。 */
    public static void recordFirstPersonGunRoot(String weaponId, Matrix4f gunRootMat) {
        latestFirstPersonWeaponId = weaponId != null ? weaponId : "";
        latestFirstPersonGunRoot = new Matrix4f(gunRootMat);
        hasLatestFirstPersonMatrix = true;
    }

    public static void clearFirstPersonCache() {
        hasLatestFirstPersonMatrix = false;
        latestFirstPersonWeaponId = "";
    }

    public static void updateFovCalibration(float hudFovDeg, float worldFovDeg) {
        if (hudFovDeg > 5.0f && hudFovDeg < 175.0f) latestHudFovDeg = hudFovDeg;
        if (worldFovDeg > 5.0f && worldFovDeg < 175.0f) latestWorldFovDeg = worldFovDeg;
    }

    public static float hudToWorldProjectionScale(float hudFovDeg, float worldFovDeg) {
        float tanWorld = (float) Math.tan(Math.toRadians(Mth.clamp(worldFovDeg, 15.0f, 165.0f) * 0.5));
        float tanHud = (float) Math.tan(Math.toRadians(Mth.clamp(hudFovDeg, 15.0f, 165.0f) * 0.5));
        return Math.max(0.1f, tanWorld / Math.max(0.05f, tanHud));
    }

    /** 最近一幀世界相機的垂直 FOV（度，含衝刺／開鏡倍率）。 */
    public static float latestWorldFovDeg() {
        return latestWorldFovDeg;
    }

    public static float currentHudToWorldScale() {
        return hudToWorldProjectionScale(latestHudFovDeg, latestWorldFovDeg);
    }

    @Nullable
    public static Vector3f tryResolveLatestHudSocket(String weaponId, WeaponDefinition.Vec3f socket, float mirrorX) {
        if (!hasLatestFirstPersonMatrix) return null;
        if (weaponId != null && !weaponId.equals(latestFirstPersonWeaponId)) return null;
        return transformSocketToHudCamera(latestFirstPersonGunRoot, socket, mirrorX);
    }

    private static void emitGunRoot(TransformSink t, float side, FirstPersonDisplayTransform disp) {
        t.translate(side * ARM_ANCHOR_X, ARM_ANCHOR_Y, ARM_ANCHOR_Z);
        t.translate(side * disp.transX(), disp.transY(), disp.transZ());
        if (Math.abs(disp.rotX()) > 1e-4f) t.rotateX(disp.rotX());
        if (Math.abs(disp.rotY()) > 1e-4f) t.rotateY(side < 0 ? -disp.rotY() : disp.rotY());
        if (Math.abs(disp.rotZ()) > 1e-4f) t.rotateZ(side < 0 ? -disp.rotZ() : disp.rotZ());
    }

    /** 繞槍身樞紐點 (px, py, pz) 執行動態旋轉與平移，消除繞相機原點的長臂偏移陷阱。 */
    public static void aroundPivot(TransformSink t, float px, float py, float pz, Runnable body) {
        t.translate(px, py, pz);
        body.run();
        t.translate(-px, -py, -pz);
    }

    private static void emitMotionChain(TransformSink t, FirstPersonDisplayTransform disp, FirstPersonMotionState s) {
        float side = s.side();
        float ads = Mth.clamp(s.adsProgress(), 0.0f, 1.0f);
        float px = side * (ARM_ANCHOR_X + disp.transX());
        float py = ARM_ANCHOR_Y + disp.transY();
        float pz = ARM_ANCHOR_Z + disp.transZ();

        aroundPivot(t, px, py, pz, () -> {
            if (s.reloading()) {
                // COD / 三角洲行動式機械換彈張力：大幅抬高至胸前視野並向右傾 42° ＋ 退匣甩脫頓挫 ＋ 上推頂撞 ＋ 空倉前震閉鎖
                float p = s.reloadProgress();
                boolean empty = s.emptyReload();
                float raiseEnv = snappyStep(p / 0.16f) * smooth((1.0f - p) / 0.14f);
                float ejectFlick = bell(p, 0.22f, 0.06f) * -0.036f;
                float seatImpulse = bell(p, 0.64f, 0.055f) * 0.048f;
                float slideLockJolt = empty ? bell(p, 0.80f, 0.045f) * 0.038f : 0.0f;
                t.translate(
                    side * (-0.095f * raiseEnv),
                    0.085f * raiseEnv + ejectFlick + seatImpulse - slideLockJolt * 0.25f,
                    -0.105f * raiseEnv - slideLockJolt * 0.90f
                );
                t.rotateY(side * (14.0f * raiseEnv));
                t.rotateZ(side * (-42.0f * raiseEnv));
                t.rotateX(12.0f * raiseEnv + ejectFlick * -140.0f + seatImpulse * 160.0f - slideLockJolt * 180.0f);
                return;
            }

            if (s.cycling()) {
                float p = s.cycleProgress();
                float env = snappyStep(p / 0.14f) * smooth((1.0f - p) / 0.18f);
                float pullSnap = bell(p, 0.52f, 0.14f) * (s.isBolt() ? 0.048f : 0.038f);
                t.translate(side * (-0.085f * env), -0.032f * env - pullSnap * 0.35f, 0.055f * env + pullSnap);
                t.rotateY(side * (23.0f * env));
                t.rotateZ(side * (-28.0f * env));
                t.rotateX(10.0f * env + pullSnap * 150.0f);
                return;
            }

            // 0. 腰射姿態（槍管微內傾指向畫面中央、Roll 8° 側傾；ADS 時平滑歸零）、步伐 8 字晃動與中央沉穩跑步
            float adsStabilize = 1.0f - Mth.clamp(ads * 2.5f, 0.0f, 1.0f);
            float sprintMix = Mth.clamp(s.sprintBlend(), 0.0f, 1.0f) * adsStabilize * s.drawNonBlockingBlend();
            float cantBlend = Mth.clamp(s.cantedSmooth(), 0.0f, 1.0f);
            float hipViewMix = (1.0f - Mth.clamp(ads * 1.45f, 0.0f, 1.0f)) * (1.0f - sprintMix) * (1.0f - cantBlend);
            if (hipViewMix > 0.005f) {
                t.rotateY(side * (HIP_TOE_IN_DEG * hipViewMix));
                t.rotateZ(side * (8.0f * hipViewMix));
            }
            float speedRatio = Mth.clamp(s.moveSpeed(), 0.0f, 1.25f);
            if (sprintMix > 0.005f) {
                // 戰術收槍快跑（備援路徑為 Low-Ready）：步態相位 θ 鎖定 walkDist（GaitPhase，與腳步聲 1:1），
                // 左右 sin(θ)：左右腳落地各擺到一側極值；垂直 −|sin(θ)| 的 U 型下沉：每聲腳步那刻最低（點頭），
                // 兩步中間回到最高；側邊時槍頂倒向外側、橫移最快時槍口落後（偏航慣性）
                float stride = s.movePhase();
                float dyn = Math.max(0.35f, speedRatio);
                float sway = GaitPhase.sway(stride);
                float land = -GaitPhase.dip(stride);
                float lag = GaitPhase.lateralVelocity(stride);
                float swayX = sway * 0.027f * dyn * sprintMix;
                float stepDropY = -land * 0.020f * dyn * sprintMix;
                float pitchBounce = land * 2.2f * dyn * sprintMix;
                float pushZ = Mth.sin(stride * 2.0f) * 0.012f * dyn * sprintMix;
                t.translate(side * (-0.024f * sprintMix + swayX), -0.040f * sprintMix + stepDropY, -0.032f * sprintMix + pushZ);
                t.rotateY(side * (14.0f * sprintMix - lag * 1.6f * dyn * sprintMix));
                t.rotateX(-18.0f * sprintMix - pitchBounce);
                t.rotateZ(side * (-4.5f * sprintMix - sway * 3.7f * dyn * sprintMix));
            }
            if (speedRatio > 0.01f && adsStabilize > 0.005f) {
                float walkAmp = speedRatio * adsStabilize * (1.0f - sprintMix);
                // 走路同一個步態相位：左右 sin(θ)、垂直 −|sin(θ)|（每聲腳步最低）
                float swX = GaitPhase.sway(s.movePhase()) * 0.013f * walkAmp;
                float swY = GaitPhase.dip(s.movePhase()) * 0.008f * walkAmp;
                float swRoll = GaitPhase.sway(s.movePhase()) * 1.6f * walkAmp;
                t.translate(side * swX, swY, 0.0f);
                t.rotateZ(side * swRoll);
            } else if (adsStabilize > 0.005f) {
                float stillBlend = (1.0f - Mth.clamp(s.moveSpeed() * 4.0f, 0.0f, 1.0f)) * adsStabilize;
                if (stillBlend > 0.005f) {
                    float breath = Mth.sin(s.breathPhase() * 0.44f);
                    t.translate(0.0f, breath * 0.0042f * stillBlend, 0.0f);
                    t.rotateX(breath * 0.35f * stillBlend);
                }
            }

            // 1. 切槍慣性（含輕微上揚過衝回彈，開鏡／開火瞬間平滑融出）
            float drawP = s.drawProgress();
            float drawBlend = s.drawNonBlockingBlend();
            if (drawP < 1.0f && drawBlend > 0.005f) {
                float spring = overshootSpring(drawP, 6.8f, 12.4f);
                float raiseInv = (1.0f - spring) * drawBlend;
                float wristRoll = (bell(drawP, 0.32f, 0.27f) * 22.0f - bell(drawP, 0.72f, 0.18f) * 5.0f) * drawBlend;
                float snapPitch = (bell(drawP, 0.56f, 0.22f) * 12.0f - 44.0f * (1.0f - spring)) * drawBlend;
                t.translate(
                    side * (0.11f * raiseInv - bell(drawP, 0.36f, 0.24f) * 0.032f * drawBlend),
                    -0.36f * raiseInv + bell(drawP, 0.58f, 0.20f) * 0.036f * drawBlend,
                    0.12f * raiseInv
                );
                t.rotateX(snapPitch);
                t.rotateZ(side * (-24.0f * raiseInv + wristRoll));
                t.rotateY(side * (16.0f * raiseInv - bell(drawP, 0.38f, 0.24f) * 9.0f * drawBlend));
            }

            // 2. 下蹲戰術側傾（28° Canted Stance）
            if (cantBlend > 0.005f) {
                t.translate(side * (-0.09f * cantBlend), 0.045f * cantBlend, -0.02f * cantBlend);
                t.rotateZ(side * s.cantedAngleDeg() * cantBlend);
            }

            // 3. ADS 開鏡對齊螢幕中心（由 JSON ads_eye_offset 單一來源與 restOriginY 相對校正驅動）
            if (ads > 0.001f) {
                float restOriginX = ARM_ANCHOR_X + disp.transX();
                float restOriginY = ARM_ANCHOR_Y + disp.transY();
                float baseX = -restOriginX + s.adsEyeOffset().x();
                float baseY = (-0.224f + s.adsEyeOffset().y()) - restOriginY;
                float baseZ = -0.20f + s.adsEyeOffset().z();
                t.translate(side * (baseX * ads), baseY * ads, baseZ * ads);
            }

            // 4. COD/三角洲式重機械後座力（Z 軸撞擊掌心 0.032m、Pitch +4.5°、隨機滾轉 ±1.5°）
            float sec = s.recoilSec();
            if (sec >= 0.0f && sec < 0.24f) {
                float attack = Mth.clamp(sec / 0.012f, 0.0f, 1.0f);
                float decayRate = Math.max(9.0f, s.recoilDamping() * 0.92f);
                float kick = attack * (float) Math.exp(-decayRate * Math.max(0.0f, sec - 0.012f));
                if (kick > 0.002f) {
                    float kScale = ads > 0.4f ? 0.72f : 1.0f;
                    t.translate(side * (-0.004f * kick * kScale), 0.012f * kick * kScale, 0.032f * kick * kScale);
                    t.rotateX(4.5f * kick * kScale);
                    t.rotateZ(side * (-1.2f * kick * kScale) + s.shotRollDeg() * kick);
                }
            }
        });
    }

    private static TransformSink matrixSink(Matrix4f mat) {
        return new TransformSink() {
            @Override public void translate(float x, float y, float z) { mat.translate(x, y, z); }
            @Override public void rotateX(float deg) { mat.rotateX((float) Math.toRadians(deg)); }
            @Override public void rotateY(float deg) { mat.rotateY((float) Math.toRadians(deg)); }
            @Override public void rotateZ(float deg) { mat.rotateZ((float) Math.toRadians(deg)); }
        };
    }

    public static float snappyStep(float v) {
        float c = 1.0f - Mth.clamp(v, 0.0f, 1.0f);
        return 1.0f - c * c * c * c;
    }

    public static float overshootSpring(float t, float damp, float freq) {
        float c = Mth.clamp(t, 0.0f, 1.0f);
        if (c >= 0.999f) return 1.0f;
        return 1.0f - (float) (Math.exp(-damp * c) * Math.cos(freq * c));
    }

    public static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    /** 遞減式三次方緩動曲線（Ease-Out Cubic）：按下瞬間快速就位、尾段柔和減速定格。 */
    public static float easeOutCubic(float v) {
        float c = 1.0f - Mth.clamp(v, 0.0f, 1.0f);
        return 1.0f - c * c * c;
    }

    public static float bell(float x, float center, float radius) {
        float d = Math.abs(x - center) / Math.max(0.001f, radius);
        if (d >= 1.0f) return 0.0f;
        return 0.5f * (1.0f + Mth.cos(d * (float) Math.PI));
    }
}
