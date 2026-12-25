package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 計劃書 42：線性距離減傷。 */
class GunFalloffTest {

    @Test
    void linearBetweenStartAndEnd() {
        assertEquals(1.0, GunBalance.linearFalloff(20, 20, 60, 0.4), 1e-9);
        assertEquals(0.7, GunBalance.linearFalloff(40, 20, 60, 0.4), 1e-9);
        assertEquals(0.4, GunBalance.linearFalloff(60, 20, 60, 0.4), 1e-9);
        assertEquals(0.4, GunBalance.linearFalloff(250, 20, 60, 0.4), 1e-9);
        assertEquals(1.0, GunBalance.linearFalloff(5, 20, 60, 0.4), 1e-9);
    }
}
