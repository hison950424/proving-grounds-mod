package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V062RaiseLockMuzzleTest.java  目的: 抬槍完成前鎖定開鏡開火；彈道依槍管實際指向。 */
class V062RaiseLockMuzzleTest {

    private static String source(String relative) throws IOException {
        return Files.readString(Path.of("src/main/java/com/provinggrounds/" + relative));
    }

    @Test
    void raiseBlocksAdsAndFireUntilBothTheTimerAndTheClipAreDone() throws IOException {
        assertFalse(WeaponHandling.weaponReady(true, true));
        assertFalse(WeaponHandling.weaponReady(false, true), "計時到了但抬槍還沒播完仍然鎖住");
        assertFalse(WeaponHandling.weaponReady(true, false));
        assertTrue(WeaponHandling.weaponReady(false, false));
        assertTrue(WeaponHandling.raiseLockTicks(1.0f) / 20.0f >= WeaponHandling.RAISE_CLIP_SEC);
        assertTrue(source("ui/ClientGunHudAndAds.java").contains("isWeaponNotReady"), "開鏡");
        assertTrue(source("ui/ClientGunInput.java").contains("isWeaponNotReady"), "開火");
    }

    private static final float YAW = 0.0f, PITCH = 0.0f;

    @Test
    void barrelPointingStraightAheadFliesParallelToTheViewFromTheMuzzleOffset() {
        MuzzleLine line = MuzzleLine.fromCameraSpace(new Vector3f(0.2f, -0.2f, -1.3f), new Vector3f(0, 0, -1), YAW, PITCH);
        assertEquals(1.0, line.dir().z, 1.0e-6);
        assertEquals(-0.2, line.offset().x, 1.0e-6, "面向 +Z 時右手邊是 -X");
        assertEquals(-0.2, line.offset().y, 1.0e-6);
        assertEquals(0.0, line.offset().z, 1.0e-6, "起點退回眼睛平面");
    }

    @Test
    void midTransitionBarrelAngleCarriesIntoTheBullet() {
        // 槍管上揚 20 度、偏左 10 度：子彈就照這個方向飛，不回到畫面中心
        Vector3f camDir = new Matrix4f().rotateY((float) Math.toRadians(10)).rotateX((float) Math.toRadians(20))
            .transformDirection(new Vector3f(0, 0, -1));
        MuzzleLine line = MuzzleLine.fromCameraSpace(new Vector3f(0.1f, -0.1f, -1.2f), camDir, YAW, PITCH);
        assertTrue(line.dir().y > 0.3);
        assertTrue(line.dir().x > 0.1, "面向 +Z 時左邊是 +X");
        assertTrue(line.sanitized(YAW, PITCH).dir().distanceTo(line.dir()) < 1.0e-6);
    }

    @Test
    void sprintHighReadyBarrelPointsUpLeftWithinServerLimit() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var rot = anim.evaluateClip("sprint", 0.0f).get("weapon_anchor").rotationDeg;
        Vector3f camDir = new Matrix4f().rotateZ((float) Math.toRadians(rot.z)).rotateY((float) Math.toRadians(rot.y))
            .rotateX((float) Math.toRadians(rot.x)).transformDirection(new Vector3f(0, 0, -1));
        MuzzleLine line = MuzzleLine.fromCameraSpace(new Vector3f(0.2f, -0.3f, -1.0f), camDir, YAW, PITCH);
        assertTrue(line.dir().y > 0.25, "High-Ready 槍口上仰 " + line.dir());
        assertTrue(line.dir().x > 0.2, "槍口偏左（面向 +Z 時左邊是 +X）" + line.dir());
        assertTrue(line.sanitized(YAW, PITCH).dir().distanceTo(line.dir()) < 1.0e-6, "在伺服器容許角度內");
    }

    @Test
    void fullyAimedBarrelCoincidesWithTheCrosshair() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var aimed = ProceduralBlendLayer.apply(anim.evaluateClip("idle", 0.0f),
            ProceduralBlendLayer.Params.forGlock17(1.0f, 1.0f, 0.0f, false)).get("weapon_anchor");
        assertEquals(0.0f, aimed.rotationDeg.length(), 1.0e-3f);
        assertEquals(0.0f, aimed.position.x, 1.0e-3f);
    }

    @Test
    void serverRejectsImpossibleMuzzleReports() {
        Vec3 view = Vec3.directionFromRotation(PITCH, YAW);
        assertEquals(view, new MuzzleLine(Vec3.ZERO, new Vec3(0, 0, -1)).sanitized(YAW, PITCH).dir(), "朝背後");
        assertEquals(Vec3.ZERO, new MuzzleLine(new Vec3(5, 0, 0), view).sanitized(YAW, PITCH).offset(), "起點太遠");
        assertEquals(view, new MuzzleLine(Vec3.ZERO, new Vec3(Double.NaN, 0, 0)).sanitized(YAW, PITCH).dir());
    }

    @Test
    void firePathNoLongerSnapsToTheLookDirection() throws IOException {
        String fire = source("gun/PgWeaponFireService.java");
        assertTrue(fire.contains("muzzle.sanitized(aimYaw, aimPitch)"));
        assertFalse(fire.contains("Vec3 aimDir = Vec3.directionFromRotation(aimPitch, aimYaw);"));
        assertTrue(source("ui/ClientGunInput.java").contains("currentMuzzleLine"));
    }
}
