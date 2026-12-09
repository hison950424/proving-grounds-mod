package com.provinggrounds.client;

import com.provinggrounds.core.Hitbox;
import com.provinggrounds.core.TacticalThirdPersonPose;
import com.provinggrounds.core.TacticalThirdPersonPose.LimbAngles;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseKind;
import com.provinggrounds.core.ThirdPersonFire;
import com.provinggrounds.core.WallClimb;
import net.minecraft.world.item.ItemUseAnimation;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V069ThirdPersonRenderTest.java
 * 目的: 第三人稱持槍／開火／身法姿勢的幾何驗證。用和 ModelPart 相同的旋轉順序（Z→Y→X）推出手與槍在模型空間的位置
 *   （單位：像素；-Y 向上、-Z 向前）。沒有開遊戲畫面，驗不到 mixin 是否注入；畫面要用開發版客戶端另外看。
 */
class V069ThirdPersonRenderTest {

    // 手臂局部座標（右手持槍）：ItemInHandLayer 的掛點加上 glock_17 的 thirdperson 顯示位移推得
    private static final float GRIP_Y = 8.9f, GRIP_Z = -1.4f;
    private static final float SLIDE_Z = -3.4f, REAR_Y = 8.4f, MUZZLE_Y = 13.5f;
    private static final float[] PITCHES = { -1.5f, -1.2f, -0.8f, -0.4f, 0.0f, 0.4f, 0.8f, 1.2f, 1.5f };

    private static LimbAngles hold(boolean right, float pitch, float aim, boolean crouch, float raise, float recoil) {
        return TacticalThirdPersonPose.solveGunHold(aim >= 0.35f ? PoseKind.ADS : PoseKind.IDLE_HOLD,
            right, pitch, 0.0f, 0.0f, 0.0f, aim, crouch, raise, recoil);
    }

    private static Vector3f armPoint(boolean rightArm, boolean crouch, float x, float y, float z,
                                     float lx, float ly, float lz) {
        return new Matrix3f().rotationZ(z).rotateY(y).rotateX(x).transform(new Vector3f(lx, ly, lz))
            .add(rightArm ? -5.0f : 5.0f, crouch ? 5.2f : 2.0f, 0.0f);
    }

    private static Vector3f mainPoint(LimbAngles a, boolean right, boolean crouch, float ly, float lz) {
        return armPoint(right, crouch, a.mainArmXRot(), a.mainArmYRot(), a.mainArmZRot(), right ? -1.0f : 1.0f, ly, lz);
    }

    /** 副手中心，含持槍時的肩膀前探（俯仰值與求解時相同）。 */
    private static Vector3f offHand(LimbAngles a, boolean right, boolean crouch, float rigPitch) {
        return armPoint(!right, crouch, a.offArmXRot(), a.offArmYRot(), a.offArmZRot(), right ? 1.0f : -1.0f, 9.0f, 0.0f)
            .add(TacticalThirdPersonPose.offShoulderReach(right, rigPitch));
    }

    private static float rigPitch(float pitch, float aim, boolean crouch, float raise, float recoil) {
        return TacticalThirdPersonPose.gunRigPitch(pitch, 0.0f, 0.0f,
            aim >= 0.35f ? Math.max(0.85f, aim) : aim, crouch, raise, recoil);
    }

    private static Vector3f barrel(LimbAngles a) {
        return new Matrix3f().rotationZ(a.mainArmZRot()).rotateY(a.mainArmYRot()).rotateX(a.mainArmXRot())
            .transform(new Vector3f(0.0f, 1.0f, 0.0f));
    }

    private static Vector3f look(float pitch) {
        return new Vector3f(0.0f, (float) Math.sin(pitch), (float) -Math.cos(pitch));
    }

    private static double degreesOff(Vector3f a, Vector3f b) {
        return Math.toDegrees(a.angle(b));
    }

