package com.provinggrounds.modes.br.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Stage 3（AV-02／AV-03）：AI 四階身法權限矩陣、冷卻、連段與戰術時機驗證。 */
class AiMovementTacticsEvaluatorTest {

    @Test
    void permissionMatrixMatchesAllFourTiersCooldownsAndChances() {
        assertEquals(120, AiMovementTacticsEvaluator.cooldownTicks(AiDifficultyResolver.Tier.WEAK));
        assertEquals(80, AiMovementTacticsEvaluator.cooldownTicks(AiDifficultyResolver.Tier.MEDIUM));
        assertEquals(50, AiMovementTacticsEvaluator.cooldownTicks(AiDifficultyResolver.Tier.STRONG));
        assertEquals(30, AiMovementTacticsEvaluator.cooldownTicks(AiDifficultyResolver.Tier.NIGHTMARE));

        assertEquals(1, AiMovementTacticsEvaluator.maxComboSteps(AiDifficultyResolver.Tier.WEAK));
        assertEquals(1, AiMovementTacticsEvaluator.maxComboSteps(AiDifficultyResolver.Tier.MEDIUM));
        assertEquals(2, AiMovementTacticsEvaluator.maxComboSteps(AiDifficultyResolver.Tier.STRONG));
        assertEquals(3, AiMovementTacticsEvaluator.maxComboSteps(AiDifficultyResolver.Tier.NIGHTMARE));

        assertEquals(0, AiMovementTacticsEvaluator.retreatDiveChancePct(AiDifficultyResolver.Tier.WEAK));
        assertEquals(35, AiMovementTacticsEvaluator.retreatDiveChancePct(AiDifficultyResolver.Tier.MEDIUM));
        assertEquals(65, AiMovementTacticsEvaluator.retreatDiveChancePct(AiDifficultyResolver.Tier.STRONG));
        assertEquals(90, AiMovementTacticsEvaluator.retreatDiveChancePct(AiDifficultyResolver.Tier.NIGHTMARE));

        assertEquals(0, AiMovementTacticsEvaluator.cornerPeekWallJumpChancePct(AiDifficultyResolver.Tier.WEAK));
        assertEquals(0, AiMovementTacticsEvaluator.cornerPeekWallJumpChancePct(AiDifficultyResolver.Tier.MEDIUM));
        assertEquals(40, AiMovementTacticsEvaluator.cornerPeekWallJumpChancePct(AiDifficultyResolver.Tier.STRONG));
        assertEquals(75, AiMovementTacticsEvaluator.cornerPeekWallJumpChancePct(AiDifficultyResolver.Tier.NIGHTMARE));

        // [弱] 僅解鎖攀爬
        assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.WEAK, AiMovementTacticsEvaluator.Skill.CLIMB));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.WEAK, AiMovementTacticsEvaluator.Skill.PEEK));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.WEAK, AiMovementTacticsEvaluator.Skill.DIVE));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.WEAK, AiMovementTacticsEvaluator.Skill.WALL_JUMP));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.WEAK, AiMovementTacticsEvaluator.Skill.WALL_SLIDE));

        // [中] 解鎖攀爬／窺探／飛撲，禁用蹬牆跳與貼牆滑行
        assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.MEDIUM, AiMovementTacticsEvaluator.Skill.CLIMB));
        assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.MEDIUM, AiMovementTacticsEvaluator.Skill.PEEK));
        assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.MEDIUM, AiMovementTacticsEvaluator.Skill.DIVE));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.MEDIUM, AiMovementTacticsEvaluator.Skill.WALL_JUMP));
        assertFalse(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.MEDIUM, AiMovementTacticsEvaluator.Skill.WALL_SLIDE));

        // [強]／[惡夢] 五項全解鎖
        for (AiMovementTacticsEvaluator.Skill s : AiMovementTacticsEvaluator.Skill.values()) {
            assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.STRONG, s));
            assertTrue(AiMovementTacticsEvaluator.isSkillUnlocked(AiDifficultyResolver.Tier.NIGHTMARE, s));
        }
    }

    @Test
    void weakAndMediumContextualGatesEnforceCombatAndRetreatRestrictions() {
        // [弱] AI：僅限大逃殺、非戰鬥、1.5 ~ 2.0 格矮牆、且 120 ticks 冷卻完成
        assertTrue(AiMovementTacticsEvaluator.canUseClimb(AiDifficultyResolver.Tier.WEAK, 120, false, 1.8, true));
        assertFalse(AiMovementTacticsEvaluator.canUseClimb(AiDifficultyResolver.Tier.WEAK, 119, false, 1.8, true));
        assertFalse(AiMovementTacticsEvaluator.canUseClimb(AiDifficultyResolver.Tier.WEAK, 150, true, 1.8, true));
        assertFalse(AiMovementTacticsEvaluator.canUseClimb(AiDifficultyResolver.Tier.WEAK, 150, false, 2.8, true));
        assertFalse(AiMovementTacticsEvaluator.canUseClimb(AiDifficultyResolver.Tier.WEAK, 150, false, 1.8, false));

        // [中] AI 窺探：僅限非大逃殺（0.5 格矮縫已不可抓）；飛撲僅限殘血撤退，不可破門或進攻
        assertFalse(AiMovementTacticsEvaluator.canUsePeek(AiDifficultyResolver.Tier.MEDIUM, 80, true, 0.5, true));
        assertFalse(AiMovementTacticsEvaluator.canUsePeek(AiDifficultyResolver.Tier.MEDIUM, 80, true, 2.0, true));
        assertTrue(AiMovementTacticsEvaluator.canUsePeek(AiDifficultyResolver.Tier.MEDIUM, 80, false, 2.0, false));
        assertTrue(AiMovementTacticsEvaluator.canUseDive(AiDifficultyResolver.Tier.MEDIUM, 80, true, false, false));
        assertFalse(AiMovementTacticsEvaluator.canUseDive(AiDifficultyResolver.Tier.MEDIUM, 80, false, false, false));
        assertFalse(AiMovementTacticsEvaluator.canUseDive(AiDifficultyResolver.Tier.MEDIUM, 80, true, true, false));
    }

    @Test
    void strongAndNightmareCombosWallSlideDoorwayDiveAndPreTurnAngles() {
        // 貼牆滑行 >= 3.5 格專屬 [強]/[惡夢]
        assertFalse(AiMovementTacticsEvaluator.canUseWallSlide(AiDifficultyResolver.Tier.MEDIUM, 100, 5.0));
        assertTrue(AiMovementTacticsEvaluator.canUseWallSlide(AiDifficultyResolver.Tier.STRONG, 50, 3.5));
        assertFalse(AiMovementTacticsEvaluator.canUseWallSlide(AiDifficultyResolver.Tier.STRONG, 50, 2.8));
        assertTrue(AiMovementTacticsEvaluator.canUseWallSlide(AiDifficultyResolver.Tier.NIGHTMARE, 30, 4.0));

        // 門框 3.5 ~ 4.5 格破點飛撲僅限 [惡夢]
        assertFalse(AiMovementTacticsEvaluator.canUseDive(AiDifficultyResolver.Tier.STRONG, 60, false, true, false));
        assertTrue(AiMovementTacticsEvaluator.canUseDive(AiDifficultyResolver.Tier.NIGHTMARE, 30, false, true, false));

        // 矮縫淨空主動滲透與視角預轉 45° ~ 65°
        assertFalse(AiMovementTacticsEvaluator.shouldSeekLowClearanceInfiltration(AiDifficultyResolver.Tier.WEAK));
        assertFalse(AiMovementTacticsEvaluator.shouldSeekLowClearanceInfiltration(AiDifficultyResolver.Tier.MEDIUM));
        assertTrue(AiMovementTacticsEvaluator.shouldSeekLowClearanceInfiltration(AiDifficultyResolver.Tier.STRONG));
        assertTrue(AiMovementTacticsEvaluator.shouldSeekLowClearanceInfiltration(AiDifficultyResolver.Tier.NIGHTMARE));

        assertEquals(45.0f, AiMovementTacticsEvaluator.resolveStrongPreTurnYaw(0.0f, 1, 0.0), 1e-4f);
        assertEquals(65.0f, AiMovementTacticsEvaluator.resolveStrongPreTurnYaw(0.0f, 1, 1.0), 1e-4f);
        assertEquals(-55.0f, AiMovementTacticsEvaluator.resolveStrongPreTurnYaw(0.0f, -1, 0.5), 1e-4f);
    }
}
