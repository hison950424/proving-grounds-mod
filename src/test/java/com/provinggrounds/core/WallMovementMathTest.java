package com.provinggrounds.core;

import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證計畫書整合版（AT + AU）Phase A 純邏輯：
 *   1. 五大身法官方統一命名常數。
 *   2. [AT-01] / [AY-07] 窺探：1.5 ～ 3.0 格牆高與 >= 0.5 格牆頂淨空判定、100 ticks（5.0 秒）上限與自由落體鎖清除規則。
 *   3. [AT-02] 攀爬：大逃殺牆頂淨空四段姿態適配（0.5 轉窺探、1.0 趴下、1.5 蹲下、>= 2.0 站立）。
 *   4. [AT-03] / [AY-02] 貼牆滑行：>= 3.5 格高牆判定、-0.08 blocks/tick 等速緩降、100 ticks 上限、滑行過程遇牆頂開口自動轉換。
 *   5. [AY-01] / [AY-03] 面朝牆面中心 ±90.0°（總廣角 180°）視角夾限，以及 <= 45° / <= 75° 不對稱觸發錐分類。
 */
class WallMovementMathTest {

    @Test
    void unifiedOfficialMovementNamesMatchSpecification() {
        assertEquals("窺探", WallMovementMath.NAME_LEDGE_PEEK);
        assertEquals("攀爬", WallMovementMath.NAME_WALL_CLIMB);
        assertEquals("蹬牆跳", WallMovementMath.NAME_WALL_JUMP);
        assertEquals("飛撲", WallMovementMath.NAME_DIVE);
        assertEquals("貼牆滑行", WallMovementMath.NAME_WALL_SLIDE);

        assertEquals(100, WallMovementMath.PEEK_MAX_TICKS);
        assertEquals(100, WallMovementMath.WALL_SLIDE_MAX_TICKS);
        assertEquals(5.0, WallMovementMath.PEEK_MAX_SECONDS, 1e-9);
        assertEquals(5.0, WallMovementMath.WALL_SLIDE_MAX_SECONDS, 1e-9);
        assertEquals(3.5, WallMovementMath.WALL_JUMP_TARGET_DISTANCE, 1e-9);
        assertEquals(4.5, WallMovementMath.DIVE_TARGET_DISTANCE, 1e-9);
        assertEquals(-0.08, WallMovementMath.WALL_SLIDE_DESCENT_SPEED, 1e-9);
        assertEquals(180.0f, WallMovementMath.WALL_VIEW_TOTAL_ANGLE_DEG, 1e-6f);
        assertEquals(90.0f, WallMovementMath.WALL_VIEW_HALF_ANGLE_DEG, 1e-6f);
    }

