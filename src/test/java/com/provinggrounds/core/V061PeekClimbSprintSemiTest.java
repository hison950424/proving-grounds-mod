package com.provinggrounds.core;

import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.core.WallMovementMath.PeekAction;
import com.provinggrounds.core.WallMovementMath.PostClimbPose;
import com.provinggrounds.gun.WeaponHandling;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V061PeekClimbSprintSemiTest.java  目的: 窺探按鍵、衝刺擺臂相位、夾縫高牆、低矮空間預切姿態、Glock 半自動。 */
class V061PeekClimbSprintSemiTest {

    private static PeekAction peek(boolean jump, boolean w, boolean s, boolean side) {
        return WallMovementMath.resolvePeekInput(jump, w, s, false, false, side);
    }

    @Test
    void peekingOnlyReactsToJumpAndBackPlusJumpLeapsBackward() {
        assertEquals(PeekAction.HOLD, peek(false, false, true, false), "單按 S 不鬆手");
        assertEquals(PeekAction.DROP, peek(true, false, false, false), "純跳＝鬆手");
        assertEquals(PeekAction.WALL_JUMP, peek(true, false, true, false), "S＋跳＝往後蹬");
        assertEquals(PeekAction.MANTLE, peek(true, true, false, false));
        assertEquals(PeekAction.WALL_JUMP, peek(true, true, false, true));
        // 牆在南側（面朝 +Z），往後蹬＝往 -Z 離牆
        var v = WallMovementMath.resolvePeekWallJumpVelocity(0.0f, 0.0f, -1.0f, 0.0, -1.0);
        assertEquals(0.0, v.x(), 1.0e-6);
        assertTrue(v.z() <= -WallMovementMath.WALL_JUMP_HORIZ_SPEED + 1.0e-6);
        assertTrue(WallMovementMath.wallJumpInitialVyForScale(1.0) > 0.0);
    }

    @Test
    void halfBlockSlitsAreNeverGrabbableAndTheFourHighWallIsOutOfReach() {
        // 1 格方塊＋0.5 空氣＋0.5 上半磚＋2 格方塊：夾縫淨空 0.5，頂面離地 4
        assertEquals(PostClimbPose.NONE, WallMovementMath.classifyPostClimbPose(0.5));
        assertEquals(WallMovementMath.LedgeAction.NONE, WallMovementMath.classifyLedgeAction(2.0, 0.5, true));
        assertFalse(WallMovementMath.isWithinClimbReach(4.0, 0.0), "半磚以上只露出 2.5 格也不能重新起算");
        assertTrue(WallMovementMath.isWithinClimbReach(3.0, 0.0));
        assertEquals(PostClimbPose.PRONE, WallMovementMath.classifyPostClimbPose(1.0));
        assertEquals(PostClimbPose.CROUCH, WallMovementMath.classifyPostClimbPose(1.5));
    }

    /** 牆面在 z=1、牆頂 y=2；天花板在牆面以內、牆頂上方 clearance 處。模擬整段翻越。 */
    private static void climbIntoGap(PostClimbPose pose, double clearance, double poseHeight, double landY) {
        Vec3 start = new Vec3(0.5, 0.2, 0.68);
        Vec3 target = new Vec3(0.5, landY, 1.55);
        AABB ceiling = new AABB(0, 2.0 + clearance, 1.0, 1, 6, 3);
        int duration = 12;
        boolean low = false;
        for (int tick = 1; tick <= duration; tick++) {
            low |= WallMovementMath.needsLowPoseNow(pose, tick, 0, duration, 1, f -> {
                Vec3 at = WallClimb.interpolatePos(start, target, f);
                return box(at, 1.8).intersects(ceiling);
            });
            Vec3 at = WallClimb.interpolatePos(start, target, tick / (float) duration);
            assertFalse(box(at, low ? poseHeight : 1.8).intersects(ceiling), pose + " tick " + tick + " 碰撞箱頂到天花板");
        }
        assertTrue(low, "進入低矮空間前要換姿態");
    }

    private static AABB box(Vec3 at, double height) {
        return new AABB(at.x - 0.3, at.y, at.z - 0.3, at.x + 0.3, at.y + height, at.z + 0.3).deflate(1.0e-4);
    }

    @Test
    void lowGapsSwitchPoseBeforeTheBoxReachesTheCeiling() {
        climbIntoGap(PostClimbPose.PRONE, 1.0, 0.6, 2.01);
        climbIntoGap(PostClimbPose.CROUCH, 1.5, 1.5, 2.0);
        assertFalse(WallMovementMath.needsLowPoseNow(PostClimbPose.STAND, 5, 0, 12, 1, f -> true));
    }

    @Test
    void sprintBobsTheWholeRigRigidlyAndFollowsTheFeet() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        float len = anim.getClip("sprint").animationLength();
        // 步態相位鎖定 walkDist：walkDist 整數點＝腳步聲（左、右腳交替），0.5＝兩步中間
        float leftFootForward = WeaponHandling.sprintClipTime(com.provinggrounds.gun.GaitPhase.theta(0.0f, 0.0f), len);
        float rightFootForward = WeaponHandling.sprintClipTime(com.provinggrounds.gun.GaitPhase.theta(1.0f, 0.0f), len);
        float midStride = WeaponHandling.sprintClipTime(com.provinggrounds.gun.GaitPhase.theta(0.5f, 0.0f), len);
        var a = anim.evaluateClip("sprint", leftFootForward);
        var b = anim.evaluateClip("sprint", rightFootForward);
        var mid = anim.evaluateClip("sprint", midStride);
        // 步態：左右腳落地各擺到一側極值且一樣低，兩步中間回到中線最高；兩腳落地時槍頂滾轉方向相反
        var ga = a.get("weapon_anchor");
        var gb = b.get("weapon_anchor");
        var gm = mid.get("weapon_anchor");
        assertEquals(0.0f, ga.position.y - gb.position.y, 0.02f, "左右腳落地一樣低");
        assertTrue(gm.position.y - ga.position.y > 0.3f, "落地下沉");
        assertTrue(Math.abs(ga.position.x - gb.position.x) > 2.0f, "左右腳落地擺到兩側");
        assertTrue(Math.abs(ga.rotationDeg.z - gb.rotationDeg.z) > 9.0f,
            "兩腳落地滾轉相反 " + ga.rotationDeg.z + " / " + gb.rotationDeg.z);
        for (String arm : new String[] { "right_arm", "left_arm" }) {
            float hand = a.get(arm).position.distance(mid.get(arm).position);
            assertTrue(hand > 0.2f, arm + " 手跟著槍擺動");
        }
    }

    @Test
    void glockIsSemiAutomaticOnly() throws IOException {
        var modes = JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject().getAsJsonArray("fire_modes");
        assertEquals(1, modes.size());
        assertEquals("SEMI", modes.get(0).getAsString());
        String input = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunInput.java"));
        assertTrue(input.contains("mode == FireMode.SEMI && nowNs >= nextAllowedShotNs"), "只在按下瞬間擊發");
        String data = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/GunDataHelper.java"));
        assertTrue(data.contains("supportedFireMode(def, stored)"), "舊存檔的全自動要退回半自動");
    }
}
