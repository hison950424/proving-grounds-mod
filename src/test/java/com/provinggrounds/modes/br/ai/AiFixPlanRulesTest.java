package com.provinggrounds.modes.br.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** AI 修正規劃（AI_FIX_PLAN）新增的純規則測試。 */
class AiFixPlanRulesTest {

    @Test
    void 開槍夾角超過容許值不開槍() {
        assertTrue(AiTuning.aimedEnough(5, 3, 30)); // 夾角約 5.8
        assertFalse(AiTuning.aimedEnough(10, 0, 30)); // 超過 8 度
        assertFalse(AiTuning.aimedEnough(180, 0, 30)); // 背對
        assertTrue(AiTuning.aimedEnough(15, 0, 4)); // 6 格內放寬到 20 度
        assertFalse(AiTuning.aimedEnough(25, 0, 4));
    }

    @Test
    void 扶人危險瀕死時只有雷火毒中斷() {
        assertTrue(AiSupport.dangerRule(false, false, true, false)); // 一般：中彈
        assertTrue(AiSupport.dangerRule(false, false, false, true)); // 一般：看到敵人
        assertFalse(AiSupport.dangerRule(true, false, true, true)); // 瀕死：中彈與看到敵人不放手
        assertTrue(AiSupport.dangerRule(true, true, false, false)); // 瀕死：雷、火、毒仍放手
    }

    @Test
    void 沒有已知威脅時只有敵人打倒且剛受傷才要求遮蔽() {
        assertFalse(AiRescue.needShield(false, 1000, 990)); // 毒圈、摔落
        assertTrue(AiRescue.needShield(true, 1000, 900)); // 敵人打倒、5 秒前
        assertFalse(AiRescue.needShield(true, 1000, 700)); // 超過 10 秒
    }

    @Test
    void 狙擊分類與躲狙共用規則() {
        assertFalse(AiAntiSniper.mustHide(true, 1.0f)); // 能對狙、滿血：留著對狙
        assertTrue(AiAntiSniper.mustHide(true, 0.5f)); // 血量不足
        assertTrue(AiAntiSniper.mustHide(false, 1.0f)); // 沒狙擊槍
        assertEquals(AiAntiSniper.mustHide(true, 0.9f), AiAntiSniper.shouldDodge(80, 30, true, 0.9f, true));
    }

    @Test
    void 威脅換方向超過四十五度才作廢掩體() {
        var me = new net.minecraft.world.phys.Vec3(0, 0, 0);
        var a = new net.minecraft.world.phys.Vec3(20, 0, 0);
        assertFalse(AiSupport.threatTurned(me, a, new net.minecraft.world.phys.Vec3(20, 0, 10), 45)); // 約 27 度
        assertTrue(AiSupport.threatTurned(me, a, new net.minecraft.world.phys.Vec3(10, 0, 20), 45)); // 約 63 度
        assertTrue(AiSupport.threatTurned(me, a, new net.minecraft.world.phys.Vec3(-20, 0, 0), 45)); // 反方向
        assertFalse(AiSupport.threatTurned(me, net.minecraft.world.phys.Vec3.ZERO, a, 45)); // 沒有舊方向
    }
}
