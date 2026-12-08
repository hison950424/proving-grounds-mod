package com.provinggrounds.client.anim;

import com.provinggrounds.gun.WeaponTransformHelper;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: ProceduralBlendLayer.java
 * 目的: 疊加於 Bedrock 關鍵幀骨骼之上的程式化物理動態混合層：
 *   1. Cubic Ease-Out 開鏡（1 - (1 - t)^3）：將 weapon_anchor 準星平順對齊螢幕正中心水平線（0, -0.130m, -1.1825m），
 *      同步計算手槍 FOV 拉近倍率（0.88f），並確保雙手隨高握姿跟隨且嚴格低於黑鋼滑套底緣。
 *   2. COD / 三角洲行動開火後座力：沿 Z 軸向後推入掌心（0.032m / 0.512 px）、槍口上仰 +4.5°、隨機橫滾 ±1.5°，
 *      並同步驅動 slide 滑套骨骼快速後座復進（+1.91 px）。
 */
public final class ProceduralBlendLayer {

    public static final float PISTOL_ADS_FOV_MULTIPLIER = 0.88f;
    public static final float RECOIL_KICK_BACK_METERS = 0.032f;
    public static final float RECOIL_PITCH_DEG = 4.5f;
    public static final float SLIDE_BLOWBACK_PX = 1.911f; // 2.45 * 0.78 scale

    public record Params(
        float adsEase,
        float recoilSec,
        float recoilDamping,
        float shotRollDeg,
        float adsEyeOffsetX,
        float adsEyeOffsetY,
        float adsEyeOffsetZ,
        boolean reloading,
        boolean canted,
        float cantedSmooth,
        float cantedAngleDeg,
        float side
    ) {
        public static Params forGlock17(float adsEase, float recoilSec, float shotRollDeg, boolean reloading) {
            return new Params(adsEase, recoilSec, 19.0f, shotRollDeg,
                0.0f, 0.094f, -0.025f, reloading, false, 0.0f, 28.0f, 1.0f);
        }
    }

    private ProceduralBlendLayer() {}

    /** 由線性進度計算 Cubic Ease-Out（1 - (1 - t)^3）權重與對應手槍開鏡 FOV 倍率。 */
    public static float easeOutAds(float linearProgress) {
        return WeaponTransformHelper.easeOutCubic(linearProgress);
    }

    public static float computeAdsFovMultiplier(float adsEase, float targetMultiplier) {
        return Mth.lerp(Mth.clamp(adsEase, 0.0f, 1.0f), 1.0f, targetMultiplier);
    }

