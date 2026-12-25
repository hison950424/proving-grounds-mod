package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2 [P2-01][P2-02] Evo 進化護甲四階數值、單體／毒圈／爆炸分配、脫戰被動回充與進化差額單元測試。
 */
final class EvoShieldSystemTest {

    @Test
    void tierCapacitiesAreWholeBodyPoolOnChest() {
        double[] expect = { 30.0, 45.0, 60.0, 75.0 }; // 0.71.7 起各級 +15
        EvoShieldSystem.Tier[] tiers = { EvoShieldSystem.Tier.T1, EvoShieldSystem.Tier.T2, EvoShieldSystem.Tier.T3, EvoShieldSystem.Tier.T4 };
        for (int i = 0; i < 4; i++) {
            assertEquals(expect[i], tiers[i].totalMax(), 1e-6);
            assertEquals(expect[i], tiers[i].chest, 1e-6);
            assertEquals(0.0, tiers[i].head + tiers[i].legs + tiers[i].feet, 1e-6);
        }
    }

    @Test
    void evoThresholdsAndUpgradePreserveDamagedGap() {
        assertEquals(EvoShieldSystem.Tier.T1, EvoShieldSystem.targetTierForDamage(149.9));
        assertEquals(EvoShieldSystem.Tier.T2, EvoShieldSystem.targetTierForDamage(150.0));
        assertEquals(EvoShieldSystem.Tier.T2, EvoShieldSystem.targetTierForDamage(449.9));
        assertEquals(EvoShieldSystem.Tier.T3, EvoShieldSystem.targetTierForDamage(450.0));
        assertEquals(EvoShieldSystem.Tier.T3, EvoShieldSystem.targetTierForDamage(899.9));
        assertEquals(EvoShieldSystem.Tier.T4, EvoShieldSystem.targetTierForDamage(900.0));

        // T1 (15) 剩 5（缺口 10）升 T2 (30) → 應變為 20（仍留 10 缺口）
        assertEquals(20.0, EvoShieldSystem.evolvedShield(EvoShieldSystem.Tier.T1, EvoShieldSystem.Tier.T2, 1, 5.0), 1e-6);
        // 已歸 0 (0/15) 升 T2 (30) → 獲得差額 15 (15/30)
        assertEquals(15.0, EvoShieldSystem.evolvedShield(EvoShieldSystem.Tier.T1, EvoShieldSystem.Tier.T2, 1, 0.0), 1e-6);
    }

    @Test
    void singleHitDamagesOnlyTargetSlotAndOverflowsOneToOneToHp() {
        double[] shields = { 10.0, 20.0, 14.0, 6.0 };

        // 打頭部 8 傷 → 頭盔 2，他部不動，HP 0
        var hit1 = EvoShieldSystem.resolveSingleHit(shields, 0, 8.0);
        assertEquals(8.0, hit1.absorbed(), 1e-6);
        assertEquals(0.0, hit1.hpDamage(), 1e-6);
        assertFalse(hit1.brokeSlot());
        assertArrayEquals(new double[] { 2.0, 20.0, 14.0, 6.0 }, shields, 1e-6);

        // 打頭部 15 傷 → 吸收 2 碎甲，溢出 13 進 HP，brokeSlot=true
        var hit2 = EvoShieldSystem.resolveSingleHit(shields, 0, 15.0);
        assertEquals(2.0, hit2.absorbed(), 1e-6);
        assertEquals(13.0, hit2.hpDamage(), 1e-6);
        assertTrue(hit2.brokeSlot());
        assertEquals(0.0, shields[0], 1e-6);

        // 再打已碎頭部 10 傷 → 不再觸發碎甲，全額 10 透穿 HP
        var hit3 = EvoShieldSystem.resolveSingleHit(shields, 0, 10.0);
        assertEquals(0.0, hit3.absorbed(), 1e-6);
        assertEquals(10.0, hit3.hpDamage(), 1e-6);
        assertFalse(hit3.brokeSlot());
    }

