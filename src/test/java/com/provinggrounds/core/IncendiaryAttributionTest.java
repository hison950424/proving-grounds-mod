package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 燃燒彈餘火擊殺算給投擲者的條件。 */
class IncendiaryAttributionTest {

    @Test
    void creditsThrowerOnlyForLingeringFire() {
        long expire = 1000 + IncendiaryAttributionTracker.WINDOW_TICKS;
        assertTrue(IncendiaryAttributionTracker.credits(false, true, 1000, expire));
        assertTrue(IncendiaryAttributionTracker.credits(false, true, expire, expire), "剛好 5 秒還算");
        assertFalse(IncendiaryAttributionTracker.credits(false, true, expire + 1, expire), "超過 5 秒不算");
        assertFalse(IncendiaryAttributionTracker.credits(true, true, 1000, expire), "別人補刀算補刀的人");
        assertFalse(IncendiaryAttributionTracker.credits(false, false, 1000, expire), "摔死、毒圈不算");
    }
}
