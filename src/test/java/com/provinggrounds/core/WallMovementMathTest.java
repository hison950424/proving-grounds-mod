package com.provinggrounds.core;

import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證計畫書整合版（AT + AU）Phase A 純邏輯：
 *   1. 五大身法官方統一命名常數。
 *   2. [AT-01] 窺探：1.5 ～ 3.0 格牆高與 >= 0.5 格牆頂淨空判定、60 ticks（3.0 秒）上限與自由落體鎖清除規則。
 *   3. [AT-02] 攀爬：大逃殺牆頂淨空四段姿態適配（0.5 轉窺探、1.0 趴下、1.5 蹲下、>= 2.0 站立）。
 *   4. [AT-03] 貼牆滑行：>= 3.5 格高牆判定、-0.08 blocks/tick 等速緩降、60 ticks 上限。
 *   5. 全域規則 3：牆面外法線反方向 ±72.5°（總廣角 145°）視角夾限（含 ±180° 跨界穩定性）。
 */
class WallMovementMathTest {

    @Test
    void unifiedOfficialMovementNamesMatchSpecification() {
        assertEquals("窺探", WallMovementMath.NAME_LEDGE_PEEK);
        assertEquals("攀爬", WallMovementMath.NAME_WALL_CLIMB);
        assertEquals("蹬牆跳", WallMovementMath.NAME_WALL_JUMP);
        assertEquals("飛撲", WallMovementMath.NAME_DIVE);
        assertEquals("貼牆滑行", WallMovementMath.NAME_WALL_SLIDE);

        assertEquals(60, WallMovementMath.PEEK_MAX_TICKS);
        assertEquals(60, WallMovementMath.WALL_SLIDE_MAX_TICKS);
        assertEquals(-0.08, WallMovementMath.WALL_SLIDE_DESCENT_SPEED, 1e-9);
        assertEquals(145.0f, WallMovementMath.WALL_VIEW_TOTAL_ANGLE_DEG, 1e-6f);
        assertEquals(72.5f, WallMovementMath.WALL_VIEW_HALF_ANGLE_DEG, 1e-6f);
    }

    @Test
    void brClimbTopOutAdaptsFourClearanceTiersAndFallsBackToPeekAtHalfBlock() {
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(2.0, 0.40, true));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifyLedgeAction(2.0, 0.50, true));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifyLedgeAction(2.0, 0.99, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_PRONE,
            WallMovementMath.classifyLedgeAction(2.0, 1.00, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_PRONE,
            WallMovementMath.classifyLedgeAction(2.0, 1.49, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_CROUCH,
            WallMovementMath.classifyLedgeAction(2.0, 1.50, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_CROUCH,
            WallMovementMath.classifyLedgeAction(2.0, 1.99, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifyLedgeAction(2.0, 2.00, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifyLedgeAction(1.5, 3.00, true));
    }

    @Test
    void nonBrModeTriggersPeekForOnePointFiveToThreeBlockWallsWithHalfBlockClearance() {
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(1.0, 2.0, false));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(3.5, 2.0, false));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(2.5, 0.45, false));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifyLedgeAction(1.5, 0.50, false));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifyLedgeAction(3.0, 2.00, false));
    }

    @Test
    void wallSlideTriggersOnlyAtThreePointFiveBlocksOrTaller() {
        assertFalse(WallMovementMath.isWallSlideHeight(1.5));
        assertFalse(WallMovementMath.isWallSlideHeight(3.0));
        assertFalse(WallMovementMath.isWallSlideHeight(3.40));
        assertTrue(WallMovementMath.isWallSlideHeight(3.5));
        assertTrue(WallMovementMath.isWallSlideHeight(4.0));
        assertTrue(WallMovementMath.isWallSlideHeight(12.0));
    }

    @Test
    void wallViewConeClampsToOneHundredFortyFiveDegreesAroundInwardNormal() {
        // 方塊在玩家北方（玩家在 z > maxZ 側，牆面外法線朝南 +Z，法線反方向朝北 180°/-180°）
        WallMovementMath.WallNormal southFace = WallMovementMath.resolveWallNormal(0.5, 1.35, 0.0, 1.0, 0.0, 1.0);
        assertEquals(0.0, southFace.normalX(), 1e-6);
        assertEquals(1.0, southFace.normalZ(), 1e-6);
        assertEquals(180.0f, Math.abs(southFace.inwardYaw()), 1e-4f);

        // 在 ±180° 邊界左右各 72.5° 內應保留，超過應被夾回 ±72.5°
        float insideRight = WallMovementMath.clampYawToWallCone(-120.0f, southFace.inwardYaw());
        assertEquals(-120.0f, insideRight, 1e-3f);

        float outsideLeft = WallMovementMath.clampYawToWallCone(90.0f, southFace.inwardYaw());
        float offsetLeft = Mth.wrapDegrees(outsideLeft - southFace.inwardYaw());
        assertEquals(-72.5f, offsetLeft, 1e-3f);

        // 方塊在玩家東方（玩家在 x < minX 西側，牆面外法線朝西 -X，法線反方向朝東 -90°）
        WallMovementMath.WallNormal westFace = WallMovementMath.resolveWallNormal(-0.35, 0.5, 0.0, 1.0, 0.0, 1.0);
        assertEquals(-1.0, westFace.normalX(), 1e-6);
        assertEquals(0.0, westFace.normalZ(), 1e-6);
        assertEquals(-90.0f, westFace.inwardYaw(), 1e-4f);
        assertEquals(-90.0f + 72.5f, WallMovementMath.clampYawToWallCone(30.0f, westFace.inwardYaw()), 1e-3f);
        assertEquals(-90.0f - 72.5f, WallMovementMath.clampYawToWallCone(-175.0f, westFace.inwardYaw()), 1e-3f);
    }

    @Test
    void freeFallLockClearsOnlyOnGroundWaterLadderOrSafeModes() {
        assertFalse(WallMovementMath.shouldClearFreeFallLock(false, false, false, false, false));
        assertTrue(WallMovementMath.shouldClearFreeFallLock(true, false, false, false, false));
        assertTrue(WallMovementMath.shouldClearFreeFallLock(false, true, false, false, false));
        assertTrue(WallMovementMath.shouldClearFreeFallLock(false, false, true, false, false));
        assertTrue(WallMovementMath.shouldClearFreeFallLock(false, false, false, true, false));
        assertTrue(WallMovementMath.shouldClearFreeFallLock(false, false, false, false, true));
    }
}
