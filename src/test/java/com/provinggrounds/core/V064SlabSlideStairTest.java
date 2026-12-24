package com.provinggrounds.core;

import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 半磚窺探視高、滑行抵牆緣改窺探、翻越階梯不抖不推。 */
class V064SlabSlideStairTest {

    private static final Path JAVA = Path.of("src/main/java/com/provinggrounds");

    private static String source(String file) throws IOException {
        return Files.readString(JAVA.resolve(file)).replace("\r\n", "\n");
    }

    @Test
    void peekEyeSitsTheSameDistanceAboveSlabAndFullBlockTops() {
        double eye = 1.62;
        var bottomSlab = Shapes.box(0.0, 0.0, 0.0, 1.0, 0.5, 1.0);
        var rampedSlab = SlabRampShapes.bottomShape(SlabRampShapes.BIT_S);
        var topSlab = Shapes.box(0.0, 0.5, 0.0, 1.0, 1.0, 1.0);
        for (var shape : new net.minecraft.world.phys.shapes.VoxelShape[] { bottomSlab, rampedSlab, topSlab, Shapes.block() }) {
            double top = WallMovementMath.shapeTopY(64, shape, -1.0);
            double feet = WallMovementMath.peekFeetY(top, WallClimb.PEEK_EYE_ABOVE, eye);
            double camera = WallMovementMath.peekCameraY(feet, eye, 60.0, WallMovementMath.PEEK_SETTLE_TICKS);
            assertEquals(WallClimb.PEEK_EYE_ABOVE, camera - top, 1.0e-9);
        }
        assertEquals(64.5, WallMovementMath.shapeTopY(64, bottomSlab, -1.0), 1.0e-9);
        assertEquals(65.0, WallMovementMath.shapeTopY(64, topSlab, -1.0), 1.0e-9);
        assertEquals(7.0, WallMovementMath.shapeTopY(64, Shapes.empty(), 7.0), 1.0e-9);
    }

    @Test
    void slidingPlayerStopsInPeekInsteadOfClimbing() throws IOException {
        assertTrue(WallMovementMath.slideLedgeAlwaysPeeks(false), "玩家只窺探");
        assertFalse(WallMovementMath.slideLedgeAlwaysPeeks(true), "AI 維持原行為");
        String climb = source("core/WallClimb.java");
        String opening = climb.substring(climb.indexOf("private static ClimbTarget buildSlideOpeningAtPos"));
        int peekGate = opening.indexOf("slideLedgeAlwaysPeeks");
        assertTrue(peekGate > 0 && peekGate < opening.indexOf("resolveClimbTargetFromLedge"), "必須在算翻越落點之前");
        assertTrue(opening.contains("return peekModeAllowed(p) ? buildPeekTarget(p, wallPos, ledge) : null;"));
    }

    @Test
    void stairLandingProbesDeepEnoughToReachTheTopStep() {
        double[] steps = WallMovementMath.STAIR_LANDING_FORWARD_STEPS;
        // 落點最淺在牆面內 0.29，腳底半寬 0.3；最深的試探要蓋到最後一片微階梯（15/16 之後）
        assertTrue(0.29 + steps[steps.length - 1] + 0.3 > 15.0 / 16.0);
        for (int i = 1; i < steps.length; i++) assertTrue(steps[i] > steps[i - 1]);
    }

    @Test
    void onlyStairsBelowTheLandingAreIgnored() {
        assertTrue(WallMovementMath.isStairInsideClimbPath(10, 64, 10, 10, 10, 65.01), "目標階梯本身");
        assertTrue(WallMovementMath.isStairInsideClimbPath(10, 63, 9, 10, 10, 65.01), "前方下一階");
        assertFalse(WallMovementMath.isStairInsideClimbPath(10, 65, 11, 10, 10, 65.01), "落腳面以上的下一階照擋");
        assertFalse(WallMovementMath.isStairInsideClimbPath(12, 64, 10, 10, 10, 65.01), "遠處樓梯照擋");
        assertFalse(WallMovementMath.isStairInsideClimbPath(10, 60, 10, 10, 10, 65.01));
    }

    @Test
    void stairSuppressionIsWiredIntoCollisionAndCamera() throws IOException {
        assertTrue(source("mixin/BlockCollisionMixin.java").contains("WallClimb.ignoresStairCollision(ecc.getEntity(), pos)"));
        assertTrue(source("ui/StairCamera.java").contains("if (WallClimb.isStairVault(p)) return new Vec3(raw.x, monoY, raw.z);"));
        String climb = source("core/WallClimb.java");
        assertTrue(climb.contains("state.stairPath = "), "伺服器同步抑制");
        assertTrue(climb.contains("next.stairPath = !peek && !slide"), "只有翻越，窺探與滑行照常碰撞");
    }

    @Test
    void serverAdoptsAHangOnlyAfterSlideOrWallJump() {
        double entry = WallMovementMath.HANG_ENTRY_TOLERANCE;
        assertTrue(WallMovementMath.canAdoptClientHang(false, true, 0.3, 0.6, 0.0, entry), "蹬牆跳接上牆緣");
        assertTrue(WallMovementMath.canAdoptClientHang(true, false, 0.0, -0.7, 0.0, entry), "滑行停在牆緣");
        assertFalse(WallMovementMath.canAdoptClientHang(false, false, 0.0, 0.0, 0.0, entry), "沒有身法來源不認");
        assertFalse(WallMovementMath.canAdoptClientHang(false, true, 0.0, 2.0, 0.0, entry), "離掛點太遠不認");
        assertFalse(WallMovementMath.canAdoptClientHang(false, true, 0.0, 0.5, 0.0, WallMovementMath.HANG_SETTLED_TOLERANCE),
            "翻越必須已掛定在牆緣");
    }

    @Test
    void peekAfterWallJumpIsRegisteredAndCanMantle() throws IOException {
        assertTrue(source("ui/ClientWallClimb.java").contains("WallClimbPacket.peek(target.wallPos(), p.getYRot())"));
        assertTrue(source("network/WallClimbPacket.java").contains("case ACTION_PEEK -> WallClimb.startPeekFromClient"));
        String climb = source("core/WallClimb.java");
        String start = climb.substring(climb.indexOf("public static void startServer("), climb.indexOf("private static void launchServerClimb("));
        assertTrue(start.indexOf("adoptableHang") < start.indexOf("existing != null && !fromPeek"), "先承認掛牆，才輪到回絕");
        // 進入窺探即解除同牆蹬牆限制與冷卻
        String launch = climb.substring(climb.indexOf("private static void launchServerPeek("));
        assertTrue(launch.indexOf("SERVER_JUMP_CHAIN.remove") > 0 && launch.indexOf("SERVER_COOLDOWN.remove") > 0);
    }
}