    @Test
    void supportHandStaysOnTheGripAtEveryViewAngle() {
        for (boolean right : new boolean[] { true, false })
            for (boolean crouch : new boolean[] { false, true })
                for (float aim : new float[] { 0.0f, 0.5f, 1.0f })
                    for (float raise : new float[] { 0.0f, 1.0f })
                        for (float pitch : PITCHES) {
                            LimbAngles a = hold(right, pitch, aim, crouch, raise, 0.0f);
                            float gap = offHand(a, right, crouch, rigPitch(pitch, aim, crouch, raise, 0.0f))
                                .distance(mainPoint(a, right, crouch, GRIP_Y, GRIP_Z));
                            // 手臂方塊寬 4 像素：中心距 3 像素內兩手明顯相疊
                            assertTrue(gap < 3.0f, "副手離開握把 gap=" + gap + " right=" + right + " crouch=" + crouch
                                + " aim=" + aim + " raise=" + raise + " pitch=" + pitch);
                        }
    }

    @Test
    void muzzleFollowsTheViewWhenAimingOrFiring() {
        for (float pitch : new float[] { -1.1f, -0.6f, 0.0f, 0.6f, 1.1f }) {
            double ads = degreesOff(barrel(hold(true, pitch, 1.0f, false, 0.0f, 0.0f)), look(pitch));
            double hipFire = degreesOff(barrel(hold(true, pitch, 0.0f, false, 1.0f, 0.0f)), look(pitch));
            assertTrue(ads < 15.0, "開鏡槍口偏離視線 " + ads + "° pitch=" + pitch);
            assertTrue(hipFire < 17.0, "腰射開火槍口偏離視線 " + hipFire + "° pitch=" + pitch);
        }
        // 左右手鏡像
        Vector3f r = barrel(hold(true, 0.3f, 1.0f, false, 0.0f, 0.0f));
        Vector3f l = barrel(hold(false, 0.3f, 1.0f, false, 0.0f, 0.0f));
        assertEquals(r.x, -l.x, 1e-4f);
        assertEquals(r.y, l.y, 1e-4f);
        assertEquals(r.z, l.z, 1e-4f);
    }

    @Test
    void gunNeverSinksIntoHeadOrTorso() {
        for (boolean crouch : new boolean[] { false, true })
            for (float aim : new float[] { 0.0f, 1.0f })
                for (float raise : new float[] { 0.0f, 1.0f })
                    for (float recoil : new float[] { 0.0f, ThirdPersonFire.MAX_RECOIL })
                        for (float pitch : PITCHES) {
                            LimbAngles a = hold(true, pitch, aim, crouch, raise, recoil);
                            for (float ly = REAR_Y; ly <= MUZZLE_Y; ly += 0.8f) {
                                Vector3f p = mainPoint(a, true, crouch, ly, SLIDE_Z);
                                // 轉回頭部自己的座標（樞軸在脖子）
                                Vector3f head = new Vector3f(p).sub(0.0f, crouch ? 4.2f : 0.0f, 0.0f);
                                new Matrix3f().rotationX(-pitch).transform(head);
                                boolean inHead = Math.abs(head.x) < 4 && head.y > -8 && head.y < 0 && Math.abs(head.z) < 4;
                                assertFalse(inHead, "槍插進頭 pitch=" + pitch + " aim=" + aim + " crouch=" + crouch + " at " + p);
                                if (!crouch) {
                                    boolean inBody = Math.abs(p.x) < 4 && p.y > 0 && p.y < 12 && Math.abs(p.z) < 2;
                                    assertFalse(inBody, "槍插進身體 pitch=" + pitch + " at " + p);
                                }
                            }
                        }
    }

    @Test
    void crouchHoldDiffersFromStandAtTheHip() {
        LimbAngles stand = hold(true, 0.0f, 0.0f, false, 0.0f, 0.0f);
        LimbAngles crouch = hold(true, 0.0f, 0.0f, true, 0.0f, 0.0f);
        assertTrue(crouch.mainArmXRot() < stand.mainArmXRot() - 0.08f, "蹲姿槍端得比站姿平");
        assertEquals(hold(true, 0.0f, 1.0f, false, 0.0f, 0.0f).mainArmXRot(),
            hold(true, 0.0f, 1.0f, true, 0.0f, 0.0f).mainArmXRot(), 1e-4f, "開鏡時站蹲手臂相同（肩位由原版下移）");
    }

