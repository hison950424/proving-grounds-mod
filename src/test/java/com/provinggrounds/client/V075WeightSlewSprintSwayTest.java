package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator.BonePose;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.client.anim.WeightSlew;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 批次：第一人稱重量感（最大移動／角速度＋起步加速）與加大衝刺擺幅。 */
class V075WeightSlewSprintSwayTest {

    private static final float DT = 1.0f / 60.0f;

    private static BonePose pose(float x, float y, float z, float rx, float ry, float rz) {
        return new BonePose(new Vector3f(x, y, z), new Vector3f(rx, ry, rz), new Vector3f(1, 1, 1));
    }

    private static Map<String, BonePose> rig(BonePose weapon, BonePose right, BonePose left) {
        Map<String, BonePose> m = new LinkedHashMap<>();
        m.put("weapon_anchor", weapon);
        m.put("right_arm", right);
        m.put("left_arm", left);
        return m;
    }

    @Test
    void instantJumpStartsFromRestAcceleratesAndNeverExceedsTheCap() {
        WeightSlew slew = new WeightSlew();
        long now = 1000L;
        slew.apply(rig(pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0)), DT, now, true);
        // 換彈按下 R：目標一幀內轉 70°
        Map<String, BonePose> target = rig(pose(2, 1, -3, 16, 55, -42), pose(2, 1, -3, 16, 55, -42), pose(0, 0, 0, 0, 0, 0));
        float prevStep = 0.0f, prevAngle = 0.0f;
        float total = (float) Math.sqrt(16 * 16 + 55 * 55 + 42 * 42);
        boolean reached = false;
        int accelFrames = 0;
        for (int i = 1; i <= 60; i++) {
            now += 16L;
            Vector3f r = slew.apply(target, DT, now, false).get("weapon_anchor").rotationDeg;
            float angle = r.length();
            float step = angle - prevAngle;
            assertTrue(angle <= total + 1e-3f, "不衝過頭 i=" + i);
            assertTrue(step <= WeightSlew.GUN_MAX_DEG_PER_SEC * DT + 1e-3f, "不超過角速度上限 i=" + i + " step=" + step);
            if (i == 1) assertTrue(step < WeightSlew.GUN_MAX_DEG_PER_SEC * DT * 0.5f, "第一幀從靜止起步 step=" + step);
            if (step > prevStep + 1e-4f) accelFrames++;
            prevStep = step;
            prevAngle = angle;
            if (Math.abs(angle - total) < 1e-3f) {
                reached = true;
                assertTrue(i * DT > total / WeightSlew.GUN_MAX_DEG_PER_SEC, "不可能比最高速還快到");
                assertTrue(i * DT < 0.30f, "0.3 秒內到位 t=" + i * DT);
                break;
            }
        }
        assertTrue(reached, "最後一定到位");
        assertTrue(accelFrames >= 2, "起步是逐幀加速");
    }

    @Test
    void gripStaysRigidBecauseEveryBoneMovesByTheSameFraction() {
        WeightSlew slew = new WeightSlew();
        long now = 0L;
        slew.apply(rig(pose(0, 0, 0, 0, 0, 0), pose(-3, -2, 4, 0, 0, 0), pose(3, -2, 2, 0, 0, 0)), DT, now, true);
        Map<String, BonePose> target = rig(pose(10, 4, 0, 0, 0, 0), pose(7, 2, 4, 0, 0, 0), pose(13, 2, 2, 0, 0, 0));
        for (int i = 0; i < 20; i++) {
            now += 16L;
            Map<String, BonePose> out = slew.apply(target, DT, now, false);
            Vector3f w = out.get("weapon_anchor").position;
            assertEquals(0.0f, new Vector3f(out.get("right_arm").position).sub(w).distance(-3, -2, 4), 1e-3f, "右手黏在槍上");
            assertEquals(0.0f, new Vector3f(out.get("left_arm").position).sub(w).distance(3, -2, 2), 1e-3f, "左手黏在槍上");
        }
    }

    @Test
    void motionSlowerThanTheCapIsFollowedWithoutAnyLag() {
        WeightSlew slew = new WeightSlew();
        long now = 0L;
        for (int i = 0; i <= 120; i++) {
            float t = i * DT;
            float x = 1.25f * (float) Math.sin(Math.PI * 2 * t / 0.56f); // 衝刺擺錘約 14 px/s
            float roll = 5.5f * (float) Math.sin(Math.PI * 2 * t / 0.56f);
            Map<String, BonePose> target = rig(pose(x, 0, 0, 0, 0, roll), pose(x, 0, 0, 0, 0, roll), pose(x, 0, 0, 0, 0, roll));
            Map<String, BonePose> out = slew.apply(target, DT, now, i == 0);
            now += 16L;
            assertEquals(x, out.get("weapon_anchor").position.x, 1e-4f, "擺錘不延遲 i=" + i);
            assertEquals(roll, out.get("weapon_anchor").rotationDeg.z, 1e-4f, "滾轉不延遲 i=" + i);
        }
    }

    @Test
    void snapAndStaleFramesJumpStraightToTheTarget() {
        WeightSlew slew = new WeightSlew();
        slew.apply(rig(pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0)), DT, 0L, true);
        Map<String, BonePose> far = rig(pose(0, -30, 0, 0, 0, 0), pose(0, -30, 0, 0, 0, 0), pose(0, -30, 0, 0, 0, 0));
        assertEquals(-30.0f, slew.apply(far, DT, 16L, true).get("weapon_anchor").position.y, 1e-5f, "抬槍起手直接到位");
        Map<String, BonePose> back = rig(pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0));
        assertEquals(0.0f, slew.apply(back, DT, 5000L, false).get("weapon_anchor").position.y, 1e-5f, "久未繪製直接到位");
    }

    @Test
    void reloadStartIsSlowedButStillFinishesAndSprintPassesUntouched() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        WeightSlew slew = new WeightSlew();
        long now = 0L;
        slew.apply(anim.evaluateClip("idle", 0.0f), DT, now, true);
        float len = anim.getClip("reload_tactical").animationLength();
        Vector3f prev = anim.evaluateClip("idle", 0.0f).get("weapon_anchor").rotationDeg;
        float maxSpeed = 0.0f;
        Map<String, BonePose> out = null;
        for (float t = 0.0f; t <= len + 0.3f; t += DT) {
            now += 16L;
            out = slew.apply(anim.evaluateClip("reload_tactical", Math.min(t, len)), DT, now, false);
            Vector3f r = out.get("weapon_anchor").rotationDeg;
            maxSpeed = Math.max(maxSpeed, new Vector3f(r).sub(prev).length() / DT);
            prev = new Vector3f(r);
        }
        assertTrue(maxSpeed <= WeightSlew.GUN_MAX_DEG_PER_SEC + 1.0f, "換彈槍身角速度被限制 " + maxSpeed);
        BonePose end = anim.evaluateClip("reload_tactical", len).get("weapon_anchor");
        assertEquals(0.0f, out.get("weapon_anchor").position.distance(end.position), 1e-3f, "換彈結束回到原位");

        float sprintLen = anim.getClip("sprint").animationLength();
        slew.apply(anim.evaluateClip("sprint", 0.0f), DT, now, true);
        for (float t = 0.0f; t < 1.5f; t += DT) {
            now += 16L;
            Map<String, BonePose> want = anim.evaluateClip("sprint", t % sprintLen);
            Map<String, BonePose> got = slew.apply(want, DT, now, false);
            assertEquals(0.0f, got.get("weapon_anchor").position.distance(want.get("weapon_anchor").position), 1e-3f,
                "衝刺擺錘在上限內，原樣播放 t=" + t);
        }
    }

    @Test
    void fallbackMatrixPathIsLimitedToo() {
        WeightSlew slew = new WeightSlew();
        slew.apply(new Matrix4f(), DT, 0L, true);
        Matrix4f target = new Matrix4f().translation(0.1f, 0.05f, -0.1f).rotateZ((float) Math.toRadians(-42));
        Matrix4f first = slew.apply(target, DT, 16L, false);
        float deg = (float) Math.toDegrees(first.getUnnormalizedRotation(new Quaternionf()).normalize().angle());
        assertTrue(deg < WeightSlew.GUN_MAX_DEG_PER_SEC * DT, "第一幀只轉一點點 " + deg);
        Matrix4f last = first;
        for (int i = 2; i < 60; i++) last = slew.apply(target, DT, 16L * i, false);
        assertTrue(last.equals(target, 1e-4f), "最後到位");
    }

    @Test
    void recoilIsReappliedOnTopOfTheLimitedPose() {
        Map<String, BonePose> still = rig(pose(1, 2, 3, 0, 0, 0), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0));
        still.put("slide", pose(0, 0, 0, 0, 0, 0));
        Map<String, BonePose> visual = rig(pose(1, 2.2f, 3.5f, 4, 0, 1), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0));
        visual.put("slide", pose(0, 0, 1.9f, 0, 0, 0));
        Map<String, BonePose> limited = rig(pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0), pose(0, 0, 0, 0, 0, 0));
        limited.put("slide", pose(0, 0, 0, 0, 0, 0));
        Map<String, BonePose> out = ProceduralBlendLayer.reapplyTransient(limited, still, visual);
        assertEquals(0.5f, out.get("weapon_anchor").position.z, 1e-4f, "後座位移照樣加上");
        assertEquals(4.0f, out.get("weapon_anchor").rotationDeg.x, 1e-4f, "後座上仰照樣加上");
        assertEquals(1.9f, out.get("slide").position.z, 1e-4f, "滑套後衝不被限速");
    }

    @Test
    void sprintSwayIsWiderButStaysOutOfTheScreenCenter() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        float len = anim.getClip("sprint").animationLength();
        BonePose rest = anim.evaluateClip("idle", 0.0f).get("weapon_anchor");
        BonePose leftPeak = anim.evaluateClip("sprint", len * 0.25f).get("weapon_anchor");
        BonePose rightPeak = anim.evaluateClip("sprint", len * 0.75f).get("weapon_anchor");
        assertTrue(rightPeak.rotationDeg.z - leftPeak.rotationDeg.z > 10.0f, "滾轉張力加大");
        assertTrue(leftPeak.position.x > rest.position.x - 2.6f, "往中央最多內收 2.6 px，不擋畫面中央");
        float minYaw = Float.MAX_VALUE, maxYaw = -Float.MAX_VALUE;
        for (int i = 0; i <= 60; i++) {
            float y = anim.evaluateClip("sprint", len * i / 60.0f).get("weapon_anchor").rotationDeg.y;
            minYaw = Math.min(minYaw, y);
            maxYaw = Math.max(maxYaw, y);
        }
        assertTrue(maxYaw - minYaw > 7.0f, "偏航慣性加大 " + (maxYaw - minYaw));
    }

    @Test
    void renderPipelineRunsTheLimiterBeforeTheTransientLayers() throws java.io.IOException {
        String gun = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        int slew = gun.indexOf("WEIGHT_SLEW.apply(stillPoses");
        int recoil = gun.indexOf("reapplyTransient(finalPoses");
        int spring = gun.indexOf("applyRecoilSpring(visualPoses");
        // 2026-12 全武器通用彈簧後座：彈簧後座算在 visual 裡，限速後經 reapplyTransient 加回（不受重量延遲）
        assertTrue(slew > 0 && recoil > slew && spring > 0 && spring < slew, "彈簧後座 → 限速 → 加回後座");
        assertTrue(!gun.contains("HipfireInstability"), "隨機顫抖已移除");
        assertTrue(gun.contains("WEIGHT_SLEW.apply(stillMat"), "備援路徑也限速");
    }
}
