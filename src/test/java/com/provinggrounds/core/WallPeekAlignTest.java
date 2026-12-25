package com.provinggrounds.core;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** 窺探：連續蹬牆後仍抓得到牆緣；旁邊有較高方塊時先對齊再翻越。牆面在 z=1，玩家在北側，牆頂 y=2，牆緣方塊 x 為 0～1。 */
class WallPeekAlignTest {

    private static Predicate<AABB> without(AABB... blocks) {
        return box -> {
            for (AABB b : blocks) if (b.intersects(box)) return false;
            return true;
        };
    }

    private static final AABB LEDGE = new AABB(0, 0, 1, 1, 2, 2);
    private static final AABB TALL_LEFT = new AABB(-1, 0, 1, 0, 5, 2);
    private static final AABB TALL_RIGHT = new AABB(1, 0, 1, 2, 5, 2);

    @Test
    void repeatedWallJumpsKeepTheTopLedgeGrabbable() {
        // 5 格高牆，已蹬牆到腳底 3.8：牆頂只高 1.2，過去低於最低牆高而抓不到
        double ref = WallMovementMath.climbReferenceY(0.0, 2.2, 3.8);
        assertEquals(2.2, ref, 1.0e-9);
        assertTrue(WallMovementMath.isWithinClimbReach(5.0, ref));
        assertTrue(Double.isNaN(WallMovementMath.resolveLedgeWallHeight(5.0, 1.2, 1.45, false)));
        double h = WallMovementMath.resolveLedgeWallHeight(5.0, 1.2, 1.45, true);
        assertTrue(WallMovementMath.shouldStagePeekFirst(true, h), "先窺探，不直接翻上去");
        // 4 格高牆蹬一次、還沒離地 2.2 格：過去仍從地面算而抓不到
        assertFalse(WallMovementMath.isWithinClimbReach(4.0, 0.0));
        assertTrue(WallMovementMath.isWithinClimbReach(4.0, WallMovementMath.climbReferenceY(0.0, 1.2, 2.0)));
    }

    @Test
    void groundRulesStayTheSameWithoutWallJumps() {
        assertEquals(0.0, WallMovementMath.climbReferenceY(0.0, Double.NaN, 1.2), 1.0e-9);
        assertEquals(2.0, WallMovementMath.resolveLedgeWallHeight(2.0, 2.0, 1.45, false), 1.0e-9);
        assertTrue(Double.isNaN(WallMovementMath.resolveLedgeWallHeight(1.0, 1.0, 1.45, false)));
        assertFalse(WallMovementMath.isWithinClimbReach(6.0, WallMovementMath.climbReferenceY(0.0, 2.2, 3.0)), "仍不能抓太高的牆緣");
        assertEquals(1.0, WallMovementMath.climbReferenceY(0.0, 2.2, 1.0), 1.0e-9, "掉下來後從目前高度算");
    }

    private static double align(double natural, Predicate<AABB> free) {
        return WallAlign.nearest(natural, 0.0, 1.0, t -> free.test(WallAlign.entryBox(false, 1.0, -1, t, 2.0, 1.81)));
    }

    @Test
    void hangMovesAwayFromATallNeighbourAndTheClimbNeverTouchesIt() {
        Predicate<AABB> free = without(LEDGE, TALL_LEFT, TALL_RIGHT);
        for (double natural = 0.0; natural <= 1.0; natural += 0.05) {
            double x = align(natural, free);
            assertFalse(Double.isNaN(x), "natural=" + natural);
            assertEquals(x, align(x, free), 1.0e-9, "已對齊就不再移動");
            double[] land = WallAlign.fitLanding(x, 2.01, 1.32, 1.8, false, -1, 0.0, 1.0, free);
            assertNotNull(land);
            assertTrue(WallAlign.pathFree(new Vec3(x, 0.78, 0.69), new Vec3(land[0], 2.01, land[1]), false, false, 1.8, free));
        }
    }

    @Test
    void hangStaysPutWhenNothingIsInTheWay() {
        assertEquals(0.0, align(0.0, without(LEDGE)), 1.0e-9);
        assertEquals(0.9, align(0.9, without(LEDGE, TALL_LEFT)), 1.0e-9, "擋的是另一邊");
    }