    @Test
    void recoilLiftsTheMuzzleAndKeepsBothHandsTogether() {
        for (boolean crouch : new boolean[] { false, true }) {
            LimbAngles calm = hold(true, 0.0f, 1.0f, crouch, 1.0f, 0.0f);
            LimbAngles kick = hold(true, 0.0f, 1.0f, crouch, 1.0f, 1.0f);
            assertTrue(barrel(kick).y < barrel(calm).y - 0.08f, "後座槍口上抬（-Y 向上）");
            float gap = offHand(kick, true, crouch, rigPitch(0.0f, 1.0f, crouch, 1.0f, 1.0f))
                .distance(mainPoint(kick, true, crouch, GRIP_Y, GRIP_Z));
            assertTrue(gap < 3.0f, "後座中副手不脫離 gap=" + gap);
        }
    }

    @Test
    void fireCurveKicksSettlesAndStacksWithoutRunningAway() {
        ThirdPersonFire.Shot one = ThirdPersonFire.next(null, 1000L);
        assertEquals(0.0f, ThirdPersonFire.recoil(one, 1000L), 1e-4f);
        assertEquals(1.0f, ThirdPersonFire.recoil(one, 1030L), 0.02f);
        assertTrue(ThirdPersonFire.recoil(one, 1100L) < 0.6f);
        assertEquals(0.0f, ThirdPersonFire.recoil(one, 1500L), 0.01f);
        assertEquals(1.0f, ThirdPersonFire.raise(one, 1200L), 1e-4f);
        assertEquals(0.0f, ThirdPersonFire.raise(one, 1800L), 1e-4f);
        assertEquals(0.0f, ThirdPersonFire.recoil(null, 1000L), 0.0f);
        assertEquals(0.0f, ThirdPersonFire.raise(null, 1000L), 0.0f);

        ThirdPersonFire.Shot burst = one;
        for (long t = 1060L; t < 2000L; t += 60L) {
            float before = ThirdPersonFire.recoil(burst, t);
            float raised = ThirdPersonFire.raise(burst, t);
            burst = ThirdPersonFire.next(burst, t);
            assertEquals(before, ThirdPersonFire.recoil(burst, t), 1e-4f, "下一發當下不跳回零");
            assertEquals(raised, ThirdPersonFire.raise(burst, t), 1e-4f, "連射中槍保持舉著");
            assertTrue(ThirdPersonFire.recoil(burst, t + 30L) <= ThirdPersonFire.MAX_RECOIL);
        }
    }

    @Test
    void reloadBlendsInAndOutWithoutSnapping() {
        LimbAngles base = hold(true, 0.2f, 0.0f, false, 0.0f, 0.0f);
        for (float edge : new float[] { 0.0f, 1.0f }) {
            LimbAngles a = TacticalThirdPersonPose.applyReload(base, true, edge);
            assertEquals(base.mainArmYRot(), a.mainArmYRot(), 1e-4f);
            assertEquals(base.offArmXRot(), a.offArmXRot(), 1e-4f);
        }
        LimbAngles mid = TacticalThirdPersonPose.applyReload(base, true, 0.4f);
        assertTrue(offHand(mid, true, false, rigPitch(0.2f, 0.0f, false, 0.0f, 0.0f)).distance(mainPoint(mid, true, false, GRIP_Y, GRIP_Z)) > 2.0f, "副手離槍抓彈匣");
    }

    private static Hitbox.LimbPose body(float swim, float climb, int kind, boolean gun, float aim, boolean diving) {
        return Hitbox.computeLimbPose(new Hitbox.PoseInput(false, false, swim, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
            true, gun, aim, false, false, ItemUseAnimation.NONE, ItemUseAnimation.NONE, false, climb, kind, diving, 1.0f));
    }

