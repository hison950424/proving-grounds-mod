package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 遠距狙擊應變門檻、掐雷時間、溜冰鞋滑行的規則。 */
class AiGadgetRulesTest {

    @Test
    void dodgesOnlyBeyondOwnRange() {
        double rifle = AiAntiSniper.effectiveRange("rifle"), smg = AiAntiSniper.effectiveRange("smg");
        assertFalse(AiAntiSniper.shouldDodge(40, rifle, false, 1f, false), "步槍 40 格照常對槍");
        assertFalse(AiAntiSniper.shouldDodge(46, rifle, false, 1f, false), "不再有 45 格門檻：射程內就還擊");
        assertTrue(AiAntiSniper.shouldDodge(125, rifle, false, 1f, false), "超出步槍射程要躲");
        assertFalse(AiAntiSniper.shouldDodge(70, smg, false, 1f, false));
        assertTrue(AiAntiSniper.shouldDodge(71, smg, false, 1f, false), "超出衝鋒槍射程要躲");
        assertTrue(AiAntiSniper.shouldDodge(31, AiAntiSniper.effectiveRange(""), false, 1f, false), "手上沒槍也要躲");
    }

    @Test
    void marksmanDuelsWhileHealthy() {
        double sniper = AiAntiSniper.effectiveRange("sniper");
        assertFalse(AiAntiSniper.shouldDodge(80, sniper, true, 0.7f, true));
        assertTrue(AiAntiSniper.shouldDodge(80, sniper, true, 0.69f, true), "血量不到七成就不對狙");
    }

    @Test
    void cookedGrenadeNeverBurstsInFlight() {
        for (double h = 6; h <= 16; h++) {
            for (boolean high : new boolean[] { false, true }) {
                int flight = AiBallistics.openFlightTicks(h, -1.6, 1.1, 0.07, high);
                assertTrue(flight > 0, "M67 丟得到 " + h + " 格");
                int hold = AiCombat.cookHoldTicks(5, 50, flight);
                assertTrue(hold >= 5, "至少握完預備時間才丟得出去");
                int left = 50 - (hold - 5);
                assertTrue(left >= Math.min(50, flight + AiCombat.COOK_BUFFER), "落地前不會爆：" + h);
                if (flight + AiCombat.COOK_BUFFER < 50) assertEquals(flight + AiCombat.COOK_BUFFER, left, "落地後馬上爆：" + h);
            }
        }
    }

    @Test
    void outOfReachIsNotCooked() {
        assertEquals(-1, AiBallistics.openFlightTicks(60, 0, 1.1, 0.07, false));
        assertEquals(5, AiCombat.cookHoldTicks(5, 50, -1));
        assertEquals(5, AiCombat.cookHoldTicks(5, 50, 60));
    }

    @Test
    void skatesAccelerateAndTurnSlowly() {
        double speed = AiPranks.SKATE_START;
        for (int i = 0; i < 200; i++) {
            double next = AiPranks.skateSpeed(speed);
            assertTrue(next >= speed && next <= AiPranks.SKATE_MAX);
            speed = next;
        }
        assertEquals(AiPranks.SKATE_MAX, speed, 1.0e-9);
        Vec3 turned = AiPranks.skateTurn(new Vec3(1, 0, 0), new Vec3(0, 0, 1));
        assertEquals(1, turned.length(), 1.0e-6);
        assertTrue(turned.x > turned.z && turned.z > 0, "一 tick 只轉一點");
        assertEquals(1, AiPranks.skateTurn(new Vec3(1, 0, 0), new Vec3(-1, 0, 0)).length(), 1.0e-6);
    }

    @Test
    void sniperShooterAlwaysForcesCoverUnlessHealthyDuel() {
        double rifle = AiAntiSniper.effectiveRange("rifle");
        assertTrue(AiAntiSniper.shouldDodge(20, rifle, false, 1f, true), "對方拿狙擊槍：不看距離都進掩體");
        assertFalse(AiAntiSniper.shouldDodge(80, AiAntiSniper.effectiveRange("sniper"), true, 0.9f, true), "能對狙且血量夠");
        assertTrue(AiAntiSniper.shouldDodge(80, AiAntiSniper.effectiveRange("sniper"), true, 0.5f, true));
    }
}
