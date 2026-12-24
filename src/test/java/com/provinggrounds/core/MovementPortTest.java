package com.provinggrounds.core;

import com.provinggrounds.gun.SprintLockout;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: MovementPortTest.java  目的: 移植到 1.20.1 的身法規則：下樓腳步聲、窺探側看蹬牆跳、開火禁跑、靜走等速。 */
class MovementPortTest {

    @Test
    void missedStepIsFilledOnlyWhenWalkingDownFromTheGround() {
        assertTrue(StairStepAssist.isMissedDownStep(true, false, -0.25, 2.1f, 2.0f), "下樓離地：補");
        assertTrue(StairStepAssist.isMissedDownStep(true, false, 0.0, 2.1f, 2.0f), "貼地後第一個移動沒有垂直量：補");
        assertFalse(StairStepAssist.isMissedDownStep(true, true, -0.08, 2.1f, 2.0f), "接地：原版自己出聲");
        assertFalse(StairStepAssist.isMissedDownStep(false, false, -0.25, 2.1f, 2.0f), "跳躍／墜落途中：不補");
        assertFalse(StairStepAssist.isMissedDownStep(true, false, 0.42, 2.1f, 2.0f), "起跳或上升：不補");
        assertFalse(StairStepAssist.isMissedDownStep(true, false, -0.25, 1.9f, 2.0f), "步距未到：不補");
    }

    @Test
    void peekForwardJumpNeedsTheViewTurnedSideways() {
        assertFalse(WallMovementMath.isPeekSideLook(0.0f, 0.0f), "正面看牆仍是翻越");
        assertFalse(WallMovementMath.isPeekSideLook(30.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(40.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(-90.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(-130.0f, 180.0f), "跨 ±180 度");
    }

    @Test
    void peekWallJumpLaunchesTowardTheViewWithoutGoingIntoTheWall() {
        for (float yaw : new float[] { -90.0f, -60.0f, -40.0f, 40.0f, 60.0f, 90.0f, 150.0f }) {
            var v = WallMovementMath.resolvePeekWallJumpVelocity(yaw, 0.0f, 1.0f, 0.0, -1.0);
            double lookX = -Math.sin(Math.toRadians(yaw));
            assertTrue(v.z() < 0.0, "必須離牆 yaw=" + yaw);
            assertTrue(v.x() * lookX > 0.0, "水平方向跟著視線 yaw=" + yaw);
            assertTrue(Math.hypot(v.x(), v.z()) >= WallMovementMath.WALL_JUMP_HORIZ_SPEED - 1.0e-6);
        }
    }

    @Test
    void shotsLockSprintForFifteenTicksAndEachShotRestartsTheTimer() {
        SprintLockout lock = new SprintLockout(SprintLockout.LOCK_TICKS);
        UUID id = UUID.randomUUID();
        assertEquals(15, SprintLockout.LOCK_TICKS);
        assertTrue(lock.filterSprint(true, id, 100), "沒開過槍可以跑");

        lock.onShot(id, 100);
        for (int t = 100; t < 115; t++) assertFalse(lock.filterSprint(true, id, t), "tick " + t + " 應禁跑");
        assertTrue(lock.filterSprint(true, id, 115), "滿 15 tick 恢復");

        lock.onShot(id, 200);
        lock.onShot(id, 210); // 連發刷新
        assertTrue(lock.isLocked(id, 224));
        assertFalse(lock.isLocked(id, 225));

        assertFalse(lock.filterSprint(false, id, 300), "解除衝刺的呼叫永遠照做");
        assertFalse(lock.isLocked(UUID.randomUUID(), 201), "只鎖開槍的人");
        assertFalse(lock.isLocked(id, 3), "重生後 tickCount 歸零不得卡住");
    }

    @Test
    void sprintMomentumIsDroppedWhenSlowingDown() {
        double limit = MoveInputMath.steadySpeedLimit(0.6, 0.1);
        double[] v = MoveInputMath.clampHorizontal(0.12, 0.09, limit);
        assertEquals(limit, Math.hypot(v[0], v[1]), 1e-9);
        assertEquals(0.12 / 0.09, v[0] / v[1], 1e-9);
        assertArrayEquals(new double[]{0.01, 0.0}, MoveInputMath.clampHorizontal(0.01, 0.0, limit), 1e-12);
    }

    @Test
    void quietWalkIsSameSpeedInEveryDirection() {
        for (float unit : new float[] { 1.0f, 0.3f }) { // 站立、蹲行（原版已把 0.3 乘在輸入上）
            float straight = length(MoveInputMath.equalSpeedInput(0f, unit, 0.6f));
            assertEquals(unit * 0.6f, straight, 1.0e-5f);
            for (float[] in : new float[][] { { unit, unit }, { -unit, unit }, { unit, -unit }, { unit, 0f }, { 0f, -unit } }) {
                assertEquals(straight, length(MoveInputMath.equalSpeedInput(in[0], in[1], 0.6f)), 1.0e-5f);
            }
        }
        assertTrue(MoveInputMath.vanillaOutputLength(0.6f, 0.6f) > MoveInputMath.vanillaOutputLength(0f, 0.6f) * 1.4f, "原版斜走較快");
        assertEquals(0f, length(MoveInputMath.equalSpeedInput(0f, 0f, 0.6f)));
    }

    private static float length(float[] v) {
        return (float) Math.hypot(v[0], v[1]);
    }
}
