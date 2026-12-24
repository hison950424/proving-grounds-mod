package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2 [P2-01][P2-02] Evo 進化護甲四階數值、單體／毒圈／爆炸分配、脫戰被動回充與進化差額單元測試。
 */
final class EvoShieldSystemTest {

    @Test
    void tierCapacitiesMatchApexFourPartTable() {
        assertEquals(50.0, EvoShieldSystem.Tier.T1.totalMax(), 1e-6);
        assertEquals(10.0, EvoShieldSystem.Tier.T1.head, 1e-6);
        assertEquals(20.0, EvoShieldSystem.Tier.T1.chest, 1e-6);
        assertEquals(14.0, EvoShieldSystem.Tier.T1.legs, 1e-6);
        assertEquals(6.0, EvoShieldSystem.Tier.T1.feet, 1e-6);

        assertEquals(75.0, EvoShieldSystem.Tier.T2.totalMax(), 1e-6);
        assertEquals(15.0, EvoShieldSystem.Tier.T2.head, 1e-6);
        assertEquals(30.0, EvoShieldSystem.Tier.T2.chest, 1e-6);
        assertEquals(21.0, EvoShieldSystem.Tier.T2.legs, 1e-6);
        assertEquals(9.0, EvoShieldSystem.Tier.T2.feet, 1e-6);

        assertEquals(100.0, EvoShieldSystem.Tier.T3.totalMax(), 1e-6);
        assertEquals(20.0, EvoShieldSystem.Tier.T3.head, 1e-6);
        assertEquals(40.0, EvoShieldSystem.Tier.T3.chest, 1e-6);
        assertEquals(28.0, EvoShieldSystem.Tier.T3.legs, 1e-6);
        assertEquals(12.0, EvoShieldSystem.Tier.T3.feet, 1e-6);

        assertEquals(125.0, EvoShieldSystem.Tier.T4.totalMax(), 1e-6);
        assertEquals(25.0, EvoShieldSystem.Tier.T4.head, 1e-6);
        assertEquals(50.0, EvoShieldSystem.Tier.T4.chest, 1e-6);
        assertEquals(35.0, EvoShieldSystem.Tier.T4.legs, 1e-6);
        assertEquals(15.0, EvoShieldSystem.Tier.T4.feet, 1e-6);
    }

    @Test
    void evoThresholdsAndUpgradePreserveDamagedGap() {
        assertEquals(EvoShieldSystem.Tier.T1, EvoShieldSystem.targetTierForDamage(149.9));
        assertEquals(EvoShieldSystem.Tier.T2, EvoShieldSystem.targetTierForDamage(150.0));
        assertEquals(EvoShieldSystem.Tier.T2, EvoShieldSystem.targetTierForDamage(449.9));
        assertEquals(EvoShieldSystem.Tier.T3, EvoShieldSystem.targetTierForDamage(450.0));
        assertEquals(EvoShieldSystem.Tier.T3, EvoShieldSystem.targetTierForDamage(949.9));
        assertEquals(EvoShieldSystem.Tier.T4, EvoShieldSystem.targetTierForDamage(950.0));

        // T1 胸甲 (20) 受傷剩 8（缺口 12）升 T2 (30) → 應變為 18（8 + 10差額，仍留 12 缺口）
        assertEquals(18.0, EvoShieldSystem.evolvedShield(EvoShieldSystem.Tier.T1, EvoShieldSystem.Tier.T2, 1, 8.0), 1e-6);
        // 頭盔已歸 0 (0/10) 升 T2 (15) → 應獲得差額 5 (5/15)
        assertEquals(5.0, EvoShieldSystem.evolvedShield(EvoShieldSystem.Tier.T1, EvoShieldSystem.Tier.T2, 0, 0.0), 1e-6);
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
        // 頭部已破 (0)，胸/腿/靴滿額 T1
        double[] shields = { 0.0, 20.0, 14.0, 6.0 };

        // 毒圈／爆炸 10 傷：分配 頭2.0 / 胸4.0 / 腿2.8 / 靴1.2
        // 頭已 0 → 其 2.0 配額不轉嫁他部，直接進 HP；胸/腿/靴各扣各自配額
        var res = EvoShieldSystem.resolveDistributedHit(shields, 10.0);
        assertEquals(8.0, res.absorbed(), 1e-6);
        assertEquals(2.0, res.hpDamage(), 1e-6);
        assertEquals(0, res.brokeMask());
        assertArrayEquals(new double[] { 0.0, 16.0, 11.2, 4.8 }, shields, 1e-6);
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
