package com.provinggrounds.core;

import net.minecraft.util.Mth;

/**
 * 檔案: WallMovementMath.java
 * 目的: 計畫書整合版（AT + AU）Phase A 純幾何／物理常數與狀態判定器（雙端共用，零 Minecraft Client 依賴，方便單元測試）：
 *   1. 五大戰術身法官方統一命名常數：窺探、攀爬、蹬牆跳、飛撲、貼牆滑行。
 *   2. [AT-01] 窺探：1.5 ～ 3.0 格高牆、牆頂淨空 >= 0.5 格；上限 60 ticks (3.0 秒)，超時或主動按跳躍鬆手進入自由落體鎖。
 *   3. [AT-02] 攀爬：大逃殺 1.5 ～ 3.0 格高牆、完成瞬間依牆頂淨空四段適配（0.5 轉窺探、1.0 趴下無額外冷卻、1.5 蹲下、>= 2.0 站立）。
 *   4. [AT-03] 貼牆滑行：>= 3.5 格高牆等速 -0.08 blocks/tick 下滑，上限 60 ticks (3.0 秒) 後進入自由落體鎖。
 *   5. 牆面廣角視角鎖：以牆面外法線反方向（面朝牆面）為中心左右各 72.5°（總廣角 145°）。
 */
public final class WallMovementMath {

    /** 五大身法官方統一命名（全域規則 1）。 */
    public static final String NAME_LEDGE_PEEK = "窺探";
    public static final String NAME_WALL_CLIMB = "攀爬";
    public static final String NAME_WALL_JUMP  = "蹬牆跳";
    public static final String NAME_DIVE       = "飛撲";
    public static final String NAME_WALL_SLIDE = "貼牆滑行";

    /** [AT-01] / [AT-02] 牆體高度範圍（1.5 ～ 3.0 格，含半磚／樓梯組合誤差容許）。 */
    public static final double MIN_LEDGE_HEIGHT = 1.45;
    public static final double MAX_LEDGE_HEIGHT = 3.05;

    /** [AT-03] 貼牆滑行觸發最低牆體高度（>= 3.5 格）。 */
    public static final double MIN_WALL_SLIDE_HEIGHT = 3.45;

    /** [AT-02] 牆頂上方淨空四段門檻（格）。 */
    public static final double CLEARANCE_PEEK   = 0.50;
    public static final double CLEARANCE_PRONE  = 1.00;
    public static final double CLEARANCE_CROUCH = 1.50;
    public static final double CLEARANCE_STAND  = 2.00;

    /** [AT-01] / [AT-03] 窺探與貼牆滑行最大持續時間（60 ticks = 3.0 秒）與等速下滑速度。 */
    public static final int PEEK_MAX_TICKS = 60;
    public static final int WALL_SLIDE_MAX_TICKS = 60;
    public static final double WALL_SLIDE_DESCENT_SPEED = -0.08;

    /** 全域規則 3：牆面接觸廣角視角鎖（總廣角 145° = ±72.5°）。 */
    public static final float WALL_VIEW_TOTAL_ANGLE_DEG = 145.0f;
    public static final float WALL_VIEW_HALF_ANGLE_DEG = WALL_VIEW_TOTAL_ANGLE_DEG * 0.5f;

    /** 攀爬完成後的姿態結果。 */
    public enum PostClimbPose {
        NONE,
        PEEK,
        PRONE,
        CROUCH,
        STAND
    }

    /** 牆面觸發分類（共用 detectLedge 結果）。 */
    public enum LedgeAction {
        NONE,
        PEEK,
        CLIMB_PRONE,
        CLIMB_CROUCH,
        CLIMB_STAND
    }

    public record WallNormal(double normalX, double normalZ, float inwardYaw) {}

    private WallMovementMath() {}