    @Test
    void landingUsesTheFullBodyWidth() {
        Predicate<AABB> free = without(LEDGE, TALL_LEFT);
        assertFalse(free.test(WallAlign.body(0.29, 2.01, 1.5, 1.8)), "舊落點 0.29 會卡進旁邊方塊");
        double[] land = WallAlign.fitLanding(0.29, 2.01, 1.5, 1.8, false, -1, 0.0, 1.0, free);
        assertTrue(land[0] >= 0.3 && land[0] < 0.34);
        AABB behind = new AABB(0, 0, 2, 1, 5, 3);
        double[] back = WallAlign.fitLanding(0.5, 2.01, 1.71, 1.8, false, -1, 0.0, 1.0, without(LEDGE, behind));
        assertTrue(back[1] <= 1.7, "後面有方塊就往牆緣退");
        assertNull(WallAlign.fitLanding(0.5, 2.01, 1.5, 1.8, false, -1, 0.0, 1.0, box -> false));
    }

    @Test
    void offCentreStartAlignsSidewaysBeforeMovingIn() {
        Predicate<AABB> free = without(LEDGE, TALL_LEFT);
        Vec3 start = new Vec3(-0.2, 0.78, 0.69), target = new Vec3(0.32, 2.01, 1.4);
        assertFalse(WallAlign.pathFree(start, target, false, false, 1.8, free), "斜著進去會擦到旁邊方塊");
        assertTrue(WallAlign.needsSideFirst(start, target, false, 1.8, free));
        assertEquals(target, WallAlign.path(start, target, 1.0f, false, true));
        assertFalse(WallAlign.needsSideFirst(start, target, false, 1.8, without(LEDGE)), "沒有東西擋就走原路線");
    }

    private static WallAlign.LowEntry enter(Vec3 start, Predicate<AABB> free) {
        return WallAlign.lowEntry(start, 1.0, false, -1, 2.0, 0.0, 1.0, free);
    }

    private static void assertEnters(WallMovementMath.PostClimbPose pose, Vec3 start, Predicate<AABB> free) {
        WallAlign.LowEntry entry = enter(start, free);
        assertNotNull(entry);
        assertEquals(pose, entry.pose());
        boolean sideFirst = WallAlign.needsSideFirst(start, entry.target(), false, WallClimb.poseHeight(pose), free);
        assertTrue(WallAlign.pathFree(start, entry.target(), false, sideFirst, WallClimb.poseHeight(pose), free));
    }

    private static final Vec3 HANG = new Vec3(0.5, 0.78, 0.69);

    @Test
    void hangingUnderAnOverhangCrawlsInsteadOfFailing() {
        // 頭上突出的方塊離牆緣 1 格，牆內是挑高空間：站著翻會撞頭，改用趴的
        assertEnters(WallMovementMath.PostClimbPose.PRONE, HANG, without(LEDGE, new AABB(0, 3, 0, 1, 4, 1)));
        assertEnters(WallMovementMath.PostClimbPose.CROUCH, HANG, without(LEDGE, new AABB(0, 3.5, 0, 1, 4, 1)));
        assertNull(enter(HANG, without(LEDGE)), "沒有東西擋就照原本站著翻");
        assertNull(enter(HANG, without(LEDGE, new AABB(0, 2.5, 0, 1, 4, 2))), "半格縫仍然進不去");
    }

    @Test
    void hangingClimbFitsOneAndOneAndAHalfBlockGaps() {
        assertEnters(WallMovementMath.PostClimbPose.PRONE, HANG, without(LEDGE, new AABB(0, 3, 1, 1, 5, 2)));
        assertEnters(WallMovementMath.PostClimbPose.CROUCH, HANG, without(LEDGE, new AABB(0, 3.5, 1, 1, 5, 2)));
    }

    @Test
    void wallJumpingUpToTheLipStillEntersTheGap() {
        Predicate<AABB> free = without(LEDGE, TALL_LEFT, TALL_RIGHT, new AABB(0, 3, 1, 1, 5, 2));
        for (double feet = 1.85; feet <= 2.65; feet += 0.1) {
            assertTrue(WallMovementMath.isLipAtFeet(2.0, 2.0, feet), "feet=" + feet);
            assertEnters(WallMovementMath.PostClimbPose.PRONE, new Vec3(0.2, feet, 0.69), free);
        }
        assertFalse(WallMovementMath.isLipAtFeet(2.0, 2.0, 1.7), "還在牆緣下方：先窺探");
        assertFalse(WallMovementMath.isLipAtFeet(2.0, 2.0, 2.8), "已經高過牆緣太多");
        assertFalse(WallMovementMath.isLipAtFeet(0.5, 2.0, 2.0), "半磚用走的");
    }
}
