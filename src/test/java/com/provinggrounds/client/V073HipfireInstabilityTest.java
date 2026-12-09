package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.HipfireInstability;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V073HipfireInstabilityTest.java
 * 目的: 腰射連射持槍不穩：槍口朝實際彈道偏移方向、幅度隨累積放大、停火隨冷卻回穩、開鏡不晃、雙手剛性跟隨。
 */
class V073HipfireInstabilityTest {

    private static final Vec3 NORTH = new Vec3(0.0, 0.0, -1.0);

    /** 從 NORTH 往右（東）偏 rightDeg、往上偏 upDeg 的方向。 */
    private static Vec3 deviated(double rightDeg, double upDeg) {
        return new Vec3(Math.tan(Math.toRadians(rightDeg)), Math.tan(Math.toRadians(upDeg)), -1.0).normalize();
    }

    private static HipfireInstability.Offset run(HipfireInstability s, long fromMs, long toMs, float acc, float hip) {
        HipfireInstability.Offset last = HipfireInstability.Offset.ZERO;
        for (long t = fromMs; t <= toMs; t += 16) last = s.update(0.016f, t, acc, hip);
        return last;
    }

    @Test
    void deviationSplitsIntoRightAndUp() {
        float[] d = HipfireInstability.deviationDeg(NORTH, deviated(2.0, -1.5));
        assertEquals(2.0f, d[0], 0.05f);
        assertEquals(-1.5f, d[1], 0.05f);
    }

    @Test
    void muzzleFollowsTheActualBulletDeviation() {
        HipfireInstability s = new HipfireInstability();
        s.onShotSent(1000L, NORTH, false);
        assertTrue(s.onShotTraced(1040L, deviated(3.0, 2.0), 0.5f));
        // 取在手抖過零附近不重要：比較方向即可
        HipfireInstability.Offset o = run(s, 1040L, 1120L, 0.5f, 1.0f);
        assertTrue(o.yawDeg() < -1.5f, "子彈往右偏 → 槍口朝右（yaw 負）" + o);
        assertTrue(o.pitchDeg() > 1.0f, "子彈往上偏 → 槍口上抬 " + o);
        assertTrue(o.rollDeg() < -1.5f, "往右偏 → 槍頂向右傾 " + o);
    }

    @Test
    void adsShotsAndUnmatchedTracesAreIgnored() {
        HipfireInstability s = new HipfireInstability();
        s.onShotSent(1000L, NORTH, true);
        assertFalse(s.onShotTraced(1030L, deviated(1.0, 0.0), 0.3f), "開鏡不記");
        s.onShotSent(2000L, NORTH, false);
        assertFalse(s.onShotTraced(4000L, deviated(1.0, 0.0), 0.3f), "超過時間窗不對應");
        s.onShotSent(5000L, NORTH, false);
        assertFalse(s.onShotTraced(5030L, deviated(40.0, 0.0), 0.3f), "夾角過大不對應");
    }

    @Test
    void shakeGrowsWithAccumulationAndSettlesWhenItCoolsDown() {
        HipfireInstability cold = new HipfireInstability();
        HipfireInstability hot = new HipfireInstability();
        // 手抖幅度：無射擊、只看累積值
        float coldPeak = 0f, hotPeak = 0f;
        for (long t = 0; t < 2000; t += 16) {
            coldPeak = Math.max(coldPeak, Math.abs(cold.update(0.016f, t, 0.1f, 1f).rollDeg()));
            hotPeak = Math.max(hotPeak, Math.abs(hot.update(0.016f, t, 0.9f, 1f).rollDeg()));
        }
        assertTrue(hotPeak > coldPeak * 4f, "累積越高晃越大 cold=" + coldPeak + " hot=" + hotPeak);

        HipfireInstability s = new HipfireInstability();
        s.onShotSent(0L, NORTH, false);
        s.onShotTraced(30L, deviated(-4.0, 3.0), 0.8f);
        HipfireInstability.Offset firing = run(s, 30L, 300L, 0.8f, 1f);
        assertTrue(Math.abs(firing.yawDeg()) > 2.0f);
        // 累積冷卻歸零後完全回穩
        HipfireInstability.Offset settled = run(s, 300L, 1800L, 0.0f, 1f);
        assertEquals(0.0f, settled.pitchDeg(), 0.02f);
        assertEquals(0.0f, settled.yawDeg(), 0.02f);
        assertEquals(0.0f, settled.rollDeg(), 0.02f);
    }

    @Test
    void adsHidesTheShake() {
        HipfireInstability s = new HipfireInstability();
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
        var off = new HipfireInstability.Offset(3.0f, -2.5f, -3.0f);
        for (float side : new float[] { 1.0f, -1.0f }) {
            var shaken = ProceduralBlendLayer.applyHipInstability(idle, off, side);
            assertNotSame(idle, shaken);
            assertEquals(idle.get("weapon_anchor").position.x, shaken.get("weapon_anchor").position.x, 1e-4f);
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