    @Test
    void brClimbTopOutAdaptsFourClearanceTiersAndRejectsHalfBlockSlits() {
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(2.0, 0.40, true));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(2.0, 0.50, true));
        assertEquals(WallMovementMath.LedgeAction.NONE,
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
    void nonBrModeTriggersPeekForOnePointFiveToThreeBlockWallsWithOneBlockClearance() {
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(1.0, 2.0, false));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(3.5, 2.0, false));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(2.5, 0.45, false));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifyLedgeAction(1.5, 1.00, false));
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
    void wallViewConeClampsToOneHundredEightyDegreesAroundInwardNormal() {
        // 方塊在玩家北方（玩家在 z > maxZ 側，牆面外法線朝南 +Z，法線反方向朝北 180°/-180°）
        WallMovementMath.WallNormal southFace = WallMovementMath.resolveWallNormal(0.5, 1.35, 0.0, 1.0, 0.0, 1.0);
        assertEquals(0.0, southFace.normalX(), 1e-6);
        assertEquals(1.0, southFace.normalZ(), 1e-6);
        assertEquals(180.0f, Math.abs(southFace.inwardYaw()), 1e-4f);

        // 在 ±180° 邊界左右各 90.0° 內應保留（包含平行切線 90°/-90°），超過應被夾回 ±90.0°
        float insideRight = WallMovementMath.clampYawToWallCone(-100.0f, southFace.inwardYaw());
        assertEquals(-100.0f, insideRight, 1e-3f);

        float outsideLeft = WallMovementMath.clampYawToWallCone(60.0f, southFace.inwardYaw());
        float offsetLeft = Mth.wrapDegrees(outsideLeft - southFace.inwardYaw());
        assertEquals(-90.0f, offsetLeft, 1e-3f);

        // 方塊在玩家東方（玩家在 x < minX 西側，牆面外法線朝西 -X，法線反方向朝東 -90°）
        WallMovementMath.WallNormal westFace = WallMovementMath.resolveWallNormal(-0.35, 0.5, 0.0, 1.0, 0.0, 1.0);
        assertEquals(-1.0, westFace.normalX(), 1e-6);
        assertEquals(0.0, westFace.normalZ(), 1e-6);
        assertEquals(-90.0f, westFace.inwardYaw(), 1e-4f);
        assertEquals(-90.0f + 90.0f, WallMovementMath.clampYawToWallCone(30.0f, westFace.inwardYaw()), 1e-3f);
        assertEquals(-175.0f, WallMovementMath.clampYawToWallCone(-175.0f, westFace.inwardYaw()), 1e-3f);
        assertEquals(180.0f, Math.abs(WallMovementMath.clampYawToWallCone(150.0f, westFace.inwardYaw())), 1e-3f);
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

    @Test
    void wallJumpTrajectoriesAchieveOneBlockRiseAndThreePointFiveBlockDistanceAtOnePointFiveGravity() {
        assertEquals(0.04, WallMovementMath.TACTICAL_EXTRA_GRAVITY, 1e-9);
        assertEquals(1.5, WallMovementMath.TACTICAL_GRAVITY_MULTIPLIER, 1e-9);
        assertEquals(8, WallMovementMath.WALL_JUMP_ANIM_TICKS);

        double peak = WallMovementMath.simulatePeakHeight(
            WallMovementMath.WALL_JUMP_INITIAL_VY, WallMovementMath.TACTICAL_EXTRA_GRAVITY);
        assertEquals(1.0, peak, 0.02, "蹬牆跳應精準向上抬升 1.0 格");

        double dist = WallMovementMath.WALL_JUMP_HORIZ_SPEED * WallMovementMath.WALL_JUMP_FLAT_AIR_TICKS;
        assertEquals(3.5, dist, 0.02, "蹬牆跳平地基準最大水平距離應為 3.5 格 (+1.0 格)");
    }

    @Test
    void upwardSlideJumpRisesTwoBlocksHigherAndDecaysTheSameWay() {
        double[] expected = { 3.0, 2.25, 1.65 };
        for (int i = 0; i < expected.length; i++) {
            double scale = WallMovementMath.resolveDecayedWallJumpScale(i, 0.0, 1.0, 0.0, 1.0);
            double up = WallMovementMath.simulatePeakHeight(
                WallMovementMath.wallJumpInitialVyForScale(scale, true), WallMovementMath.TACTICAL_EXTRA_GRAVITY);
            double other = WallMovementMath.simulatePeakHeight(
                WallMovementMath.wallJumpInitialVyForScale(scale, false), WallMovementMath.TACTICAL_EXTRA_GRAVITY);
            assertEquals(expected[i], up, 0.02);
            assertEquals(WallMovementMath.WALL_JUMP_TARGET_HEIGHT * scale, other, 0.02, "其他方向高度不變");
        }
        assertEquals(0.0, WallMovementMath.wallJumpInitialVyForScale(0.0, true), 1e-9);
    }

    @Test
    void onlyForwardJumpWhileSlidingCountsAsUpward() {
        // 外法線 +Z（牆在北側）；yaw 180 = 正面朝牆
        assertTrue(WallMovementMath.isUpwardSlideJump(true, 180.0f, 0.0f, 1.0f, 0.0, 1.0));
        assertTrue(WallMovementMath.isUpwardSlideJump(true, 135.0f, 0.0f, 1.0f, 0.0, 1.0));
        assertFalse(WallMovementMath.isUpwardSlideJump(false, 180.0f, 0.0f, 1.0f, 0.0, 1.0), "窺探中蹬牆跳不加高");
        assertFalse(WallMovementMath.isUpwardSlideJump(true, 180.0f, 0.0f, -1.0f, 0.0, 1.0), "往後");
        assertFalse(WallMovementMath.isUpwardSlideJump(true, 180.0f, 1.0f, 0.0f, 0.0, 1.0), "往側邊");
        assertFalse(WallMovementMath.isUpwardSlideJump(true, 180.0f, 1.0f, 1.0f, 0.0, 1.0), "斜向");
        assertFalse(WallMovementMath.isUpwardSlideJump(true, 110.0f, 0.0f, 1.0f, 0.0, 1.0), "視角偏離牆面");
    }

    @Test
    void ledgeStaysReachableAtTheTopOfAnUpwardJump() {
        double node = WallMovementMath.wallNodeYAfterJump(2.0, 1.0, true);
        double ref = WallMovementMath.climbReferenceY(0.0, node, 5.0);
        assertTrue(WallMovementMath.isWithinClimbReach(6.8, ref), "跳到最高點時腳上方 1.8 格的牆緣要抓得到");
        assertFalse(WallMovementMath.isWithinClimbReach(7.5, ref));
        assertEquals(2.0, WallMovementMath.wallNodeYAfterJump(2.0, 1.0, false), 1e-9);
    }

    @Test
    void diveTrajectoriesCalibrateToFourPointFiveBlocksAtOnePointFiveGravity() {
        double airTicks = WallMovementMath.simulateFlatAirTicks(
            WallMovementMath.DIVE_REFERENCE_TAKEOFF_VY, WallMovementMath.TACTICAL_EXTRA_GRAVITY);
        double dist = WallMovementMath.DIVE_HORIZ_SPEED * airTicks;
        assertEquals(4.5, dist, 0.02, "飛撲平地基準最大水平距離應校準為 4.5 格 (+1.0 格)");
        assertTrue(WallMovementMath.DIVE_HORIZ_SPEED < 0.65,
            "新版 4.5 格校準速度應取代舊版 13 格/秒 (0.65 blocks/tick)");
        assertEquals(WallMovementMath.DIVE_HORIZ_SPEED, DiveLock.MAX_HORIZONTAL, 1e-9);
    }

    @Test
    void wallJumpVelocitySupportsOmnidirectionalAndTangentWallSkimProjection() {
        // 牆面在北側（外法線朝南 +Z）：視角看向西北斜前方 (+110°, wx ≈ -0.94, wz ≈ -0.34) 並按 W，
        // 屬撞牆／貼牆切線角度，應沿牆面外切線 (-X) 無損投影保留 3.5 格切線滑行並疊加 +0.04 blocks/tick 離牆法線分離
        WallMovementMath.HorizontalDir skimLeft = WallMovementMath.resolveWallJumpVelocity(110.0f, 0.0f, 1.0f, 0.0, 1.0);
        assertEquals(-WallMovementMath.WALL_JUMP_HORIZ_SPEED, skimLeft.x(), 1e-6);
        assertEquals(WallMovementMath.WALL_JUMP_SKIM_NORMAL_SPEED, skimLeft.z(), 1e-6);
        double airTicks = WallMovementMath.simulateFlatAirTicks(
            WallMovementMath.WALL_JUMP_INITIAL_VY, WallMovementMath.TACTICAL_EXTRA_GRAVITY);
        assertEquals(3.5, Math.abs(skimLeft.x()) * airTicks, 0.02, "貼牆滑行式蹬牆跳必須完整保留 3.5 格切線距離");

        // 視角看向東北 (-110°) 並按 W，應沿東側外切線 (+X) 無損滑行＋+0.04 法線分離
        WallMovementMath.HorizontalDir skimRight = WallMovementMath.resolveWallJumpVelocity(-110.0f, 0.0f, 1.0f, 0.0, 1.0);
        assertEquals(WallMovementMath.WALL_JUMP_HORIZ_SPEED, skimRight.x(), 1e-6);
        assertEquals(WallMovementMath.WALL_JUMP_SKIM_NORMAL_SPEED, skimRight.z(), 1e-6);

        // 面朝北 (180°) 按 S（後退）或按下斜外方移動鍵應純粹全向遠離牆面 (+Z)
        WallMovementMath.HorizontalDir straightBack = WallMovementMath.resolveWallJumpDirection(180.0f, 0.0f, -1.0f, 0.0, 1.0);
        assertEquals(0.0, straightBack.x(), 1e-4);
        assertEquals(1.0, straightBack.z(), 1e-4);

        WallMovementMath.HorizontalDir lookLeftA = WallMovementMath.resolveWallJumpDirection(110.0f, 1.0f, 0.0f, 0.0, 1.0);
        assertTrue(lookLeftA.z() > 0.85, "自身側向遠離牆體方向應完整保留全向映射");
    }

    @Test
    void forwardWallJumpKeepsForwardMomentumWithContactSlowdownInsteadOfSidewaysFling() {
        // 外法線 +Z（牆在北側）；yaw 180 = 正面朝牆
        for (float yaw : new float[] { 180.0f, 160.0f, 200.0f, 135.0f }) {
            WallMovementMath.HorizontalDir v = WallMovementMath.resolveWallJumpVelocity(yaw, 0.0f, 1.0f, 0.0, 1.0);
            double wishX = -Math.sin(Math.toRadians(yaw));
            double wishZ = Math.cos(Math.toRadians(yaw));
            double speed = Math.hypot(v.x(), v.z());
            assertEquals(wishX, v.x() / speed, 1e-6, "方向必須沿視角向前，yaw=" + yaw);
            assertEquals(wishZ, v.z() / speed, 1e-6);
            double scale = speed / WallMovementMath.WALL_JUMP_HORIZ_SPEED;
            assertTrue(scale >= WallMovementMath.WALL_CONTACT_HEAD_ON_SCALE - 1e-9 && scale < 1.0, "scale=" + scale);
        }
        assertEquals(WallMovementMath.WALL_CONTACT_HEAD_ON_SCALE, WallMovementMath.wallContactSpeedScale(1.0), 1e-9);
        assertTrue(WallMovementMath.wallContactSpeedScale(0.7) > WallMovementMath.wallContactSpeedScale(0.95));
    }

    @Test
    void wallInputGateEnforcesHeldKeySnapshotRisingEdgeAndThreeTickBuffer() {
        WallMovementMath.WallInputGate gate = new WallMovementMath.WallInputGate();
        int heldBoth = WallMovementMath.WallInputGate.KEY_W | WallMovementMath.WallInputGate.KEY_SPACE;

        // Tick 0 進入身法時 W 與 Space 已按住：記錄 heldFromBeforeState 且不觸發
        assertEquals(0, gate.step(true, 3, heldBoth));
        // 持續按住超過 3 ticks 依然絕對不觸發（防起跳殘留輸入誤觸）
        assertEquals(0, gate.step(true, 3, heldBoth));
        assertEquals(0, gate.step(true, 3, heldBoth));
        assertEquals(0, gate.step(true, 3, heldBoth));

        // 玩家放開 W 但仍按住 Space -> 解鎖 W、維持鎖住 Space
        assertEquals(0, gate.step(true, 3, WallMovementMath.WallInputGate.KEY_SPACE));
        // 重新按下 W（全新上升沿且 >= 3 ticks 緩衝）-> 正式觸發蹬牆跳
        int trigW = gate.step(true, 3, WallMovementMath.WallInputGate.KEY_W | WallMovementMath.WallInputGate.KEY_SPACE);
        assertEquals(WallMovementMath.WallInputGate.KEY_W, trigW);
        // 該次過程中仍未放開的 Space 絕不能在途中觸發掉落
        assertEquals(0, trigW & WallMovementMath.WallInputGate.KEY_SPACE);

        // 測試 3 ticks 穩定緩衝：進牆僅 1 tick 時立刻放開又按下方向鍵仍應先被緩衝擋下
        WallMovementMath.WallInputGate fresh = new WallMovementMath.WallInputGate();
        assertEquals(0, fresh.step(true, 4, 0)); // tick 0
        assertEquals(0, fresh.step(true, 4, WallMovementMath.WallInputGate.KEY_D)); // tick 1 < 3 -> 暫緩
        assertEquals(0, fresh.step(true, 4, 0)); // tick 2 放開
        assertEquals(WallMovementMath.WallInputGate.KEY_D,
            fresh.step(true, 4, WallMovementMath.WallInputGate.KEY_D)); // tick 3 >= 3 且為全新上升沿 -> 觸發
    }

    @Test
    void wallSlideExponentialVelocityConvergesFromFastFallAndApexAndModulatesFeedback() {
        // 情況 A：高速下墜 v_y = -0.60，阻尼 k_decel = 0.22 應平滑減速並在 12~16 ticks 接近 -0.08，嚴禁首 tick 歸零
        double fastVy = -0.60;
        double tick1Fast = WallMovementMath.stepWallSlideVerticalVelocity(fastVy);
        assertEquals(-0.60 + (-0.08 - (-0.60)) * 0.22, tick1Fast, 1e-9);
        assertTrue(tick1Fast < -0.45 && tick1Fast > -0.60, "首 tick 必須保留慣性平滑制動");
        assertTrue(WallMovementMath.isWallSlideHighSpeed(tick1Fast));
        assertEquals(3, WallMovementMath.wallSlideParticleCount(tick1Fast));
        assertEquals(1.05f, WallMovementMath.wallSlideSoundPitch(fastVy), 1e-4f);

        double cur = fastVy;
        for (int t = 0; t < 15; t++) cur = WallMovementMath.stepWallSlideVerticalVelocity(cur);
        assertTrue(cur <= -0.08 && cur > -0.10, "15 ticks 後應平滑逼近 -0.08，實際=" + cur);
        for (int t = 0; t < 20; t++) cur = WallMovementMath.stepWallSlideVerticalVelocity(cur);
        assertEquals(-0.08, cur, 1e-9, "進入閾值 < 0.002 後應鎖定於 -0.08");
        assertEquals(2, WallMovementMath.wallSlideParticleCount(cur));
        assertEquals(0.90f, WallMovementMath.wallSlideSoundPitch(cur), 1e-4f);

        // 情況 B：頂點慢速 v_y = +0.02，加速 k_accel = 0.18 平滑過渡至 -0.08
        double apexVy = 0.02;
        double tick1Apex = WallMovementMath.stepWallSlideVerticalVelocity(apexVy);
        assertEquals(0.02 + (-0.08 - 0.02) * 0.18, tick1Apex, 1e-9);
        for (int t = 0; t < 25; t++) apexVy = WallMovementMath.stepWallSlideVerticalVelocity(apexVy);
        assertEquals(-0.08, apexVy, 1e-9);
    }

    @Test
    void horizontalToleranceCoversForwardReachAndBackwardOvershootAndRespectsSuppression() {
        assertTrue(WallMovementMath.isWithinHorizontalTolerance(0.0, true));
        assertTrue(WallMovementMath.isWithinHorizontalTolerance(0.65, true));
        assertFalse(WallMovementMath.isWithinHorizontalTolerance(0.66, true));
        assertTrue(WallMovementMath.isWithinHorizontalTolerance(-0.18, true));
        assertFalse(WallMovementMath.isWithinHorizontalTolerance(-0.19, true));

        // 鬆手 15 ticks 寬容抑制期間關閉額外吸附距離
        assertTrue(WallMovementMath.isWithinHorizontalTolerance(0.05, false));
        assertFalse(WallMovementMath.isWithinHorizontalTolerance(0.45, false));
        assertFalse(WallMovementMath.isWithinHorizontalTolerance(-0.10, false));
    }

    @Test
    void ledgeVerticalWindowAndSweptFallSamplingCoverFastDropsAndSmoothSnap() {
        double wallTop = 10.0;
        assertTrue(WallMovementMath.isWithinLedgeVerticalWindow(wallTop + 0.55, wallTop));
        assertFalse(WallMovementMath.isWithinLedgeVerticalWindow(wallTop + 0.56, wallTop));
        assertTrue(WallMovementMath.isWithinLedgeVerticalWindow(wallTop - 0.65, wallTop));
        assertFalse(WallMovementMath.isWithinLedgeVerticalWindow(wallTop - 0.66, wallTop));

        // 貼牆滑行高處容錯與底層離地 >= 1.15 格安全下限
        assertTrue(WallMovementMath.isWithinSlideVerticalWindow(wallTop + 0.80, wallTop, 1.15));
        assertFalse(WallMovementMath.isWithinSlideVerticalWindow(wallTop + 0.80, wallTop, 1.14));
        assertFalse(WallMovementMath.isWithinSlideVerticalWindow(wallTop + 0.81, wallTop, 2.00));

        // 高速下墜 (v_y < -0.25) 兩 tick 軌跡掃描與 3 tick 平滑貼牆曲線
        double[] fastSamples = WallMovementMath.sweptVerticalSamples(12.0, 11.1, -0.55);
        assertTrue(fastSamples.length >= 3, "高速下墜應產生連續取樣點");
        assertEquals(12.0, fastSamples[0], 1e-6);
        assertEquals(11.1, fastSamples[fastSamples.length - 1], 1e-6);
        assertEquals(1, WallMovementMath.sweptVerticalSamples(11.2, 11.1, -0.10).length);

        assertEquals(0.0, WallMovementMath.smoothWallSnapFactor(0), 1e-6);
        double f1 = WallMovementMath.smoothWallSnapFactor(1);
        double f2 = WallMovementMath.smoothWallSnapFactor(2);
        assertTrue(f1 > 0.0 && f1 < 0.5 && f2 > 0.5 && f2 < 1.0);
        assertEquals(1.0, WallMovementMath.smoothWallSnapFactor(3), 1e-6);
    }

    @Test
    void fastDropClimbInitialClearanceClampAndCameraOutwardBufferPreventJitter() {
        // 高速下墜於牆面 Z=0..1（法線朝北 -Z）貼過頭且眼睛低於牆底緣 (wallBaseY=11.0)：應拉回 Z=minZ-0.31 且抬升至眼睛安全線以上
        double[] clamped = WallMovementMath.clampInitialClimbStartPos(
            0.5, 9.10, 0.08, 1.62,
            0.0, 1.0, 0.0, 1.0,
            11.0, 12.0,
            0.0, -1.0, false);
        assertEquals(-0.31, clamped[2], 1e-6, "水平位置必須拉回標準 0.31 格安全貼牆偏移");
        assertTrue(clamped[1] + 1.62 >= 11.0 + WallMovementMath.WALL_CLIMB_EYE_SAFE_CLEARANCE - 1e-6,
            "眼睛高度應於首 tick 抬升至目標方塊底緣安全線以上");
        assertTrue(clamped[1] < 12.0, "抬升後仍須保留向上翻越至牆頂之插值空間");

        // 相機 Y 單調遞增與法線外推 0.15 格防穿模
        assertEquals(11.4, WallMovementMath.resolveMonotonicClimbY(11.4, 11.1), 1e-6);
        assertEquals(11.8, WallMovementMath.resolveMonotonicClimbY(11.4, 11.8), 1e-6);
        double[] camOut = WallMovementMath.offsetCameraAlongNormal(0.5, 11.5, -0.31, 0.0, -1.0,
            WallMovementMath.WALL_CLIMB_CAMERA_OUTWARD_BUFFER);
        assertEquals(-0.46, camOut[2], 1e-6);
    }

    @Test
    void brAllowsLowLedgesAboveOnePointZeroFiveWhileNonBrJumpsClearsUnderOnePointFive() {
        // AX-04：大逃殺允許 > 1.05 格（例如 1.06 ～ 1.68 格柵欄＋活板門組合），但 1.00 格實心方塊維持不攀爬
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(1.00, 2.0, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifyLedgeAction(1.06, 2.0, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifyLedgeAction(1.25, 2.0, true));

        // 大廳可攀爬 >= 1.5 格，但 < 1.5 格（含 1.44 格以內）不觸發攀爬，直接靠 1.48 格單次跳躍跨過
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifyLedgeAction(1.25, 2.0, true, WallMovementMath.MIN_LEDGE_HEIGHT));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifyLedgeAction(1.50, 2.0, true, WallMovementMath.MIN_LEDGE_HEIGHT));

        double nonBrVy = WallMovementMath.solveInitialVyForHeight(WallMovementMath.NON_BR_JUMP_MAX_HEIGHT, 0.0);
        double peak = WallMovementMath.simulatePeakHeight(nonBrVy, 0.0);
        assertTrue(peak >= 1.46 && peak < 1.50,
            "非大逃殺單次跳躍高度應穩上 < 1.5 格阻礙且不超過 1.50 格: " + peak);
    }

    @Test
    void recessedUpperIronBarsDoNotMergeIntoSolidOuterWallHeight() {
        // AX-06：玩家在 -X 側（outwardNx = -1），下層 0..1 實心方塊上方置有 0.4375..0.5625 鐵欄杆 → 內縮 0.4375 >= 0.20 應中止合併
        assertTrue(WallMovementMath.isRecessedUpperAttachment(
            0.0, 1.0, 0.0, 1.0,
            0.4375, 0.5625, 0.0, 1.0,
            -1, 0));
        // 玩家在 +Z 側（outwardNz = +1），上層同樣是 0..1 完整實心方塊 → 無內縮應持續合併牆高
        assertFalse(WallMovementMath.isRecessedUpperAttachment(
            0.0, 1.0, 0.0, 1.0,
            0.0, 1.0, 0.0, 1.0,
            0, 1));
    }

    @Test
    void asymmetricTriggerConesRejectBackFacingAndDowngradeObliqueClimbToSlide() {
        // AY-03：0° / 30° / 45° 正對可攀爬牆 -> 攀爬／窺探；50° / 70° / 75° 斜角可攀爬牆 -> 降級貼牆滑行；80° / 135° / 180° -> 拒絕
        assertEquals(WallMovementMath.ApproachResult.CLIMB_OR_PEEK,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(0.0)), 2.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.CLIMB_OR_PEEK,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(45.0)), 2.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.OBLIQUE_SLIDE,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(50.0)), 2.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.OBLIQUE_SLIDE,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(70.0)), 2.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.OBLIQUE_SLIDE,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(75.0)), 4.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.NONE,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(80.0)), 4.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
        assertEquals(WallMovementMath.ApproachResult.NONE,
            WallMovementMath.classifyWallApproach(Math.cos(Math.toRadians(160.0)), 2.0, WallMovementMath.MIN_BR_CLIMB_HEIGHT));
    }

    @Test
    void slideOpeningIgnoresHalfBlockSlitsAndConvertsFromOneBlockByMode() {
        // AY-02：僅 0.5 格的夾縫任何模式都不能抓；>= 1.0 格在大逃殺／大廳依淨空攀爬，非大逃殺維持窺探
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifySlideOpeningAction(0.45, true));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifySlideOpeningAction(0.50, true));
        assertEquals(WallMovementMath.LedgeAction.NONE,
            WallMovementMath.classifySlideOpeningAction(0.85, false));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_PRONE,
            WallMovementMath.classifySlideOpeningAction(1.00, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_CROUCH,
            WallMovementMath.classifySlideOpeningAction(1.50, true));
        assertEquals(WallMovementMath.LedgeAction.CLIMB_STAND,
            WallMovementMath.classifySlideOpeningAction(2.00, true));
        assertEquals(WallMovementMath.LedgeAction.PEEK,
            WallMovementMath.classifySlideOpeningAction(2.00, false));
    }

    @Test
    void jump1NeverTriggersWallSlideAndWallJumpDecaysOnePointZeroToZeroPointFiveFiveAndResetsOnWallTurn() {
        // 地面按住空白鍵起跳（含落地連跳）永遠不抓牆；必須滯空放開後再按第二下
        WallMovementMath.AirJumpPress press = new WallMovementMath.AirJumpPress();
        assertFalse(press.step(true, true));
        for (int t = 0; t < 20; t++) assertFalse(press.step(false, true), "按住不放不可抓牆");
        assertFalse(press.step(true, true), "按住落地連跳不可抓牆");
        assertFalse(press.step(false, true));
        assertFalse(press.step(false, false));
        assertTrue(press.step(false, true), "空中第二下才抓牆");
        press.consume();
        assertFalse(press.step(false, true), "抓過牆後要重新按一次");
        // 稍早按下又放開：緩衝內仍可抓牆，逾時失效
        press.step(false, false);
        assertTrue(press.step(false, true));
        for (int t = 0; t < WallMovementMath.AIR_JUMP_BUFFER_TICKS; t++) assertTrue(press.step(false, false));
        assertFalse(press.step(false, false));

        // 同一牆面連續蹬牆跳線性衰減 1.0 -> 0.75 -> 0.55，第 4 次上限封鎖 (0.0)
        assertEquals(1.0, WallMovementMath.resolveDecayedWallJumpScale(0, 0, 1, 0, 1), 1e-6);
        assertEquals(0.75, WallMovementMath.resolveDecayedWallJumpScale(1, 0, 1, 0, 1), 1e-6);
        assertEquals(0.55, WallMovementMath.resolveDecayedWallJumpScale(2, 0, 1, 0, 1), 1e-6);
        assertEquals(0.0, WallMovementMath.resolveDecayedWallJumpScale(3, 0, 1, 0, 1), 1e-6);

        // 切換至法線夾角 > 60° 的不同牆面（例如 90° 轉角牆或 180° 對向牆）立即重置衰減為 1.0
        assertEquals(1.0, WallMovementMath.resolveDecayedWallJumpScale(3, 0, 1, 1, 0), 1e-6);
        assertEquals(1.0, WallMovementMath.resolveDecayedWallJumpScale(3, 0, 1, 0, -1), 1e-6);

        // 2+ 格高牆於大廳與大逃殺一律先進入分階段窺探 (PEEK_EYE_ABOVE = 0.40m)，<= 1.55m 維持流暢直接起跳跨翻
        assertTrue(WallMovementMath.shouldStagePeekFirst(true, 2.0));
        assertFalse(WallMovementMath.shouldStagePeekFirst(true, 1.5));
        assertFalse(WallMovementMath.shouldStagePeekFirst(false, 2.0));
        assertEquals(0.40, WallClimb.PEEK_EYE_ABOVE, 0.05);
    }
}
