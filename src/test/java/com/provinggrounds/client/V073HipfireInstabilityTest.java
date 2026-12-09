package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.HipfireInstability;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V073HipfireInstabilityTest.java
 * 目的: 腰射後座彈簧脈衝：擊發瞬間 40ms 內到峰值、槍口震偏方向跟實際彈道一致、連射殘餘疊加、
 *       欠阻尼回彈後收斂靜止、沒開火完全不動、開鏡不晃、雙手剛性跟隨。
 */
class V073HipfireInstabilityTest {

    private static final Vec3 NORTH = new Vec3(0.0, 0.0, -1.0);

    /** 從 NORTH 往右（東）偏 rightDeg、往上偏 upDeg 的方向。 */
    private static Vec3 deviated(double rightDeg, double upDeg) {
        return new Vec3(Math.tan(Math.toRadians(rightDeg)), Math.tan(Math.toRadians(upDeg)), -1.0).normalize();
    }

    private static HipfireInstability fresh() {
        return new HipfireInstability(new Random(7L));
    }

    private static HipfireInstability.Offset run(HipfireInstability s, long fromMs, long toMs, float acc, float hip) {
        HipfireInstability.Offset last = HipfireInstability.Offset.ZERO;
        for (long t = fromMs; t < toMs; t += 4) last = s.update(0.004f, t, acc, hip);
        return last;
    }

    @Test
    void deviationSplitsIntoRightAndUp() {
        float[] d = HipfireInstability.deviationDeg(NORTH, deviated(2.0, -1.5));
        assertEquals(2.0f, d[0], 0.05f);
        assertEquals(-1.5f, d[1], 0.05f);
    }

    @Test
    void silentWithoutShots() {
        HipfireInstability s = fresh();
        for (long t = 0; t < 2000; t += 16) assertTrue(s.update(0.016f, t, 0.9f, 1f).isZero(), "沒開火不能有緩慢偏移或手抖");
    }

    @Test
    void eachShotKicksBackAndUpWithinFortyMillisecondsThenSpringsBack() {
        assertTrue(HipfireInstability.PEAK_TIME_SEC > 0.02f && HipfireInstability.PEAK_TIME_SEC < 0.04f,
            "峰值時間 " + HipfireInstability.PEAK_TIME_SEC);
        HipfireInstability s = fresh();
        s.onShotSent(0L, NORTH, false);
        float peakPitch = 0f, peakBack = 0f, minPitch = 0f;
        long peakAt = 0L;
        for (long t = 0; t < 600; t += 4) {
            var o = s.update(0.004f, t, 0f, 1f);
            if (o.pitchDeg() > peakPitch) { peakPitch = o.pitchDeg(); peakAt = t; }
            peakBack = Math.max(peakBack, o.backPx());
            minPitch = Math.min(minPitch, o.pitchDeg());
        }
        assertTrue(peakAt <= 44L, "槍口 40ms 內被震到最高 " + peakAt);
        assertTrue(peakPitch > 1.2f, "槍口上跳 " + peakPitch);
        assertTrue(peakBack > 0.35f, "槍身被往後頂 " + peakBack);
        assertTrue(minPitch < -0.1f, "欠阻尼：拉回時略為過頭 " + minPitch);
        assertTrue(run(s, 600L, 1500L, 0f, 1f).isZero(), "停火後收斂到完全靜止");
    }

    @Test
    void muzzleIsKnockedTowardTheActualBulletDeviation() {
        HipfireInstability right = fresh();
        HipfireInstability left = fresh();
        right.onShotSent(1000L, NORTH, false);
        left.onShotSent(1000L, NORTH, false);
        assertTrue(right.onShotTraced(1000L, deviated(3.0, 0.0), 0.5f));
        assertTrue(left.onShotTraced(1000L, deviated(-3.0, 0.0), 0.5f));
        var r = run(right, 1000L, 1032L, 0.5f, 1f);
        var l = run(left, 1000L, 1032L, 0.5f, 1f);
        // 同一個亂數種子：差別只來自彈道偏移
        assertTrue(r.yawDeg() < l.yawDeg() - 3.0f, "子彈往右偏 → 槍口朝右（yaw 較負）r=" + r + " l=" + l);
        assertTrue(r.rollDeg() < l.rollDeg() - 3.0f, "往右偏 → 槍頂向右傾 r=" + r + " l=" + l);
    }

