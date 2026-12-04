package com.provinggrounds.item;

import com.provinggrounds.core.EvoShieldSystem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2 [P2-05] 護甲電池三階段讀條參數、嚴格部位充能順序與容器混合分拆邏輯單元測試。
 */
final class ArmorBatteryTest {

    @Test
    void phase2LinearRateDeliversExact75ShieldIn47Ticks() {
        assertEquals(15, BatteryCharges.PHASE1_TICKS);
        assertEquals(47, BatteryCharges.PHASE2_TICKS);
        assertEquals(8, BatteryCharges.PHASE3_TICKS);
        assertEquals(70, BatteryCharges.PHASE1_TICKS + BatteryCharges.PHASE2_TICKS + BatteryCharges.PHASE3_TICKS);

        double[] max = { 15.0, 30.0, 21.0, 9.0 }; // T2 總計 75
        double[] cur = { 0.0, 0.0, 0.0, 0.0 };
        double injectedTotal = 0.0;
        for (int tick = 0; tick < BatteryCharges.PHASE2_TICKS; tick++) {
            injectedTotal += EvoShieldSystem.applyRechargeStrictOrder(cur, max, BatteryCharges.CHARGE_PER_TICK);
        }
        assertEquals(75.0, injectedTotal, 1e-4);
        assertArrayEquals(max, cur, 1e-4);
    }

    @Test
    void mixedStackSplitsPartialOnLeftClickAndFullOnRightClick() {
        List<Double> mixed = List.of(75.0, 32.0);
        // 左鍵：拿取殘量 (32.0)，格子留滿電 (75.0)
        double[] left = BatteryCharges.splitChargeList(mixed, false);
        assertNotNull(left);
        assertEquals(32.0, left[0], 1e-6);
        assertEquals(75.0, left[1], 1e-6);

        // 右鍵：拿取滿電 (75.0)，格子留殘量 (32.0)
        double[] right = BatteryCharges.splitChargeList(mixed, true);
        assertNotNull(right);
        assertEquals(75.0, right[0], 1e-6);
        assertEquals(32.0, right[1], 1e-6);

        // 雙滿電不攔截（交由原版左鍵整疊、右鍵單顆）
        assertNull(BatteryCharges.splitChargeList(List.of(75.0, 75.0), false));
        assertNull(BatteryCharges.splitChargeList(List.of(75.0, 75.0), true));
    }

    @Test
    void consumingDrainsLowestPartialFirstAndRollsIntoNextBatterySeamlessly() {
        List<Double> stack = new ArrayList<>(List.of(75.0, 20.0));
        // 先扣 15 → 消耗在較低的 20 上，剩 [5, 75]
        assertEquals(15.0, BatteryCharges.consumeFromChargeList(stack, 15.0), 1e-6);
        assertEquals(2, stack.size());
        assertEquals(5.0, stack.get(0), 1e-6);
        assertEquals(75.0, stack.get(1), 1e-6);

        // 再扣 5 → 第 1 顆耗盡自動移除，無縫推升下一顆 [75]
        assertEquals(5.0, BatteryCharges.consumeFromChargeList(stack, 5.0), 1e-6);
        assertEquals(List.of(75.0), stack);

        // 繼續扣 10 → 直接從第二顆扣到剩 65
        assertEquals(10.0, BatteryCharges.consumeFromChargeList(stack, 10.0), 1e-6);
        assertEquals(List.of(65.0), stack);
    }
}
