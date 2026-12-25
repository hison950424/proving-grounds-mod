package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 批 5 的純規則：彈藥上限與均分、圈外先跑還是先打藥、開箱佔用、跳傘選點。 */
class AiSurvivalRulesTest {

    private static final AiLanding.Rules RULES = new AiLanding.Rules(160, 60, 140, 180);
    private static final Vec3 EAST = new Vec3(1, 0, 0);

    private static AiLanding.Area area(double x, double z, int loot) { return new AiLanding.Area(new Vec3(x, 0, z), loot); }

    @Test
    void ammoLimitAndShare() {
        assertEquals(180, AiAmmoManager.limit(30));
        assertEquals(180, AiAmmoManager.limit(0));
        assertEquals(75, AiAmmoManager.shareAmount(150, 0, 180));
        assertEquals(0, AiAmmoManager.shareAmount(60, 0, 180));
        assertEquals(0, AiAmmoManager.shareAmount(150, 30, 180));
        assertEquals(0, AiAmmoManager.shareAmount(150, 0, 0));
    }

    @Test
    void zoneRunOrHeal() {
        assertTrue(AiZoneRun.urgent(10, 1, 8));
        assertFalse(AiZoneRun.urgent(20, 1, 8));
        assertFalse(AiZoneRun.urgent(1, 0, 8));
        assertTrue(AiZoneRun.healSaves(6, 20, 1, 10, List.of(new AiZoneRun.Med(3, 12))));
        assertFalse(AiZoneRun.healSaves(6, 20, 1, 30, List.of(new AiZoneRun.Med(3, 12))));
        assertFalse(AiZoneRun.healSaves(2, 20, 1, 10, List.of(new AiZoneRun.Med(3, 12))));
        assertFalse(AiZoneRun.healSaves(6, 20, 1, 10, List.of()));
    }

    @Test
    void crateLocks() {
        AiLoot.CrateLocks locks = new AiLoot.CrateLocks();
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        BlockPos p = BlockPos.ZERO;
        assertTrue(locks.acquire(p, a, 0));
        assertFalse(locks.acquire(p, b, 50));
        locks.release(p, b);
        assertFalse(locks.acquire(p, b, 60));
        assertTrue(locks.acquire(p, b, 100));
        locks.release(p, b);
        assertTrue(locks.acquire(p, a, 101));
    }

    @Test
    void landingSelection() {
        AiLanding.Area side = area(50, 100, 5), line = area(100, 0, 50), later = area(600, 80, 5);
        assertEquals(side.spot(), AiLanding.select(List.of(side, line), Vec3.ZERO, EAST, 1000, v -> 1e9, RULES, n -> 0).spot());
        // 側邊被佔：退到航線正下方；全被佔但前方還有：先等；快到尾端：挑離別隊最遠的
        assertEquals(line.spot(), AiLanding.select(List.of(side, line), Vec3.ZERO, EAST, 1000,
            v -> v.equals(side.spot()) ? 10 : 1e9, RULES, n -> 0).spot());
        assertNull(AiLanding.select(List.of(side, later), Vec3.ZERO, EAST, 1000,
            v -> v.equals(side.spot()) ? 10 : 1e9, RULES, n -> 0).spot());
        assertEquals(line.spot(), AiLanding.select(List.of(side, line), Vec3.ZERO, EAST, 140,
            v -> v.equals(side.spot()) ? 10 : 90, RULES, n -> 0).spot());
        assertNull(AiLanding.select(List.of(), Vec3.ZERO, EAST, 1000, v -> 1e9, RULES, n -> 0));
    }
}
