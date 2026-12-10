package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockGeoRenderer;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 換彈雙手站位與視野開窗：
 *   - 右手（2026-12 第四版）：渲染時掛在槍身矩陣底下；換彈握姿在槍身局部座標定義——前臂與槍身平行（俯角 4°）、
 *     掌心貼握把右側外緣、對 geo 槍身方塊零穿模；槍繞右手握把側翻，手掌留在畫面右側；
 *   - 甩匣後左手整隻（手掌＋前臂）撤到畫面下緣外，直到新彈匣出現（feed）才回來；
 *   - 軌道總長不變（V099 另有逐條鎖死）。
 */
class V100ReloadHandStagingTest {

    private static final float TAN_HALF_FOV = (float) Math.tan(Math.toRadians(35.0));

    private static Matrix4f bone(Vector3f p, Vector3f rDeg) {
        return new Matrix4f().translate(p)
            .rotateZ((float) Math.toRadians(rDeg.z))
            .rotateY((float) Math.toRadians(rDeg.y))
            .rotateX((float) Math.toRadians(rDeg.x));
    }

    /** 手掌（z -2..2）＋前臂（z 2..10）表面取樣點，寬 4px×CROSS_SECTION_SCALE（Steve，最寬）。 */
    private static List<Vector3f> armPoints() {
        float w = 4.0f * com.provinggrounds.client.anim.FirstPersonArmIk.CROSS_SECTION_SCALE, h = w;
        List<Vector3f> pts = new ArrayList<>();
        for (int i = 0; i <= 4; i++)
            for (int j = 0; j <= 4; j++)
                for (int k = 0; k <= 12; k++)
                    pts.add(new Vector3f(-w / 2 + w * i / 4, -h / 2 + h * j / 4, -2.0f + 12.0f * k / 12));
        return pts;
    }

    private static int leftPointsOnScreen(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        var a = poses.get("left_arm");
        Matrix4f m = bone(a.position, a.rotationDeg);
        int n = 0;
        for (Vector3f p : armPoints()) {
            Vector3f q = m.transformPosition(new Vector3f(p));
            if (q.z < -0.5f && q.y / -q.z > -TAN_HALF_FOV) n++;
        }
        return n;
    }

    /** 換彈握姿：前臂相對槍身的俯角（產生器 RELOAD_FOREARM_REL_ROT）與掌心沿 +X 外移量（RELOAD_PALM_OUTWARD）。 */
    private static final float RELOAD_FOREARM_PITCH_DEG = 4.0f;
    private static final Map<String, Float> PALM_OUTWARD = Map.of("glock_17", 1.80f, "m416", 2.20f);   // M416 間隙 0.05→0.30 px（2026-12 第五版）
    /** 掌心沿槍身 +Z 往後退（產生器 RELOAD_PALM_BACK）：M416 退到握把正側面，離開下機匣與彈匣井。 */
    private static final Map<String, Float> PALM_BACK = Map.of("glock_17", 0.0f, "m416", 1.00f);