    /** 將程式化物理層（開鏡對齊、後座力、滑套復進、蹲姿側傾）疊加到骨骼姿態 Map（不修改原始 Map）。 */
    public static Map<String, BedrockKeyframeAnimator.BonePose> apply(
            Map<String, BedrockKeyframeAnimator.BonePose> basePoses, Params p) {
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>();
        for (var entry : basePoses.entrySet()) {
            out.put(entry.getKey(), entry.getValue().copy());
        }
        BedrockKeyframeAnimator.BonePose weapon = out.computeIfAbsent("weapon_anchor", k -> new BedrockKeyframeAnimator.BonePose());
        BedrockKeyframeAnimator.BonePose rightArm = out.computeIfAbsent("right_arm", k -> new BedrockKeyframeAnimator.BonePose());
        BedrockKeyframeAnimator.BonePose leftArm = out.computeIfAbsent("left_arm", k -> new BedrockKeyframeAnimator.BonePose());
        BedrockKeyframeAnimator.BonePose slide = out.computeIfAbsent("slide", k -> new BedrockKeyframeAnimator.BonePose());

        float ads = Mth.clamp(p.adsEase(), 0.0f, 1.0f);
        Vector3f baseWeaponPos = new Vector3f(weapon.position);
        Vector3f baseWeaponRot = new Vector3f(weapon.rotationDeg);

        // 1. Cubic Ease-Out ADS：將 weapon_anchor 由當前軌跡姿態平滑對齊準星水平線（0, -0.130m, -1.1825m -> [0, -2.08, -18.92] px）
        if (ads > 0.001f && !p.reloading()) {
            float targetX = p.adsEyeOffsetX() * 16.0f * p.side();
            float targetY = (-0.224f + p.adsEyeOffsetY()) * 16.0f; // -0.130m -> -2.08 px，使 +0.130m 準星對齊 Y=0.000
            float targetZ = (-0.9575f - 0.20f + p.adsEyeOffsetZ()) * 16.0f; // -1.1825m -> -18.92 px
            weapon.position.lerp(new Vector3f(targetX, targetY, targetZ), ads);
            weapon.rotationDeg.lerp(new Vector3f(0.0f, 0.0f, 0.0f), ads);
        }

        // 2. 下蹲 28° 戰術側傾（Canted Stance）
        if (p.cantedSmooth() > 0.005f && !p.reloading() && ads < 0.2f) {
            float c = p.cantedSmooth() * (1.0f - ads * 5.0f);
            weapon.position.add(-1.44f * p.side() * c, 0.72f * c, -0.32f * c);
            weapon.rotationDeg.add(0.0f, 0.0f, p.side() * p.cantedAngleDeg() * c);
        }

        // 3. COD / 三角洲行動式開火後座力（-0.032m 前向軸向後衝 / +0.512px +Z、+4.5° Pitch、±1.5° Roll ＋ 滑套後座）
        float sec = p.recoilSec();
        if (sec >= 0.0f && sec < 0.24f) {
            float attack = Mth.clamp(sec / 0.012f, 0.0f, 1.0f);
            float decayRate = Math.max(9.0f, p.recoilDamping() * 0.92f);
            float kick = attack * (float) Math.exp(-decayRate * Math.max(0.0f, sec - 0.012f));
            if (kick > 0.002f) {
                float kScale = ads > 0.4f ? 0.72f : 1.0f;
                float kickZPx = RECOIL_KICK_BACK_METERS * 16.0f * kick * kScale;
                weapon.position.add(-0.06f * p.side() * kick * kScale, 0.19f * kick * kScale, kickZPx);
                weapon.rotationDeg.add(RECOIL_PITCH_DEG * kick * kScale, 0.0f, -1.2f * p.side() * kick * kScale + p.shotRollDeg() * kick);
            }
            if (sec < 0.085f) {
                float slideEnv = sec < 0.018f
                    ? (sec / 0.018f)
                    : Math.max(0.0f, 1.0f - (sec - 0.018f) / 0.067f);
                slide.position.z = Math.max(slide.position.z, SLIDE_BLOWBACK_PX * slideEnv);
            }
        }

        // 4. 依 weapon_anchor 的程式化位移/旋轉變化矩陣同步帶動雙手握持（高握姿完全不脫手、換彈時保留左手獨立軌道）
        Matrix4f deltaMat = computeBoneDeltaMatrix(baseWeaponPos, baseWeaponRot, weapon.position, weapon.rotationDeg);
        transformArmBone(rightArm, deltaMat);
        if (!p.reloading()) {
            transformArmBone(leftArm, deltaMat);
        }
        return out;
    }

    private static Matrix4f computeBoneDeltaMatrix(Vector3f fromPos, Vector3f fromRotDeg,
                                                   Vector3f toPos, Vector3f toRotDeg) {
        Matrix4f mFrom = new Matrix4f()
            .translate(fromPos.x, fromPos.y, fromPos.z)
            .rotateZ((float) Math.toRadians(fromRotDeg.z))
            .rotateY((float) Math.toRadians(fromRotDeg.y))
            .rotateX((float) Math.toRadians(fromRotDeg.x));
        Matrix4f mTo = new Matrix4f()
            .translate(toPos.x, toPos.y, toPos.z)
            .rotateZ((float) Math.toRadians(toRotDeg.z))
            .rotateY((float) Math.toRadians(toRotDeg.y))
            .rotateX((float) Math.toRadians(toRotDeg.x));
        return mTo.mul(mFrom.invert());
    }

    private static void transformArmBone(BedrockKeyframeAnimator.BonePose arm, Matrix4f deltaMat) {
        Matrix4f armMat = new Matrix4f()
            .translate(arm.position.x, arm.position.y, arm.position.z)
            .rotateZ((float) Math.toRadians(arm.rotationDeg.z))
            .rotateY((float) Math.toRadians(arm.rotationDeg.y))
            .rotateX((float) Math.toRadians(arm.rotationDeg.x));
        Matrix4f combined = new Matrix4f(deltaMat).mul(armMat);
        combined.getTranslation(arm.position);
        Vector3f eulerRad = combined.getEulerAnglesZYX(new Vector3f());
        arm.rotationDeg.set(
            (float) Math.toDegrees(eulerRad.x),
            (float) Math.toDegrees(eulerRad.y),
            (float) Math.toDegrees(eulerRad.z)
        );
    }
}
