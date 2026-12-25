package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 計劃書 34 階段 1：容量與放得下幾個。 */
class CapacityTest {

    @Test
    void capacityByLevel() {
        assertEquals(250, Capacity.capacityFor(0));
        assertEquals(400, Capacity.capacityFor(1));
        assertEquals(550, Capacity.capacityFor(2));
        assertEquals(700, Capacity.capacityFor(3));
        assertEquals(700, Capacity.capacityFor(9));
    }

    @Test
    void fitCountLimits() {
        assertEquals(12, Capacity.fitCount(100, 8, 99));
        assertEquals(0, Capacity.fitCount(7.9, 8, 5));
        assertEquals(5, Capacity.fitCount(1000, 0.4, 5));
        assertEquals(5, Capacity.fitCount(-3, 0, 5));      // 沒重量的物品不受限
        assertEquals(0, Capacity.fitCount(-3, 8, 5));
    }
}
