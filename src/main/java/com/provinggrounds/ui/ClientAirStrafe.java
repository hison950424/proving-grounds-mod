package com.provinggrounds.ui;

import com.provinggrounds.client.ClientDiveData;
import com.provinggrounds.core.AirStrafePhysics;
import com.provinggrounds.network.AirStrafeSyncPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: ClientAirStrafe.java
 * 目的: 客戶端本地玩家的空中弧線旋轉跳（Air Strafe）、空中逆向急停（Air Brake）與空中 stepHeight 歸零控制器。
 *   - 嚴格互斥：飛撲（AM-01）、原地跳趴（AM-02）、翻爬、窺探衝刺、游泳／爬梯中自動停用。
 *   - 每次狀態轉換同步至伺服器，維持雙端一致。
 */
public final class ClientAirStrafe {

    private static final double COS_45 = Math.cos(Math.toRadians(45.0));

    private static boolean active;
    /** 被道具彈飛（水平速度遠超過跳躍）中：不套用空中限速，落地才恢復；最長 5 秒保險。 */
    private static boolean launched;
    private static int launchedTicks;
    /** 比一般跳躍（含衝刺跳）快很多的水平速度（格／tick），超過就視為被彈飛。 */
    private static final double LAUNCH_SPEED = 0.75;
    private static boolean wasOnGround = true;
    private static boolean jumpedThisAir;
    private static double takeoffSpeed;
    private static boolean forwardTakeoff;
    private static boolean brakedZero;
    private static float prevYaw;

    private static boolean stepCurveActive;
    private static boolean stepBrakeActive;
    private static boolean stepSteerActive;
    private static boolean airSteerUsed;
    private static double preStepSpeed;
    private static float stepYawDelta;
    private static float stepFwd;
    private static float stepSide;

    private static boolean lastSentAir;
    private static byte lastSentMode = -1;

    private ClientAirStrafe() {}

    public static void clear() {
        active = false;
        launched = false;
        launchedTicks = 0;
        wasOnGround = true;
        jumpedThisAir = false;
        brakedZero = false;
        stepCurveActive = false;
        stepBrakeActive = false;
        stepSteerActive = false;
        airSteerUsed = false;
        lastSentAir = false;
        lastSentMode = -1;
        fromIce = false;
    }

    /** 這次滯空是從冰塊（滑度 > 0.9）起跳或滑出的：空中速度上限放寬到 0.75。 */
    private static boolean fromIce;

