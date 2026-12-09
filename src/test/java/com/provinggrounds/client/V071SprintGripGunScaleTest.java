package com.provinggrounds.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.core.TacticalThirdPersonPose;
import com.provinggrounds.core.TacticalThirdPersonPose.LimbAngles;
import com.provinggrounds.core.TacticalThirdPersonPose.SprintHold;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V071SprintGripGunScaleTest.java
 * 目的: 衝刺握姿鎖定（第一／第三人稱）與第三人稱槍械比例。只做幾何與資料驗證，畫面要進遊戲看。
 */
class V071SprintGripGunScaleTest {

    private static final String MODELS = "src/main/resources/assets/provinggrounds/models/item/";
    private static final List<String> GUN_MODELS = List.of("glock_17", "glock_17_slide_back",
        "pg_mounted_angled_grip", "pg_mounted_compensator", "pg_mounted_extended_mag", "pg_mounted_laser_sight",
        "pg_mounted_red_dot", "pg_mounted_suppressor", "pg_mounted_vertical_grip");
    private static final float STEP = (float) (Math.PI * 2.0 / 0.6662);

    private static org.joml.Matrix4f boneMatrix(BedrockKeyframeAnimator.BonePose p) {
        return new org.joml.Matrix4f().translate(p.position)
            .rotateZ((float) Math.toRadians(p.rotationDeg.z))
            .rotateY((float) Math.toRadians(p.rotationDeg.y))
            .rotateX((float) Math.toRadians(p.rotationDeg.x));
    }

    /** 手臂在槍身座標系裡的位置＝握姿；衝刺全程要等於待機。 */
    private static Vector3f armInGunSpace(java.util.Map<String, BedrockKeyframeAnimator.BonePose> poses,
                                          String arm, Vector3f local) {
        return new org.joml.Matrix4f(boneMatrix(poses.get("weapon_anchor"))).invert()
            .mul(boneMatrix(poses.get(arm))).transformPosition(new Vector3f(local));
    }

