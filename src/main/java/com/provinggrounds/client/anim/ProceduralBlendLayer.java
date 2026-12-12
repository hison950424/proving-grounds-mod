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
 *      並同步驅動 slide 滑套骨骼：瞬間後衝 → 後止點頓點露膛 → 餘弦復進撞回閉鎖 → 反彈（+1.91 px，見 slideBlowback）。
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
        float side,
        /** 開鏡到位時槍身垂直上揚保留比例（gun/RecoilClass：常規 0.12、高後座 1.0）。 */
        float adsPitchKeep
    ) {
        public static Params forGlock17(float adsEase, float recoilSec, float shotRollDeg, boolean reloading) {
            return new Params(adsEase, recoilSec, 19.0f, shotRollDeg,
                0.0f, 0.094f, -0.025f, reloading, false, 0.0f, 28.0f, 1.0f,
                com.provinggrounds.gun.RecoilClass.STANDARD.adsViewmodelPitchKeep);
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
        return apply(basePoses, p, null);
    }

    /**
     * 取出 fire／fire_last 動畫在 sec 秒相對第 0 幀的位移與旋轉差值，作為開火後座。
     * 超過動畫長度回傳空 Map（代表沒有後座，且不再套用內建公式）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> fireDelta(
            BedrockKeyframeAnimator animator, String clipName, float sec) {
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>();
        BedrockKeyframeAnimator.AnimationClip clip = animator.getClip(clipName);
        if (clip == null || sec < 0.0f || sec >= clip.animationLength()) return out;
        Map<String, BedrockKeyframeAnimator.BonePose> rest = animator.evaluateClip(clipName, 0.0f);
        Map<String, BedrockKeyframeAnimator.BonePose> now = animator.evaluateClip(clipName, sec);
        for (String bone : now.keySet()) {
            BedrockKeyframeAnimator.BonePose d = now.get(bone).copy();
            d.position.sub(rest.get(bone).position);
            d.rotationDeg.sub(rest.get(bone).rotationDeg);
            out.put(bone, d);
        }
        return out;
    }

    /** fireDelta 不為 null 時，後座與滑套改由動畫差值驅動；雙手一律跟隨 weapon_anchor。 */
    public static Map<String, BedrockKeyframeAnimator.BonePose> apply(
            Map<String, BedrockKeyframeAnimator.BonePose> basePoses, Params p,
            Map<String, BedrockKeyframeAnimator.BonePose> fireDelta) {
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
            weapon.rotationDeg.set(BedrockKeyframeAnimator.lerpDegrees(weapon.rotationDeg, new Vector3f(), ads));
        }

        // 2. 下蹲 28° 戰術側傾（Canted Stance）
        if (p.cantedSmooth() > 0.005f && !p.reloading() && ads < 0.2f) {
            float c = p.cantedSmooth() * (1.0f - ads * 5.0f);
            weapon.position.add(-1.44f * p.side() * c, 0.72f * c, -0.32f * c);
            weapon.rotationDeg.add(0.0f, 0.0f, p.side() * p.cantedAngleDeg() * c);
        }

        // 3. COD / 三角洲行動式開火後座力（-0.032m 前向軸向後衝 / +0.512px +Z、+4.5° Pitch、±1.5° Roll ＋ 滑套後座）
        float sec = p.recoilSec();
        // 開鏡：左右偏航與側移由 AdsRecoil 直接轉玩家視角，槍模不再疊加左右偏航假性位移（避免與視角旋轉重複）；
        // 抵肩後衝、上揚與橫滾維持完整力度
        float lateral = recoilLateralScale(ads);
        // 開鏡槍身上揚分級（RecoilClass）：常規武器只留沿槍軸的 Z 軸抵肩後衝，上揚／上抬／橫滾壓到 ≤ 15%；
        // 高後座武器保留 100% 槍口上跳。腰射（ads ≤ 0.2）一律 100%。
        float rise = recoilAdsPitchScale(ads, p.adsPitchKeep());
        if (fireDelta != null) {
            float kScale = recoilAdsScale(ads);
            BedrockKeyframeAnimator.BonePose kick = fireDelta.get("weapon_anchor");
            if (kick != null) {
                weapon.position.add(kick.position.x * p.side() * kScale * lateral, kick.position.y * kScale * rise,
                    kick.position.z * kScale);
                float envelope = Mth.clamp(kick.rotationDeg.x / RECOIL_PITCH_DEG, 0.0f, 1.0f);
                weapon.rotationDeg.add(kick.rotationDeg.x * kScale * rise, kick.rotationDeg.y * p.side() * kScale * lateral,
                    (kick.rotationDeg.z * p.side() * kScale + p.shotRollDeg() * envelope) * rise);
            }
            BedrockKeyframeAnimator.BonePose blowback = fireDelta.get("slide");
            if (blowback != null) {
                slide.position.z = Math.max(slide.position.z, blowback.position.z);
            }
        } else if (sec >= 0.0f && sec < 0.24f) {
            float attack = Mth.clamp(sec / 0.012f, 0.0f, 1.0f);
            float decayRate = Math.max(9.0f, p.recoilDamping() * 0.92f);
            float kick = attack * (float) Math.exp(-decayRate * Math.max(0.0f, sec - 0.012f));
            if (kick > 0.002f) {
                float kScale = recoilAdsScale(ads);
                float kickZPx = RECOIL_KICK_BACK_METERS * 16.0f * kick * kScale;
                weapon.position.add(-0.06f * p.side() * kick * kScale * lateral, 0.19f * kick * kScale * rise, kickZPx);
                weapon.rotationDeg.add(RECOIL_PITCH_DEG * kick * kScale * rise, 0.0f,
                    (-1.2f * p.side() * kick * kScale + p.shotRollDeg() * kick) * rise);
            }
            slide.position.z = Math.max(slide.position.z, slideBlowback(sec, false));
        }

        // 4. 依 weapon_anchor 的程式化位移/旋轉變化矩陣同步帶動雙手握持（高握姿完全不脫手、換彈時保留左手獨立軌道）
        Matrix4f deltaMat = computeBoneDeltaMatrix(baseWeaponPos, baseWeaponRot, weapon.position, weapon.rotationDeg);
        transformArmBone(rightArm, deltaMat);
        if (!p.reloading()) {
            transformArmBone(leftArm, deltaMat);
        }
        // 開鏡時整條前臂隨槍抬起並收向槍身軸線（掌心位置不動，隨開鏡進度漸變）
        if (ads > 0.001f && !p.reloading()) {
            rightArm.rotationDeg.x += ADS_RIGHT_ARM_PITCH_DEG * ads;
            rightArm.rotationDeg.y += ADS_RIGHT_ARM_YAW_DEG * ads;
            leftArm.rotationDeg.x += ADS_LEFT_ARM_PITCH_DEG * ads;
            leftArm.rotationDeg.y += ADS_LEFT_ARM_YAW_DEG * ads;
        }
        return out;
    }

    /**
     * 彈道用的槍身姿態：從畫面姿態扣掉開火後座動畫。
     * 後座對彈道的影響改由 RecoilAccumulation（腰射散射）與 AdsClimb（開鏡）決定，畫面震動不再偏子彈。
     */
    public static BedrockKeyframeAnimator.BonePose ballisticWeaponPose(
            BedrockKeyframeAnimator.BonePose shown, Map<String, BedrockKeyframeAnimator.BonePose> basePoses,
            Params p, Map<String, BedrockKeyframeAnimator.BonePose> fireDelta) {
        BedrockKeyframeAnimator.BonePose visual = apply(basePoses, p, fireDelta).get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose still = apply(basePoses, p, Map.of()).get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose out = shown.copy();
        out.position.add(still.position).sub(visual.position);
        out.rotationDeg.add(still.rotationDeg).sub(visual.rotationDeg);
        return out;
    }

    /** 開火滑套時間軸（秒）：瞬間後衝結束、後止點頓點結束、復進撞回閉鎖。 */
    public static final float SLIDE_BACK_END = 0.020f, SLIDE_HOLD_END = 0.035f, SLIDE_RETURN_END = 0.075f;
    /** 撞回閉鎖後往後的兩下反彈：{開始, 結束, 峰值 px}。 */
    private static final float[][] SLIDE_BOUNCES = { {0.075f, 0.087f, 0.09f}, {0.087f, 0.095f, 0.025f} };

    /**
     * 開火滑套後移量（px，+Z＝往後），與 generate_gun_models.py 的 slide_blowback 相同：
     * 0~20ms Ease-Out 四次方瞬間後衝到後止點 → 20~35ms 頓住露膛拋殼 → 35~75ms 餘弦復進（越回越快）撞回閉鎖
     * → 75~95ms 往後彈兩下。locked＝最後一發，停在後方。只驅動滑套骨骼，槍管槍膛不動。
     */
    public static float slideBlowback(float sec, boolean locked) {
        if (sec <= 0.0f) return 0.0f;
        if (sec < SLIDE_BACK_END) {
            float r = 1.0f - sec / SLIDE_BACK_END;
            return SLIDE_BLOWBACK_PX * (1.0f - r * r * r * r);
        }
        if (locked || sec < SLIDE_HOLD_END) return SLIDE_BLOWBACK_PX;
        if (sec < SLIDE_RETURN_END) {
            float u = (sec - SLIDE_HOLD_END) / (SLIDE_RETURN_END - SLIDE_HOLD_END);
            return SLIDE_BLOWBACK_PX * (float) Math.cos(Math.PI * 0.5 * u);
        }
        for (float[] b : SLIDE_BOUNCES) {
            if (sec >= b[0] && sec < b[1]) return b[2] * (float) Math.sin(Math.PI * (sec - b[0]) / (b[1] - b[0]));
        }
        return 0.0f;
    }

    /** 腰射只留小幅槍身震動；開鏡時整把槍的後座較完整。 */
    public static final float HIP_KICK_SCALE = 0.40f, ADS_KICK_SCALE = 0.72f;

    /** 後座畫面幅度：隨開鏡進度由腰射值漸變到開鏡值，不在單一門檻上跳一下。 */
    public static float recoilAdsScale(float ads) {
        return Mth.lerp(Mth.clamp((ads - 0.2f) / 0.4f, 0.0f, 1.0f), HIP_KICK_SCALE, ADS_KICK_SCALE);
    }

    /** 開火後座的左右偏航與側移倍率：腰射 1，開鏡到位 0（左右只由視角旋轉表現），與 recoilAdsScale 同一段進度漸變。 */
    public static float recoilLateralScale(float ads) {
        return 1.0f - Mth.clamp((ads - 0.2f) / 0.4f, 0.0f, 1.0f);
    }

    /**
     * 開火槍身垂直上揚（俯仰、上抬位移、橫滾）倍率：腰射 1，開鏡到位為 adsPitchKeep（RecoilClass），
     * 與 recoilAdsScale 同一段進度漸變。
     */
    public static float recoilAdsPitchScale(float ads, float adsPitchKeep) {
        return Mth.lerp(Mth.clamp((ads - 0.2f) / 0.4f, 0.0f, 1.0f), 1.0f, Mth.clamp(adsPitchKeep, 0.0f, 1.0f));
    }

    /** 空中慣性：整把槍上下微移並俯仰，雙手一起剛性跟隨（不改原始 Map）。 */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyAirInertia(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, float offsetYPx, float pitchDeg) {
        return applyWeaponOffset(poses, new Vector3f(0f, offsetYPx, 0f), new Vector3f(pitchDeg, 0f, 0f));
    }

    /**
     * 全武器通用槍身彈簧後座（ViewmodelRecoilSpring）：沿槍軸往後抵肩（腰射、開鏡完整保留）＋單向槍口上跳
     * （腰射 100%，開鏡到位乘 adsPitchKeep：常規 0.12、高後座 1.0）。雙手剛性跟隨（不改原始 Map）。
     * 只給畫面用：彈道槍口線要用套用前的姿勢（見 ClientGunAnim）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyRecoilSpring(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, ViewmodelRecoilSpring.Offset off, float ads, float adsPitchKeep) {
        return applyRecoilSpring(poses, off, ads, adsPitchKeep, new Vector3f());
    }

    /**
     * 同上，旋轉繞後方支點 pivotPx（RecoilPivot：長槍槍托抵肩點、手槍握把掌心）做槓桿：支點不動、槍口前端擺最大。
     * 左右擺動（yawRightDeg）腰射完整、開鏡到位歸零（左右只由視角旋轉表現）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyRecoilSpring(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, ViewmodelRecoilSpring.Offset off, float ads, float adsPitchKeep,
            Vector3f pivotPx) {
        if (off == null || off.isZero()) return poses;
        float rise = recoilAdsPitchScale(ads, adsPitchKeep);
        // 骨架 yaw 正＝槍口往左，所以往右擺取負
        Vector3f rot = new Vector3f(off.pitchDeg() * rise, -off.yawRightDeg() * recoilLateralScale(ads), 0f);
        // backPx：槍身被後座頂向鏡頭（骨架 +Z＝靠近鏡頭），雙手一起被推回；開鏡沿槍軸抵肩加重（光軸方向，準心不偏）
        return applyWeaponOffsetAbout(poses, new Vector3f(0f, 0f, off.backPx() * adsBackBoost(ads)), rot, pivotPx);
    }

    /** 開鏡到位時沿槍軸 Z 軸抵肩後座的加重倍率（腰射 1.0；開鏡只沿光軸移動，鏡框不偏、不遮準心）。 */
    public static final float ADS_BACK_BOOST = 1.40f;

    public static float adsBackBoost(float ads) {
        return Mth.lerp(Mth.clamp((ads - 0.2f) / 0.4f, 0.0f, 1.0f), 1.0f, ADS_BACK_BOOST);
    }

    /**
     * 滑套／槍機高速復進撞回閉鎖（slideBlowback 的 SLIDE_RETURN_END）那一下的整槍前頓權重：
     * 6ms 打到峰值 → 14ms 反向過衝 25% → 35ms 阻尼歸零；與產生器的 Impact 同形狀。0 代表沒有。
     */
    public static final float RETURN_JOLT_ATTACK = 0.006f, RETURN_JOLT_SWING = 0.014f, RETURN_JOLT_RECOVER = 0.035f,
        RETURN_JOLT_OVERSHOOT = 0.25f;
    /** 前頓幅度：沿槍軸往前（px，-Z）與槍口下點（度，負＝往下）。 */
    public static final float RETURN_JOLT_FORWARD_PX = 0.30f, RETURN_JOLT_PITCH_DEG = -0.85f;

    public static float returnJoltWeight(float sec) {
        float s = sec - SLIDE_RETURN_END;
        if (s <= 0.0f) return 0.0f;
        if (s < RETURN_JOLT_ATTACK) {
            float r = 1.0f - s / RETURN_JOLT_ATTACK;
            return 1.0f - r * r * r;
        }
        s -= RETURN_JOLT_ATTACK;
        if (s < RETURN_JOLT_SWING) {
            float x = s / RETURN_JOLT_SWING;
            return 1.0f - (1.0f + RETURN_JOLT_OVERSHOOT) * x * x * (3.0f - 2.0f * x);
        }
        s -= RETURN_JOLT_SWING;
        if (s >= RETURN_JOLT_RECOVER) return 0.0f;
        return -RETURN_JOLT_OVERSHOOT * DampedEase.settle(s / RETURN_JOLT_RECOVER);
    }

    /**
     * 套用滑套／槍機復進前頓（只給畫面）：腰射完整；開鏡只留沿槍軸的 Z 分量一半、下點乘 RecoilClass 保留比例，
     * 鏡框不跳。繞後方支點旋轉，雙手剛性跟隨。locked（最後一發停在後方）不頓。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyReturnJolt(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, float sec, boolean locked, float ads, float adsPitchKeep,
            Vector3f pivotPx) {
        return applyReturnJolt(poses, sec, locked, ads, adsPitchKeep, pivotPx, 1.0f);
    }

    /** 同上；pitchScale＝口徑視覺等級×配件後座倍率，只縮下點角度，沿槍軸的前頓保留。 */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyReturnJolt(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, float sec, boolean locked, float ads, float adsPitchKeep,
            Vector3f pivotPx, float pitchScale) {
        if (locked) return poses;
        float w = returnJoltWeight(sec);
        if (Math.abs(w) < 1e-4f) return poses;
        float adsT = Mth.clamp((ads - 0.2f) / 0.4f, 0.0f, 1.0f);
        float z = -RETURN_JOLT_FORWARD_PX * w * Mth.lerp(adsT, 1.0f, 0.5f);
        float pitch = RETURN_JOLT_PITCH_DEG * w * recoilAdsPitchScale(ads, adsPitchKeep) * pitchScale;
        return applyWeaponOffsetAbout(poses, new Vector3f(0f, 0f, z), new Vector3f(pitch, 0f, 0f), pivotPx);
    }

    /**
     * 整把槍繞「槍身座標」中的支點 pivotPx 旋轉 dRotDeg（局部座標，先 Z 再 Y 再 X），再整體平移 dPosPx；雙手剛性跟隨。
     * 支點本身只受平移影響（不因旋轉移動），離支點越遠位移越大。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyWeaponOffsetAbout(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, Vector3f dPosPx, Vector3f dRotDeg, Vector3f pivotPx) {
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor");
        if (weapon == null || (dPosPx.lengthSquared() < 1e-8f && dRotDeg.lengthSquared() < 1e-8f)) return poses;
        Matrix4f from = boneMatrix(weapon.position, weapon.rotationDeg);
        Matrix4f to = new Matrix4f().translate(dPosPx).mul(from)
            .translate(pivotPx)
            .rotateZ((float) Math.toRadians(dRotDeg.z))
            .rotateY((float) Math.toRadians(dRotDeg.y))
            .rotateX((float) Math.toRadians(dRotDeg.x))
            .translate(-pivotPx.x, -pivotPx.y, -pivotPx.z);
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>(poses);
        BedrockKeyframeAnimator.BonePose moved = weapon.copy();
        to.getTranslation(moved.position);
        Vector3f e = to.getEulerAnglesZYX(new Vector3f());
        moved.rotationDeg.set((float) Math.toDegrees(e.x), (float) Math.toDegrees(e.y), (float) Math.toDegrees(e.z));
        out.put("weapon_anchor", moved);
        Matrix4f delta = new Matrix4f(to).mul(new Matrix4f(from).invert());
        for (String bone : new String[]{"right_arm", "left_arm"}) {
            BedrockKeyframeAnimator.BonePose arm = poses.get(bone);
            if (arm == null) continue;
            BedrockKeyframeAnimator.BonePose copy = arm.copy();
            transformArmBone(copy, delta);
            out.put(bone, copy);
        }
        return out;
    }

    /** 槍身支點（px，槍身座標）經骨骼姿勢後在父座標中的位置。 */
    public static Vector3f pivotInParent(BedrockKeyframeAnimator.BonePose weapon, Vector3f pivotPx) {
        return boneMatrix(weapon.position, weapon.rotationDeg).transformPosition(new Vector3f(pivotPx));
    }

    private static Matrix4f boneMatrix(Vector3f pos, Vector3f rotDeg) {
        return new Matrix4f()
            .translate(pos.x, pos.y, pos.z)
            .rotateZ((float) Math.toRadians(rotDeg.z))
            .rotateY((float) Math.toRadians(rotDeg.y))
            .rotateX((float) Math.toRadians(rotDeg.x));
    }

    /**
     * 重量限速之後把開火後座加回去：槍身增量＝visual − still（雙手剛性跟隨），
     * 滑套取開火後衝與限速後位置的較大者。still／visual 是同一幀扣掉／含開火後座的 apply 結果（不改原始 Map）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> reapplyTransient(
            Map<String, BedrockKeyframeAnimator.BonePose> limited,
            Map<String, BedrockKeyframeAnimator.BonePose> still,
            Map<String, BedrockKeyframeAnimator.BonePose> visual) {
        BedrockKeyframeAnimator.BonePose sw = still.get("weapon_anchor"), vw = visual.get("weapon_anchor");
        Map<String, BedrockKeyframeAnimator.BonePose> out = limited;
        if (sw != null && vw != null) {
            out = applyWeaponOffset(limited, new Vector3f(vw.position).sub(sw.position),
                new Vector3f(vw.rotationDeg).sub(sw.rotationDeg));
        }
        BedrockKeyframeAnimator.BonePose ss = still.get("slide"), vs = visual.get("slide"), ls = out.get("slide");
        if (ss != null && vs != null && ls != null && vs.position.z > ss.position.z + 1e-5f) {
            if (out == limited) out = new LinkedHashMap<>(limited);
            BedrockKeyframeAnimator.BonePose s = ls.copy();
            s.position.z = Math.max(s.position.z, vs.position.z);
            out.put("slide", s);
        }
        return out;
    }

    /** 整把槍平移（px）與旋轉（度）一個增量，雙手一起剛性跟隨（不改原始 Map）。 */
    public static Map<String, BedrockKeyframeAnimator.BonePose> applyWeaponOffset(
            Map<String, BedrockKeyframeAnimator.BonePose> poses, Vector3f dPosPx, Vector3f dRotDeg) {
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor");
        if (weapon == null || (dPosPx.lengthSquared() < 1e-8f && dRotDeg.lengthSquared() < 1e-8f)) return poses;
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>(poses);
        BedrockKeyframeAnimator.BonePose moved = weapon.copy();
        moved.position.add(dPosPx);
        moved.rotationDeg.add(dRotDeg);
        Matrix4f delta = computeBoneDeltaMatrix(weapon.position, weapon.rotationDeg, moved.position, moved.rotationDeg);
        out.put("weapon_anchor", moved);
        for (String bone : new String[]{"right_arm", "left_arm"}) {
            BedrockKeyframeAnimator.BonePose arm = poses.get(bone);
            if (arm == null) continue;
            BedrockKeyframeAnimator.BonePose copy = arm.copy();
            transformArmBone(copy, delta);
            out.put(bone, copy);
        }
        return out;
    }

    /**
     * 開鏡時疊加在腰射握姿上的前臂角度（Pitch 正值＝手肘端往下；右手腰射 12°／8°，左手 18°／-26°）。
     * 手臂骨架只有手掌＋一段前臂：右手俯角低於約 12°、左手低於約 16~18° 時，前臂後端切面會露進畫面。
     */
    public static final float ADS_RIGHT_ARM_PITCH_DEG = 2.0f, ADS_RIGHT_ARM_YAW_DEG = -5.0f;
    public static final float ADS_LEFT_ARM_PITCH_DEG = 0.0f, ADS_LEFT_ARM_YAW_DEG = 10.0f;

    /** 雙手都剛性鎖定在槍上的持槍軌道。 */
    private static final java.util.Set<String> BOTH_HANDS_LOCKED = java.util.Set.of("idle", "walk", "sprint", "holster_fast");
    /** 只鎖右手（左手自行操作彈匣／滑套）的軌道。 */
    private static final java.util.Set<String> RIGHT_HAND_LOCKED = java.util.Set.of("equip", "raise", "reload_tactical", "reload_empty", "unload", "unload_mag");

    /**
     * 播放階段的握持鎖定：手臂姿態＝（目前槍身矩陣 × idle 第 0 幀槍身矩陣的反矩陣）× idle 第 0 幀手臂。
     * 軌道之間混成時手臂與槍身各自內插會分離，這裡一律以槍身為準重算。其他軌道原樣回傳。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> lockHandsToWeapon(
            Map<String, BedrockKeyframeAnimator.BonePose> poses,
            Map<String, BedrockKeyframeAnimator.BonePose> idleRest, String clipName) {
        boolean both = BOTH_HANDS_LOCKED.contains(clipName);
        if (!both && !RIGHT_HAND_LOCKED.contains(clipName)) return poses;
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose restWeapon = idleRest.get("weapon_anchor");
        if (weapon == null || restWeapon == null) return poses;
        Matrix4f delta = computeBoneDeltaMatrix(restWeapon.position, restWeapon.rotationDeg,
            weapon.position, weapon.rotationDeg);
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>(poses);
        lockArm(out, idleRest, delta, "right_arm");
        if (both) lockArm(out, idleRest, delta, "left_arm");
        return out;
    }

    /**
     * 同上，但右手的握姿取「目前軌道本身在這個時間點」相對槍身的握姿（clipNow＝currentState 在 currentTime 的取樣）。
     * 換彈軌道的右手手腕會吸收側翻、前臂留在畫面右下（產生器 reload_right_hand），所以不能一律用 idle 握姿；
     * 混成期間一樣以目前槍身為準重算，雙手不脫開。clipNow 缺骨骼時退回 idle 握姿。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> lockHandsToWeapon(
            Map<String, BedrockKeyframeAnimator.BonePose> poses,
            Map<String, BedrockKeyframeAnimator.BonePose> idleRest, String clipName,
            Map<String, BedrockKeyframeAnimator.BonePose> clipNow) {
        Map<String, BedrockKeyframeAnimator.BonePose> out = lockHandsToWeapon(poses, idleRest, clipName);
        if (clipNow == null || BOTH_HANDS_LOCKED.contains(clipName) || !RIGHT_HAND_LOCKED.contains(clipName)) return out;
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose clipWeapon = clipNow.get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose clipRight = clipNow.get("right_arm");
        if (weapon == null || clipWeapon == null || clipRight == null) return out;
        Matrix4f delta = computeBoneDeltaMatrix(clipWeapon.position, clipWeapon.rotationDeg,
            weapon.position, weapon.rotationDeg);
        BedrockKeyframeAnimator.BonePose arm = clipRight.copy();
        transformArmBone(arm, delta);
        Map<String, BedrockKeyframeAnimator.BonePose> res = new LinkedHashMap<>(out);
        res.put("right_arm", arm);
        return res;
    }

    /**
     * 右手臂重新掛回槍身（Gun Local Space）：取 gripSource 裡右手相對槍身的握姿（含換彈握姿、開鏡前臂微調），
     * 套到 poses 目前的槍身矩陣上。之後才疊的層（換彈接續、重量限速、空中慣性、收槍）只動槍身，
     * 右手一律跟著槍身矩陣走，不會因為各層各自內插歐拉角而與槍身脫開（不改原始 Map）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> rebindRightArmToWeapon(
            Map<String, BedrockKeyframeAnimator.BonePose> poses,
            Map<String, BedrockKeyframeAnimator.BonePose> gripSource) {
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor"), arm = poses.get("right_arm");
        BedrockKeyframeAnimator.BonePose srcWeapon = gripSource.get("weapon_anchor"), srcArm = gripSource.get("right_arm");
        if (weapon == null || arm == null || srcWeapon == null || srcArm == null) return poses;
        Matrix4f gunLocal = boneMatrix(srcWeapon.position, srcWeapon.rotationDeg).invert()
            .mul(boneMatrix(srcArm.position, srcArm.rotationDeg));
        Matrix4f m = boneMatrix(weapon.position, weapon.rotationDeg).mul(gunLocal);
        BedrockKeyframeAnimator.BonePose out = arm.copy();
        m.getTranslation(out.position);
        Vector3f e = m.getEulerAnglesZYX(new Vector3f());
        out.rotationDeg.set((float) Math.toDegrees(e.x), (float) Math.toDegrees(e.y), (float) Math.toDegrees(e.z));
        Map<String, BedrockKeyframeAnimator.BonePose> res = new LinkedHashMap<>(poses);
        res.put("right_arm", out);
        return res;
    }

    /** 左手離護木靜止握位多遠（px）以內才吸附到前握把；換彈時左手去抓彈匣就不吸附，回到護木時再平順接上。 */
    public static final float SUPPORT_RETARGET_RANGE_PX = 1.5f;

    /**
     * 動態副手握把錨點（長槍第一人稱）：左手在護木握位時改握到前握把。
     * {@code supportPose} 的 left_arm 是相對 idle 第 0 幀槍身的握把握姿；兩者都隨目前槍身矩陣換算，
     * 位移以「握把握位 − 護木握位」的差值疊加（保留軌道細節），越接近護木握位權重越高（不改原始 Map）。
     */
    public static Map<String, BedrockKeyframeAnimator.BonePose> retargetSupportHand(
            Map<String, BedrockKeyframeAnimator.BonePose> poses,
            Map<String, BedrockKeyframeAnimator.BonePose> idleRest,
            Map<String, BedrockKeyframeAnimator.BonePose> supportPose) {
        BedrockKeyframeAnimator.BonePose weapon = poses.get("weapon_anchor"), restWeapon = idleRest.get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose left = poses.get("left_arm"), restLeft = idleRest.get("left_arm");
        BedrockKeyframeAnimator.BonePose grip = supportPose.get("left_arm");
        if (weapon == null || restWeapon == null || left == null || restLeft == null || grip == null) return poses;
        Matrix4f delta = computeBoneDeltaMatrix(restWeapon.position, restWeapon.rotationDeg,
            weapon.position, weapon.rotationDeg);
        BedrockKeyframeAnimator.BonePose onGuard = restLeft.copy();
        transformArmBone(onGuard, delta);
        BedrockKeyframeAnimator.BonePose onGrip = grip.copy();
        transformArmBone(onGrip, delta);
        float u = Mth.clamp(1.0f - left.position.distance(onGuard.position) / SUPPORT_RETARGET_RANGE_PX, 0.0f, 1.0f);
        float w = u * u * (3.0f - 2.0f * u);
        if (w <= 0.0f) return poses;
        BedrockKeyframeAnimator.BonePose moved = left.copy();
        moved.position.add(new Vector3f(onGrip.position).sub(onGuard.position).mul(w));
        moved.rotationDeg.set(BedrockKeyframeAnimator.lerpDegrees(left.rotationDeg, onGrip.rotationDeg, w));
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>(poses);
        out.put("left_arm", moved);
        return out;
    }

    private static void lockArm(Map<String, BedrockKeyframeAnimator.BonePose> out,
                                Map<String, BedrockKeyframeAnimator.BonePose> idleRest, Matrix4f delta, String bone) {
        BedrockKeyframeAnimator.BonePose rest = idleRest.get(bone);
        if (rest == null) return;
        BedrockKeyframeAnimator.BonePose arm = rest.copy();
        transformArmBone(arm, delta);
        out.put(bone, arm);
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