    @Test
    void distributedDamageSplitsBySlotRatioAndDoesNotTransferBrokenShare() {
        // 全身制：整池在胸甲 (T1 = 15)，毒圈／爆炸全額先扣這一池
        double[] shields = { 0.0, 15.0, 0.0, 0.0 };
        var res = EvoShieldSystem.resolveDistributedHit(shields, 10.0);
        assertEquals(10.0, res.absorbed(), 1e-6);
        assertEquals(0.0, res.hpDamage(), 1e-6);
        assertEquals(0, res.brokeMask());
        assertArrayEquals(new double[] { 0.0, 5.0, 0.0, 0.0 }, shields, 1e-6);
        // 再 8 傷：吸收 5 碎盾，溢出 3 進 HP
        var res2 = EvoShieldSystem.resolveDistributedHit(shields, 8.0);
        assertEquals(5.0, res2.absorbed(), 1e-6);
        assertEquals(3.0, res2.hpDamage(), 1e-6);
        assertEquals(2, res2.brokeMask());
    }

    @Test
    void strictRechargeOrderFillsHeadChestLegsFeet() {
        double[] max = { 10.0, 20.0, 14.0, 6.0 };
        double[] cur = { 8.0, 15.0, 10.0, 0.0 };

        // 充能 5.0：先補滿頭(+2 -> 10)，再補胸(+3 -> 18)
        double used = EvoShieldSystem.applyRechargeStrictOrder(cur, max, 5.0);
        assertEquals(5.0, used, 1e-6);
        assertArrayEquals(new double[] { 10.0, 18.0, 10.0, 0.0 }, cur, 1e-6);

        // 脫戰每秒 3 HP/s（0.15/tick），20 tick 應剛好補 3.0（補胸 +2 至滿 20，腿 +1 至 11）
        double regenSum = 0;
        for (int t = 0; t < 20; t++) {
            regenSum += EvoShieldSystem.applyRechargeStrictOrder(cur, max, EvoShieldSystem.PASSIVE_REGEN_PER_TICK);
        }
        assertEquals(3.0, regenSum, 1e-6);
        assertArrayEquals(new double[] { 10.0, 20.0, 11.0, 0.0 }, cur, 1e-6);
    }

    @Test
    void halvedFallDamageAbsorbsIntoBootsFirstAndOverflowsToHp() {
        assertEquals(5.0, EvoShieldSystem.halveFallDamage(10.0), 1e-6);
        assertEquals(0.0, EvoShieldSystem.halveFallDamage(-1.0), 1e-6);

        // T1 四件全滿：{ 頭10, 胸20, 腿14, 靴6 }；原版 8 摔傷減半 -> 4.0，全數由靴子 (Slot 3) 吸收，HP 0，未碎甲
        double[] shields = { 10.0, 20.0, 14.0, 6.0 };
        var absorbed = EvoShieldSystem.resolveSingleHit(shields, 3, EvoShieldSystem.halveFallDamage(8.0));
        assertEquals(4.0, absorbed.absorbed(), 1e-6);
        assertEquals(0.0, absorbed.hpDamage(), 1e-6);
        assertFalse(absorbed.brokeSlot());
        assertArrayEquals(new double[] { 10.0, 20.0, 14.0, 2.0 }, shields, 1e-6);

        // 再摔一次原版 12 傷（減半 6.0）：靴子餘 2.0 歸 0 碎甲（brokeSlot=true），溢出 4.0 穿甲扣 HP
        var overflow = EvoShieldSystem.resolveSingleHit(shields, 3, EvoShieldSystem.halveFallDamage(12.0));
        assertEquals(2.0, overflow.absorbed(), 1e-6);
        assertEquals(4.0, overflow.hpDamage(), 1e-6);
        assertTrue(overflow.brokeSlot());
        assertArrayEquals(new double[] { 10.0, 20.0, 14.0, 0.0 }, shields, 1e-6);
    }
}
