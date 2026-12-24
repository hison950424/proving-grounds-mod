package com.provinggrounds.core;

import com.provinggrounds.core.WallMovementMath.PostClimbPose;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 牆在 z=1 那一排，玩家在北側（z<1）面向南（yaw 0），地面 y=0。 */
class FenceAndLowGapClimbTest {

    private static Block S, F, A;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        S = Blocks.STONE;
        F = Blocks.OAK_FENCE;
        A = Blocks.AIR;
        WallClimb.setClientModeAllowed(p -> true);
        WallClimb.setClientPeekAllowed(p -> true);
        WallClimb.setClientBrMatchAllowed(p -> true);
    }

    @AfterAll
    static void reset() {
        WallClimb.setClientModeAllowed(null);
        WallClimb.setClientPeekAllowed(null);
        WallClimb.setClientBrMatchAllowed(null);
        WallClimb.clearClient();
    }

    private static FakeWorld wall(Block... column) {
        FakeWorld w = FakeWorld.create().floor();
        for (int x = -2; x <= 2; x++) for (int y = 0; y < column.length; y++) w.put(x, y, 1, column[y]);
        return w;
    }

    private static FakeWorld.FakePlayer air(FakeWorld w, double y) {
        WallClimb.clearClient();
        return FakeWorld.player(w, 0.5, y, 0.68, 0f, false);
    }

    @Test
    void fenceInsideAWallIsNotALedgeAndTheTopIsGrabbed() {
        for (Block inset : new Block[] { F, Blocks.COBBLESTONE_WALL, Blocks.IRON_BARS }) {
            for (double y = 0.3; y <= 1.1; y += 0.2) {
                WallClimb.ClimbTarget t = WallClimb.findPeekTarget(air(wall(S, inset, S), y));
                assertNotNull(t, inset + " y=" + y);
                assertEquals(2, t.wallPos().getY());
            }
            // 四格：站著跳不到頂，也不能卡在柵欄前的窄邊
            assertNull(WallClimb.findPeekTarget(air(wall(S, S, inset, S), 0.8)), inset.toString());
            assertNull(WallClimb.findClimbTarget(air(wall(S, S, inset, S), 0.8)));
        }
    }

    @Test
    void wallWithFenceLayerSlidesLikeASolidWall() {
        for (double y = 1.2; y <= 2.4; y += 0.1) {
            WallClimb.ClimbTarget solid = WallClimb.findWallSlideTarget(air(wall(S, S, S, S, S, S), y));
            WallClimb.ClimbTarget mixed = WallClimb.findWallSlideTarget(air(wall(S, S, F, S, S, S), y));
            assertNotNull(solid);
            assertNotNull(mixed, "y=" + y);
            assertEquals(solid.targetPos(), mixed.targetPos(), "y=" + y);
        }
    }

    @Test
    void fenceOnTopOfAWallIsStillARailing() {
        WallClimb.ClimbTarget t = WallClimb.findPeekTarget(air(wall(S, S, F), 0.8));
        assertNotNull(t);
        assertFalse(WallSurface.isFenceLayer(wall(S, S, F), new BlockPos(0, 2, 1), 0, -1));
        assertTrue(WallSurface.isFenceLayer(wall(S, S, F, S), new BlockPos(0, 2, 1), 0, -1));
        assertFalse(WallSurface.isFenceLayer(wall(S, S, Blocks.GLASS_PANE, S), new BlockPos(0, 2, 1), 0, -1), "玻璃打破後是窗戶");
        assertFalse(WallSurface.isFenceLayer(wall(S, F, F, S), new BlockPos(0, 1, 1), 0, -1));
    }

    private static void assertPathFits(FakeWorld w, Vec3 start, WallClimb.ClimbTarget t) {
        double h = WallClimb.poseHeight(t.postPose());
        boolean side = WallAlign.needsSideFirst(start, t.targetPos(), false, h, b -> w.noCollision(null, b));
        assertTrue(WallAlign.pathFree(start, t.targetPos(), false, side, h, b -> w.noCollision(null, b)));
    }

    @Test
    void oneBlockStepWithLowCeilingIsClimbedProne() {
        FakeWorld w = wall(S, A, S);
        for (double y = 0.2; y <= 1.2; y += 0.1) {
            WallClimb.ClimbTarget t = WallClimb.findClimbTarget(air(w, y));
            assertNotNull(t, "y=" + y);
            assertEquals(PostClimbPose.PRONE, t.postPose());
            assertEquals(1.01, t.targetPos().y, 1.0e-9);
            assertTrue(t.targetPos().z > 1.3);
            assertPathFits(w, new Vec3(0.5, y, 0.68), t);
        }
        assertNull(WallClimb.findGroundLowGap(FakeWorld.player(w, 0.5, 0, 0.68, 0f, true)), "跳得起來就先照常跳");
    }

    @Test
    void lowCorridorClimbsStraightFromTheGround() {
        for (boolean roofOverStep : new boolean[] { true, false }) {
            FakeWorld w = wall(S);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= (roofOverStep ? 4 : 0); z++) w.put(x, 2, z, S);
            FakeWorld.FakePlayer p = FakeWorld.player(w, 0.5, 0, 0.68, 0f, true);
            WallClimb.clearClient();
            WallClimb.ClimbTarget t = WallClimb.findGroundLowGap(p);
            assertNotNull(t, "roofOverStep=" + roofOverStep);
            assertEquals(PostClimbPose.PRONE, t.postPose());
            assertPathFits(w, p.position(), t);
        }
    }

    @Test
    void openStepsAndBlockedGapsAreLeftAlone() {
        assertNull(WallClimb.findClimbTarget(air(wall(S), 0.5)), "上方是空的：照常跳");
        assertNull(WallClimb.findClimbTarget(air(wall(S, S, S), 0.5)), "沒有空間");
        assertNull(WallClimb.findGroundLowGap(FakeWorld.player(wall(S), 0.5, 0, 0.68, 0f, true)));
        FakeWorld.FakePlayer away = FakeWorld.player(wall(S, A, S), 0.5, 0.5, 0.68, 180f, false);
        assertNull(WallClimb.findClimbTarget(away), "背對牆");
        // 從高處掉下來經過高牆上的一格洞：不是低矮方塊
        FakeWorld high = wall(S, S, S, S, S, A, S);
        assertNull(WallClimb.findClimbTarget(air(high, 5.3)));
        // 抬頭時優先抓上面的牆緣
        FakeWorld.FakePlayer up = air(wall(S, A, S), 0.8);
        up.setXRot(-60f);
        assertNull(WallClimb.findClimbTarget(up));
        assertEquals(2, WallClimb.findPeekTarget(up).wallPos().getY());
    }
}
