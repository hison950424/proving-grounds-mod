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
 *   6. [AT-04] 蹬牆跳：依當前 LookYaw 與移動輸入映射（朝牆內則沿牆面法線向外偏折 >= 35°）、抬升 1.0 格、平地最大距離 2.5 格、1.5x 重力（-0.12/t²）、固定 3 格標準推牆動畫。
 *   7. [AT-05] 飛撲：平地最大距離校準為 3.5 格、1.5x 重力（-0.12/t²），全程鎖向且嚴格禁止連鎖身法。
 */
public final class WallMovementMath {

    /** 五大身法官方統一命名（全域規則 1）。 */
    public static final String NAME_LEDGE_PEEK = "窺探";
    public static final String NAME_WALL_CLIMB = "攀爬";
    public static final String NAME_WALL_JUMP  = "蹬牆跳";
    public static final String NAME_DIVE       = "飛撲";
    public static final String NAME_WALL_SLIDE = "貼牆滑行";

    /** [AT-01] / [AT-02] 牆體高度範圍（1.5 ～ 3.0 格，含半磚／樓梯組合誤差容許）；[AX-04] 大逃殺攀爬下修至 > 1.05 格。 */
    public static final double MIN_LEDGE_HEIGHT = 1.45;
    public static final double MIN_BR_CLIMB_HEIGHT = 1.06;
    public static final double MAX_LEDGE_HEIGHT = 3.05;
    /** [AX-04] 非大逃殺模式（Lobby／訓練場／TDM／DOM／GK）單次跳躍最高高度（< 1.5 格可直接跨過，不進入攀爬）。 */
    public static final double NON_BR_JUMP_MAX_HEIGHT = 1.48;
    /** [AX-06] 上層附屬方塊正面內縮閾值（如鐵欄杆、柵欄）：超過此值即視為內縮護欄而不合併為實心外牆高度。 */
    public static final double UPPER_ATTACHMENT_RECESS_THRESHOLD = 0.20;

    /** [AT-03] 貼牆滑行觸發最低牆體高度（>= 3.5 格）。 */
    public static final double MIN_WALL_SLIDE_HEIGHT = 3.45;

    /** [AT-02] 牆頂上方淨空四段門檻（格）。 */
    // 抓緣／落腳至少要有趴得進去的高度；僅 0.5 格的夾縫一律不能抓（否則可沿夾縫分段爬上高牆）
    public static final double CLEARANCE_PEEK   = 1.00;
    public static final double CLEARANCE_PRONE  = 1.00;
    public static final double CLEARANCE_CROUCH = 1.50;
    public static final double CLEARANCE_STAND  = 2.00;

    /** [AT-01] / [AT-03] / [AV-01] / [AY-07] / v0.52.15 窺探與貼牆滑行最大持續時間（5.0 秒 = 100 ticks）與雙向指數平滑參數。 */
    public static final double PEEK_MAX_SECONDS = 5.0;
    public static final double WALL_SLIDE_MAX_SECONDS = 5.0;
    public static final int PEEK_MAX_TICKS = 100;
    public static final int WALL_SLIDE_MAX_TICKS = 100;
    public static final double WALL_SLIDE_DESCENT_SPEED = -0.08;
    public static final double WALL_SLIDE_DECEL_K = 0.22;
    public static final double WALL_SLIDE_ACCEL_K = 0.18;
    public static final double WALL_SLIDE_CONVERGE_EPS = 0.002;
    public static final double WALL_SLIDE_HIGH_SPEED_THRESHOLD = 0.16;

    /** [AY-01] 牆面接觸廣角視角鎖（以面朝牆面為中心左右各 90.0°，總廣角 180°）。 */
    public static final float WALL_VIEW_TOTAL_ANGLE_DEG = 180.0f;
    public static final float WALL_VIEW_HALF_ANGLE_DEG = WALL_VIEW_TOTAL_ANGLE_DEG * 0.5f;
    public static final double WALL_VIEW_FACING_DOT = Math.cos(Math.toRadians(WALL_VIEW_HALF_ANGLE_DEG));

    /** [AY-03] 不對稱觸發視角錐：攀爬／窺探 <= 45°（總錐角 90°）；貼牆滑行 <= 75°（總錐角 150°），> 75° 嚴格禁止。 */
    public static final float WALL_CLIMB_TRIGGER_HALF_ANGLE_DEG = 45.0f;
    public static final double WALL_CLIMB_TRIGGER_FACING_DOT = Math.cos(Math.toRadians(WALL_CLIMB_TRIGGER_HALF_ANGLE_DEG));
    public static final float WALL_SLIDE_TRIGGER_HALF_ANGLE_DEG = 75.0f;
    public static final double WALL_SLIDE_TRIGGER_FACING_DOT = Math.cos(Math.toRadians(WALL_SLIDE_TRIGGER_HALF_ANGLE_DEG));

    /** [AW-01] / [AW-02] / [AX-01] 空間水平、高處垂直寬容與高速下墜防視角抖動常數。 */
    public static final double WALL_CLIMB_FAST_FALL_VY = -0.35;
    public static final double WALL_CLIMB_CAMERA_OUTWARD_BUFFER = 0.15;
    public static final double WALL_CLIMB_EYE_SAFE_CLEARANCE = 0.08;
    public static final double PLAYER_HALF_WIDTH = 0.30;
    public static final double STANDARD_WALL_OFFSET = 0.31;
    public static final double FORWARD_REACH_TOLERANCE = 0.65;
    public static final double BACKWARD_OVERSHOOT_TOLERANCE = 0.18;
    public static final int OVERSHOOT_WINDOW_TICKS = 3;
    public static final int RELEASE_TOLERANCE_COOLDOWN_TICKS = 15;
    public static final int SMOOTH_WALL_SNAP_TICKS = 3;
    public static final double SWEPT_FALL_VY_THRESHOLD = -0.25;
    public static final double LEDGE_TOP_ABOVE_TOLERANCE = 0.55;
    public static final double LEDGE_TOP_BELOW_TOLERANCE = 0.65;
    public static final double SLIDE_TOP_ABOVE_TOLERANCE = 0.80;
    public static final double SLIDE_MIN_GROUND_CLEARANCE = 1.15;

