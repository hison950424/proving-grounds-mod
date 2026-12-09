package com.provinggrounds.ui;

import com.provinggrounds.core.WallMovementMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 第二批：窺探／攀爬鏡頭無瞬移、窺探接攀爬連續、身法後重新舉槍。 */
class V058ManeuverSmoothingTest {

    private static final long FRAME = 8_000_000L; // 125 FPS

    @Test
    void cameraNeverJumpsWhenEnteringOrLeavingAManeuver() {
        CameraContinuity c = new CameraContinuity();
        long t = 1_000_000_000L;
        double[] last = c.position(-1, 0, 65.6, 0, t);
        // 進入窺探：目標位置一幀內差 0.5 格
        double maxStep = 0;
        for (int i = 0; i < 30; i++) {
            t += FRAME;
            double[] now = c.position(3, 0.4, 65.9, 0, t);
            maxStep = Math.max(maxStep, Math.hypot(now[0] - last[0], now[1] - last[1]));
            last = now;
        }
        assertTrue(maxStep < 0.12, "單幀最大位移 " + maxStep);
        assertEquals(0.4, last[0], 1e-6);
        // 取消：同樣不跳
        t += FRAME;
        double[] drop = c.position(-1, 0.25, 65.9, 0, t);
        assertEquals(last[0], drop[0], 1e-6);
        assertEquals(last[1], drop[1], 1e-6);
    }

    @Test
    void settlesWithinTheRequestedTime() {
        assertTrue(CameraContinuity.DURATION_SEC >= 0.12f && CameraContinuity.DURATION_SEC <= 0.16f);
        assertEquals(1f, CameraContinuity.remaining(0f), 1e-6f);
        assertEquals(0f, CameraContinuity.remaining(CameraContinuity.DURATION_SEC), 1e-6f);
        assertTrue(CameraContinuity.remaining(CameraContinuity.DURATION_SEC / 2) < 0.2f, "Ease-Out：前段收得快");
    }

    @Test
    void realTeleportsAreNotSmoothed() {
        CameraContinuity c = new CameraContinuity();
        c.position(-1, 0, 64, 0, 1_000_000L);
        assertEquals(100.0, c.position(3, 100, 64, 0, 9_000_000L)[0], 1e-9);
    }

    @Test
    void yawPulledIntoTheWallConeIsBlended() {
        CameraContinuity c = new CameraContinuity();
        long t = 1_000_000_000L;
        c.yaw(-1, 170f, t);
        t += FRAME;
        float first = c.yaw(3, -150f, t); // 跨越 ±180 的 40° 拉回
        assertEquals(170f, ((first % 360) + 360) % 360, 1e-3f);
        t += 200_000_000L;
        assertEquals(-150f, c.yaw(3, -150f, t), 1e-3f);
    }

    @Test
    void peekSettlesInPointOneFiveSecondsWithEaseOut() {
        assertEquals(3, WallMovementMath.PEEK_SETTLE_TICKS);
        double a = WallMovementMath.peekSettleFactor(1);
        double b = WallMovementMath.peekSettleFactor(2);
        assertTrue(a > b - a && b - a > 1.0 - b, "每 tick 位移遞減");
        assertEquals(1.0, WallMovementMath.peekSettleFactor(3), 1e-9);
        assertEquals(0.0, WallMovementMath.peekSettleFactor(0), 1e-9);
    }

    @Test
    void mantleFromPeekStartsAtTheCurrentPeekArms() {
        for (float rise : new float[]{0.2f, 0.6f, 1.0f}) {
            assertArrayEquals(ClimbArmPose.peek(rise), ClimbArmPose.climbFromPeek(0f, rise), 1e-5f);
        }
        float[] prev = ClimbArmPose.climbFromPeek(0f, 1f);
        float lowest = prev[1];
        for (int i = 1; i <= 100; i++) {
            float[] k = ClimbArmPose.climbFromPeek(i / 100f, 1f);
            for (int j = 0; j < k.length; j++) assertTrue(Math.abs(k[j] - prev[j]) < 0.06f, "手臂軌跡不可跳格");
            if (i <= 30) assertTrue(k[1] > -0.5f, "起手段不可回到畫面下方");
            lowest = Math.min(lowest, k[1]);
            prev = k;
        }
        assertEquals(ClimbArmPose.climb(1f)[1], prev[1], 1e-5f);
    }

    @Test
    void redrawFiresOnceWhenAManeuverEndsWithAGun() {
        RedrawTrigger r = new RedrawTrigger();
        assertFalse(r.step(false, true));
        assertFalse(r.step(true, true));
        assertFalse(r.step(true, true));
        assertTrue(r.step(false, true));
        assertFalse(r.step(false, true));
        r.step(true, false);
        assertFalse(r.step(false, false), "沒拿槍不舉槍");
    }
}
