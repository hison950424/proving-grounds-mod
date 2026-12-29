package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 第 21 批：熱點與焦土廢城的箱子生成機率。 */
class LootSpawnerChanceTest {

    @Test
    void baseAndHotAndWasteland() {
        assertEquals(0.65, LootSpawner.spawnChance(0.65, false, 0.75, false, 1.35), 1e-9);
        assertEquals(0.8775, LootSpawner.spawnChance(0.65, false, 0.75, true, 1.35), 1e-9);
        assertEquals(0.4875, LootSpawner.spawnChance(0.65, true, 0.75, false, 1.35), 1e-9);
        assertEquals(0.658125, LootSpawner.spawnChance(0.65, true, 0.75, true, 1.35), 1e-9);
    }

    @Test
    void neverAboveOne() {
        assertEquals(1.0, LootSpawner.spawnChance(0.9, false, 1.0, true, 3.0), 1e-9);
        assertEquals(0.0, LootSpawner.spawnChance(0.0, false, 1.0, true, 3.0), 1e-9);
    }
}
