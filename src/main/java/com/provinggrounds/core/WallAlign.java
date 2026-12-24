package com.provinggrounds.core;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.DoublePredicate;
import java.util.function.Predicate;

/**
 * 檔案: WallAlign.java
 * 目的: 窺探掛點與翻越路線的左右對齊（純幾何、雙端共用）：
 *   掛在牆緣邊角時，旁邊較高的方塊會擋住身體；先把人沿牆面挪到整個碰撞箱都進得去的位置，翻越才不會被擠下來。
 */
public final class WallAlign {

    /** 每次挪動的間距與次數（最多約 0.37 格：足以從方塊邊角挪到完整進得去的位置）。 */
    private static final double STEP = 0.031;
    private static final int MAX_STEPS = 12;
    /** 對齊時身體半寬多留一點餘裕，避免貼著旁邊方塊時因浮點誤差被判碰撞。 */
    private static final double FIT_HALF = WallMovementMath.PLAYER_HALF_WIDTH + 0.005;
    /** 翻上去後身體最深會到牆面內多少格。 */
    private static final double ENTRY_DEPTH = 0.63;
    private static final double EPS = 1.0e-4;

    private WallAlign() {}

    /** 從 natural 往兩側找最近的可用位置（限制在 min～max 內）；都不行回傳 NaN。 */
    public static double nearest(double natural, double min, double max, DoublePredicate fits) {
        if (fits.test(natural)) return natural;
        for (int i = 1; i <= MAX_STEPS; i++) {
            double up = natural + i * STEP, down = natural - i * STEP;
            if (up <= max + 1.0e-9 && fits.test(up)) return up;
            if (down >= min - 1.0e-9 && fits.test(down)) return down;
        }
        return Double.NaN;
    }

    /**
     * 從掛點升到牆頂、再往牆內走進去所掃過的空間。
     * @param face 牆面座標；sign 為牆面外法線方向（±1）；tang 為沿牆面方向的座標；height 為姿勢高度
     */
    public static AABB entryBox(boolean onX, double face, int sign, double tang, double top, double height) {
        double out = face + sign * (WallMovementMath.STANDARD_WALL_OFFSET + WallMovementMath.PLAYER_HALF_WIDTH);
        double in = face - sign * ENTRY_DEPTH;
        double lo = Math.min(out, in), hi = Math.max(out, in);
        return onX
            ? new AABB(lo, top + 0.01, tang - FIT_HALF, hi, top + height, tang + FIT_HALF)
            : new AABB(tang - FIT_HALF, top + 0.01, lo, tang + FIT_HALF, top + height, hi);
    }

    /** 玩家實際碰撞箱（完整 0.6 寬）。 */
    public static AABB body(double x, double y, double z, double height) {
        double h = WallMovementMath.PLAYER_HALF_WIDTH;
        return new AABB(x - h, y, z - h, x + h, y + height, z + h).deflate(EPS);
    }

    /**
     * 落腳點要容得下完整碰撞箱：先左右挪，再往牆緣退。
     * @return {x, z}；找不到回傳 null
     */
    public static double[] fitLanding(double x, double y, double z, double height, boolean onX, int sign,
                                      double min, double max, Predicate<AABB> free) {
        double tang = onX ? z : x;
        double lo = Math.min(min, tang), hi = Math.max(max, tang);
        for (double back : new double[] { 0.0, 0.03, 0.10, 0.20, 0.35 }) {
            double bx = onX ? x + sign * back : x, bz = onX ? z : z + sign * back;
            double t = nearest(tang, lo, hi, c -> free.test(onX ? body(bx, y, c, height) : body(c, y, bz, height)));
            if (!Double.isNaN(t)) return onX ? new double[] { bx, t } : new double[] { t, bz };
        }
        return null;
    }

    /** 低矮方塊上方被擋住時的鑽入結果。 */
    public record LowEntry(Vec3 target, WallMovementMath.PostClimbPose pose) {}

    /**
     * 從 start 爬上低矮方塊、進到牆內的落點與姿勢：能站就不需要攀爬（回傳 null），否則先試蹲、再試趴；
     * 上升與往內走的整段路都要容得下該姿勢。都不行也回傳 null。
     * @param min/max 方塊沿牆面方向的範圍
     */
    public static LowEntry lowEntry(Vec3 start, double face, boolean onX, int sign, double top,
                                    double min, double max, Predicate<AABB> free) {
        double mid = (min + max) * 0.5;
        double lo = max - min >= 0.6 ? min + 0.29 : mid, hi = max - min >= 0.6 ? max - 0.29 : mid;
        double natural = Mth.clamp(onX ? start.z : start.x, lo, hi);
        for (WallMovementMath.PostClimbPose pose : new WallMovementMath.PostClimbPose[] {
                WallMovementMath.PostClimbPose.STAND, WallMovementMath.PostClimbPose.CROUCH, WallMovementMath.PostClimbPose.PRONE }) {
            double height = WallClimb.poseHeight(pose);
            double y = pose == WallMovementMath.PostClimbPose.CROUCH ? top : top + 0.01; // 蹲姿正好 1.5 格，不能再墊高
            for (double depth : new double[] { 0.5, 0.35 }) {
                double in = face - sign * depth;
                double t = nearest(natural, lo, hi, c -> free.test(onX ? body(in, y, c, height) : body(c, y, in, height)));
                if (Double.isNaN(t)) continue;
                Vec3 target = onX ? new Vec3(in, y, t) : new Vec3(t, y, in);
                boolean sideFirst = needsSideFirst(start, target, onX, height, free);
                if (!pathFree(start, target, onX, sideFirst, height, free)) continue;
                return pose == WallMovementMath.PostClimbPose.STAND ? null : new LowEntry(target, pose);
            }
        }
        return null;
    }

    /** 翻越路線；sideFirst＝左右位移在上升途中先完成，之後才往牆內走。 */
    public static Vec3 path(Vec3 start, Vec3 target, float t, boolean onX, boolean sideFirst) {
        Vec3 at = WallClimb.interpolatePos(start, target, t);
        if (!sideFirst) return at;
        double c = Mth.clamp(t / 0.55, 0.0, 1.0);
        double ease = c * c * (3.0 - 2.0 * c);
        return onX ? new Vec3(at.x, at.y, Mth.lerp(ease, start.z, target.z))
            : new Vec3(Mth.lerp(ease, start.x, target.x), at.y, at.z);
    }

    /** 斜著進去會擦到旁邊方塊、先對齊再進去就不會時，才改用先對齊的路線。 */
    public static boolean needsSideFirst(Vec3 start, Vec3 target, boolean onX, double height, Predicate<AABB> free) {
        if (Math.abs(onX ? target.z - start.z : target.x - start.x) < 0.02) return false;
        return !pathFree(start, target, onX, false, height, free) && pathFree(start, target, onX, true, height, free);
    }

    public static boolean pathFree(Vec3 start, Vec3 target, boolean onX, boolean sideFirst, double height, Predicate<AABB> free) {
        for (int i = 1; i <= 24; i++) {
            Vec3 at = path(start, target, i / 24.0f, onX, sideFirst);
            if (!free.test(body(at.x, at.y, at.z, height))) return false;
        }
        return true;
    }
}