    @Test
    void firstPersonSprintTucksTheRigidGripIntoHighReadyWithPendulumSway() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var idle = anim.evaluateClip("idle", 0.0f);
        float length = anim.getClip("sprint").animationLength();
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i <= 60; i++) {
            var now = anim.evaluateClip("sprint", length * i / 60.0f);
            var gun = now.get("weapon_anchor");
            // 握姿鎖死：雙手相對槍身的位置與手臂方向和待機完全相同
            for (String arm : List.of("right_arm", "left_arm")) {
                for (Vector3f local : List.of(new Vector3f(), new Vector3f(0f, 0f, 4f), new Vector3f(0f, -3f, 0f))) {
                    assertEquals(0.0f, armInGunSpace(now, arm, local).distance(armInGunSpace(idle, arm, local)), 0.12f,
                        arm + " 握姿不變形 t=" + i);
                }
            }
            // High-Ready：槍口上仰、朝左、槍頂內傾；整把槍內收到胸前並拉近
            var rest = idle.get("weapon_anchor");
            assertTrue(gun.rotationDeg.x > rest.rotationDeg.x + 18f, "槍口上仰 " + gun.rotationDeg);
            assertTrue(gun.rotationDeg.y > rest.rotationDeg.y + 15f, "槍口朝左 " + gun.rotationDeg);
            assertTrue(gun.rotationDeg.z > rest.rotationDeg.z + 6f, "槍頂內傾（滾轉擺幅 ±5.5° 後仍內傾） " + gun.rotationDeg);
            assertTrue(gun.position.x < rest.position.x + 0.2f, "擺到最右也不超出腰射位置（不往外甩出畫面）");
            assertTrue(gun.position.z > rest.position.z + 0.4f, "拉近身體");
            minX = Math.min(minX, gun.position.x); maxX = Math.max(maxX, gun.position.x);
            minY = Math.min(minY, gun.position.y); maxY = Math.max(maxY, gun.position.y);
            minZ = Math.min(minZ, gun.position.z); maxZ = Math.max(maxZ, gun.position.z);
        }
        assertTrue((maxX + minX) * 0.5f < idle.get("weapon_anchor").position.x - 0.8f, "擺動中心往胸前中線內收");
        assertTrue(maxX - minX > 2.2f && maxX - minX < 2.8f, "左右擺錘（加大） " + (maxX - minX));
        assertTrue(maxY - minY > 0.3f && maxY - minY < 0.8f, "隨步伐上下起伏 " + (maxY - minY));
        assertTrue(maxZ - minZ > 0.3f && maxZ - minZ < 1.0f, "微幅前後推進 " + (maxZ - minZ));
    }

    /** 手臂局部點 → 模型空間（像素），含衝刺的肩膀位移。 */
    private static Vector3f point(boolean rightArm, float x, float y, float z, Vector3f shift,
                                  float lx, float ly, float lz) {
        return new Matrix3f().rotationZ(z).rotateY(y).rotateX(x).transform(new Vector3f(lx, ly, lz))
            .add(rightArm ? -5.0f : 5.0f, 2.0f, 0.0f).add(shift);
    }

    private static Vector3f grip(SprintHold run, boolean right, float ly, float lz) {
        LimbAngles a = run.angles();
        return point(right, a.mainArmXRot(), a.mainArmYRot(), a.mainArmZRot(), run.mainShoulder(),
            right ? -1.0f : 1.0f, ly, lz);
    }

    private static Vector3f support(SprintHold run, boolean right) {
        LimbAngles a = run.angles();
        return point(!right, a.offArmXRot(), a.offArmYRot(), a.offArmZRot(), run.offShoulder(),
            right ? 1.0f : -1.0f, 9.0f, 0.0f);
    }

    @Test
    void thirdPersonSprintKeepsTheSupportHandOnTheGripThroughTheWholeStride() {
        for (boolean right : new boolean[] { true, false }) {
            for (float pitch : new float[] { -1.2f, 0.0f, 1.2f }) {
                float reference = -1.0f;
                for (int i = 0; i <= 40; i++) {
                    SprintHold run = TacticalThirdPersonPose.solveSprintHold(right, pitch, 0.0f, STEP * i / 40.0f, 1.0f);
                    float gap = support(run, right).distance(grip(run, right, 8.9f, -1.4f));
                    if (reference < 0) reference = gap;
                    assertTrue(gap < 3.0f, "副手脫離握把 " + gap);
                    assertEquals(reference, gap, 0.01f, "雙手相對位置不隨步伐改變");
                }
            }
        }
    }

    @Test
    void thirdPersonSprintSwingsSideToSideInFrontOfTheChest() {
        SprintHold leftFoot = TacticalThirdPersonPose.solveSprintHold(true, 0.0f, 0.0f, 0.0f, 1.0f);
        SprintHold middle = TacticalThirdPersonPose.solveSprintHold(true, 0.0f, 0.0f, STEP / 4.0f, 1.0f);
        SprintHold rightFoot = TacticalThirdPersonPose.solveSprintHold(true, 0.0f, 0.0f, STEP / 2.0f, 1.0f);
        Vector3f a = grip(leftFoot, true, 8.9f, -1.4f);
        Vector3f m = grip(middle, true, 8.9f, -1.4f);
        Vector3f b = grip(rightFoot, true, 8.9f, -1.4f);
        // 模型空間：-X 是角色右側、-Y 向上、-Z 向前
        assertTrue(b.x - a.x > 2.5f, "左右擺幅 " + (b.x - a.x));
        assertTrue(m.y - a.y > 0.4f && m.y - b.y > 0.4f, "兩端高、中線低");
        for (Vector3f p : List.of(a, m, b)) {
            assertTrue(p.z < -4.0f && p.y > 1.0f && p.y < 9.0f, "槍在胸前 " + p);
        }
    }

    @Test
    void thirdPersonSprintGunNeverSinksIntoHeadOrTorso() {
        for (float pitch : new float[] { -1.5f, 0.0f, 1.5f }) {
            for (int i = 0; i <= 40; i++) {
                SprintHold run = TacticalThirdPersonPose.solveSprintHold(true, pitch, 0.0f, STEP * i / 40.0f, 1.0f);
                for (float ly = 8.4f; ly <= 13.5f; ly += 0.5f) {
                    Vector3f p = grip(run, true, ly, -3.4f);
                    assertFalse(Math.abs(p.x) < 4 && p.y > 0 && p.y < 12 && Math.abs(p.z) < 2, "插進身體 " + p);
                    Vector3f head = new Matrix3f().rotationX(-pitch).transform(new Vector3f(p));
                    assertFalse(Math.abs(head.x) < 4 && head.y > -8 && head.y < 0 && Math.abs(head.z) < 4, "插進頭 " + p);
                }
            }
        }
    }

    private static JsonObject model(String name) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of(MODELS + name + ".json"))).getAsJsonObject();
    }

    private static float[] floats(JsonObject o, String key) {
        var a = o.getAsJsonArray(key);
        return new float[] { a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat() };
    }

    /**
     * 模型座標 → 手臂局部座標：ItemInHandLayer 的掛點（X -90°、Y 180°、(±1,2,-10) 像素）加上顯示位移與縮放。
     */
    private static Vector3f inArm(float[] t, float s, float vx, float vy, float vz) {
        return new Vector3f(-(1 + t[0] + s * (vx - 8)), 10 - t[2] - s * (vz - 8), -(2 + t[1] + s * (vy - 8)));
    }

    @Test
    void thirdPersonGunIsHandSizedAndStillSeatedInTheFist() throws IOException {
        for (String name : GUN_MODELS) {
            for (String hand : List.of("thirdperson_righthand", "thirdperson_lefthand")) {
                JsonObject d = model(name).getAsJsonObject("display").getAsJsonObject(hand);
                assertArrayEquals(new float[] { 0.44f, 0.44f, 0.44f }, floats(d, "scale"), 1e-6f, name + " " + hand);
                assertArrayEquals(new float[] { 0.0f, 0.7f, -0.6f }, floats(d, "translation"), 1e-6f, name + " " + hand);
            }
        }
        JsonObject gun = model("glock_17");
        JsonObject d = gun.getAsJsonObject("display").getAsJsonObject("thirdperson_righthand");
        float[] t = floats(d, "translation");
        float s = floats(d, "scale")[0];
        float minZ = 99, maxZ = -99;
        for (var element : gun.getAsJsonArray("elements")) {
            minZ = Math.min(minZ, floats(element.getAsJsonObject(), "from")[2]);
            maxZ = Math.max(maxZ, floats(element.getAsJsonObject(), "to")[2]);
        }
        float length = s * (maxZ - minZ);
        assertTrue(length > 4.0f && length < 6.0f, "手臂 12 像素，槍長應不到一半: " + length);
        // 握把中段（模型 8,5,11.8）要落在拳頭方塊內（右臂局部 x -3..1、y 6..10、z -2..2）
        Vector3f grip = inArm(t, s, 8.0f, 5.0f, 11.8f);
        assertTrue(grip.x > -3 && grip.x < 1 && grip.y > 6 && grip.y < 10 && grip.z > -2 && grip.z < 2, "握把懸空 " + grip);
        // 滑套底緣（y=8.65）露在拳頭上方，不穿進手臂
        assertTrue(inArm(t, s, 8.0f, 8.65f, 8.0f).z < -2.5f, "滑套穿模");
    }
}