    @Test
    void rightHandIsBoundToGunLocalSpaceWhileTilted() {
        // 2026-12 第四版（實機截圖：右手雖剛性跟槍，但相對槍身仍是腰射握姿——前臂往下 12°／36°、掌心包在握把裡——
        // 槍身側翻上揚後前臂在畫面上近乎直立、手掌穿進握把）：換彈握姿在槍身局部座標定義，前臂與槍身平行（俯角 4°），
        // 掌心沿 +X 貼到握把右側外緣；側翻期間手掌＋前臂對 geo 每個槍身方塊零穿模
        Vector3f target = new Vector3f(0f, -(float) Math.sin(Math.toRadians(RELOAD_FOREARM_PITCH_DEG)),
            (float) Math.cos(Math.toRadians(RELOAD_FOREARM_PITCH_DEG)));
        for (String weapon : List.of("glock_17", "m416")) {
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            BedrockGeoModel geo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + weapon + ".geo.json");
            List<float[]> cubes = gunCubes(geo);
            float outward = PALM_OUTWARD.get(weapon), back = PALM_BACK.get(weapon);
            var idle = anim.evaluateClip("idle", 0f);
            Matrix4f restRel = relative(idle);
            Vector3f restPalm = palm(idle);
            Vector3f restAxis = restRel.transformDirection(new Vector3f(0f, 0f, 1f)).normalize();
            float restToTarget = angle(restAxis, target);
            Vector3f rest = idle.get("weapon_anchor").rotationDeg;
            float maxTilt = 0f;
            int tiltedSamples = 0;
            for (String clip : List.of("reload_tactical", "reload_empty")) {
                float len = anim.getClip(clip).animationLength();
                for (int i = 0; i <= 240; i++) {
                    float t = len * i / 240f;
                    var poses = anim.evaluateClip(clip, t);
                    Vector3f r = poses.get("weapon_anchor").rotationDeg;
                    float tilt = Math.abs(r.z - rest.z);
                    maxTilt = Math.max(maxTilt, tilt);
                    String at = weapon + " " + clip + "@" + t;
                    Matrix4f rel = relative(poses);
                    // 前臂軸線只在「腰射握姿 → 與槍身平行」這條路徑上（槍身局部座標內的剛性握姿，不會另外亂轉）
                    Vector3f axis = rel.transformDirection(new Vector3f(0f, 0f, 1f)).normalize();
                    assertEquals(restToTarget, angle(axis, restAxis) + angle(axis, target), 0.6f, at + " 右前臂離開換彈握姿路徑");
                    // 掌心錨點在槍身局部座標只往握把外側面（+X）平移，高度與前後不離開握把
                    Vector3f d = rel.getTranslation(new Vector3f()).sub(restRel.getTranslation(new Vector3f()));
                    assertTrue(d.x > -0.02f && d.x < outward + 0.02f, at + " 掌心沒貼在握把外側面 dx=" + d.x);
                    assertEquals(0f, d.y, 0.03f, at + " 掌心上下離開握把");
                    // 前後：只往握把後方（槍托方向）退 0～back，與外移同一個權重
                    assertTrue(d.z > -0.03f && d.z < back + 0.03f, at + " 掌心前後離開握把 dz=" + d.z);
                    if (outward > 0f) assertEquals(d.x / outward * back, d.z, 0.04f, at + " 外移與後退不同步");
                    // 槍繞右手握把側翻：手掌仍在畫面右半邊、最多比腰射握位往左 1 px（含甩匣等衝擊）
                    Vector3f p = palm(poses);
                    assertTrue(p.x >= restPalm.x - 1.0f && p.x > 1.0f, at + " 右手掌往左橫移 " + (restPalm.x - p.x) + " px");
                    if (tilt > 30f) {
                        tiltedSamples++;
                        // 側翻中：前臂與槍身平行（只留 4° 下垂）、掌心整個貼到握把右側外緣、手掌與前臂零穿模
                        assertTrue(angle(axis, target) < 1.0f, at + " 側翻時右前臂沒跟槍身平行，偏 " + angle(axis, target) + "°");
                        Vector3f up = rel.transformDirection(new Vector3f(0f, 1f, 0f)).normalize();
                        assertTrue(Math.abs(up.x) < 0.02f, at + " 右手掌繞前臂軸扭轉 " + up.x);
                        assertEquals(outward, d.x, 0.02f, at + " 側翻時掌心沒貼到握把右側外緣");
                        assertEquals(back, d.z, 0.03f, at + " 側翻時掌心沒退到握把正側面");
                        assertEquals(0, penetration(rel, cubes), at + " 右手掌／前臂穿進槍身");
                    }
                }
            }
            // 槍身側翻角仍完整保留（M416 約 40°、Glock 側傾）
            assertTrue(maxTilt > 35f, weapon + " 換彈側翻角被改小 " + maxTilt);
            assertTrue(tiltedSamples > 100, weapon + " 側翻取樣太少 " + tiltedSamples);
        }
    }

    /** 渲染層：右手臂掛在 weapon_anchor 底下，局部矩陣＝槍身矩陣⁻¹ × 右手矩陣，鏡像（左手持槍）也一致。 */
    @Test
    void rendererDrawsTheRightArmUnderTheWeaponMatrix() {
        BedrockGeoModel geo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/m416.geo.json");
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/m416.animation.json");
        var poses = anim.evaluateClip("reload_empty", 0.9f);
        assertTrue(BedrockGeoRenderer.rendersUnderWeapon(geo, geo.getBone("right_arm")), "右手臂要改掛槍身底下");
        assertTrue(!BedrockGeoRenderer.rendersUnderWeapon(geo, geo.getBone("left_arm")), "左手仍獨立（換彈要去拿彈匣）");
        Matrix4f local = BedrockGeoRenderer.gunLocalArmMatrix(geo, poses, 1.0f);
        Matrix4f expect = relative(poses);
        // relative() 以 px 為單位，渲染矩陣以公尺（1/16）為單位：旋轉部分相同、位移差 16 倍
        Matrix4f scaledExpect = new Matrix4f(expect).setTranslation(expect.getTranslation(new Vector3f()).div(16f));
        assertTrue(local.equals(scaledExpect, 1e-4f), "渲染局部矩陣與槍身局部握姿不一致");
        // 鏡像：整條手臂在槍身局部座標也左右鏡像（X 取負）
        Matrix4f mirrored = BedrockGeoRenderer.gunLocalArmMatrix(geo, poses, -1.0f);
        Vector3f a = local.getTranslation(new Vector3f()), b = mirrored.getTranslation(new Vector3f());
        assertEquals(-a.x, b.x, 1e-4f);
        assertEquals(a.y, b.y, 1e-4f);
        assertEquals(a.z, b.z, 1e-4f);
    }

    /** 之後疊上去只動槍身的層（重量限速、換彈接續、空中慣性、收槍）不能讓右手脫離槍身：重新掛回後相對姿勢不變。 */
    @Test
    void rebindKeepsTheRightArmOnTheGunAfterLateLayers() {
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var visual = anim.evaluateClip("reload_tactical", 0.6f);
        Map<String, BedrockKeyframeAnimator.BonePose> late = new java.util.LinkedHashMap<>(visual);
        BedrockKeyframeAnimator.BonePose w = visual.get("weapon_anchor").copy();
        w.position.add(0.7f, -1.3f, 0.4f);
        w.rotationDeg.add(-17f, 9f, 23f); // 模擬某層只內插了槍身的歐拉角
        late.put("weapon_anchor", w);
        var rebound = ProceduralBlendLayer.rebindRightArmToWeapon(late, visual);
        assertTrue(relative(rebound).equals(relative(visual), 1e-3f), "右手沒有跟著槍身矩陣走");
    }

    private static float angle(Vector3f a, Vector3f b) {
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, a.dot(b)))));
    }

    /** geo 裡所有槍身方塊（不含手臂）：{下界 xyz, 上界 xyz, 方塊旋轉反矩陣 16 格}。 */
    private static List<float[]> gunCubes(BedrockGeoModel geo) {
        List<float[]> out = new ArrayList<>();
        for (String name : List.of("gun_body", "sights_up", "sights_folded", "slide", "charging_handle", "magazine")) {
            BedrockGeoModel.Bone bone = geo.getBone(name);
            if (bone == null) continue;
            for (BedrockGeoModel.Cube c : bone.cubes()) {
                if (c.isArmSegment()) continue;
                float[] e = new float[22];
                for (int i = 0; i < 3; i++) {
                    e[i] = c.origin().get(i) - c.inflate();
                    e[3 + i] = c.origin().get(i) + c.size().get(i) + c.inflate();
                }
                Matrix4f inv = new Matrix4f();
                if (c.pivot() != null && c.rotationDeg().lengthSquared() > 1e-6f) {
                    Vector3f pv = c.pivot();
                    inv.translate(pv)
                        .rotateZ((float) Math.toRadians(c.rotationDeg().z))
                        .rotateY((float) Math.toRadians(c.rotationDeg().y))
                        .rotateX((float) Math.toRadians(c.rotationDeg().x))
                        .translate(-pv.x, -pv.y, -pv.z).invert();
                }
                inv.get(e, 6);
                out.add(e);
            }
        }
        return out;
    }

    /** 手臂取樣點（手掌＋前臂，含內部）轉到槍身局部座標後，落在槍身方塊內部（容差 0.01 px）的數量。 */
    private static int penetration(Matrix4f rel, List<float[]> cubes) {
        float w = 4.0f * com.provinggrounds.client.anim.FirstPersonArmIk.CROSS_SECTION_SCALE, h = w;
        int n = 0;
        for (int i = 0; i <= 8; i++)
            for (int j = 0; j <= 8; j++)
                for (int k = 0; k <= 24; k++) {
                    Vector3f q = rel.transformPosition(new Vector3f(-w / 2 + w * i / 8, -h / 2 + h * j / 8, -2.0f + 12.0f * k / 24));
                    for (float[] e : cubes) {
                        Vector3f r = new Matrix4f().set(e, 6).transformPosition(new Vector3f(q));
                        if (r.x > e[0] + 0.01f && r.x < e[3] - 0.01f && r.y > e[1] + 0.01f && r.y < e[4] - 0.01f
                            && r.z > e[2] + 0.01f && r.z < e[5] - 0.01f) {
                            n++;
                            break;
                        }
                    }
                }
        return n;
    }

    /** 右手在槍身局部座標（Gun Local Space）的姿勢。 */
    private static Matrix4f relative(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        var w = poses.get("weapon_anchor");
        var a = poses.get("right_arm");
        return bone(w.position, w.rotationDeg).invert().mul(bone(a.position, a.rotationDeg));
    }

    private static Vector3f palm(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        return new Vector3f(poses.get("right_arm").position);
    }

    @Test
    void lockKeepsTheClipsOwnReloadGripInGame() {
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/m416.animation.json");
        var idle = anim.evaluateClip("idle", 0f);
        var clip = anim.evaluateClip("reload_tactical", 1.0f);
        var locked = ProceduralBlendLayer.lockHandsToWeapon(clip, idle, "reload_tactical", clip);
        assertEquals(0f, locked.get("right_arm").position.distance(clip.get("right_arm").position), 1e-3f, "遊戲內鎖定保留換彈握姿");
    }

    @Test
    void leftHandLeavesTheViewRightAfterTheEjectUntilTheNewMagArrives() {
        // {武器, 軌道, 甩匣（秒）, 新匣出現 feed（秒）}
        Object[][] cases = {
            {"glock_17", "reload_tactical", 0.13f, 0.30f}   /* L 型交接：0.30 左手帶新匣上來 */, {"glock_17", "reload_empty", 0.19f, 0.62f},
            {"m416", "reload_tactical", 0.22f, 0.814f}, {"m416", "reload_empty", 0.28f, 1.008f},
        };
        for (Object[] c : cases) {
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + c[0] + ".animation.json");
            float eject = (float) c[2], feed = (float) c[3];
            assertTrue(leftPointsOnScreen(anim.evaluateClip((String) c[1], 0f)) > 0, c[0] + " 換彈前左手在畫面內");
            for (float t = eject + 0.13f; t <= feed - 0.01f; t += 0.01f) {
                int n = leftPointsOnScreen(anim.evaluateClip((String) c[1], t));
                assertEquals(0, n, c[0] + " " + c[1] + "@" + t + " 左手仍擋在畫面內");
            }
        }
    }
}