    private static boolean iceUnder(Player p) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(p.getX(), p.getBoundingBox().minY - 0.500001, p.getZ());
        return p.level().getBlockState(pos).getFriction(p.level(), pos, p) > 0.9f;
    }

    private static double sysMax() {
        return fromIce ? AirStrafePhysics.MAX_ICE_AIR_SPEED : AirStrafePhysics.MAX_SYSTEM_AIR_SPEED;
    }

    public static boolean isExcluded(Player p) {
        if (AirStrafePhysics.isBaseExcluded(p)) return true;
        return p != null && p.isLocalPlayer()
            && (launched || ClientDiveData.diving() || com.provinggrounds.special.client.ClientPlan15.dashing()); // DASH 比跳躍快，不能被空中限速砍掉
    }

    public static boolean shouldZeroClientStepHeight(Player p) {
        return p != null && p.isLocalPlayer() && !p.onGround() && jumpedThisAir && !isExcluded(p);
    }

    public static void onJumpTakeoff(LocalPlayer p) {
        if (p == null) return;
        if (p.onGround()) fromIce = iceUnder(p);
        if (isExcluded(p)) return;
        Vec3 v = p.getDeltaMovement();
        captureTakeoff(v.x, v.z, p.getYRot());
        jumpedThisAir = true;
        syncIfChanged(true, AirStrafePhysics.MODE_NORMAL);
    }

    private static void captureTakeoff(double vx, double vz, float yaw) {
        double spd = Math.hypot(vx, vz);
        active = true;
        takeoffSpeed = spd;
        if (spd > 1e-4) {
            double rad = Math.toRadians(yaw);
            double lookX = -Math.sin(rad);
            double lookZ = Math.cos(rad);
            forwardTakeoff = ((vx / spd) * lookX + (vz / spd) * lookZ) > COS_45;
        } else {
            forwardTakeoff = false;
        }
        brakedZero = false;
        prevYaw = yaw;
    }

    public static Vec3 beforeTravel(LocalPlayer p, Vec3 travelVector) {
        stepCurveActive = false;
        stepBrakeActive = false;
        stepSteerActive = false;
        if (p != null) fromIce = p.onGround() ? iceUnder(p) : fromIce && !p.isInWater() && !p.onClimbable();
        if (p != null && launched && (p.onGround() || p.isInWater() || p.onClimbable() || ++launchedTicks > 100)) {
            launched = false; // 落地、入水、攀爬或超過 5 秒：恢復一般空中限速
            launchedTicks = 0;
        }
        if (p == null || isExcluded(p)) {
            if (active || jumpedThisAir) {
                active = false;
                jumpedThisAir = false;
                brakedZero = false;
                airSteerUsed = false;
                syncIfChanged(false, AirStrafePhysics.MODE_NONE);
            }
            if (p != null) {
                wasOnGround = p.onGround();
                prevYaw = p.getYRot();
            }
            return travelVector;
        }

        if (p.onGround()) {
            if (active || jumpedThisAir) {
                active = false;
                jumpedThisAir = false;
                brakedZero = false;
                airSteerUsed = false;
                syncIfChanged(false, AirStrafePhysics.MODE_NONE);
            }
            wasOnGround = true;
            prevYaw = p.getYRot();
            return travelVector;
        }

        Vec3 vel = p.getDeltaMovement();
        double horizontal = Math.hypot(vel.x, vel.z);
        if (!launched && horizontal > Math.max(LAUNCH_SPEED, active ? takeoffSpeed * 1.5 + 0.3 : 0)) {
            // 炸彈包、風場等沒有傷害的推力：不是自己跳出來的速度，不能被空中限速砍掉
            launched = true;
            launchedTicks = 0;
            active = false;
            jumpedThisAir = false;
            syncIfChanged(false, AirStrafePhysics.MODE_NONE);
            wasOnGround = false;
            return travelVector;
        }
        if (wasOnGround && !active && (vel.y > 0.02 || p.input.jumping)) {
            captureTakeoff(vel.x, vel.z, p.getYRot());
            jumpedThisAir = true;
        }
        wasOnGround = false;

        if (!active) {
            prevYaw = p.getYRot();
            return travelVector;
        }

        float curYaw = p.getYRot();
        float yawDelta = Mth.wrapDegrees(curYaw - prevYaw);
        prevYaw = curYaw;

        float fwd = p.input.forwardImpulse;
        float side = p.input.leftImpulse; // A = +1, D = -1

        boolean curveInput = (-yawDelta * side) > 0.15f && Math.abs(side) > 0.1f;
        boolean counterInput = AirStrafePhysics.isCounterStrafeInput(vel, curYaw, fwd, side);
        if (counterInput || curveInput || fwd < -0.1f) { // 按住後退一律走空中操控，才能退回來
            stepSteerActive = true;
            stepCurveActive = curveInput;
            airSteerUsed = true;
            preStepSpeed = Math.hypot(vel.x, vel.z);
            stepYawDelta = yawDelta;
            stepFwd = fwd;
            stepSide = side;
            syncIfChanged(jumpedThisAir, counterInput ? AirStrafePhysics.MODE_COUNTER_STRAFE : AirStrafePhysics.MODE_STRAFE);
            return travelVector;
        }

        if (forwardTakeoff && fwd < -0.1f) {
            stepBrakeActive = true;
            Vec3 decayed = AirStrafePhysics.applyBrakeDecay(vel);
            if (Math.hypot(decayed.x, decayed.z) < 0.04) brakedZero = true;
            p.setDeltaMovement(AirStrafePhysics.clampReverseSpeed(decayed, curYaw, brakedZero));
            syncIfChanged(jumpedThisAir, AirStrafePhysics.MODE_BRAKE);
            return new Vec3(travelVector.x, travelVector.y, Math.max(travelVector.z, -0.25));
        }

        if (airSteerUsed) {
            preStepSpeed = Math.hypot(vel.x, vel.z);
        }
        syncIfChanged(jumpedThisAir, AirStrafePhysics.MODE_NORMAL);
        return travelVector;
    }

    public static void afterTravel(LocalPlayer p) {
        if (p == null || p.onGround() || !active || isExcluded(p)) return;
        Vec3 v = p.getDeltaMovement();
        if (stepBrakeActive) {
            Vec3 capped = AirStrafePhysics.clampReverseSpeed(v, p.getYRot(), brakedZero);
            if (Math.hypot(capped.x, capped.z) < 0.04) brakedZero = true;
            p.setDeltaMovement(capped);
            return;
        }
        // 受擊擊退不在限速範圍內
        if (p.hurtTime > 0) return;
        double cap = AirStrafePhysics.airSpeedCap(takeoffSpeed, sysMax());
        if (stepSteerActive) {
            v = AirStrafePhysics.stepCounterStrafeAir(v, p.getYRot(), stepFwd, stepSide, takeoffSpeed, stepCurveActive, sysMax());
        } else if (airSteerUsed) {
            // 轉向後平滑保持動量（不超過上限、只衰減不增加）
            double curH = Math.hypot(v.x, v.z);
            double holdH = Math.min(cap, preStepSpeed * 0.992);
            if (curH > 1e-5 && curH < holdH) {
                double s = holdH / curH;
                v = new Vec3(v.x * s, v.y, v.z * s);
            }
        }
        p.setDeltaMovement(AirStrafePhysics.limitHorizontal(v, cap));
    }

    private static void syncIfChanged(boolean airJump, byte mode) {
        if (lastSentAir == airJump && lastSentMode == mode) return;
        lastSentAir = airJump;
        lastSentMode = mode;
        PGNetwork.sendToServer(new AirStrafeSyncPacket(airJump, (float) takeoffSpeed, mode));
    }
}
