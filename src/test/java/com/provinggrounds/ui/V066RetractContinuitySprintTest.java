package com.provinggrounds.ui;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.PoseContinuity;
import com.provinggrounds.client.anim.RecoilContinuity;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.gun.ReloadTimeline;
import com.provinggrounds.gun.WeaponHandling;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V066RetractContinuitySprintTest.java  目的: 飛撲收手出畫面、動畫不回朔、衝刺 U 形弧線。 */
class V066RetractContinuitySprintTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";
    /** 第一人稱手部垂直視角 70 度：深度 d 處的畫面下緣在 y = -d * tan(35°)。 */
    private static final float EDGE = (float) Math.tan(Math.toRadians(35.0));

    private final BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(GLOCK);

    private static boolean belowScreen(Vector3f p, float radius) {
        float depth = -p.z + radius;
        return p.y + radius < -EDGE * Math.max(0.0f, depth);
    }

    /** 與 ClientWallClimb.drawArm 相同的手臂幾何：掌端往後 0.9375 m、截面半徑含袖子取 0.18 m。 */
    private static boolean armOffScreen(float[] k) {
        Vector3f hand = new Vector3f(k[0], k[1], k[2]);
        Vector3f axis = new Vector3f(hand).sub(k[3], k[4], k[5]).normalize();
        for (int i = 0; i <= 20; i++) {
            if (!belowScreen(new Vector3f(axis).mul(-0.9375f * i / 20.0f).add(hand), 0.18f)) return false;
        }
        return true;
    }

    @Test
    void diveHandsSinkCompletelyOutOfViewBeforeTheRaise() {
        for (float[] from : List.of(ClimbArmPose.DIVE_BRACE, ClimbArmPose.DIVE_REACH)) {
            assertFalse(armOffScreen(from), "起點本來看得到手");
            HandRetract retract = new HandRetract();
            retract.shown(from, 0.01f, 1000L);
            assertTrue(retract.begin(1010L));
            assertArrayEquals(from, retract.pose(1010L), 1e-5f, "第一幀接在原姿勢上");
            float lastY = from[1];
            long end = 1010L + (long) (HandRetract.SEC * 1000.0f);
            for (long t = 1010L; t < end; t += 8L) {
                float y = retract.pose(t)[1];
                assertTrue(y <= lastY + 1e-5f, "只往下沉");
                lastY = y;
                assertFalse(retract.takeFinished(t), "沉完才抬槍");
            }
            assertTrue(armOffScreen(retract.pose(end - 40L)), "抬槍前就整條手臂在畫面外");
            assertTrue(retract.takeFinished(end));
            assertFalse(retract.takeFinished(end + 8L), "只觸發一次");
            assertFalse(retract.active());
        }
        assertTrue(HandRetract.SEC >= 0.2f);
    }

    @Test
    void retractOnlyStartsRightAfterDiveHandsWereOnScreen() {
        HandRetract retract = new HandRetract();
        assertFalse(retract.begin(1000L), "沒畫過飛撲手臂");
        retract.shown(ClimbArmPose.DIVE_BRACE, 0.0f, 1000L);
        assertFalse(retract.begin(2000L), "紀錄過期");
        retract.shown(ClimbArmPose.DIVE_BRACE, 0.0f, 3000L);
        retract.cancelIfActive();
        assertTrue(retract.begin(3010L), "身法進行中不清掉姿勢紀錄");
        retract.cancelIfActive();
        assertFalse(retract.active());
    }

    @Test
    void raiseStartsBelowTheScreenEdge() {
        var start = anim.evaluateClip("raise", 0.0f);
        for (String bone : List.of("weapon_anchor", "right_arm", "left_arm")) {
            assertTrue(belowScreen(new Vector3f(start.get(bone).position).div(16.0f), 0.0f), bone);
        }
    }

    @Test
    void switchingClipsStartsFromTheExactlyDisplayedPose() {
        BedrockKeyframeAnimator player = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        player.transitionTo("sprint", 0.0f, true);
        player.advance(0.10f);
        for (String next : List.of("idle", "sprint", "walk", "idle")) {
            Vector3f shown = new Vector3f(player.sampleCurrent().get("weapon_anchor").position);
            player.transitionTo(next, 0.12f, false);
            assertEquals(0.0f, shown.distance(player.sampleCurrent().get("weapon_anchor").position), 1e-4f, next);
            player.advance(0.03f); // 混成到一半又換下一條
        }
    }

    private static BedrockKeyframeAnimator.Keyframe key(float t, float deg, BedrockKeyframeAnimator.LerpMode mode) {
        Vector3f v = new Vector3f(deg, 0, 0);
        return new BedrockKeyframeAnimator.Keyframe(t, v, v, mode);
    }

    @Test
    void rotationsInterpolateAlongTheShortestArc() {
        for (var mode : BedrockKeyframeAnimator.LerpMode.values()) {
            var frames = List.of(key(0.0f, 170.0f, mode), key(1.0f, -170.0f, mode));
            float previous = 170.0f;
            for (int i = 1; i <= 20; i++) {
                float x = BedrockKeyframeAnimator.sampleRotation(frames, i / 20.0f).x;
                float deg = i == 20 ? 190.0f : x;
                assertTrue(deg >= previous - 1e-3f && deg <= 190.001f, mode + " 單調 " + x);
                previous = deg;
            }
        }
        var a = new BedrockKeyframeAnimator.BonePose(new Vector3f(), new Vector3f(0, 0, 175), new Vector3f(1));
        var b = new BedrockKeyframeAnimator.BonePose(new Vector3f(400, 0, 0), new Vector3f(0, 0, -175), new Vector3f(1));
        var mid = BedrockKeyframeAnimator.BonePose.lerp(a, b, 0.5f);
        assertEquals(180.0f, mid.rotationDeg.z, 1e-3f);
        assertEquals(200.0f, mid.position.x, 1e-3f, "位移不做角度換算");
    }

    @Test
    void rapidFireKeepsTheLeftoverRecoilInsteadOfSnappingForward() {
        RecoilContinuity continuity = new RecoilContinuity();
        float residual = 0.0f;
        for (float sec = 0.0f; sec <= 0.09f; sec += 0.015f) {
            var out = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", sec), 1L, sec, 1.5f);
            residual = out.delta().get("weapon_anchor").rotationDeg.x;
        }
        assertTrue(residual > 0.3f, "第二發時前一發還沒歸位");
        var first = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", 0.0f), 2L, 0.0f, -1.5f);
        assertEquals(residual, first.delta().get("weapon_anchor").rotationDeg.x, 1e-4f);
        assertEquals(1.5f, first.rollDeg(), 1e-4f, "橫滾也從前一發接續");
        float previous = residual;
        for (float sec = 0.003f; sec <= 0.030f; sec += 0.003f) {
            float x = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", sec), 2L, sec, -1.5f)
                .delta().get("weapon_anchor").rotationDeg.x;
            // 舊偏移同時在回正，合計的最高點會比 30ms 略早，之後只容許極小回落
            assertTrue(sec <= 0.025f ? x > previous : x > previous - 0.1f, "從殘留位置繼續往上 " + sec);
            previous = x;
        }
        float own = ProceduralBlendLayer.fireDelta(anim, "fire", 0.030f).get("weapon_anchor").rotationDeg.x;
        assertTrue(previous > own + 0.3f, "峰值是疊加上去的");
        var done = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", 0.239f), 2L, 0.239f, -1.5f);
        assertEquals(0.0f, done.delta().get("weapon_anchor").rotationDeg.x, 0.02f, "最後回到原點");
    }

    @Test
    void stackedRecoilStaysBoundedAndRollNeverJumps() {
        RecoilContinuity continuity = new RecoilContinuity();
        float previousRoll = 0.0f;
        for (int ms = 0; ms < 3000; ms += 4) {
            int index = ms / 132;
            float sec = (ms - index * 132) / 1000.0f;
            var out = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", sec),
                1000L + index * 132L, sec, index % 2 == 0 ? 1.5f : -1.5f);
            float pitch = out.delta().get("weapon_anchor").rotationDeg.x;
            assertTrue(pitch < ProceduralBlendLayer.RECOIL_PITCH_DEG * 1.5f, "連射不會越疊越高 " + pitch);
            float roll = out.rollDeg() * Math.max(0.0f, Math.min(1.0f, pitch / ProceduralBlendLayer.RECOIL_PITCH_DEG));
            assertTrue(Math.abs(roll - previousRoll) < 0.8f, "橫滾不跳 @" + ms);
            previousRoll = roll;
        }
        continuity.reset();
        var fresh = continuity.apply(ProceduralBlendLayer.fireDelta(anim, "fire", 0.0f), 9000L, 0.0f, 1.5f);
        assertEquals(0.0f, fresh.delta().get("weapon_anchor").rotationDeg.x, 1e-4f);
    }

    @Test
    void recoilScaleChangesGraduallyWhileAiming() {
        assertEquals(0.40f, ProceduralBlendLayer.recoilAdsScale(0.0f), 1e-6f);
        assertEquals(0.72f, ProceduralBlendLayer.recoilAdsScale(1.0f), 1e-6f);
        for (int i = 1; i <= 100; i++) {
            float step = ProceduralBlendLayer.recoilAdsScale(i / 100.0f) - ProceduralBlendLayer.recoilAdsScale((i - 1) / 100.0f);
            assertTrue(step >= 0.0f && step < 0.01f);
        }
    }

    private static Map<String, BedrockKeyframeAnimator.BonePose> weaponAt(float x) {
        return Map.of("weapon_anchor",
            new BedrockKeyframeAnimator.BonePose(new Vector3f(x, 0, 0), new Vector3f(), new Vector3f(1)));
    }

    @Test
    void stateChangesBlendFromTheLastRenderedPose() {
        PoseContinuity continuity = new PoseContinuity();
        continuity.apply(weaponAt(0.0f), false, 0.016f, 1000L, false);
        float previous = 0.0f;
        long now = 1000L;
        for (int i = 0; i < 12; i++) {
            now += 16L;
            float x = continuity.apply(weaponAt(10.0f), true, 0.016f, now, false).get("weapon_anchor").position.x;
            assertTrue(x >= previous && x - previous < 2.5f, "平滑且單調 " + x);
            previous = x;
        }
        assertEquals(10.0f, previous, 1e-4f);
        assertEquals(0.0f, continuity.apply(weaponAt(0.0f), false, 0.016f, now + 16L, true)
            .get("weapon_anchor").position.x, 1e-4f, "抬槍起手不混成");
        assertEquals(5.0f, continuity.apply(weaponAt(5.0f), true, 0.016f, now + 2000L, false)
            .get("weapon_anchor").position.x, 1e-4f, "久未繪製的舊姿態作廢");
    }

    @Test
    void reloadProgressNeverStepsBackwardsOnLateSync() {
        assertEquals(0.50f, ReloadTimeline.monotonicProgress(0.50f, 0.46f), 1e-6f);
        assertEquals(0.55f, ReloadTimeline.monotonicProgress(0.50f, 0.55f), 1e-6f);
        assertEquals(0.02f, ReloadTimeline.monotonicProgress(0.95f, 0.02f), 1e-6f, "新的一輪要能重來");
    }

    @Test
    void sprintSwingsWithTheFootfallAtTheBottomOfEachDip() {
        // 步態相位鎖定 walkDist（GaitPhase）：軌道 1/4、3/4 處＝左／右腳落地＝擺到側邊極值且最低；0、1/2 處＝兩步中間（中線、最高）
        float len = anim.getClip("sprint").animationLength();
        var mid = anim.evaluateClip("sprint", 0.0f).get("weapon_anchor").position;
        var otherMid = anim.evaluateClip("sprint", len * 0.5f).get("weapon_anchor").position;
        var leftLand = anim.evaluateClip("sprint", len * 0.25f).get("weapon_anchor");
        var rightLand = anim.evaluateClip("sprint", len * 0.75f).get("weapon_anchor");
        assertEquals(0.0f, mid.distance(otherMid), 0.02f, "兩步中間都回到中線最高點");
        assertEquals(-0.42f, leftLand.position.y - mid.y, 0.03f, "左腳落地最低");
        assertEquals(-0.42f, rightLand.position.y - mid.y, 0.03f, "右腳落地最低");
        assertEquals(-1.25f, leftLand.position.x - mid.x, 0.03f, "左擺（擺幅不變）");
        assertEquals(1.25f, rightLand.position.x - mid.x, 0.03f, "右擺（擺幅不變）");
        assertTrue(leftLand.rotationDeg.z < rightLand.rotationDeg.z - 9.0f, "側邊滾轉 ±5.5°");
        for (int i = 0; i <= 100; i++) {
            var p = anim.evaluateClip("sprint", len * i / 100.0f).get("weapon_anchor").position;
            float dx = (p.x - mid.x) / 1.25f;
            // 垂直＝−|橫移|：y − 中線 ＝ −0.42·|sinθ|，x 偏移 ＝ 1.25·sinθ
            assertEquals(-0.42f * Math.abs(dx), p.y - mid.y, 0.03f, "U 型下沉軌跡 i=" + i);
        }
        assertEquals(len * 0.25f, WeaponHandling.sprintClipTime(com.provinggrounds.gun.GaitPhase.theta(0.0f, 0.0f), len), 1e-5f,
            "腳步聲（walkDist 整數點）對到落地那一格");
    }

    @Test
    void renderPipelineUsesTheContinuityLayers() throws java.io.IOException {
        String gun = java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        for (String needle : List.of("ViewmodelRecoilSpring.LOCAL.update(dtSec)", "POSE_CONTINUITY.apply",
            "monotonicProgress(lastReloadProgress", "HAND_RETRACT.begin(now)", "HAND_RETRACT.takeFinished(now)")) {
            assertTrue(gun.contains(needle), needle);
        }
    }
}
