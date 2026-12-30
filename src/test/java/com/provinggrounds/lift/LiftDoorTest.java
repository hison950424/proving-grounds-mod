package com.provinggrounds.lift;

import com.provinggrounds.lift.LiftDoor.Phase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 電梯滑門的開關規則（第 32 批）。 */
class LiftDoorTest {

    private static int run(LiftDoor d, Phase until, int max) {
        for (int i = 1; i <= max; i++) {
            d.tick(false);
            if (d.phase() == until) return i;
        }
        return fail("等不到 " + until);
    }

    @Test
    void opensWaitsAndClosesByItself() {
        LiftDoor d = new LiftDoor();
        assertTrue(d.shut() && d.cells().solid());
        d.open(60);
        for (int i = 1; i < LiftDoor.PASS_TICK; i++) { d.tick(false); assertTrue(d.cells().solid(), "還沒開到一半不能通過"); }
        d.tick(false);
        assertFalse(d.cells().solid());
        run(d, Phase.OPEN, LiftDoor.OPEN_TICKS);
        assertEquals(61, run(d, Phase.CLOSING, 100));
        assertFalse(d.cells().solid());
        assertEquals(LiftDoor.CLOSE_TICKS, run(d, Phase.SHUT, 50));
        for (int i = 0; i < 100; i++) d.tick(false);
        assertTrue(d.shut(), "沒人叫就不會自己開");
        d.open(20); // 關門後再按一次
        assertEquals(LiftDoor.OPEN_TICKS, run(d, Phase.OPEN, 50));
    }

    /** 車內關門鈕：不等倒數；被擋住仍會重新打開。 */
    @Test
    void closeButtonSkipsCountdownButStaysSafe() {
        LiftDoor d = new LiftDoor();
        d.open(200);
        run(d, Phase.OPEN, 20);
        d.closeNow();
        assertEquals(1, run(d, Phase.CLOSING, 5));
        d.tick(true); // 有人擋著
        assertTrue(d.phase().wide(), "被擋住要重新打開");
        assertFalse(d.cells().solid());
    }

    /** 門從可以通過到全關之前，任何時候有人擋著都不會變成會擋人的狀態。 */
    @Test
    void neverShutsOnSomeone() {
        for (int at = 0; at < LiftDoor.CLOSE_TICKS; at++) {
            LiftDoor d = new LiftDoor();
            d.open(0);
            run(d, Phase.CLOSING, 100);
            for (int i = 0; i < at; i++) d.tick(false);
            assertTrue(d.tick(true), "有人擋著要重新打開");
            for (int i = 0; i < 300; i++) {
                d.tick(true);
                assertFalse(d.cells().solid(), "關到第 " + at + " tick 被擋");
            }
            assertEquals(Phase.OPEN, d.phase());
            run(d, Phase.SHUT, 100); // 人走了照樣關
        }
    }

    @Test
    void pressingAgainWhileClosingReopens() {
        LiftDoor d = new LiftDoor();
        d.open(0);
        run(d, Phase.CLOSING, 100);
        d.tick(false);
        d.open(40);
        assertEquals(Phase.OPENING, d.phase());
        assertFalse(d.cells().solid());
        run(d, Phase.OPEN, LiftDoor.OPEN_TICKS);
        assertTrue(run(d, Phase.CLOSING, 100) >= 40);
    }

    /** 讀檔時門停在哪種狀態，最後都會關好。 */
    @Test
    void resumesFromSavedBlocks() {
        for (Phase p : Phase.values()) {
            LiftDoor d = new LiftDoor();
            d.resume(p);
            for (int i = 0; i < 40; i++) d.tick(false);
            assertTrue(d.shut() && d.cells() == Phase.SHUT, p.toString());
        }
    }
}
