package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.core.WallMovementMath;
import com.provinggrounds.ui.ClimbArmPose;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V060ManeuverHandsTest.java  目的: 窺探側向蹬牆跳、身法快速收槍／舉槍軌道與手部姿勢。 */
class V060ManeuverHandsTest {

    private final BedrockKeyframeAnimator anim =
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");

    private static String source(String relative) throws IOException {
        return Files.readString(Path.of("src/main/java/com/provinggrounds/" + relative));
    }

    // 牆在南側（面朝牆內 yaw 0 = +Z），牆面外向法線為 -Z
    @Test
    void peekForwardJumpNeedsTheViewTurnedSideways() {
        assertFalse(WallMovementMath.isPeekSideLook(0.0f, 0.0f), "正面看牆仍是翻越");
        assertFalse(WallMovementMath.isPeekSideLook(30.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(40.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(-90.0f, 0.0f));
        assertTrue(WallMovementMath.isPeekSideLook(-130.0f, 180.0f), "跨 ±180 度");
    }

    @Test
    void peekWallJumpLaunchesTowardTheViewWithoutGoingIntoTheWall() {
        for (float yaw : new float[] { -90.0f, -60.0f, -40.0f, 40.0f, 60.0f, 90.0f, 150.0f }) {
            var v = WallMovementMath.resolvePeekWallJumpVelocity(yaw, 0.0f, 1.0f, 0.0, -1.0);
            double lookX = -Math.sin(Math.toRadians(yaw));
            assertTrue(v.z() < 0.0, "必須離牆 yaw=" + yaw);
            assertTrue(v.x() * lookX > 0.0, "水平方向跟著視線 yaw=" + yaw);
            assertTrue(Math.hypot(v.x(), v.z()) >= WallMovementMath.WALL_JUMP_HORIZ_SPEED - 1.0e-6);
        }
    }

    @Test
    void holsterLeavesTheScreenQuicklyFromTheHoldingPose() {
        var idle = anim.evaluateClip("idle", 0.0f).get("weapon_anchor").position;
        var clip = anim.getClip("holster_fast");
        assertEquals(WeaponHandling.HOLSTER_CLIP_SEC, clip.animationLength(), 1.0e-3f);
        assertTrue(anim.evaluateClip("holster_fast", 0.0f).get("weapon_anchor").position.distance(idle) < 0.05f);
        var end = anim.evaluateClip("holster_fast", clip.animationLength()).get("weapon_anchor").position;
        assertTrue(end.y < idle.y - 8.0f, "收到畫面下方");
    }

    @Test
    void raiseBringsBothHandsUpFromTheirOwnSideWithoutRackingTheSlide() {
        var idle = anim.evaluateClip("idle", 0.0f);
        var start = anim.evaluateClip("raise", 0.0f);
        float length = anim.getClip("raise").animationLength();
        var end = anim.evaluateClip("raise", length);
        assertEquals(WeaponHandling.RAISE_CLIP_SEC, length, 1.0e-3f);
        assertTrue(start.get("right_arm").position.y < idle.get("right_arm").position.y - 8.0f);
        assertTrue(start.get("left_arm").position.y < idle.get("left_arm").position.y - 6.0f);
        assertTrue(start.get("right_arm").position.x > idle.get("right_arm").position.x + 1.0f, "右手自右下");
        assertTrue(start.get("left_arm").position.x < idle.get("left_arm").position.x - 4.0f, "左手自左下");
        for (String bone : new String[] { "weapon_anchor", "right_arm", "left_arm" }) {
            assertTrue(end.get(bone).position.distance(idle.get(bone).position) < 0.1f, bone);
        }
        for (int i = 0; i <= 20; i++) {
            var slide = anim.evaluateClip("raise", length * i / 20.0f).get("slide");
            if (slide != null) assertEquals(0.0f, slide.position.z, 1.0e-3f, "raise 不拉滑套");
        }
        assertTrue(WeaponHandling.raiseLockTicks(1.0f) < WeaponHandling.equipLockTicks(1.0f));
        assertTrue(WeaponHandling.raiseLockTicks(1.4f) > WeaponHandling.raiseLockTicks(1.0f));
    }

    @Test
    void equipLiftsBothHandsBeforeTouchingTheSlide() {
        var idle = anim.evaluateClip("idle", 0.0f);
        var start = anim.evaluateClip("equip", 0.0f);
        assertTrue(start.get("weapon_anchor").position.y < idle.get("weapon_anchor").position.y - 8.0f, "槍從畫面下方開始");
        assertTrue(start.get("left_arm").position.y < idle.get("left_arm").position.y - 6.0f, "左手也從畫面下方開始");
        for (float t = 0.0f; t <= ReloadTimeline.EQUIP_SLIDE_PULL_SEC; t += 0.02f) {
            assertEquals(0.0f, anim.evaluateClip("equip", t).get("slide").position.z, 0.02f, "舉到位前不拉滑套 t=" + t);
        }
        assertTrue(ReloadTimeline.EQUIP_SLIDE_PULL_SEC >= 0.3f);
        assertEquals(WeaponHandling.EQUIP_CLIP_SEC, anim.getClip("equip").animationLength(), 1.0e-3f);
        assertTrue(anim.evaluateClip("equip", 0.47f).get("slide").position.z > 1.9f, "有完整拉到後方");
    }

    @Test
    void diveArmsRiseThenPressDownOnLanding() {
        float[] low = ClimbArmPose.dive(0.0f, 0.0f);
        float[] air = ClimbArmPose.dive(1.0f, 0.0f);
        float[] ground = ClimbArmPose.dive(1.0f, 1.0f);
        assertTrue(air[1] > low[1], "前撲時手抬起");
        assertTrue(ground[1] < air[1], "落地時手下壓");
    }

    @Test
    void maneuverEndRedrawsTheGun() throws IOException {
        String gun = source("ui/ClientGunAnim.java");
        assertTrue(gun.contains("beginDraw(player, held)"));
        assertTrue(gun.contains("transitionTo(\"holster_fast\""));
        assertTrue(source("ui/ClientWallClimb.java").contains("resolvePeekInput"));
        assertTrue(source("gun/PgReloadManager.java").contains("raiseLockTicks(weight)"), "身法後恢復用 raise 鎖定長度");
    }
}