    /** [AT-04] / [AT-05] 統一滯空重力（原版 0.08 × 1.5 = 0.12 blocks/tick²，需於原版外額外施加 -0.04）。 */
    public static final double VANILLA_GRAVITY = 0.08;
    public static final double VANILLA_VERTICAL_DRAG = 0.98;
    public static final double TACTICAL_GRAVITY_MULTIPLIER = 1.5;
    public static final double TACTICAL_EXTRA_GRAVITY = VANILLA_GRAVITY * (TACTICAL_GRAVITY_MULTIPLIER - 1.0); // 0.04

    /** [AT-04] / [AY-04] / v0.52.15 蹬牆跳軌道與動畫常數：抬升 1.0 格、平地最大距離 +1 格校準為 3.5 格（原 2.5 + 1.0）、1.5x 重力。 */
    public static final double WALL_JUMP_TARGET_HEIGHT = 1.0;
    public static final double WALL_JUMP_TARGET_DISTANCE = 3.5;
    /** 貼牆滑行中往前（朝牆）蹬跳比其他方向多抬升的高度（格）；連續蹬跳時與基本高度一起遞減。 */
    public static final double WALL_JUMP_UPWARD_BONUS_HEIGHT = 2.0;
    public static final double WALL_JUMP_DEFLECT_MIN_DEG = 35.0;
    public static final double WALL_JUMP_SKIM_NORMAL_SPEED = 0.04;
    public static final double WALL_JUMP_SKIM_MAX_DOT = Math.sin(Math.toRadians(12.0));
    public static final int WALL_INPUT_STABILITY_TICKS = 3;
    public static final int WALL_JUMP_ANIM_TICKS = 8;
    /** 正向蹬牆判定：視角朝牆內餘弦 >= 0.5（與牆面法線夾角 <= 60°）。 */
    public static final double WALL_JUMP_FORWARD_MIN_FACING = 0.5;
    public static final double WALL_CONTACT_HEAD_ON_SCALE = 0.55;
    public static final double WALL_CONTACT_GRAZING_SCALE = 0.90;
    /** v0.52.14：同一面／夾角 <= 60° 牆體連續蹬牆跳線性衰減上限（1.0 -> 0.75 -> 0.55，最多 3 次）。 */
    public static final int WALL_JUMP_MAX_CHAIN = 3;
    public static final double[] WALL_JUMP_DECAY_SCALES = { 1.0, 0.75, 0.55 };
    public static final double WALL_JUMP_CHAIN_RESET_DOT = Math.cos(Math.toRadians(60.0));
    /** v0.52.14：大逃殺模式 > 1.55m 高牆優先進入「貼牆 → 窺探 → W+Space 翻越」分階段流程（<= 1.55m 維持流暢直接跨越）。 */
    public static final double HIGH_WALL_PEEK_FIRST_MIN_HEIGHT = 1.55;
    public static final double WALL_JUMP_INITIAL_VY = solveInitialVyForHeight(WALL_JUMP_TARGET_HEIGHT, TACTICAL_EXTRA_GRAVITY);
    public static final double WALL_JUMP_FLAT_AIR_TICKS = simulateFlatAirTicks(WALL_JUMP_INITIAL_VY, TACTICAL_EXTRA_GRAVITY);
    public static final double WALL_JUMP_HORIZ_SPEED = WALL_JUMP_TARGET_DISTANCE / WALL_JUMP_FLAT_AIR_TICKS;

    /** [AT-05] / v0.52.15 飛撲軌道常數：平地起跳至觸地最大水平距離 +1 格校準為 4.5 格（原 3.5 + 1.0；1.5x 重力下）。 */
    public static final double DIVE_TARGET_DISTANCE = 4.5;
    public static final double DIVE_REFERENCE_TAKEOFF_VY = 0.42;
    public static final double DIVE_FLAT_AIR_TICKS = simulateFlatAirTicks(DIVE_REFERENCE_TAKEOFF_VY, TACTICAL_EXTRA_GRAVITY);
    public static final double DIVE_HORIZ_SPEED = DIVE_TARGET_DISTANCE / DIVE_FLAT_AIR_TICKS;

    public record HorizontalDir(double x, double z) {}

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

    /** [AY-03] 依水平視角與牆高判斷接觸牆面的身法入口（正對攀爬／窺探、斜向自動轉貼牆滑行、背對拒絕）。 */
    public enum ApproachResult {
        NONE,
        CLIMB_OR_PEEK,
        OBLIQUE_SLIDE
    }

    public record WallNormal(double normalX, double normalZ, float inwardYaw) {}

    private WallMovementMath() {}

    /** 滯空中按下跳躍後，即使稍早放開仍可抓牆的緩衝 tick 數。 */
    public static final int AIR_JUMP_BUFFER_TICKS = 5;

    /**
     * 貼牆／牆緣的起手式：只認「滯空中的跳躍上升沿」。
     * 地面按住空白鍵起跳、落地連跳都不會武裝；必須在空中放開後再按一次（第二次跳躍鍵）。
     * 武裝後在按住期間（或按下後 {@link #AIR_JUMP_BUFFER_TICKS} tick 內）持續嘗試抓牆。
     */
    public static final class AirJumpPress {
        private boolean wasDown;
        private boolean armed;
        private int ticks;

        public boolean step(boolean onGround, boolean jumpDown) {
            boolean edge = jumpDown && !wasDown;
            wasDown = jumpDown;
            if (onGround) {
                armed = false;
                return false;
            }
            if (edge) {
                armed = true;
                ticks = 0;
            } else if (armed) {
                ticks++;
                if (!jumpDown && ticks > AIR_JUMP_BUFFER_TICKS) armed = false;
            }
            return armed;
        }

        public void consume() {
            armed = false;
        }
    }

    /** 大廳與大逃殺共用：允許攀爬時，> 1.55m 的牆一律先「牆緣窺探」，再按一次跳躍才翻上去；低矮障礙直接跨翻。 */
    public static boolean shouldStagePeekFirst(boolean climbAllowed, double wallHeight) {
        return climbAllowed && wallHeight > HIGH_WALL_PEEK_FIRST_MIN_HEIGHT;
    }

