package com.provinggrounds.ui;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V066RetractContinuitySprintTest.java  目的: 飛撲收尾時雙手先完全收出畫面。 */
class V066RetractContinuitySprintTest {

    /** 第一人稱手部垂直視角 70 度：深度 d 處的畫面下緣在 y = -d * tan(35°)。 */
    private static final float EDGE = (float) Math.tan(Math.toRadians(35.0));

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

}