    /** [AT-01] / [AT-02] 依牆頂上方淨空判斷四段式最終姿態。 */
    public static PostClimbPose classifyPostClimbPose(double topClearance) {
        if (topClearance + 1.0e-4 < CLEARANCE_PEEK) return PostClimbPose.NONE;
        if (topClearance + 1.0e-4 < CLEARANCE_PRONE) return PostClimbPose.PEEK;
        if (topClearance + 1.0e-4 < CLEARANCE_CROUCH) return PostClimbPose.PRONE;
        if (topClearance + 1.0e-4 < CLEARANCE_STAND) return PostClimbPose.CROUCH;
        return PostClimbPose.STAND;
    }

    /**
     * 共用邊緣高度與模式判定：
     * - 高度需落在 1.5 ～ 3.0 格（含半磚／樓梯容差）且牆頂淨空 >= 0.5 格。
     * - 非大逃殺模式直接進入窺探；大逃殺模式若淨空僅 0.5 (< 1.0) 格亦轉化為窺探，其餘執行攀爬並適配姿態。
     */
    public static LedgeAction classifyLedgeAction(double wallHeight, double topClearance, boolean battleRoyaleClimbAllowed) {
        if (wallHeight < MIN_LEDGE_HEIGHT || wallHeight > MAX_LEDGE_HEIGHT) return LedgeAction.NONE;
        PostClimbPose pose = classifyPostClimbPose(topClearance);
        if (pose == PostClimbPose.NONE) return LedgeAction.NONE;
        if (!battleRoyaleClimbAllowed) return LedgeAction.PEEK;
        return switch (pose) {
            case PEEK -> LedgeAction.PEEK;
            case PRONE -> LedgeAction.CLIMB_PRONE;
            case CROUCH -> LedgeAction.CLIMB_CROUCH;
            case STAND -> LedgeAction.CLIMB_STAND;
            case NONE -> LedgeAction.NONE;
        };
    }

    /** [AT-03] 牆體是否達到貼牆滑行高度（>= 3.5 格）。 */
    public static boolean isWallSlideHeight(double wallHeight) {
        return wallHeight >= MIN_WALL_SLIDE_HEIGHT;
    }

    /** 計算玩家相對於方塊邊界盒的牆面外法線（指向牆外）與法線反方向（面朝牆面中心 Yaw）。 */
    public static WallNormal resolveWallNormal(double px, double pz, double minX, double maxX, double minZ, double maxZ) {
        double outX = px < minX ? minX - px : px > maxX ? px - maxX : 0.0;
        double outZ = pz < minZ ? minZ - pz : pz > maxZ ? pz - maxZ : 0.0;
        double nx;
        double nz;
        if (outX >= outZ) {
            nx = px < (minX + maxX) * 0.5 ? -1.0 : 1.0;
            nz = 0.0;
        } else {
            nx = 0.0;
            nz = pz < (minZ + maxZ) * 0.5 ? -1.0 : 1.0;
        }
        return new WallNormal(nx, nz, wallInwardYaw(nx, nz));
    }

    /** 由牆面外法線 (nx, nz) 換算「牆面法線反方向」（垂直朝向牆內）的 Minecraft Yaw 角度。 */
    public static float wallInwardYaw(double outwardNormalX, double outwardNormalZ) {
        return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(outwardNormalX, -outwardNormalZ)));
    }

    /** 將水平視角限制在中心角 ±72.5°（145° 廣角）內。 */
    public static float clampYawToWallCone(float yaw, float centerYaw) {
        float offset = Mth.wrapDegrees(yaw - centerYaw);
        float clamped = Mth.clamp(offset, -WALL_VIEW_HALF_ANGLE_DEG, WALL_VIEW_HALF_ANGLE_DEG);
        return Mth.wrapDegrees(centerYaw + clamped);
    }

    /** 自由落體鎖清除條件：接觸地面、水中或梯子（或旁觀／飛行異常狀態）。 */
    public static boolean shouldClearFreeFallLock(boolean onGround, boolean inWater, boolean onClimbable,
                                                  boolean spectator, boolean flying) {
        return onGround || inWater || onClimbable || spectator || flying;
    }
}
