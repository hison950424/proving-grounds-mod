package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4 [P4-03] 擊殺／爆頭／模式事件／縮圈警報／結算音效音量上限與戰鬥衰減單元測試。
 */
final class TacticalSoundMathTest {

    @Test
    void killAndHeadshotVolumesAndPitchesRespectAntiHarshCaps() {
        assertEquals(0.78f, TacticalSoundMath.killVolume(1.50f), 1e-5f);
        assertEquals(0.55f, TacticalSoundMath.killVolume(0.55f), 1e-5f);
        assertEquals(0.00f, TacticalSoundMath.killVolume(-0.20f), 1e-5f);

        assertEquals(0.96f, TacticalSoundMath.killPitch(false, 1), 1e-5f);
        assertEquals(0.96f, TacticalSoundMath.killPitch(false, 5), 1e-5f);

        assertEquals(1.02f, TacticalSoundMath.killPitch(true, 1), 1e-5f);
        float s3 = TacticalSoundMath.killPitch(true, 3);
        assertTrue(s3 >= 1.02f && s3 <= 1.12f);
        assertEquals(1.12f, TacticalSoundMath.killPitch(true, 20), 1e-5f);
    }

    @Test
    void modeUpgradeZoneAlarmCombatDuckAndSettlementMatchCaps() {
        assertEquals(0.70f, TacticalSoundMath.upgradeVolume(1.20f), 1e-5f);
        assertEquals(0.92f, TacticalSoundMath.UPGRADE_PITCH, 1e-5f);

        // 縮圈警報封頂 0.60，且近 3 秒交火自動衰減 50%
        assertEquals(0.60f, TacticalSoundMath.zoneAlarmVolume(1.00f, false), 1e-5f);
        assertEquals(0.30f, TacticalSoundMath.zoneAlarmVolume(1.00f, true), 1e-5f);
        assertEquals(0.25f, TacticalSoundMath.zoneAlarmVolume(0.50f, true), 1e-5f);
        assertEquals(0.84f, TacticalSoundMath.ZONE_ALARM_PITCH, 1e-5f);

        // 勝利／失敗／回合結算封頂 0.65，Pitch 0.88
        assertEquals(0.65f, TacticalSoundMath.settlementVolume(1.00f), 1e-5f);
        assertEquals(0.50f, TacticalSoundMath.settlementVolume(0.50f), 1e-5f);
        assertEquals(0.88f, TacticalSoundMath.SETTLEMENT_PITCH, 1e-5f);
    }
}
