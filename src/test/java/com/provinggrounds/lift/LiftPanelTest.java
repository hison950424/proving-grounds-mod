package com.provinggrounds.lift;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 電梯車廂面板版面與 15 層上限。 */
class LiftPanelTest {

    @Test
    void everyButtonIsInsideThePanelAndNoneOverlap() {
        for (int a = 0; a < LiftPanel.COUNT; a++) {
            LiftPanel.Rect r = LiftPanel.rect(a);
            assertTrue(r.x0() >= 1 && r.x1() <= LiftPanel.WIDTH - 1 && r.y0() >= 1 && r.y1() <= LiftPanel.HEIGHT - 1, "按鈕 " + a + " 超出面板");
            for (int b = a + 1; b < LiftPanel.COUNT; b++) {
                LiftPanel.Rect o = LiftPanel.rect(b);
                boolean apart = r.x1() <= o.x0() || o.x1() <= r.x0() || r.y1() <= o.y0() || o.y1() <= r.y0();
                assertTrue(apart, "按鈕 " + a + " 與 " + b + " 重疊");
            }
        }
        LiftPanel.Rect h = LiftPanel.HEADER;
        for (int b = 0; b < LiftPanel.COUNT; b++) assertTrue(LiftPanel.rect(b).y1() < h.y0(), "按鈕壓到顯示窗 " + b);
    }

    @Test
    void floorsRiseFromBottomLeftAndDoorKeysAreBelow() {
        assertEquals("1", LiftPanel.label(0));
        assertEquals("15", LiftPanel.label(14));
        assertTrue(LiftPanel.rect(0).x0() < LiftPanel.rect(1).x0() && LiftPanel.rect(1).x0() < LiftPanel.rect(2).x0());
        assertTrue(LiftPanel.rect(0).y0() < LiftPanel.rect(3).y0(), "高樓層在上");
        assertTrue(LiftPanel.rect(LiftPanel.OPEN).y1() < LiftPanel.rect(0).y0());
        assertTrue(LiftPanel.rect(LiftPanel.OPEN).x1() < LiftPanel.rect(LiftPanel.CLOSE).x0());
    }

    @Test
    void hitCoversGapsWithoutAmbiguity() {
        for (int b = 0; b < LiftPanel.COUNT; b++) {
            LiftPanel.Rect r = LiftPanel.rect(b);
            assertEquals(b, LiftPanel.hit(r.cx(), r.cy()));
            assertEquals(b, LiftPanel.hit(r.x0() + 0.01, r.y0() + 0.01));
            assertEquals(b, LiftPanel.hit(r.x1() - 0.01, r.y1() - 0.01));
        }
        // 兩顆之間 1 像素的縫：落在哪一半就算哪一顆
        assertEquals(0, LiftPanel.hit(5.4, 7));
        assertEquals(1, LiftPanel.hit(5.6, 7));
        assertEquals(-1, LiftPanel.hit(0.2, 15), "面板邊框不是按鈕");
        assertEquals(-1, LiftPanel.hit(7.5, 27.5), "顯示窗不是按鈕");
    }

    @Test
    void floorIndexOnlyForExistingFloors() {
        assertEquals(3, LiftPanel.floorIndex(3, 5));
        assertEquals(-1, LiftPanel.floorIndex(5, 5), "沒有第 6 層，空按鈕");
        assertEquals(-1, LiftPanel.floorIndex(LiftPanel.OPEN, 15), "門鈕不是樓層");
    }

