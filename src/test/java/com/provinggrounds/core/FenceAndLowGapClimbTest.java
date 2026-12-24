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

    /** 方塊頂端放石牆類方塊：石牆只內縮 0.25 格，前緣一樣抓得到、窺探得到。 */
    @Test
    void wallBlockOnTopOfALedgeCanStillBePeeked() {
        for (Block top : new Block[] { Blocks.STONE_BRICK_WALL, Blocks.COBBLESTONE_WALL, Blocks.DEEPSLATE_BRICK_WALL, F, Blocks.IRON_BARS }) {
            for (boolean connected : new boolean[] { false, true }) {
                for (Block[] column : new Block[][] { { S, S, top }, { S, S, top, top }, { S, S, S, top }, { S, S, S, top, top } }) {
                    int ledge = column[2] == S ? 2 : 1;
                    FakeWorld w = wall(column);
                    if (connected) connectEastWest(w);
                    for (double y = ledge - 0.7; y <= ledge + 0.1; y += 0.2) {
                        String at = top + " connected=" + connected + " 高=" + column.length + " y=" + y;
                        WallClimb.ClimbTarget t = WallClimb.findPeekTarget(air(w, y));
                        assertNotNull(t, at);
                        assertEquals(ledge, t.wallPos().getY(), at);
                        assertEquals(WallClimb.KIND_PEEK, t.kind(), at);
                        assertEquals(1.0 - WallMovementMath.STANDARD_WALL_OFFSET, t.targetPos().z, 1.0e-6, at);
                    }
                }
            }
        }
    }

    /** 四個方向都要一樣。 */
    @Test
    void wallBlockOnTopIsPeekedFromEverySide() {
        FakeWorld w = FakeWorld.create().floor().put(0, 0, 1, S).put(0, 1, 1, S).put(0, 2, 1, Blocks.STONE_BRICK_WALL);
        double[][] spots = { { 0.5, 0.68, 0 }, { 0.5, 2.32, 180 }, { -0.32, 1.5, -90 }, { 1.32, 1.5, 90 } };
        for (double[] at : spots) {
            WallClimb.clearClient();
            WallClimb.ClimbTarget t = WallClimb.findPeekTarget(FakeWorld.player(w, at[0], 0.8, at[1], (float) at[2], false));
            assertNotNull(t, "yaw=" + at[2]);
            assertEquals(new BlockPos(0, 1, 1), t.wallPos());
        }
    }

    @Test
    void solidRoofAboveTheLedgeStillBlocksThePeek() {
        assertNull(WallClimb.findPeekTarget(air(wall(S, S, S, S), 0.8)), "整面實心牆");
        FakeWorld w = wall(S, S, Blocks.STONE_BRICK_WALL, S);
        assertNull(WallClimb.findPeekTarget(air(w, 0.8)), "夾在牆裡的石牆仍算同一道牆");
        // 石牆朝玩家這側也有接出來（與牆面齊平），前面沒有窄邊
        FakeWorld flush = wall(S, S, Blocks.STONE_BRICK_WALL);
        flush.blocks.replaceAll((pos, st) -> st.is(Blocks.STONE_BRICK_WALL)
            ? st.setValue(net.minecraft.world.level.block.WallBlock.NORTH_WALL, net.minecraft.world.level.block.state.properties.WallSide.TALL) : st);
        assertNull(WallClimb.findPeekTarget(air(flush, 0.8)), "石牆與牆面齊平");
    }

    /** 石牆、柵欄左右相連的樣子（遊戲裡並排時的實際形狀）。 */
    private static void connectEastWest(FakeWorld w) {
        for (var e : w.blocks.entrySet()) {
            var st = e.getValue();
            if (st.getBlock() instanceof net.minecraft.world.level.block.WallBlock) {
                st = st.setValue(net.minecraft.world.level.block.WallBlock.EAST_WALL, net.minecraft.world.level.block.state.properties.WallSide.TALL)
                    .setValue(net.minecraft.world.level.block.WallBlock.WEST_WALL, net.minecraft.world.level.block.state.properties.WallSide.TALL);
            } else if (st.getBlock() instanceof net.minecraft.world.level.block.CrossCollisionBlock) {
                st = st.setValue(net.minecraft.world.level.block.CrossCollisionBlock.EAST, true)
                    .setValue(net.minecraft.world.level.block.CrossCollisionBlock.WEST, true);
            }
            e.setValue(st);
        }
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

    private static void setWallNode(double y) {
        try {
            var f = WallClimb.class.getDeclaredField("clientWallNodeY");
            f.setAccessible(true);
            f.setDouble(null, y);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** 連續蹬牆到高牆中間的一格洞：腳到洞口高度直接鑽入，還在下方時先窺探。 */
    @Test
    void wallJumpingUpToAHoleInAHighWallEntersIt() {
        FakeWorld w = wall(S, S, S, S, S, A, S, S);
        for (double y = 4.9; y <= 5.6; y += 0.1) {
            FakeWorld.FakePlayer p = air(w, y);
            setWallNode(4.2);
            WallClimb.ClimbTarget t = WallClimb.findClimbTarget(p);
            assertNotNull(t, "y=" + y);
            assertEquals(4, t.wallPos().getY());
            assertEquals(PostClimbPose.PRONE, t.postPose());
            assertPathFits(w, p.position(), t);
        }
        FakeWorld.FakePlayer below = air(w, 4.0);
        setWallNode(3.4);
        assertNull(WallClimb.findClimbTarget(below));
        assertEquals(4, WallClimb.findPeekTarget(below).wallPos().getY());
        FakeWorld.FakePlayer open = air(wall(S, S, S, S, S), 5.1);
        setWallNode(4.2);
        assertNull(WallClimb.findClimbTarget(open), "上方是空的就不用鑽");
    }

    private static WallClimb.ClimbTarget mantle(FakeWorld w) {
        WallClimb.ClimbTarget hang = WallClimb.findPeekTarget(air(w, 0.8));
        assertNotNull(hang);
        Vec3 at = hang.targetPos();
        WallClimb.clearClient();
        FakeWorld.FakePlayer p = FakeWorld.player(w, at.x, at.y, at.z, 0f, false);
        WallClimb.startClientLocal(p, hang);
        WallClimb.ClimbTarget t = WallClimb.findBrMantleTarget(p);
        if (t != null) assertPathFits(w, at, t);
        WallClimb.clearClient();
        return t;
    }

    /** 掛在兩格牆緣翻上去：洞口只有一格、頭上有突出的方塊、洞裡鋪地毯都要進得去。 */
    @Test
    void hangingPlayerClimbsIntoLowSpaces() {
        assertEquals(PostClimbPose.PRONE, mantle(wall(S, S, A, S)).postPose());
        assertEquals(PostClimbPose.STAND, mantle(wall(S, S)).postPose());

        FakeWorld overhang = wall(S, S);
        for (int x = -2; x <= 2; x++) overhang.put(x, 3, 0, S);
        assertEquals(PostClimbPose.PRONE, mantle(overhang).postPose());

        assertEquals(PostClimbPose.PRONE, mantle(wall(S, S, Blocks.WHITE_CARPET, S)).postPose());

        FakeWorld oneAndHalf = wall(S, S);
        for (int x = -2; x <= 2; x++) oneAndHalf.blocks.put(new BlockPos(x, 3, 1), Blocks.STONE_SLAB.defaultBlockState()
            .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP));
        assertEquals(PostClimbPose.CROUCH, mantle(oneAndHalf).postPose());
    }
}
