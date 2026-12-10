package com.provinggrounds.client.anim;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: WeightSlew.java
 * 目的: 第一人稱槍械「重量感」：最終輸出的槍身與雙手，每幀最多只能移動／轉動這麼快（Slew-Rate Clamping），
 *   而且從靜止起步要花 RAMP_SEC 才加速到上限（起步慣性），快到目標時再依同樣的加速度減速（不過衝）。
 *   換彈按下 R 的第一幀、切槍、開鏡、衝刺進出、握持鎖定切換……任何姿勢跳變都只能用這個速度追上去。
 *
 * 規則：
 *   - 所有受限骨骼用「同一個比例」往目標內插，雙手相對槍身的握姿不會因為各自限速而脫開。
 *   - 槍身與握槍右手（GUN）用較低上限；左手、彈匣、滑套（HAND，徒手操作）上限較高，免得拍匣、拉滑套被拖慢。
 *   - 目標本身移動得比上限慢（走路、衝刺擺錘、呼吸）時完全不延遲：每幀直接到位。
 *   - 開火後座、腰射彈簧脈衝、空中慣性不經過這裡（那是刻意的瞬間衝擊，見 ClientGunAnim）。
 *   純數學，無客戶端依賴，可單元測試。
 */
public final class WeightSlew {

    /** 槍身與握槍手：最高移動速度（px／秒）與最高角速度（度／秒）。 */
    public static final float GUN_MAX_PX_PER_SEC = 180.0f;   // 2026-12 張力升級 80 → 180（讓極速爆發與過衝通過）
    public static final float GUN_MAX_DEG_PER_SEC = 960.0f;  // 480 → 960
    /** 左手、彈匣、滑套（徒手操作，較輕）。 */
    public static final float HAND_MAX_PX_PER_SEC = 240.0f;
    public static final float HAND_MAX_DEG_PER_SEC = 900.0f;
    /** 從靜止加速到最高速（也是從最高速煞停）要花的時間。 */
    public static final float RAMP_SEC = 0.035f;             // 0.05 → 0.035：起步慣性更短促
    /** 超過這麼久沒畫（收槍、換物品、切視角），舊姿勢作廢、直接到位。 */
    private static final long STALE_MS = 200L;

    private static final String[] GUN_BONES = {"weapon_anchor", "right_arm"};
    private static final String[] HAND_BONES = {"left_arm", "magazine", "slide"};
    private static final String[] HAND_BONES_NO_MAG = {"left_arm", "slide"};
    /** 備用彈匣骨骼（ClientGunAnim.SPARE_MAGAZINE_BONE）。 */
    static final String SPARE_MAGAZINE = "magazine_spare";

    private final Governor governor = new Governor();
    private final Map<String, BedrockKeyframeAnimator.BonePose> shown = new LinkedHashMap<>();
    private long lastMs;

    // 備援（矩陣）路徑的狀態
    private final Governor matrixGovernor = new Governor();
    private final Vector3f shownPos = new Vector3f();
    private final Quaternionf shownRot = new Quaternionf();
    private boolean hasMatrix;
    private long lastMatrixMs;

    /**
     * Bedrock 骨骼姿勢限速。
     *
     * @param target 本幀想畫的姿勢（不修改）
     * @param snap   true＝本幀直接到位（抬槍從畫面外起手、收槍、/pganim 預覽）
     * @return 實際要畫的姿勢；沒被限速的骨骼原樣保留
     */
    public Map<String, BedrockKeyframeAnimator.BonePose> apply(
            Map<String, BedrockKeyframeAnimator.BonePose> target, float dtSec, long nowMs, boolean snap) {
        float dt = Math.max(0.0f, Math.min(0.1f, dtSec));
        boolean stale = nowMs - lastMs > STALE_MS;
        lastMs = nowMs;
        if (snap || stale || shown.isEmpty() || dt <= 0.0f) {
            remember(target);
            governor.reset();
            return target;
        }

        // Glock 戰術換彈 L 型交接：兩支彈匣會在同一幀交換姿勢（外觀相同、畫面上看不出），彈匣骨骼不限速也不拖慢別的骨骼
        String[] handBones = target.containsKey(SPARE_MAGAZINE) ? HAND_BONES_NO_MAG : HAND_BONES;
        float need = 0.0f; // 以「最高速要跑幾秒」計的剩餘距離
        need = Math.max(need, distance(target, GUN_BONES, GUN_MAX_PX_PER_SEC, GUN_MAX_DEG_PER_SEC));
        need = Math.max(need, distance(target, handBones, HAND_MAX_PX_PER_SEC, HAND_MAX_DEG_PER_SEC));
        float f = governor.fraction(need, dt);
        if (f >= 1.0f) {
            remember(target);
            return target;
        }
        Map<String, BedrockKeyframeAnimator.BonePose> out = new LinkedHashMap<>(target);
        for (String[] group : new String[][]{GUN_BONES, handBones}) {
            for (String bone : group) {
                BedrockKeyframeAnimator.BonePose to = target.get(bone), from = shown.get(bone);
                if (to != null && from != null) out.put(bone, BedrockKeyframeAnimator.BonePose.lerp(from, to, f));
            }
        }
        remember(out);
        return out;
    }