    /** 站在底座格中心看向四個方向的牆，準心對著面板中央都該打到中央。 */
    @Test
    void projectHitsCentreOnAllFourWalls() {
        int[][] sides = { { 0, -1 }, { 1, 0 }, { 0, 1 }, { -1, 0 } };
        for (int[] s : sides) {
            double cx = 10.5, cz = 20.5, surface = 64, ey = surface + 1.62;
            double midY = surface + LiftPanel.BOTTOM + LiftPanel.HEIGHT / 32.0, run = LiftPanel.faceOffset();
            double dy = midY - ey, len = Math.sqrt(run * run + dy * dy);
            double[] hit = LiftPanel.project(cx, cz, s[0], s[1], surface, cx, ey, cz, s[0] * run / len, dy / len, s[1] * run / len);
            assertNotNull(hit, "朝 " + s[0] + "," + s[1] + " 沒打到面板");
            assertEquals(LiftPanel.WIDTH / 2, hit[0], 0.01);
            assertEquals(LiftPanel.HEIGHT / 2, hit[1], 0.01);
            assertEquals(len, hit[2], 1e-6);
        }
    }

    @Test
    void projectRejectsBackwardsTooFarAndOutOfBounds() {
        double[] ok = LiftPanel.project(0.5, 0.5, 0, -1, 64, 0.5, 65.0, 0.5, 0, 0, -1);
        assertNotNull(ok);
        assertNull(LiftPanel.project(0.5, 0.5, 0, -1, 64, 0.5, 65.0, 0.5, 0, 0, 1), "背對面板");
        assertNull(LiftPanel.project(0.5, 0.5, 0, -1, 64, 0.5, 65.0, 6.5, 0, 0, -1), "太遠");
        assertNull(LiftPanel.project(0.5, 0.5, 0, -1, 64, 5.5, 65.0, 0.5, 0, 0, -1), "偏出面板左右");
        assertNull(LiftPanel.project(0.5, 0.5, 0, -1, 64, 0.5, 66.5, 0.5, 0, 0, -1), "高過面板");
    }

    @Test
    void rightHandIsPositiveXWhenFacingEachWall() {
        // 站在牆前面對牆：往右看（水平轉向右手邊）應該打到面板 x 較大處
        int[][] sides = { { 0, -1 }, { 1, 0 }, { 0, 1 }, { -1, 0 } };
        for (int[] s : sides) {
            double ex = 0.5, ez = 0.5, surface = 64, ey = surface + 1.0;
            // 右手邊單位向量 (−sz, sx)
            double ux = -s[1], uz = s[0];
            double[] left = LiftPanel.project(0.5, 0.5, s[0], s[1], surface, ex - ux * 0.2, ey, ez - uz * 0.2, s[0], 0, s[1]);
            double[] right = LiftPanel.project(0.5, 0.5, s[0], s[1], surface, ex + ux * 0.2, ey, ez + uz * 0.2, s[0], 0, s[1]);
            assertNotNull(left);
            assertNotNull(right);
            assertTrue(right[0] > left[0] + 3, "右手邊 x 要比較大：" + left[0] + " vs " + right[0]);
        }
    }

    @Test
    void trimFloorsKeepsBottomAndTopAndNeverExceedsLimit() {
        for (int n = 1; n <= 40; n++) {
            int[] floors = new int[n];
            for (int i = 0; i < n; i++) floors[i] = i * 5;
            int[] out = LiftMath.trimFloors(floors);
            assertTrue(out.length <= LiftMath.MAX_STOPS);
            assertEquals(Math.min(n, LiftMath.MAX_STOPS), out.length);
            assertEquals(floors[0], out[0]);
            assertEquals(floors[n - 1], out[out.length - 1]);
            for (int i = 1; i < out.length; i++) assertTrue(out[i] > out[i - 1], "重複或亂序 n=" + n);
        }
    }

    @Test
    void sortedLimitsToFifteenLowest() {
        List<Integer> ys = new ArrayList<>();
        for (int i = 20; i >= 1; i--) ys.add(i * 6);
        ys.add(6);
        int[] s = LiftMath.sorted(ys);
        assertEquals(LiftMath.MAX_STOPS, s.length);
        assertEquals(6, s[0]);
        assertEquals(15 * 6, s[14]);
    }
}
