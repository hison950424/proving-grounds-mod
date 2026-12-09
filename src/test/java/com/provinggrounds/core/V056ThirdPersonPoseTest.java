package com.provinggrounds.core;

import net.minecraft.world.item.ItemUseAnimation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V056ThirdPersonPoseTest.java  目的: 貼牆滑行／牆緣窺探／攀爬／戰術飛撲的第三人稱肢體姿勢各自可辨識。 */
class V056ThirdPersonPoseTest {

    private static Hitbox.LimbPose pose(float swim, float climb, int kind, boolean gun, boolean diving) {
        return Hitbox.computeLimbPose(new Hitbox.PoseInput(false, false, swim, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
            true, gun, 0.0f, false, false, ItemUseAnimation.NONE, ItemUseAnimation.NONE, false, climb, kind, diving, 1.0f));
    }

    @Test
    void peekSlideAndClimbPosesAreDistinct() {
        Hitbox.LimbPose stand = pose(0.0f, 0.0f, WallClimb.KIND_MID, false, false);
        Hitbox.LimbPose peek = pose(0.0f, 0.2f, WallClimb.KIND_PEEK, false, false);
        Hitbox.LimbPose slide = pose(0.0f, 0.35f, WallClimb.KIND_SLIDE, false, false);
        Hitbox.LimbPose climb = pose(0.0f, 0.5f, WallClimb.KIND_MID, false, false);
        for (Hitbox.LimbPose p : new Hitbox.LimbPose[] { peek, slide, climb }) {
            assertTrue(Math.abs(p.rightArm.xRot - stand.rightArm.xRot) > 0.8f, "雙手必須伸向牆面");
        }
        assertTrue(slide.rightArm.xRot < peek.rightArm.xRot, "滑行手舉得比窺探高");
        assertTrue(slide.rightLeg.xRot < -0.6f && slide.leftLeg.xRot > 0.0f, "滑行：右膝提起踩牆");
        assertTrue(peek.rightLeg.xRot > -0.4f, "窺探：腿自然下垂");
        assertTrue(climb.rightLeg.xRot < -0.8f, "翻越：提膝上踏");
    }

    @Test
    void tacticalDiveReachesForwardAndTrailsLegsUnlikeAGroundCrawl() {
        Hitbox.LimbPose crawl = pose(1.0f, 0.0f, WallClimb.KIND_MID, false, false);
        Hitbox.LimbPose dive = pose(1.0f, 0.0f, WallClimb.KIND_MID, false, true);
        assertTrue(dive.rightLeg.xRot > crawl.rightLeg.xRot + 0.3f);
        assertTrue(dive.leftLeg.zRot < crawl.leftLeg.zRot);
        assertEquals(-3.05f, dive.rightArm.xRot, 0.01f);
        assertEquals(-3.05f, dive.leftArm.xRot, 0.01f);
        // 持槍飛撲：手臂維持前指持槍，只有腿與頭改變
        Hitbox.LimbPose gunCrawl = pose(1.0f, 0.0f, WallClimb.KIND_MID, true, false);
        Hitbox.LimbPose gunDive = pose(1.0f, 0.0f, WallClimb.KIND_MID, true, true);
        assertEquals(gunCrawl.rightArm.xRot, gunDive.rightArm.xRot, 1e-4f);
        assertTrue(gunDive.rightLeg.xRot > gunCrawl.rightLeg.xRot + 0.3f);
    }
}