    /**
     * 備援路徑（沒有 Bedrock 骨架的槍）：整條第一人稱動作鏈是一個剛體變換（只有平移與旋轉），
     * 用平移＋四元數內插限速。
     */
    public Matrix4f apply(Matrix4f target, float dtSec, long nowMs, boolean snap) {
        float dt = Math.max(0.0f, Math.min(0.1f, dtSec));
        boolean stale = nowMs - lastMatrixMs > STALE_MS;
        lastMatrixMs = nowMs;
        Vector3f pos = target.getTranslation(new Vector3f());
        Quaternionf rot = target.getUnnormalizedRotation(new Quaternionf()).normalize();
        if (snap || stale || !hasMatrix || dt <= 0.0f) {
            shownPos.set(pos);
            shownRot.set(rot);
            hasMatrix = true;
            matrixGovernor.reset();
            return new Matrix4f(target);
        }
        float px = shownPos.distance(pos) * 16.0f;
        float dot = Math.min(1.0f, Math.abs(shownRot.dot(rot)));
        float deg = (float) Math.toDegrees(2.0 * Math.acos(dot));
        float need = Math.max(px / GUN_MAX_PX_PER_SEC, deg / GUN_MAX_DEG_PER_SEC);
        float f = matrixGovernor.fraction(need, dt);
        if (f >= 1.0f) {
            shownPos.set(pos);
            shownRot.set(rot);
            return new Matrix4f(target);
        }
        shownPos.lerp(pos, f);
        shownRot.slerp(rot, f).normalize();
        return new Matrix4f().translation(shownPos).rotate(shownRot);
    }

    private float distance(Map<String, BedrockKeyframeAnimator.BonePose> target, String[] bones,
                           float maxPx, float maxDeg) {
        float need = 0.0f;
        for (String bone : bones) {
            BedrockKeyframeAnimator.BonePose to = target.get(bone), from = shown.get(bone);
            if (to == null || from == null) continue;
            float px = from.position.distance(to.position);
            float deg = angleDistance(from.rotationDeg, to.rotationDeg);
            need = Math.max(need, Math.max(px / maxPx, deg / maxDeg));
        }
        return need;
    }

    /** 歐拉角各軸取最近角差後的長度（度）。 */
    static float angleDistance(Vector3f a, Vector3f b) {
        float x = wrap(b.x - a.x), y = wrap(b.y - a.y), z = wrap(b.z - a.z);
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    private static float wrap(float deg) {
        float d = deg % 360.0f;
        if (d > 180.0f) d -= 360.0f;
        if (d < -180.0f) d += 360.0f;
        return d;
    }

    private void remember(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        shown.clear();
        for (String[] group : new String[][]{GUN_BONES, HAND_BONES}) {
            for (String bone : group) {
                BedrockKeyframeAnimator.BonePose pose = poses.get(bone);
                if (pose != null) shown.put(bone, pose.copy());
            }
        }
    }

    /**
     * 純量速度調節器：速度以「上限的幾成」表示（0～1），每秒最多加速 1/RAMP_SEC，
     * 快到目標時依同樣的減速度煞車（v ≤ √(2·剩餘/RAMP)），所以只會減速貼近、不會衝過頭。
     */
    static final class Governor {
        private float rate;

        void reset() {
            rate = 0.0f;
        }

        float rate() {
            return rate;
        }

        /**
         * @param need 剩餘距離（以最高速要跑的秒數計）
         * @return 這一幀往目標走的比例（1＝到位）
         */
        float fraction(float need, float dt) {
            if (need <= 1e-6f || dt <= 0.0f) {
                rate = 0.0f;
                return 1.0f;
            }
            float wanted = need / dt; // 要一幀到位需要的速度
            float allowed = Math.min(1.0f, rate + dt / RAMP_SEC);
            if (wanted <= allowed) { // 目標移動得比上限慢：直接跟上，不延遲
                rate = wanted;
                return 1.0f;
            }
            allowed = Math.min(allowed, (float) Math.sqrt(2.0f * need / RAMP_SEC));
            rate = allowed;
            return Math.min(1.0f, allowed * dt / need);
        }
    }
}
