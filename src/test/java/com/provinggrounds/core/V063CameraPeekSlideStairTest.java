package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 鏡頭步伐晃動恢復、窺探固定視高、複合牆保留滑行、蹬牆跳接窺探攀爬、階梯落點。 */
class V063CameraPeekSlideStairTest {

    private static final Path JAVA = Path.of("src/main/java/com/provinggrounds");

    @Test
    void cameraKeepsBobbingWhileGunModelDoesNot() throws IOException {
        assertEquals(1.0f, ViewBobPolicy.cameraScale(0.0f, false), "持槍走路／衝刺鏡頭照常晃");
        assertEquals(0.0f, ViewBobPolicy.handScale(true, 0.0f, false), "槍械模型不套原版晃動");
        assertEquals(1.0f, ViewBobPolicy.handScale(false, 0.0f, false), "空手維持原版");
        assertEquals(0.0f, ViewBobPolicy.cameraScale(1.0f, false), "開鏡零偏移");
        assertEquals(0.5f, ViewBobPolicy.cameraScale(0.5f, false), 1.0e-6f);
        assertEquals(0.0f, ViewBobPolicy.cameraScale(0.0f, true));
        String mixin = Files.readString(JAVA.resolve("mixin/GameRendererBobMixin.java"));
        assertTrue(mixin.contains("method = \"renderLevel\"") && mixin.contains("method = \"renderItemInHand\""));
        assertFalse(mixin.contains("ci.cancel()"), "不可整個取消 bobView");
    }

    @Test
    void peekViewHeightDependsOnlyOnTheLedge() {
        double targetFeet = 63.0 + WallClimb.PEEK_EYE_ABOVE - 1.62;
        for (double entry : new double[] { 62.0, 63.4, 64.8 }) {
            double settled = WallMovementMath.peekCameraY(targetFeet, 1.62, entry, WallMovementMath.PEEK_SETTLE_TICKS);
            assertEquals(63.0 + WallClimb.PEEK_EYE_ABOVE, settled, 1.0e-9, "從 " + entry + " 進入");
            assertEquals(entry, WallMovementMath.peekCameraY(targetFeet, 1.62, entry, 0.0), 1.0e-9, "起點不跳動");
        }
    }

    @Test
    void halfBlockSlitSplitsLedgesButNotTheSlideSurface() {
        // 1 格實心＋半格空氣＋半磚＋2 格實心
        List<double[]> spans = List.of(new double[] { 0, 1 }, new double[] { 1.5, 2 }, new double[] { 2, 3 }, new double[] { 3, 4 });
        for (double seed : new double[] { 0.0, 1.5, 3.0 }) {
            double[] merged = WallMovementMath.mergeSlideSurface(spans, seed, WallMovementMath.SLIDE_SURFACE_MAX_GAP);
            assertNotNull(merged);
            assertTrue(WallMovementMath.isWallSlideHeight(merged[1] - merged[0]), "整面牆可滑行");
        }
        assertEquals(WallMovementMath.PostClimbPose.NONE, WallMovementMath.classifyPostClimbPose(0.5), "夾縫仍不能落腳");
        double[] lower = WallMovementMath.mergeSlideSurface(
            List.of(new double[] { 0, 1 }, new double[] { 2, 3 }), 0.0, WallMovementMath.SLIDE_SURFACE_MAX_GAP);
        assertArrayEquals(new double[] { 0, 1 }, lower, "整格窗口仍切開牆面");
    }

    @Test
    void peekAfterWallJumpCanStillMantle() throws IOException {
        assertEquals(WallMovementMath.MAX_LEDGE_HEIGHT, WallMovementMath.peekMantleWallHeight(6.0));
        assertEquals(WallMovementMath.MIN_LEDGE_HEIGHT, WallMovementMath.peekMantleWallHeight(1.0));
        String climb = Files.readString(JAVA.resolve("core/WallClimb.java")).replace("\r\n", "\n");
        assertTrue(climb.contains("ClimbTarget hanging = mantleFromPeek(p, s);"));
        assertTrue(climb.contains("fromPeek ? mantleFromPeek(p, existing) : null"), "伺服器同樣走掛點翻越");
        assertTrue(climb.contains("SERVER_JUMP_CHAIN.remove(p.getUUID()); // 抓到牆緣"));
        assertTrue(climb.contains("clientJumpChainCount = 0;\n            clientCooldownUntilMs = 0L;"));
    }

    @Test
    void stairLandingUsesTheHighestSurfaceUnderTheFeet() {
        assertEquals(5.0, WallMovementMath.resolveRampLandingY(5.0, new double[] { 4.6, 4.8, 5.0 }), 1.0e-9);
        assertEquals(5.5, WallMovementMath.resolveRampLandingY(5.0, new double[] { 5.0, 5.25, 5.5 }), 1.0e-9, "下一階較高就站上去");
        assertEquals(5.0, WallMovementMath.resolveRampLandingY(5.0, new double[] { 6.0 }), 1.0e-9, "超過一步的面不算");
    }
}
