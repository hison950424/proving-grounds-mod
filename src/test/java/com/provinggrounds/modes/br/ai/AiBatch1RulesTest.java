package com.provinggrounds.modes.br.ai;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 第 1 批（空手問題、拿刀趕路、低空落點）的純規則。 */
class AiBatch1RulesTest {

    @Test
    void 沒槍的人不跟小隊意向走_只有跑圈例外() {
        assertTrue(AiBrain.intentApplies(false, false));
        assertFalse(AiBrain.intentApplies(true, false));
        assertTrue(AiBrain.intentApplies(true, true));
    }

    @Test
    void 拿刀趕路要完全平靜() {
        assertTrue(AiBrain.calmForMelee(true, true, true, true, true, true));
        assertFalse(AiBrain.calmForMelee(true, true, true, false, true, true)); // 小隊警報
        assertFalse(AiBrain.calmForMelee(true, true, true, true, false, true)); // 倒地通報
        assertFalse(AiBrain.calmForMelee(true, true, true, true, true, false)); // 近期槍聲
    }

    @Test
    void 低空備用落點八人不重疊() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            double[] s = AiBrain.dropSpot(i);
            long x = Math.round(Math.cos(s[1]) * s[0] * 10), z = Math.round(Math.sin(s[1]) * s[0] * 10);
            assertTrue(seen.add(x + "," + z), "第 " + i + " 人重疊");
        }
        assertEquals(9, AiBrain.dropSpot(3)[0], 1e-9);
        assertEquals(18, AiBrain.dropSpot(4)[0], 1e-9);
        assertEquals(Math.PI / 4, AiBrain.dropSpot(4)[1], 1e-9);
    }
}
