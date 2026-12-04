package com.provinggrounds.core;

import com.provinggrounds.modes.br.BRMovement;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證 Phase 1 [P1-01] & [P1-02] 純物理數學：
 *   1. Air Strafe 弧線旋轉維持切線動量且不超過起跳初速 × 1.05（杜絕無限加速）。
 *   2. Air Brake 每 tick 衰減 22% 水平速度，反向微調上限為 0.08 格／tick。
 *   3. 單次跳躍高度鎖定 <= 1.10 格（穩上 1.0 格方塊，絕無法上 1.5 格高）。
 */
class AirStrafePhysicsTest {

    @Test
    void airStrafeCurvesAndCapsAtFivePercentAboveTakeoff() {
        double takeoff = 0.28;
        Vec3 v = new Vec3(0.0, 0.2, takeoff); // 朝南起跳
        float yaw = 0.0f;
        double maxEastX = 0.0;
        for (int t = 0; t < 10; t++) {
            yaw -= 12.0f; // 向左急轉
            v = AirStrafePhysics.stepAirCurve(v, yaw, Math.hypot(v.x, v.z), takeoff, -12.0f, 1.0f);
            double h = Math.hypot(v.x, v.z);
            assertTrue(h <= takeoff * AirStrafePhysics.STRAFE_CAP_MULT + 1e-6,
                "Air Strafe 速度不可超過起跳初速 × 1.05，目前=" + h);
            assertTrue(h >= takeoff * 0.90, "Air Strafe 應保持切線動量，目前=" + h);
            maxEastX = Math.max(maxEastX, v.x);
        }
        // 前半段先往左(東+X)劃出 C 型弧線，後半段再繞成 U 型回頭(-Z)
        assertTrue(maxEastX > 0.18, "向左旋轉跳中段應往側向偏轉出弧線，maxEastX=" + maxEastX);
        assertTrue(v.z < -0.20, "持續轉向應可劃出 U 型弧線回折，最終 v=" + v);
    }

    @Test
    void airBrakeDecaysTwentyTwoPercentPerTickAndCapsReverseAtZeroPointZeroEight() {
        Vec3 v = new Vec3(0.0, 0.2, 0.30);
        Vec3 d1 = AirStrafePhysics.applyBrakeDecay(v);
        assertEquals(0.30 * 0.78, Math.hypot(d1.x, d1.z), 1e-6);

        // 已經煞停後若嘗試向後倒飛（朝北移動 -Z 而面向南 yaw=0），封頂 0.08
        Vec3 reverse = new Vec3(0.0, 0.0, -0.25);
        Vec3 capped = AirStrafePhysics.clampReverseSpeed(reverse, 0.0f, true);
        assertEquals(0.08, Math.hypot(capped.x, capped.z), 1e-6);
    }

    @Test
    void jumpHeightFloorClearsOneBlockAndRemainsFarBelowOnePointFive() throws Exception {
        Method jumpHeightFor = BRMovement.class.getDeclaredMethod("jumpHeightFor", double.class);
        Method velocityForHeight = BRMovement.class.getDeclaredMethod("velocityForHeight", double.class);
        jumpHeightFor.setAccessible(true);
        velocityForHeight.setAccessible(true);

        for (double target : new double[] { BRMovement.LOBBY_JUMP_HEIGHT, BRMovement.GLOBAL_MAX_JUMP_HEIGHT }) {
            double v = (double) velocityForHeight.invoke(null, target);
            double apex = (double) jumpHeightFor.invoke(null, v);
            assertTrue(apex > 1.02, "應可穩定跳上 1.0 格方塊，實際高度=" + apex);
            assertTrue(apex < 1.15, "無 stepHeight 時應遠低於 1.5 格高台，實際高度=" + apex);
        }
    }
}