    /**
     * v0.52.14：連續蹬牆跳衰減係數計算：
     * - 切換至法線夾角 > 60° 的不同牆面（dot < cos(60°)）時重置連段計數，回傳 1.0。
     * - 同面牆體依序回傳 1.0 → 0.75 → 0.55，第 4 次起回傳 0.0（拒絕繼續蹬牆攀升）。
     */
    public static double resolveDecayedWallJumpScale(int prevChainCount, double prevNormalX, double prevNormalZ,
                                                     double curNormalX, double curNormalZ) {
        if (prevChainCount <= 0) return WALL_JUMP_DECAY_SCALES[0];
        double dot = prevNormalX * curNormalX + prevNormalZ * curNormalZ;
        if (dot < WALL_JUMP_CHAIN_RESET_DOT - 1.0e-6) {
            return WALL_JUMP_DECAY_SCALES[0];
        }
        if (prevChainCount >= WALL_JUMP_MAX_CHAIN) return 0.0;
        return WALL_JUMP_DECAY_SCALES[prevChainCount];
    }

    public static double wallJumpInitialVyForScale(double scale) {
        return wallJumpInitialVyForScale(scale, false);
    }

    /** 蹬牆跳垂直初速；upward 為貼牆滑行往前（往上）蹬跳。 */
    public static double wallJumpInitialVyForScale(double scale, boolean upward) {
        if (scale <= 0.0) return 0.0;
        if (!upward && Math.abs(scale - 1.0) < 1.0e-6) return WALL_JUMP_INITIAL_VY;
        return solveInitialVyForHeight(wallJumpHeight(scale, upward), TACTICAL_EXTRA_GRAVITY);
    }

    /** 蹬牆跳抬升高度：一般 1.0 格、往上蹬 3.0 格，再乘連續蹬跳的遞減係數。 */
    public static double wallJumpHeight(double scale, boolean upward) {
        return (WALL_JUMP_TARGET_HEIGHT + (upward ? WALL_JUMP_UPWARD_BONUS_HEIGHT : 0.0)) * scale;
    }

    /** 蹬牆後的牆緣高度起算點：往上蹬多跳的高度也要算進去，否則跳到高處反而抓不到牆緣。 */
    public static double wallNodeYAfterJump(double feetY, double scale, boolean upward) {
        return feetY + (upward ? WALL_JUMP_UPWARD_BONUS_HEIGHT * scale : 0.0);
    }

    /** 是否為「往上蹬」：貼牆滑行中只按前進，且視角與牆面夾角在 60 度內（與正向蹬牆同一判定）。 */
    public static boolean isUpwardSlideJump(boolean sliding, float lookYaw, float strafe, float fwd,
                                            double wallOutwardX, double wallOutwardZ) {
        if (!sliding) return false;
        double rad = Math.toRadians(lookYaw);
        double facing = Math.sin(rad) * wallOutwardX - Math.cos(rad) * wallOutwardZ;
        return isForwardWallJump(strafe, fwd, facing);
    }

