package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2 [P2-06] APEX 進化護甲對應七大槍種身體單發傷害區間與爆頭倍率驗證。
 */
final class GunBalancePhase2Test {

    private static GunBalance.Stats stats(String type, int rpm) {
        return new GunBalance.Stats(type, rpm, 10.0f, 1, 1.5f, List.of(), 30);
    }

    private static void assertBand(String type, int rpmLow, int rpmHigh, double minBody, double maxBody, float headMult) {
        var low = GunBalance.tuningFor(stats(type, rpmLow), 90);
        var high = GunBalance.tuningFor(stats(type, rpmHigh), 90);
        assertEquals(headMult, low.headMultiplier(), 1e-5f, type + " low rpm head mult");
        assertEquals(headMult, high.headMultiplier(), 1e-5f, type + " high rpm head mult");
        assertTrue(low.bodyDamage() >= minBody - 1e-6 && low.bodyDamage() <= maxBody + 1e-6,
            type + " low rpm body=" + low.bodyDamage());
        assertTrue(high.bodyDamage() >= minBody - 1e-6 && high.bodyDamage() <= maxBody + 1e-6,
            type + " high rpm body=" + high.bodyDamage());
        assertTrue(low.bodyDamage() >= high.bodyDamage(), type + " slower weapon hits harder per bullet");
    }

    @Test
    void allSevenClassesStayWithinPhase2TargetBands() {
        assertBand("rifle", 500, 900, 16.0, 19.0, 1.50f);
        assertBand("smg", 650, 1200, 12.0, 14.0, 1.35f);
        assertBand("mg", 500, 900, 17.0, 20.0, 1.45f);
        assertBand("sniper", 120, 400, 36.0, 44.0, 1.75f); // DMR (rpm > 90)
        assertBand("sniper", 25, 90, 75.0, 90.0, 2.00f);   // Bolt Sniper (rpm <= 90)
        assertBand("shotgun", 40, 240, 80.0, 105.0, 1.25f);
        assertBand("pistol", 180, 650, 14.0, 18.0, 1.50f);
    }
}
