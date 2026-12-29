package com.provinggrounds.lift;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 電梯升降曲線與呼叫排程（第 28 批）。 */
class LiftRulesTest {

    @Test
    void reachesGoalExactlyWithoutOvershoot() {
        for (double speed : new double[] { 0.05, 0.1, 0.3, 0.6, 1.0 }) {
            for (double goal : new double[] { 6, 5.03, 0.02, 0.3, 64, -12, -0.4 }) {
                double y = 0, v = 0;
                int t = 0;
                while ((y != goal || v != 0) && t++ < 5000) {
                    LiftMath.Motion m = LiftMath.step(y, v, goal, speed);
                    assertTrue(Math.abs(m.v()) <= speed + 1e-9);
                    assertTrue(Math.abs(m.y()) <= Math.abs(goal) + 1e-9, "衝過頭 " + m.y() + " > " + goal);
                    assertTrue(Math.abs(m.v() - v) <= 2 * LiftMath.ACCEL + 1e-9, "速度突變");
                    y = m.y();
                    v = m.v();
                }
                assertEquals(goal, y, 0.0);
                assertEquals(0, v, 0.0);
            }
        }
    }

    @Test
    void sixBlocksTakeAboutOneAndAHalfSeconds() {
        double y = 0, v = 0;
        int t = 0;
        while (y != 6) {
            LiftMath.Motion m = LiftMath.step(y, v, 6, 0.3);
            y = m.y();
            v = m.v();
            t++;
        }
        assertTrue(t > 20 && t < 40, "tick " + t);
    }

    @Test
    void reversesSmoothlyWhenGoalChanges() {
        double y = 0, v = 0;
        for (int i = 0; i < 15; i++) {
            LiftMath.Motion m = LiftMath.step(y, v, 20, 0.3);
            y = m.y();
            v = m.v();
        }
        int t = 0;
        while ((y != 1 || v != 0) && t++ < 500) {
            LiftMath.Motion m = LiftMath.step(y, v, 1, 0.3);
            assertTrue(Math.abs(m.v() - v) <= 2 * LiftMath.ACCEL + 1e-9);
            y = m.y();
            v = m.v();
        }
        assertEquals(1, y, 0.0);
    }

    @Test
    void emptyCarServesInOrderOfPress() {
        LiftQueue q = new LiftQueue();
        assertTrue(q.add(13, false));
        assertTrue(q.add(7, false));
        assertFalse(q.add(13, false), "重複按無效");
        assertEquals(13, q.next(1, 0, false), "空車先按先服務，不順路停");
        q.served(13);
        assertEquals(7, q.next(13, 0, false));
        q.served(7);
        assertNull(q.next(7, 0, false));
    }

    @Test
    void riderDestinationFirstAndCallsOnTheWay() {
        LiftQueue q = new LiftQueue();
        q.add(1, false);   // 樓下先按了
        q.add(19, true);   // 乘客要去最上面
        q.add(13, false);  // 路上有人按
        q.add(25, false);  // 比目的地更上面
        assertEquals(13, q.next(7, 0, true), "順路停");
        q.served(13);
        assertEquals(19, q.next(13, 0, true));
        q.served(19);
        assertEquals(1, q.next(19, 0, false), "乘客到了以後照先後");
    }

    @Test
    void sameDirectionBeforeReversing() {
        LiftQueue q = new LiftQueue();
        q.add(13, true);
        assertEquals(13, q.next(7, 0, true));
        q.add(1, true);
        q.add(19, true);
        assertEquals(13, q.next(8, 0.3, true));
        q.served(13);
        assertEquals(19, q.next(13, 0, true), "同方向的目的地先到完");
        q.served(19);
        assertEquals(1, q.next(19, 0, true));
    }

    @Test
    void doesNotStopWhereItCannotBrake() {
        LiftQueue q = new LiftQueue();
        q.add(19, true);
        q.next(1, 0, true);
        q.add(7, false);
        assertEquals(19, q.next(6.5, 0.3, true), "煞不住的那層先略過");
        assertTrue(q.has(7), "之後再接");
        assertEquals(7, q.next(4, 0.3, true));
    }

    @Test
    void removedFloorsLeaveTheQueue() {
        LiftQueue q = new LiftQueue();
        q.add(7, false);
        q.add(13, true);
        q.retain(new int[] { 1, 13 });
        assertArrayEquals(new int[] { 13 }, q.pending());
    }

    @Test
    void randomFloorIsStableAndCoversAll() {
        int[] seen = new int[5];
        for (long pos = 0; pos < 500; pos++) {
            int f = LiftMath.randomFloor(123456789L, pos, 5);
            assertEquals(f, LiftMath.randomFloor(123456789L, pos, 5));
            seen[f]++;
        }
        for (int n : seen) assertTrue(n > 50, "分佈太偏");
        assertEquals(-1, LiftMath.randomFloor(1, 1, 0));
    }

    @Test
    void floorsAndLabels() {
        assertArrayEquals(new int[] { 1, 7, 13 }, LiftMath.sorted(java.util.List.of(13, 1, 7, 7)));
        assertEquals(1, LiftMath.nearest(new int[] { 1, 7, 13 }, 5));
        assertEquals("2F", LiftMath.label(1));
        assertEquals(1, LiftMath.stopOfButton(2));
    }
}
