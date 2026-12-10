package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockGeoRenderer;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.FirstPersonArmIk;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 第一人稱雙節手臂（手掌＋小臂＋手肘＋大臂）＋雙骨骼 IK：
 *   - geo：雙手都有大臂骨骼、root 有肩窩錨點；Classic 4px／Slim 3px 寬度與皮膚 UV，手掌／小臂／大臂皮膚列連續、關節重疊蓋住彎折縫；
 *   - 肩膀錨定：所有軌道每一幀大臂肩膀端都接在肩窩錨點上，錨點在畫面右下／左下外側；
 *   - 小臂貼握把：腰射靜止與換彈側翻（>30°）時小臂與握姿軸平行（偏差 <1°）；
 *   - 手肘折角：靜止時手肘是整條手臂最低點、換彈側翻時手肘在「手腕－肩膀」連線下方，大臂不跟著槍身側翻翹起。
 */
class V103TwoBoneArmIkTest {

    private static final float TAN_HALF_VFOV = (float) Math.tan(Math.toRadians(35.0));
    private static final List<String> WEAPONS = List.of("glock_17", "m416");

    private static BedrockGeoModel geo(String file) {
        BedrockGeoModel g = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + file);
        assertNotNull(g, file);
        return g;
    }

    @Test
    void geoHasTwoSegmentArmsWithContinuousClassicAndSlimSkinUv() {
        for (String file : List.of("fp_rig.geo.json", "glock_17.geo.json", "m416.geo.json")) {
            BedrockGeoModel g = geo(file);
            assertTrue(g.hasStandardHierarchy(), file);
            for (String side : List.of("right", "left")) {
                String at = file + " " + side;
                BedrockGeoModel.Bone upper = g.getBone(side + "_upper_arm");
                assertNotNull(upper, at + " 缺大臂骨骼");
                assertEquals(side + "_arm", upper.parent(), at);
                assertNotNull(g.getBone("root").locators().get(side + "_shoulder"), at + " 缺肩窩錨點");

                for (boolean slim : new boolean[]{false, true}) {
                    var hand = BedrockGeoModel.adaptArmCubeForSkin(g.getBone(side + "_hand").cubes().get(0), slim);
                    var fore = BedrockGeoModel.adaptArmCubeForSkin(g.getBone(side + "_forearm").cubes().get(0), slim);
                    var up = BedrockGeoModel.adaptArmCubeForSkin(upper.cubes().get(0), slim);
                    String s = at + (slim ? " Slim" : " Classic");
                    int px = slim ? 3 : 4;
                    for (var c : List.of(hand, fore, up)) {
                        assertEquals(px, c.boxW(), s + " 皮膚寬度");
                        assertEquals(px * FirstPersonArmIk.CROSS_SECTION_SCALE, c.size().x, 1e-4f, s + " 截面寬");
                        assertEquals(4 * FirstPersonArmIk.CROSS_SECTION_SCALE, c.size().y, 1e-4f, s + " 截面高");
                        assertEquals(side.equals("left") ? 32 : 40, c.texU(), s);
                        assertEquals(side.equals("left") ? 48 : 16, c.texV(), s);
                        assertEquals(side.equals("left") ? 48 : 40, c.sleeveU(), s);
                        assertEquals(side.equals("left") ? 48 : 32, c.sleeveV(), s);
                    }
                    // 長度與 IK 常數一致：手掌 -2..手腕、小臂手腕..手肘（兩端各重疊）、大臂手肘..肩膀
                    float w = FirstPersonArmIk.WRIST_Z, lf = FirstPersonArmIk.FOREARM_LEN, lu = FirstPersonArmIk.UPPER_ARM_LEN;
                    float o = w - fore.origin().z;
                    assertEquals(-2f, hand.origin().z, 1e-4f, s);
                    assertEquals(w, hand.origin().z + hand.size().z, 1e-4f, s);
                    assertEquals(w + lf + o, fore.origin().z + fore.size().z, 1e-3f, s + " 小臂長度");
                    assertEquals(-o, up.origin().z, 1e-3f, s + " 大臂在手肘處的重疊");
                    assertEquals(lu, up.origin().z + up.size().z, 1e-3f, s + " 大臂長度");
                    // 關節重疊至少截面半高：手肘折到 90° 外側也不露縫
                    assertTrue(o >= up.size().y * 0.5f - 1e-3f, s + " 關節重疊太短 " + o);
                    // 皮膚列連續：拳 12 → 手腕 8 → 手肘 4 → 肩 0
                    assertEquals(12f, hand.rowAtZ0(), 1e-4f, s);
                    assertEquals(8f, hand.rowAtZ1(), 1e-4f, s);
                    assertEquals(8f, rowAt(fore, w), 1e-3f, s + " 手腕接縫皮膚列不連續");
                    assertEquals(4f, rowAt(fore, w + lf), 1e-3f, s + " 手肘接縫（小臂端）");
                    assertEquals(4f, rowAt(up, 0f), 1e-3f, s + " 手肘接縫（大臂端）");
                    assertEquals(0f, up.rowAtZ1(), 1e-4f, s);
                    assertTrue(hand.capFist() && !hand.capShoulder(), s + " 拳頭端要有底蓋");
                    assertTrue(up.capShoulder() && !up.capFist(), s + " 肩膀端要有頂蓋");
                    assertTrue(!fore.capFist() && !fore.capShoulder(), s + " 小臂兩端在關節內");
                    for (var c : List.of(hand, fore, up)) {
                        assertTrue(c.rowAtZ0() >= c.rowAtZ1(), s + " 皮膚列方向（z1 端靠肩）");
                    }
                    // 重疊段不 Z-fighting：手掌與大臂比小臂略粗
                    assertTrue(hand.baseInflate() > fore.baseInflate() && up.baseInflate() > fore.baseInflate(), s);
                }
            }
        }
    }

    private static float rowAt(BedrockGeoModel.AdaptedArmCube c, float z) {
        float z0 = c.origin().z, z1 = z0 + c.size().z;
        return c.rowAtZ0() + (c.rowAtZ1() - c.rowAtZ0()) * (z - z0) / (z1 - z0);
    }

    @Test
    void shoulderStaysAnchoredOffScreenInEveryClip() {
        for (String weapon : WEAPONS) {
            BedrockGeoModel g = geo(weapon + ".geo.json");
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            for (String arm : List.of("right_arm", "left_arm")) {
                Vector3f anchor = g.getBone("root").locators().get(BedrockGeoRenderer.shoulderLocator(arm));
                float side = arm.startsWith("right") ? 1f : -1f;
                assertTrue(anchor.x * side > 3f, weapon + " " + arm + " 肩窩要在畫面外側 x=" + anchor.x);
                assertTrue(anchor.z > -0.5f || anchor.y / -anchor.z < -TAN_HALF_VFOV,
                    weapon + " " + arm + " 肩窩錨點在畫面內 " + anchor);
                for (String clip : anim.clipNames()) {
                    float len = Math.max(1e-3f, anim.getClip(clip).animationLength());
                    for (int i = 0; i <= 60; i++) {
                        float t = len * i / 60f;
                        var poses = anim.evaluateClip(clip, t);
                        var seg = BedrockGeoRenderer.armIkSolve(g, arm, poses);
                        assertNotNull(seg, weapon + " " + arm);
                        Matrix4f armPx = BedrockGeoRenderer.armRootMatrixPx(g.getBone(arm), poses.get(arm));
                        // 大臂方塊的肩膀端（手肘局部 z=UPPER_ARM_LEN）落在肩窩錨點
                        Vector3f sh = new Matrix4f(armPx).mul(seg.upperArm())
                            .transformPosition(new Vector3f(0f, 0f, FirstPersonArmIk.UPPER_ARM_LEN));
                        assertTrue(sh.distance(anchor) < 2e-3f,
                            weapon + " " + arm + " " + clip + "@" + t + " 肩膀脫離錨點 " + sh.distance(anchor));
                        // 小臂手肘端＝大臂手肘端（關節不分離）
                        Vector3f e1 = new Matrix4f(armPx).mul(seg.forearm()).transformPosition(
                            new Vector3f(0f, 0f, FirstPersonArmIk.WRIST_Z + FirstPersonArmIk.FOREARM_LEN));
                        Vector3f e2 = new Matrix4f(armPx).mul(seg.upperArm()).transformPosition(new Vector3f());
                        assertTrue(e1.distance(e2) < 2e-3f, weapon + " " + arm + " " + clip + " 手肘關節分離");
                        // 手腕不動：小臂繞手腕關節轉
                        Vector3f w0 = armPx.transformPosition(new Vector3f(0f, 0f, FirstPersonArmIk.WRIST_Z));
                        Vector3f w1 = new Matrix4f(armPx).mul(seg.forearm())
                            .transformPosition(new Vector3f(0f, 0f, FirstPersonArmIk.WRIST_Z));
                        assertTrue(w0.distance(w1) < 1e-3f, weapon + " " + arm + " " + clip + " 手腕脫開");
                    }
                }
            }
        }
    }

    @Test
    void forearmHugsTheGripAndElbowBendsNaturallyDuringReloadTilt() {
        for (String weapon : WEAPONS) {
            BedrockGeoModel g = geo(weapon + ".geo.json");
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            var idle = anim.evaluateClip("idle", 0f);
            for (String arm : List.of("right_arm", "left_arm")) {
                var rest = BedrockGeoRenderer.armIkSolve(g, arm, idle).solution();
                // 腰射靜止：IK 不改原握姿（小臂沿握姿軸），手肘自然彎、是最低點
                assertTrue(rest.forearmDeviationDeg() < 0.05f, weapon + " " + arm + " 靜止小臂被 IK 改掉");
                assertTrue(rest.elbowBendDeg() > 15f && rest.elbowBendDeg() < 70f,
                    weapon + " " + arm + " 靜止手肘折角 " + rest.elbowBendDeg());
                assertTrue(rest.elbow().y < rest.wrist().y && rest.elbow().y < rest.shoulder().y,
                    weapon + " " + arm + " 手肘不是最低點");
                assertTrue(belowWristShoulderLine(rest) < -0.5f, weapon + " " + arm + " 靜止手肘沒有往下折");
                assertEquals(FirstPersonArmIk.UPPER_ARM_LEN * FirstPersonArmIk.SHOULDER_REACH, rest.upperLen(), 1e-2f,
                    weapon + " " + arm + " 靜止大臂長（肩窩外移後的等比拉長）");
            }
            Vector3f restRot = idle.get("weapon_anchor").rotationDeg;
            int tilted = 0;
            float maxBendChange = 0f;
            float restBend = BedrockGeoRenderer.armIkSolve(g, "right_arm", idle).solution().elbowBendDeg();
            for (String clip : List.of("reload_tactical", "reload_empty")) {
                float len = anim.getClip(clip).animationLength();
                for (int i = 0; i <= 240; i++) {
                    float t = len * i / 240f;
                    var poses = anim.evaluateClip(clip, t);
                    String at = weapon + " " + clip + "@" + t;
                    var sol = BedrockGeoRenderer.armIkSolve(g, "right_arm", poses).solution();
                    assertTrue(sol.elbowBendDeg() < 150f, at + " 手肘反折 " + sol.elbowBendDeg());
                    // 大臂明顯伸縮時（姿勢超出真人可及距離）手肘一定在畫面下緣外，玩家看不到大臂長度變化
                    if (Math.abs(sol.upperLen() / (FirstPersonArmIk.UPPER_ARM_LEN * FirstPersonArmIk.SHOULDER_REACH) - 1f) > 0.25f) {
                        Vector3f e = sol.elbow();
                        assertTrue(e.z > -0.5f || e.y / -e.z < -TAN_HALF_VFOV, at + " 大臂伸縮時手肘在畫面內 " + e);
                    }
                    if (Math.abs(poses.get("weapon_anchor").rotationDeg.z - restRot.z) > 30f) {
                        tilted++;
                        // 側翻中：小臂仍貼握把、與握姿軸（＝槍身方向）平行；大臂不跟著槍身翹起，手肘自己折
                        assertTrue(sol.forearmDeviationDeg() < 1.0f, at + " 小臂離開握把方向 " + sol.forearmDeviationDeg() + "°");
                        assertTrue(sol.elbowBendDeg() > 10f, at + " 手臂打直跟著槍翹起 " + sol.elbowBendDeg());
                        assertTrue(belowWristShoulderLine(sol) < -0.1f, at + " 手肘沒有往下折 " + belowWristShoulderLine(sol));
                        maxBendChange = Math.max(maxBendChange, Math.abs(sol.elbowBendDeg() - restBend));
                    }
                }
            }
            assertTrue(tilted > 100, weapon + " 側翻取樣太少 " + tilted);
            // 肩膀固定、只靠手肘吸收側翻：折角跟腰射時明顯不同（不是整條手臂剛性跟槍轉）
            assertTrue(maxBendChange > 3f, weapon + " 側翻時手肘折角沒變化 " + maxBendChange);
        }
    }

    /** 手肘離「手腕－肩膀」連線的垂直偏移（px，負＝往下折）。 */
    private static float belowWristShoulderLine(FirstPersonArmIk.Solution s) {
        Vector3f ws = new Vector3f(s.shoulder()).sub(s.wrist());
        float k = new Vector3f(s.elbow()).sub(s.wrist()).dot(ws) / ws.lengthSquared();
        Vector3f onLine = new Vector3f(ws).mul(k).add(s.wrist());
        return s.elbow().y - onLine.y;
    }

    @Test
    void twoBoneSolverKeepsBothLengthsWhenBendingAndReachesShoulderWhenStretched() {
        Vector3f wrist = new Vector3f(0f, 0f, 0f);
        Vector3f pref = new Vector3f(0f, -0.2f, 1f).normalize();
        // 肩膀太近（低於軟性區間）：真的折小臂，兩段長度都守住，手肘偏向偏好方向（往下）
        Vector3f near = new Vector3f(0f, 2f, 5f);
        var s = FirstPersonArmIk.solve(wrist, pref, near);
        assertEquals(FirstPersonArmIk.FOREARM_LEN, s.elbow().distance(wrist), 1e-3f);
        assertEquals(FirstPersonArmIk.UPPER_ARM_LEN * FirstPersonArmIk.UPPER_STRETCH_MIN, s.upperLen(), 1e-3f);
        assertTrue(s.elbow().y < 0f, "手肘要往偏好方向（下）折");
        assertTrue(s.forearmDeviationDeg() > 1f);
        // 搆不到：朝肩膀打直、大臂拉長接回錨點
        Vector3f far = new Vector3f(0f, 0f, 60f);
        var f = FirstPersonArmIk.solve(wrist, pref, far);
        assertEquals(0f, f.elbowBendDeg(), 0.05f);
        assertEquals(60f - FirstPersonArmIk.FOREARM_LEN, f.upperLen(), 1e-3f);
        // 區間內：小臂完全不動
        Vector3f mid = new Vector3f(pref).mul(FirstPersonArmIk.FOREARM_LEN).add(0f, 4f, 7f);
        var m = FirstPersonArmIk.solve(wrist, pref, mid);
        assertEquals(0f, m.forearmDeviationDeg(), 1e-3f);
    }

    @Test
    void mirroredRigUsesTheSameSolutionReflectedOnX() {
        BedrockGeoModel g = geo("m416.geo.json");
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/m416.animation.json");
        var poses = anim.evaluateClip("reload_empty", 0.9f);
        Map<String, Matrix4f> a = BedrockGeoRenderer.armIkSegments(g, g.getBone("right_arm"), poses, 1f);
        Map<String, Matrix4f> b = BedrockGeoRenderer.armIkSegments(g, g.getBone("right_arm"), poses, -1f);
        for (String k : List.of("right_forearm", "right_upper_arm")) {
            Matrix4f expect = new Matrix4f().scale(-1f, 1f, 1f).mul(a.get(k)).scale(-1f, 1f, 1f);
            assertTrue(b.get(k).equals(expect, 1e-5f), k + " 鏡像不一致");
        }
        assertTrue(BedrockGeoRenderer.armIkSegments(g, g.getBone("weapon_anchor"), poses, 1f).isEmpty());
    }
}