    private static boolean isForwardWallJump(float strafe, float fwd, double facing) {
        return fwd > 0.0f && Math.abs(strafe) < 1.0e-4f && facing >= WALL_JUMP_FORWARD_MIN_FACING;
    }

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
     * - 大逃殺模式最低牆高為 {@link #MIN_BR_CLIMB_HEIGHT}（> 1.05 格）；非大逃殺模式最低牆高為 {@link #MIN_LEDGE_HEIGHT}（1.5 格等級）。
     * - 牆頂淨空 >= 0.5 格：非大逃殺（不含大廳特例）直接進入窺探；允許攀爬時若淨空僅 0.5 (< 1.0) 格亦轉化為窺探，其餘執行攀爬並適配姿態。
     */
    public static LedgeAction classifyLedgeAction(double wallHeight, double topClearance, boolean battleRoyaleClimbAllowed) {
        double minHeight = battleRoyaleClimbAllowed ? MIN_BR_CLIMB_HEIGHT : MIN_LEDGE_HEIGHT;
        return classifyLedgeAction(wallHeight, topClearance, battleRoyaleClimbAllowed, minHeight);
    }

    /** 共用邊緣高度與模式判定（指定自訂最低牆高門檻，供大廳與一般模式區分）。 */
    public static LedgeAction classifyLedgeAction(double wallHeight, double topClearance, boolean climbAllowed, double minWallHeight) {
        if (wallHeight < minWallHeight || wallHeight > MAX_LEDGE_HEIGHT) return LedgeAction.NONE;
        PostClimbPose pose = classifyPostClimbPose(topClearance);
        if (pose == PostClimbPose.NONE) return LedgeAction.NONE;
        if (!climbAllowed) return LedgeAction.PEEK;
        return switch (pose) {
            case PEEK -> LedgeAction.PEEK;
            case PRONE -> LedgeAction.CLIMB_PRONE;
            case CROUCH -> LedgeAction.CLIMB_CROUCH;
            case STAND -> LedgeAction.CLIMB_STAND;
            case NONE -> LedgeAction.NONE;
        };
    }

    /**
     * [AX-06] 判定上層方塊碰撞箱相對於下層外牆面是否內縮超過閾值（如實心牆上的鐵欄杆、柵欄、矮牆），
     * outwardNx/outwardNz 為指向玩家外側之牆面外法線方向（與 {@link WallNormal} 相同），
     * 避免向上掃描時將內縮護欄誤併入外牆總高度。
     */
    public static boolean isRecessedUpperAttachment(double lowerMinX, double lowerMaxX, double lowerMinZ, double lowerMaxZ,
                                                    double upperMinX, double upperMaxX, double upperMinZ, double upperMaxZ,
                                                    int outwardNx, int outwardNz) {
        double eps = 1.0e-6;
        if (outwardNx < 0) return upperMinX - lowerMinX >= UPPER_ATTACHMENT_RECESS_THRESHOLD - eps;
        if (outwardNx > 0) return lowerMaxX - upperMaxX >= UPPER_ATTACHMENT_RECESS_THRESHOLD - eps;
        if (outwardNz < 0) return upperMinZ - lowerMinZ >= UPPER_ATTACHMENT_RECESS_THRESHOLD - eps;
        if (outwardNz > 0) return lowerMaxZ - upperMaxZ >= UPPER_ATTACHMENT_RECESS_THRESHOLD - eps;
        return false;
    }

    /** [AT-03] 牆體是否達到貼牆滑行高度（>= 3.5 格）。 */
    public static boolean isWallSlideHeight(double wallHeight) {
        return wallHeight >= MIN_WALL_SLIDE_HEIGHT;
    }

    /**
     * [AY-03] 不對稱視角錐接觸分類：
     * - θ > 75°（parallel / 背對牆壁）一律回傳 NONE。
     * - 可攀爬／窺探高度（>= minClimbHeight 且 <= MAX_LEDGE_HEIGHT）：
     *     θ <= 45° 回傳 CLIMB_OR_PEEK；45° < θ <= 75° 自動降級轉化為 OBLIQUE_SLIDE。
     * - >= 3.5 格高牆於 θ <= 75° 回傳 OBLIQUE_SLIDE（貼牆滑行）。
     */
    public static ApproachResult classifyWallApproach(double facingDot, double wallHeight, double minClimbHeight) {
        double eps = 1.0e-6;
        if (facingDot < WALL_SLIDE_TRIGGER_FACING_DOT - eps) {
            return ApproachResult.NONE;
        }
        if (wallHeight >= minClimbHeight && wallHeight <= MAX_LEDGE_HEIGHT) {
            return facingDot >= WALL_CLIMB_TRIGGER_FACING_DOT - eps
                ? ApproachResult.CLIMB_OR_PEEK
                : ApproachResult.OBLIQUE_SLIDE;
        }
        return isWallSlideHeight(wallHeight) ? ApproachResult.OBLIQUE_SLIDE : ApproachResult.NONE;
    }

    /**
     * [AY-02] 貼牆滑行過程遇到牆頂空格／開口時的轉換動作：
     * - 0.5 <= H_clear < 1.0：全模式一律轉化為 PEEK。
     * - H_clear >= 1.0：大逃殺／大廳轉化為攀爬（依淨空自動適配姿態）；非大逃殺模式轉化為 PEEK。
     */
    public static LedgeAction classifySlideOpeningAction(double topClearance, boolean climbAllowed) {
        PostClimbPose pose = classifyPostClimbPose(topClearance);
        if (pose == PostClimbPose.NONE) return LedgeAction.NONE;
        if (pose == PostClimbPose.PEEK || !climbAllowed) return LedgeAction.PEEK;
        return switch (pose) {
            case PRONE -> LedgeAction.CLIMB_PRONE;
            case CROUCH -> LedgeAction.CLIMB_CROUCH;
            case STAND -> LedgeAction.CLIMB_STAND;
            default -> LedgeAction.PEEK;
        };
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

    /** 由「牆面法線反方向（面朝牆內 Yaw）」還原單位牆面外法線 (指向牆外)。 */
    public static WallNormal wallOutwardNormalFromInwardYaw(float inwardYaw) {
        double rad = Math.toRadians(inwardYaw);
        // 面向牆內為 (-sin, cos)，則牆面外法線（指向牆外）為 (+sin, -cos)
        double nx = Math.sin(rad);
        double nz = -Math.cos(rad);
        double len = Math.hypot(nx, nz);
        if (len < 1.0e-6) return new WallNormal(0.0, 1.0, inwardYaw);
        nx /= len;
        nz /= len;
        return new WallNormal(nx, nz, inwardYaw);
    }

    /**
     * [AT-04] / [AY-04] 依「玩家當前 180° 廣角視角朝向 (LookYaw)」與全方向鍵輸入計算蹬牆跳水平速度向量 (blocks/tick)：
     * - 朝牆外／斜後方移動：直接依目標單位向量 × WALL_JUMP_HORIZ_SPEED 彈射。
     * - 正向蹬牆（只按 W、視角與牆面法線夾角 <= 60°）：保留向前越障方向，依撞牆角度做接觸減速（正面 0.55x → 60° 0.90x 之間），不往左右彈飛。
     * - 其餘朝牆內（斜掠、帶 A/D）：進行無損牆面外切線投影（完整保留 3.5 格切線距離）＋離牆外法線 +0.04 blocks/tick 防摩擦偏移。
     */
    public static HorizontalDir resolveWallJumpVelocity(float lookYaw, float strafe, float fwd,
                                                        double wallOutwardX, double wallOutwardZ) {
        double nLen = Math.hypot(wallOutwardX, wallOutwardZ);
        double nx = nLen > 1.0e-6 ? wallOutwardX / nLen : 0.0;
        double nz = nLen > 1.0e-6 ? wallOutwardZ / nLen : 1.0;

        double rad = Math.toRadians(lookYaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        double rawX = strafe * cos - fwd * sin;
        double rawZ = fwd * cos + strafe * sin;
        double rawLen = Math.hypot(rawX, rawZ);
        double dx = rawLen > 1.0e-4 ? rawX / rawLen : nx;
        double dz = rawLen > 1.0e-4 ? rawZ / rawLen : nz;

        double dotOut = dx * nx + dz * nz;
        if (dotOut >= WALL_JUMP_SKIM_MAX_DOT) {
            return new HorizontalDir(dx * WALL_JUMP_HORIZ_SPEED, dz * WALL_JUMP_HORIZ_SPEED);
        }
        if (isForwardWallJump(strafe, fwd, -dotOut)) {
            double speed = WALL_JUMP_HORIZ_SPEED * wallContactSpeedScale(-dotOut);
            return new HorizontalDir(dx * speed, dz * speed);
        }

        double tx = dx - dotOut * nx;
        double tz = dz - dotOut * nz;
        double tLen = Math.hypot(tx, tz);
        if (tLen < 1.0e-4) {
            return new HorizontalDir(nx * WALL_JUMP_HORIZ_SPEED, nz * WALL_JUMP_HORIZ_SPEED);
        }
        double ux = tx / tLen;
        double uz = tz / tLen;
        return new HorizontalDir(
            ux * WALL_JUMP_HORIZ_SPEED + nx * WALL_JUMP_SKIM_NORMAL_SPEED,
            uz * WALL_JUMP_HORIZ_SPEED + nz * WALL_JUMP_SKIM_NORMAL_SPEED);
    }

    /** 窺探中這一下按鍵要做什麼。 */
    public enum PeekAction { HOLD, MANTLE, WALL_JUMP, DROP }

    /**
     * 窺探中只有「新按下的跳躍鍵」會改變狀態；單按方向鍵（含 S）一律抓著不放。
     * 純跳＝鬆手下落；W＋跳＝翻越（視線轉到側邊時改為前向蹬牆跳）；S／A／D＋跳＝蹬牆跳。
     */
    public static PeekAction resolvePeekInput(boolean jumpPressed, boolean forward, boolean back,
                                              boolean left, boolean right, boolean sideLook) {
        if (!jumpPressed) return PeekAction.HOLD;
        if (forward) return sideLook ? PeekAction.WALL_JUMP : PeekAction.MANTLE;
        return back || left || right ? PeekAction.WALL_JUMP : PeekAction.DROP;
    }

    /** 累積高度上限：起跳地面到目標牆頂不得超過單次攀爬最大高度（中間的夾縫、半磚不能重新起算）。 */
    public static boolean isWithinClimbReach(double ledgeTopY, double takeoffGroundY) {
        return ledgeTopY - takeoffGroundY <= MAX_LEDGE_HEIGHT + 1.0e-4;
    }

    /** 走路跨得上去的高度；比這高、又不到最低牆高的方塊平常用跳的，被天花板擋住時才改用攀爬。 */
    public static final double LOW_OBSTACLE_MIN_HEIGHT = 0.6;

    /** 是否為「平常直接跳上去」的低矮方塊（例如一格高）。 */
    public static boolean isLowObstacle(double height, double minClimbHeight) {
        return height > LOW_OBSTACLE_MIN_HEIGHT + 1.0e-4 && height < minClimbHeight;
    }

    /** 牆緣高度起算點：往上蹬過牆後改用最後一次蹬牆的高度；已掉到比那裡更低就用目前高度。不會低於起跳地面。 */
    public static double climbReferenceY(double groundY, double wallNodeY, double feetY) {
        return Double.isNaN(wallNodeY) ? groundY : Math.max(groundY, Math.min(wallNodeY, feetY));
    }

    /**
     * 牆緣對應的牆高；不能抓回傳 NaN（離起算點太高由 {@link #isWithinClimbReach} 另外擋）。
     * @param midWall 人已經靠蹬牆或滑行掛在高牆半空：牆緣離腳底再近也算高牆，一律先窺探
     */
    public static double resolveLedgeWallHeight(double exposedHeight, double relativeHeight, double minHeight, boolean midWall) {
        if (exposedHeight >= minHeight && exposedHeight <= MAX_LEDGE_HEIGHT) return exposedHeight;
        if (midWall) return MAX_LEDGE_HEIGHT;
        return relativeHeight >= minHeight && relativeHeight <= MAX_LEDGE_HEIGHT ? relativeHeight : Double.NaN;
    }

    /**
     * 翻越途中是否該「現在」就改成趴下／蹲下：目的地是低矮空間，且接下來 lookaheadTicks 內
     * 站立碰撞箱會撞到東西（blockedAt 以攀爬進度 0..1 回答）。先縮小碰撞箱再滑進去，不會被擠出來。
     */
    public static boolean needsLowPoseNow(PostClimbPose pose, int tick, int stowTicks, int duration,
                                          int lookaheadTicks, java.util.function.Predicate<Float> blockedAt) {
        if (pose != PostClimbPose.PRONE && pose != PostClimbPose.CROUCH) return false;
        for (int k = 0; k <= lookaheadTicks; k++) {
            float frac = Math.max(0.0f, Math.min(1.0f, (tick + k - stowTicks) / (float) Math.max(1, duration)));
            if (blockedAt.test(frac)) return true;
        }
        return false;
    }

    /** 方塊實際碰撞箱的真實頂面世界 Y；形狀為空（幽靈化等）時沿用 fallback。 */
    public static double shapeTopY(int blockY, net.minecraft.world.phys.shapes.VoxelShape shape, double fallback) {
        return shape.isEmpty() ? fallback : blockY + shape.max(net.minecraft.core.Direction.Axis.Y);
    }

    /** 窺探掛點腳底 Y：讓眼睛固定高出牆頂 eyeAbove（半磚、完整方塊一律相同）。 */
    public static double peekFeetY(double ledgeTopY, double eyeAbove, double standingEyeHeight) {
        return ledgeTopY + eyeAbove - standingEyeHeight;
    }

    /** 貼牆滑行碰到牆緣時是否一律停在窺探：玩家一律是（翻越與否自己決定）；AI 沒有後續按鍵，沿用淨空／牆高規則。 */
    public static boolean slideLedgeAlwaysPeeks(boolean aiPlayer) {
        return !aiPlayer;
    }

    /** 階梯落腳往牆內試探的距離：從低側翻上來要走得夠深，腳底才踩得到最高那一階。 */
    public static final double[] STAIR_LANDING_FORWARD_STEPS = { 0.0, 0.12, 0.24, 0.36, 0.48 };
    public static final double[] RAMP_LANDING_FORWARD_STEPS = { 0.0, 0.12, 0.24 };

    /** 翻越階梯途中要暫時忽略碰撞的樓梯方塊：目標牆緣周圍一格內、且位於落腳平面下方（上一階、天花板不受影響）。 */
    public static boolean isStairInsideClimbPath(int blockX, int blockY, int blockZ,
                                                 int wallX, int wallZ, double landingY) {
        return Math.abs(blockX - wallX) <= 1 && Math.abs(blockZ - wallZ) <= 1
            && blockY < landingY - 0.05 && blockY > landingY - 4.0;
    }

    /** 伺服器補登記掛牆狀態時，進場瞬間容許的位置落差（客戶端封包早一刻、蹬牆跳速度快）。 */
    public static final double HANG_ENTRY_TOLERANCE = 1.2;
    /** 已經掛定在牆緣（要翻越）時容許的位置落差。 */
    public static final double HANG_SETTLED_TOLERANCE = 0.3;

    /**
     * 伺服器沒有登記到窺探時，能否承認客戶端掛在這道牆緣：必須是從伺服器認可的貼牆滑行或蹬牆跳接上來，
     * 且位置就在掛點附近。地面直接宣稱掛牆一律不認。
     */
    public static boolean canAdoptClientHang(boolean serverSliding, boolean serverWallJumping,
                                             double dx, double dy, double dz, double tolerance) {
        return (serverSliding || serverWallJumping) && dx * dx + dy * dy + dz * dz <= tolerance * tolerance;
    }

    /** 窺探鏡頭高度：不管從多高進入，進場後一律等於「掛點腳底＋站姿眼高」（＝牆頂＋固定偏移）。 */
    public static double peekCameraY(double targetFeetY, double standingEyeHeight, double rawCameraY, double elapsedTicks) {
        double f = Math.max(0.0, Math.min(1.0, elapsedTicks / PEEK_SETTLE_TICKS));
        double ease = 1.0 - (1.0 - f) * (1.0 - f);
        return rawCameraY + (targetFeetY + standingEyeHeight - rawCameraY) * ease;
    }

    /** 貼牆滑行允許跨過的凹槽高度：半格夾縫、半磚缺口仍算同一面牆（只影響滑行，不影響能否抓緣落腳）。 */
    public static final double SLIDE_SURFACE_MAX_GAP = 0.55;

    /**
     * 把同一直行的實心區段併成牆面。
     * @param spans 由低到高排列的 {底, 頂}
     * @return 包含 seedY 的合併區段 {底, 頂}；seedY 不在任何區段內回傳 null
     */
    public static double[] mergeSlideSurface(java.util.List<double[]> spans, double seedY, double maxGap) {
        double base = 0.0, top = 0.0;
        boolean open = false;
        for (double[] span : spans) {
            if (open && span[0] - top <= maxGap + 1.0e-6) {
                top = Math.max(top, span[1]);
                continue;
            }
            if (open && seedY >= base - 1.0e-6 && seedY <= top + 1.0e-6) return new double[] { base, top };
            base = span[0];
            top = span[1];
            open = true;
        }
        return open && seedY >= base - 1.0e-6 && seedY <= top + 1.0e-6 ? new double[] { base, top } : null;
    }

    /** 已經掛在牆緣上翻越時，牆高只用來挑動作長短，夾在合法範圍內，不再用起跳地面重新否決。 */
    public static double peekMantleWallHeight(double exposedHeight) {
        return Math.max(MIN_LEDGE_HEIGHT, Math.min(MAX_LEDGE_HEIGHT, exposedHeight));
    }

    /** 斜坡／階梯落腳：取腳底範圍內、不超過牆緣 0.6 格的最高實際表面；沒有更高的面就用牆緣頂。 */
    public static double resolveRampLandingY(double ledgeTopY, double[] surfaceTops) {
        double best = ledgeTopY;
        for (double top : surfaceTops) {
            if (top > best && top <= ledgeTopY + 0.6 + 1.0e-6) best = top;
        }
        return best;
    }

    /** 窺探中視線是否已轉向側邊（與面朝牆內的角度達 35°），此時前進＋跳＝前向蹬牆跳而不是翻越。 */
    public static boolean isPeekSideLook(float lookYaw, float wallInwardYaw) {
        return Math.abs(Mth.wrapDegrees(lookYaw - wallInwardYaw)) >= (float) WALL_JUMP_DEFLECT_MIN_DEG;
    }

    /**
     * 窺探中的前向蹬牆跳：人掛在牆緣、正前方就是牆，不能套「正向越障」；
     * 朝視線前方彈出，指向牆內的分量改為沿牆面切線，並帶一點離牆速度。
     */
    public static HorizontalDir resolvePeekWallJumpVelocity(float lookYaw, float strafe, float fwd,
                                                            double wallOutwardX, double wallOutwardZ) {
        double nLen = Math.hypot(wallOutwardX, wallOutwardZ);
        double nx = nLen > 1.0e-6 ? wallOutwardX / nLen : 0.0;
        double nz = nLen > 1.0e-6 ? wallOutwardZ / nLen : 1.0;
        double rad = Math.toRadians(lookYaw);
        double dx = strafe * Math.cos(rad) - fwd * Math.sin(rad);
        double dz = fwd * Math.cos(rad) + strafe * Math.sin(rad);
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-4) return new HorizontalDir(nx * WALL_JUMP_HORIZ_SPEED, nz * WALL_JUMP_HORIZ_SPEED);
        dx /= len;
        dz /= len;
        double dotOut = dx * nx + dz * nz;
        if (dotOut >= WALL_JUMP_SKIM_MAX_DOT) {
            return new HorizontalDir(dx * WALL_JUMP_HORIZ_SPEED, dz * WALL_JUMP_HORIZ_SPEED);
        }
        double tx = dx - dotOut * nx;
        double tz = dz - dotOut * nz;
        double tLen = Math.hypot(tx, tz);
        if (tLen < 1.0e-4) return new HorizontalDir(nx * WALL_JUMP_HORIZ_SPEED, nz * WALL_JUMP_HORIZ_SPEED);
        return new HorizontalDir(tx / tLen * WALL_JUMP_HORIZ_SPEED + nx * WALL_JUMP_SKIM_NORMAL_SPEED,
            tz / tLen * WALL_JUMP_HORIZ_SPEED + nz * WALL_JUMP_SKIM_NORMAL_SPEED);
    }

    /** 正向撞牆的接觸減速：facing 為視角朝牆內的餘弦值（1 = 正面撞牆）。 */
    public static double wallContactSpeedScale(double facing) {
        double u = Math.max(0.0, Math.min(1.0, (facing - WALL_JUMP_FORWARD_MIN_FACING) / (1.0 - WALL_JUMP_FORWARD_MIN_FACING)));
        return WALL_CONTACT_GRAZING_SCALE + (WALL_CONTACT_HEAD_ON_SCALE - WALL_CONTACT_GRAZING_SCALE) * u;
    }

    /** 依 {@link #resolveWallJumpVelocity} 回傳正規化蹬牆跳水平單位方向。 */
    public static HorizontalDir resolveWallJumpDirection(float lookYaw, float strafe, float fwd,
                                                         double wallOutwardX, double wallOutwardZ) {
        HorizontalDir vel = resolveWallJumpVelocity(lookYaw, strafe, fwd, wallOutwardX, wallOutwardZ);
        double len = Math.hypot(vel.x(), vel.z());
        if (len < 1.0e-6) {
            double nLen = Math.hypot(wallOutwardX, wallOutwardZ);
            return nLen > 1.0e-6 ? new HorizontalDir(wallOutwardX / nLen, wallOutwardZ / nLen) : new HorizontalDir(0.0, 1.0);
        }
        return new HorizontalDir(vel.x() / len, vel.z() / len);
    }

    /**
     * [AY-06] 牆面身法按鍵邊緣觸發隔離閘（Anti-Misfire Input Gate）：
     *   1. 進入身法或切換身法型態的 Tick 0 記錄當下已按住的所有按鍵（heldFromBeforeState）。
     *   2. 被鎖定按鍵必須先真正放開後才能重新按下觸發；只接受全新上升沿（!wasDown && isDown）。
     *   3. 進入後前 3 ticks（150ms）內暫緩接收脫離／蹬牆跳指令，確保貼牆位置與相機穩定。
     */
    /** 進入窺探時眼高貼到掛點的 tick 數（3 tick＝0.15 秒）。 */
    public static final int PEEK_SETTLE_TICKS = 3;

    /** Ease-Out 阻尼：起步快、貼近掛點時放慢。 */
    public static double peekSettleFactor(int tick) {
        double f = Math.max(0.0, Math.min(1.0, tick / (double) PEEK_SETTLE_TICKS));
        return 1.0 - (1.0 - f) * (1.0 - f);
    }

    public static final class WallInputGate {
        public static final int KEY_W     = 1;
        public static final int KEY_S     = 1 << 1;
        public static final int KEY_A     = 1 << 2;
        public static final int KEY_D     = 1 << 3;
        public static final int KEY_MOVE_MASK = KEY_W | KEY_S | KEY_A | KEY_D;
        public static final int KEY_SPACE = 1 << 4;

        private boolean active;
        private int stateToken = -1;
        private int stateTicks;
        private int heldMask;
        private int prevDownMask;

        public void reset(int currentDownMask) {
            active = false;
            stateToken = -1;
            stateTicks = 0;
            heldMask = 0;
            prevDownMask = currentDownMask;
        }

        /** 更新當前 tick 狀態並回傳允許觸發動作的新按下上升沿按鍵遮罩。 */
        public int step(boolean inWallState, int token, int nowDownMask) {
            if (!inWallState) {
                reset(nowDownMask);
                return 0;
            }
            if (!active || token != stateToken) {
                active = true;
                stateToken = token;
                stateTicks = 0;
                heldMask = nowDownMask;
                prevDownMask = nowDownMask;
                return 0;
            }
            heldMask &= nowDownMask;
            int risingMask = nowDownMask & ~prevDownMask & ~heldMask;
            prevDownMask = nowDownMask;
            stateTicks++;
            return stateTicks >= WALL_INPUT_STABILITY_TICKS ? risingMask : 0;
        }
    }

    /** 模擬原版 LivingEntity.travel 垂直整合（發射 tick 設初速，後續每 tick 扣 extraGravity，travel 扣 0.08 再 ×0.98）的最高點高度。 */
    public static double simulatePeakHeight(double initialVy, double extraGravity) {
        double y = 0.0;
        double vy = initialVy;
        double peak = 0.0;
        for (int t = 0; t < 120; t++) {
            double vyPre = (t == 0) ? vy : (vy - extraGravity);
            if (vyPre <= 0.0) break;
            y += vyPre;
            if (y > peak) peak = y;
            vy = (vyPre - VANILLA_GRAVITY) * VANILLA_VERTICAL_DRAG;
        }
        return peak;
    }

    /** 模擬上述 1.5x 重力曲線由 y=0 起跳至落回 y=0 之總滯空 tick 數（線性內插觸地瞬間）。 */
    public static double simulateFlatAirTicks(double initialVy, double extraGravity) {
        double y = 0.0;
        double vy = initialVy;
        for (int t = 0; t < 200; t++) {
            double vyPre = (t == 0) ? vy : (vy - extraGravity);
            double nextY = y + vyPre;
            if (nextY <= 0.0 && vyPre < 0.0) {
                return t + (y / (-vyPre));
            }
            y = nextY;
            vy = (vyPre - VANILLA_GRAVITY) * VANILLA_VERTICAL_DRAG;
        }
        return 8.0;
    }

    /** 二分搜尋求達到目標抬升高度所需的垂直初速度。 */
    public static double solveInitialVyForHeight(double targetHeight, double extraGravity) {
        double lo = 0.0;
        double hi = 2.0;
        for (int i = 0; i < 48; i++) {
            double mid = 0.5 * (lo + hi);
            if (simulatePeakHeight(mid, extraGravity) < targetHeight) lo = mid;
            else hi = mid;
        }
        return 0.5 * (lo + hi);
    }

    /**
     * [AV-01] 貼牆滑行雙向指數漸進速度曲線：
     * - 情況 A（v_y < -0.08 高速下墜）：k_decel = 0.22，平滑制動收斂至 -0.08。
     * - 情況 B（v_y > -0.08 起跳頂點／慢速）：k_accel = 0.18，平滑加速收斂至 -0.08。
     * - |v_y - (-0.08)| < 0.002 時鎖定為純等速 -0.08。
     */
    public static double stepWallSlideVerticalVelocity(double currentVy) {
        if (Math.abs(currentVy - WALL_SLIDE_DESCENT_SPEED) < WALL_SLIDE_CONVERGE_EPS) {
            return WALL_SLIDE_DESCENT_SPEED;
        }
        double k = currentVy < WALL_SLIDE_DESCENT_SPEED ? WALL_SLIDE_DECEL_K : WALL_SLIDE_ACCEL_K;
        double next = currentVy + (WALL_SLIDE_DESCENT_SPEED - currentVy) * k;
        return Math.abs(next - WALL_SLIDE_DESCENT_SPEED) < WALL_SLIDE_CONVERGE_EPS ? WALL_SLIDE_DESCENT_SPEED : next;
    }

    /** [AV-01] 是否處於高速指數減速階段（|v_y| > 0.16 且正在減速）：粒子密度提升 1.5x。 */
    public static boolean isWallSlideHighSpeed(double vy) {
        return Math.abs(vy) > WALL_SLIDE_HIGH_SPEED_THRESHOLD;
    }

    /** [AV-01] 牆面摩擦粒子每次發送數量（基準 2 顆，高速指數階段提升 1.5x → 3 顆）。 */
    public static int wallSlideParticleCount(double vy) {
        return isWallSlideHighSpeed(vy) ? 3 : 2;
    }

    /** [AV-01] 貼牆滑行摩擦音效動態音高（隨下墜速率於 1.05 → 0.90 平滑收斂）。 */
    public static float wallSlideSoundPitch(double vy) {
        double speed = Math.abs(vy);
        double norm = Mth.clamp((speed - Math.abs(WALL_SLIDE_DESCENT_SPEED)) / (0.45 - Math.abs(WALL_SLIDE_DESCENT_SPEED)), 0.0, 1.0);
        return (float) (0.90 + 0.15 * norm);
    }

    /** [AW-01] 判定碰撞箱外緣至牆面距離（負值代表微幅越界／擦邊）是否落入前後水平寬容區間。 */
    public static boolean isWithinHorizontalTolerance(double outerEdgeDist, boolean toleranceEnabled) {
        double eps = 1.0e-6;
        if (!toleranceEnabled) {
            return outerEdgeDist >= -0.02 - eps && outerEdgeDist <= 0.28 + eps;
        }
        return outerEdgeDist >= -BACKWARD_OVERSHOOT_TOLERANCE - eps
            && outerEdgeDist <= FORWARD_REACH_TOLERANCE + eps;
    }

    /** [AW-02] 窺探／攀爬牆頂雙向垂直寬容窗口（+0.55 / -0.65 格，合計 1.20 格）。 */
    public static boolean isWithinLedgeVerticalWindow(double grabRefY, double wallTopY) {
        double diff = grabRefY - wallTopY;
        double eps = 1.0e-6;
        return diff >= -LEDGE_TOP_BELOW_TOLERANCE - eps && diff <= LEDGE_TOP_ABOVE_TOLERANCE + eps;
    }

    /** [AW-02] 高處掉落貼牆滑行垂直寬容（牆頂上方 +0.80 格內，且離地淨空 >= 1.15 格）。 */
    public static boolean isWithinSlideVerticalWindow(double entityBottomY, double wallTopY, double groundClearanceBelow) {
        double eps = 1.0e-6;
        return entityBottomY <= wallTopY + SLIDE_TOP_ABOVE_TOLERANCE + eps
            && groundClearanceBelow >= SLIDE_MIN_GROUND_CLEARANCE - eps;
    }

    /** [AW-02] 高速下墜（v_y < -0.25）時產生 Y_{t-1} → Y_t 連續垂直掃描取樣點（由高到低）。 */
    public static double[] sweptVerticalSamples(double prevY, double currentY, double currentVy) {
        if (currentVy >= SWEPT_FALL_VY_THRESHOLD || prevY <= currentY + 0.20) {
            return new double[] { currentY };
        }
        double span = prevY - currentY;
        int steps = Math.max(2, Math.min(8, (int) Math.ceil(span / 0.30) + 1));
        double[] out = new double[steps];
        for (int i = 0; i < steps; i++) {
            double t = i / (double) (steps - 1);
            out[i] = Mth.lerp(t, prevY, currentY);
        }
        return out;
    }

    /** 全域規則 2：2 ～ 3 ticks 平滑收斂至標準貼牆偏移量（0.31 格）之進度曲線。 */
    public static double smoothWallSnapFactor(int tick) {
        float c = Mth.clamp(tick / (float) SMOOTH_WALL_SNAP_TICKS, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    /**
     * [AX-01] 觸發攀爬或窺探瞬間（tick == 0）的安全淨空鉗制：
     *   1. 若實體水平方向貼入或越過牆面邊緣，沿牆面外法線將中心拉回至少 STANDARD_WALL_OFFSET (0.31 格) 外；
     *   2. 若高速下墜時眼睛低於目標方塊底緣安全線，將起點 Y 軸即時抬升至視線安全平面，消除碰撞回彈震盪。
     */
    public static double[] clampInitialClimbStartPos(double startX, double startY, double startZ, double eyeHeight,
                                                     double wallMinX, double wallMaxX, double wallMinZ, double wallMaxZ,
                                                     double wallBaseY, double targetY,
                                                     double outwardNx, double outwardNz, boolean peek) {
        double safeX = startX;
        double safeZ = startZ;
        if (Math.abs(outwardNx) > 0.5) {
            double sign = outwardNx > 0.0 ? 1.0 : -1.0;
            double faceX = sign < 0.0 ? wallMinX : wallMaxX;
            double minSafeX = faceX + sign * STANDARD_WALL_OFFSET;
            if ((safeX - faceX) * sign < STANDARD_WALL_OFFSET) {
                safeX = minSafeX;
            }
        } else if (Math.abs(outwardNz) > 0.5) {
            double sign = outwardNz > 0.0 ? 1.0 : -1.0;
            double faceZ = sign < 0.0 ? wallMinZ : wallMaxZ;
            double minSafeZ = faceZ + sign * STANDARD_WALL_OFFSET;
            if ((safeZ - faceZ) * sign < STANDARD_WALL_OFFSET) {
                safeZ = minSafeZ;
            }
        }
        double minSafeFeetY = (wallBaseY + WALL_CLIMB_EYE_SAFE_CLEARANCE) - eyeHeight;
        double maxFeetCap = Math.max(startY, targetY - (peek ? 0.0 : 0.35));
        double safeY = Math.max(startY, Math.min(maxFeetCap, minSafeFeetY));
        return new double[] { safeX, safeY, safeZ };
    }

    /** [AX-01] 攀爬進行期間鎖定第一人稱相機 Y 軸單調遞增（絕不因方塊反彈或殘留墜速下掉）。 */
    public static double resolveMonotonicClimbY(double prevMonoY, double currentRawY) {
        return Double.isNaN(prevMonoY) ? currentRawY : Math.max(prevMonoY, currentRawY);
    }

    /** [AX-01] 將攀爬期間相機取樣點沿牆面外法線外推安全緩衝距離（預設 0.15 格）。 */
    public static double[] offsetCameraAlongNormal(double camX, double camY, double camZ,
                                                   double outwardNx, double outwardNz, double buffer) {
        return new double[] { camX + outwardNx * buffer, camY, camZ + outwardNz * buffer };
    }
}