    @Test
    void rapidFireStacksResidualMotionAndHeatAmplifies() {
        HipfireInstability single = fresh();
        single.onShotSent(0L, NORTH, false);
        float singlePeak = 0f;
        for (long t = 0; t < 300; t += 4) singlePeak = Math.max(singlePeak, single.update(0.004f, t, 0f, 1f).pitchDeg());

        HipfireInstability burst = fresh();
        float burstPeak = 0f;
        for (long t = 0; t < 300; t += 4) {
            if (t % 20 == 0 && t <= 80) burst.onShotSent(t, NORTH, false);
            burstPeak = Math.max(burstPeak, burst.update(0.004f, t, 0f, 1f).pitchDeg());
        }
        assertTrue(burstPeak > singlePeak * 1.15f, "前一發殘餘與下一發疊加 single=" + singlePeak + " burst=" + burstPeak);
        assertTrue(burstPeak <= HipfireInstability.MAX_ANGLE_DEG + 1e-3f, "疊加有上限");

        HipfireInstability hot = fresh();
        hot.update(0.004f, 0L, 1.0f, 1f);
        hot.onShotSent(0L, NORTH, false);
        float hotPeak = 0f;
        for (long t = 4; t < 300; t += 4) hotPeak = Math.max(hotPeak, hot.update(0.004f, t, 1.0f, 1f).pitchDeg());
        assertTrue(hotPeak > singlePeak * 1.5f, "後座累積越高脈衝越大 cold=" + singlePeak + " hot=" + hotPeak);
    }

    @Test
    void adsAndDryFireDoNotKick() {
        HipfireInstability s = fresh();
        s.onShotSent(1000L, NORTH, true);
        assertFalse(s.onShotTraced(1030L, deviated(1.0, 0.0), 0.3f), "開鏡不記");
        assertTrue(run(s, 1000L, 1200L, 0f, 1f).isZero(), "開鏡不施加脈衝");
        s.onShotSent(2000L, NORTH, false);
        assertFalse(s.onShotTraced(4000L, deviated(1.0, 0.0), 0.3f), "超過時間窗不對應");
        s.onShotSent(5000L, NORTH, false);
        assertFalse(s.onShotTraced(5030L, deviated(40.0, 0.0), 0.3f), "夾角過大不對應");
    }

    @Test
    void adsHidesTheShake() {
        HipfireInstability s = fresh();
        s.onShotSent(0L, NORTH, false);
        s.onShotTraced(30L, deviated(3.0, 3.0), 1.0f);
        assertTrue(run(s, 30L, 200L, 1.0f, 0.0f).isZero());
    }

    private static Matrix4f m(BedrockKeyframeAnimator.BonePose p) {
        return new Matrix4f().translate(p.position)
            .rotateZ((float) Math.toRadians(p.rotationDeg.z))
            .rotateY((float) Math.toRadians(p.rotationDeg.y))
            .rotateX((float) Math.toRadians(p.rotationDeg.x));
    }

    @Test
    void handsFollowTheShakingGunRigidly() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        Map<String, BedrockKeyframeAnimator.BonePose> idle = anim.evaluateClip("idle", 0.0f);
        var off = new HipfireInstability.Offset(3.0f, -2.5f, -3.0f, 0.5f);
        for (float side : new float[] { 1.0f, -1.0f }) {
            var shaken = ProceduralBlendLayer.applyHipInstability(idle, off, side);
            assertNotSame(idle, shaken);
            assertEquals(idle.get("weapon_anchor").position.x, shaken.get("weapon_anchor").position.x, 1e-4f);
            assertEquals(0.5f, shaken.get("weapon_anchor").position.z - idle.get("weapon_anchor").position.z, 1e-4f, "向後頂");
            assertEquals(-2.5f * side, shaken.get("weapon_anchor").rotationDeg.y - idle.get("weapon_anchor").rotationDeg.y, 1e-3f);
            for (String arm : new String[] { "right_arm", "left_arm" }) {
                Vector3f before = new Matrix4f(m(idle.get("weapon_anchor"))).invert().mul(m(idle.get(arm)))
                    .transformPosition(new Vector3f(0f, -3f, 2f));
                Vector3f after = new Matrix4f(m(shaken.get("weapon_anchor"))).invert().mul(m(shaken.get(arm)))
                    .transformPosition(new Vector3f(0f, -3f, 2f));
                assertEquals(0.0f, before.distance(after), 0.01f, arm + " 握姿不變");
            }
        }
        assertSame(idle, ProceduralBlendLayer.applyHipInstability(idle, HipfireInstability.Offset.ZERO, 1.0f));
    }
}
