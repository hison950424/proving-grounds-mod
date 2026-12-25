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

    @Test
    void 保命反應依強度遞減() {
        assertEquals(14, AiReactionHelper.survivalBase(AiDifficultyResolver.Tier.WEAK));
        assertEquals(9, AiReactionHelper.survivalBase(AiDifficultyResolver.Tier.MEDIUM));
        assertEquals(5, AiReactionHelper.survivalBase(AiDifficultyResolver.Tier.STRONG));
        assertEquals(1, AiReactionHelper.survivalBase(AiDifficultyResolver.Tier.NIGHTMARE));
    }

    @Test
    void 躲雷以落點為中心往外() {
        net.minecraft.world.phys.Vec3 land = new net.minecraft.world.phys.Vec3(10, 64, 10);
        net.minecraft.world.phys.Vec3 me = new net.minecraft.world.phys.Vec3(12, 64, 10);
        assertTrue(AiHearing.threatens(land, me));
        assertFalse(AiHearing.threatens(land, new net.minecraft.world.phys.Vec3(30, 64, 10)));
        net.minecraft.world.phys.Vec3 spot = AiHearing.dodgeSpot(land, me, 9);
        assertTrue(spot.distanceTo(land) >= 4 + 7); // 離落點遠超過 4 格
        assertEquals(me.y, spot.y, 1e-9);
    }

    @Test
    void 換彈門檻看彈匣大小() {
        assertFalse(AiItems.lowForCombat(4, 5)); // 5 發狙擊槍剩 4 發不換
        assertTrue(AiItems.lowForCombat(1, 5));
        assertFalse(AiItems.lowForCombat(9, 30));
        assertTrue(AiItems.lowForCombat(8, 30));
        assertTrue(AiItems.lowForIdle(20, 30));
        assertFalse(AiItems.lowForIdle(22, 30));
    }

    @Test
    void 單人中強度以上較積極() {
        assertFalse(AiBrain.soloMayFire(0, 20, true, false)); // 弱維持保守
        assertTrue(AiBrain.soloMayFire(1, 25, true, false));
        assertTrue(AiBrain.soloMayFire(2, 25, false, true));
        assertFalse(AiBrain.soloMayFire(2, 25, false, false));
        assertFalse(AiBrain.soloMayFire(2, 35, true, true));
        assertTrue(AiBrain.soloMayChase(1, 0.8, 1));
        assertFalse(AiBrain.soloMayChase(1, 0.5, 1));
        assertFalse(AiBrain.soloMayChase(3, 1.0, 2));
        assertFalse(AiBrain.soloMayChase(0, 1.0, 1));
    }

    @Test
    void 方向誤差依強度() {
        var W = AiDifficultyResolver.Tier.WEAK;
        var N = AiDifficultyResolver.Tier.NIGHTMARE;
        assertEquals(45, AiTuning.whizError(W));
        assertEquals(12, AiTuning.whizError(N));
        assertEquals(30, AiTuning.hitError(W));
        assertEquals(4, AiTuning.hitError(N));
        assertEquals(90, AiTuning.silencedError(W));
        assertEquals(25, AiTuning.silencedError(N));
    }

    @Test
    void 連續同方向命中誤差縮小但有下限() {
        assertEquals(20, AiTuning.narrowed(20, 0), 1e-9);
        assertEquals(14, AiTuning.narrowed(20, 1), 1e-9);
        assertEquals(10, AiTuning.narrowed(20, 5), 1e-9); // 下限為原值一半
    }

    @Test
    void 沒有已知威脅也要安靜夠久才扶() {
        assertTrue(AiRescue.quiet(1000, 900, -1, true));
        assertFalse(AiRescue.quiet(1000, 950, -1, true)); // 倒地處 2.5 秒前才有傷害
        assertFalse(AiRescue.quiet(1000, 900, 980, true)); // 救援者 1 秒前中彈
        assertFalse(AiRescue.quiet(1000, 900, -1, false)); // 受擊方向沒掩體也沒煙
    }
}