    @Test
    void proneGunPointsForwardAndRecoilOnlyAddsAVisualLift() {
        Hitbox.LimbPose prone = body(1.0f, 0.0f, WallClimb.KIND_MID, true, 0.0f, false);
        Hitbox.LimbPose kicked = body(1.0f, 0.0f, WallClimb.KIND_MID, true, 0.0f, false);
        TacticalThirdPersonPose.applyProneGunOverlay(kicked, 1.0f, 0.0f);
        assertEquals(prone.rightArm.xRot, kicked.rightArm.xRot, 0.0f);
        assertEquals(prone.rightArm.y - TacticalThirdPersonPose.PRONE_GUN_FORWARD_PX, kicked.rightArm.y, 1e-5f);
        TacticalThirdPersonPose.applyProneGunOverlay(kicked, 0.0f, 1.0f);
        assertEquals(prone.rightArm.xRot - TacticalThirdPersonPose.PRONE_KICK_RAD, kicked.rightArm.xRot, 1e-5f);
        assertEquals(prone.leftArm.xRot - TacticalThirdPersonPose.PRONE_KICK_RAD, kicked.leftArm.xRot, 1e-5f);
        // 趴姿身體座標：手臂局部 +Y 指向 -Y＝沿身體朝前；+Z（背面）＝朝上
        Vector3f dir = new Matrix3f().rotationZ(prone.rightArm.zRot).rotateX(prone.rightArm.xRot)
            .transform(new Vector3f(0, 1, 0));
        Vector3f lifted = new Matrix3f().rotationZ(kicked.rightArm.zRot).rotateX(kicked.rightArm.xRot)
            .transform(new Vector3f(0, 1, 0));
        assertTrue(dir.y < -0.9f, "趴下持槍朝前");
        assertTrue(lifted.z > dir.z, "後座讓槍口離地更高");
    }

    @Test
    void entityLookupIsAttachedByTheRenderStateModifierSoNeoForgeCannotWipeIt() throws Exception {
        // NeoForge 的 createRenderState 在 extractRenderState 之後呼叫 resetRenderData()；
        // 寫在 mixin 的 extractRenderState 裡會被清掉，整套第三人稱姿勢就完全不執行。這裡只能做原始碼層級的把關。
        String compat = Files.readString(Path.of("src/main/java/com/provinggrounds/client/PgClientCompat.java"));
        assertTrue(compat.contains("PgRenderStateKeys.attach(entity, state)"));
        String mixin = Files.readString(Path.of("src/main/java/com/provinggrounds/mixin/LivingRendererMixin.java"));
        assertFalse(mixin.contains("PgRenderStateKeys.attach"));
    }

    @Test
    void everyManeuverHasItsOwnBodyShape() {
        Hitbox.LimbPose stand = body(0.0f, 0.0f, WallClimb.KIND_MID, false, 0.0f, false);
        Hitbox.LimbPose low = body(0.0f, 0.5f, WallClimb.KIND_LOW, false, 0.0f, false);
        Hitbox.LimbPose high = body(0.0f, 0.5f, WallClimb.KIND_HIGH, false, 0.0f, false);
        Hitbox.LimbPose jump = body(0.0f, 0.4f, WallClimb.KIND_WALL_JUMP, false, 0.0f, false);
        Hitbox.LimbPose slide = body(0.0f, 0.35f, WallClimb.KIND_SLIDE, false, 0.0f, false);
        Hitbox.LimbPose dive = body(1.0f, 0.0f, WallClimb.KIND_MID, false, 0.0f, true);
        assertTrue(low.rightLeg.zRot > 0.5f, "低牆跨翻雙腿側掃");
        assertTrue(Math.abs(high.rightArm.xRot - low.rightArm.xRot) > 0.5f, "高牆與低牆手部不同");
        assertTrue(jump.rightLeg.xRot < -0.5f && Math.abs(jump.rightArm.xRot - slide.rightArm.xRot) > 0.5f, "蹬牆跳推牆");
        assertTrue(dive.rightArm.xRot < -2.9f && stand.rightArm.xRot > -0.1f, "飛撲雙臂前伸");
    }
}
