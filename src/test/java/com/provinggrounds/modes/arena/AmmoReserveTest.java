package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 有限備彈：一份備彈 = 彈匣容量 × 2.5，無條件進位（第 8 批）。 */
class AmmoReserveTest {

    @Test
    void reserveIsTwoAndHalfMagazinesRoundedUp() {
        assertEquals(75, AmmoReserve.reserveFor(30));
        assertEquals(63, AmmoReserve.reserveFor(25)); // 62.5 進位
        assertEquals(3, AmmoReserve.reserveFor(1));   // 2.5 進位
        assertEquals(13, AmmoReserve.reserveFor(5));  // 12.5 進位
        assertEquals(100, AmmoReserve.reserveFor(40));
    }

    @Test
    void magazineNeverBelowOne() {
        assertEquals(3, AmmoReserve.reserveFor(0));
        assertEquals(3, AmmoReserve.reserveFor(-5));
    }
}
