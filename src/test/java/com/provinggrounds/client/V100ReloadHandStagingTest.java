package com.provinggrounds.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 換彈雙手站位與視野開窗：
 *   - 右手在槍身側翻期間握在握把左側外緣：手掌＋前臂（Steve 4px 最寬）任一點都不超出同高度、同前後位置槍身零件的右側面；
 *   - 甩匣後左手整隻（手掌＋前臂）撤到畫面下緣外，直到新彈匣出現（feed）才回來；
 *   - Glock 右手不擋握把底端彈匣井的插匣通道；
 *   - 軌道總長不變（V099 另有逐條鎖死）。
 */
class V100ReloadHandStagingTest {

    private static final String RES = "src/main/resources/assets/provinggrounds/";
    private static final float TAN_HALF_FOV = (float) Math.tan(Math.toRadians(35.0));

    private record Box(float x0, float x1, float y0, float y1, float z0, float z1) {}

    private static Matrix4f bone(Vector3f p, Vector3f rDeg) {
        return new Matrix4f().translate(p)
            .rotateZ((float) Math.toRadians(rDeg.z))
            .rotateY((float) Math.toRadians(rDeg.y))
            .rotateX((float) Math.toRadians(rDeg.x));
    }

    private static Vector3f v(JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    /** 槍身（不含彈匣、摺疊照門）各方塊在槍身局部座標的外接盒。 */
    private static List<Box> gunBoxes(String weapon) throws Exception {
        JsonObject geo = JsonParser.parseString(Files.readString(Path.of(RES + "geo/" + weapon + ".geo.json")))
            .getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        List<Box> out = new ArrayList<>();
        for (JsonElement be : geo.getAsJsonArray("bones")) {
            JsonObject b = be.getAsJsonObject();
            String name = b.get("name").getAsString();
            if (!List.of("gun_body", "slide", "charging_handle").contains(name) || !b.has("cubes")) continue;
            for (JsonElement ce : b.getAsJsonArray("cubes")) {
                JsonObject c = ce.getAsJsonObject();
                Vector3f o = v(c.getAsJsonArray("origin")), s = v(c.getAsJsonArray("size"));
                Vector3f rot = c.has("rotation") ? v(c.getAsJsonArray("rotation")) : new Vector3f();
                Vector3f piv = c.has("pivot") ? v(c.getAsJsonArray("pivot")) : new Vector3f();
                Matrix4f m = new Matrix4f().translate(piv)
                    .rotateZ((float) Math.toRadians(rot.z)).rotateY((float) Math.toRadians(rot.y))
                    .rotateX((float) Math.toRadians(rot.x)).translate(-piv.x, -piv.y, -piv.z);
                float[] mn = {1e9f, 1e9f, 1e9f}, mx = {-1e9f, -1e9f, -1e9f};
                for (int i = 0; i < 8; i++) {
                    Vector3f p = m.transformPosition(new Vector3f(o.x + ((i & 1) == 0 ? 0 : s.x),
                        o.y + ((i & 2) == 0 ? 0 : s.y), o.z + ((i & 4) == 0 ? 0 : s.z)));
                    for (int k = 0; k < 3; k++) {
                        mn[k] = Math.min(mn[k], p.get(k));
                        mx[k] = Math.max(mx[k], p.get(k));
                    }
                }
                out.add(new Box(mn[0], mx[0], mn[1], mx[1], mn[2], mx[2]));
            }
        }
        return out;
    }

    /** 手掌（z -2..2）＋前臂（z 2..10）表面取樣點，寬 4px×0.72（Steve，最寬）。 */
    private static List<Vector3f> armPoints() {
        float w = 4.0f * 0.72f, h = 4.0f * 0.72f;
        List<Vector3f> pts = new ArrayList<>();
        for (int i = 0; i <= 4; i++)
            for (int j = 0; j <= 4; j++)
                for (int k = 0; k <= 12; k++)
                    pts.add(new Vector3f(-w / 2 + w * i / 4, -h / 2 + h * j / 4, -2.0f + 12.0f * k / 12));
        return pts;
    }

    private static float rightProtrusion(Map<String, BedrockKeyframeAnimator.BonePose> poses, List<Box> boxes) {
        var w = poses.get("weapon_anchor");
        var a = poses.get("right_arm");
        Matrix4f local = bone(w.position, w.rotationDeg).invert().mul(bone(a.position, a.rotationDeg));
        float worst = 0f;
        for (Vector3f p : armPoints()) {
            Vector3f q = local.transformPosition(new Vector3f(p));
            float right = Float.NaN;
            for (Box b : boxes) {
                if (q.y >= b.y0 && q.y <= b.y1 && q.z >= b.z0 && q.z <= b.z1) right = Float.isNaN(right) ? b.x1 : Math.max(right, b.x1);
            }
            if (!Float.isNaN(right)) worst = Math.max(worst, q.x - right);
        }
        return worst;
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

    @Test
    void rightHandStaysOnTheLeftSideOfTheGunWhileTilted() throws Exception {
        for (String weapon : List.of("glock_17", "m416")) {
            List<Box> boxes = gunBoxes(weapon);
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            Vector3f rest = anim.evaluateClip("idle", 0f).get("weapon_anchor").rotationDeg;
            // 腰射握姿右手本來就包住握把右側：證明檢查有效
            assertTrue(rightProtrusion(anim.evaluateClip("idle", 0f), boxes) > 0.5f, weapon + " 腰射對照");
            for (String clip : List.of("reload_tactical", "reload_empty")) {
                float len = anim.getClip(clip).animationLength();
                for (int i = 0; i <= 240; i++) {
                    float t = len * i / 240f;
                    var poses = anim.evaluateClip(clip, t);
                    Vector3f r = poses.get("weapon_anchor").rotationDeg;
                    float tilt = Math.max(Math.abs(r.x - rest.x), Math.max(Math.abs(r.y - rest.y), Math.abs(r.z - rest.z)));
                    if (tilt < 8f) continue;
                    float out = rightProtrusion(poses, boxes);
                    assertTrue(out < 0.02f, weapon + " " + clip + "@" + t + " 右手穿出槍身右側 " + out + " px");
                }
            }
        }
    }

    @Test
    void lockKeepsTheClipsOwnLeftSideGripInGame() {
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/m416.animation.json");
        var idle = anim.evaluateClip("idle", 0f);
        var clip = anim.evaluateClip("reload_tactical", 1.0f);
        var locked = ProceduralBlendLayer.lockHandsToWeapon(clip, idle, "reload_tactical", clip);
        assertEquals(0f, locked.get("right_arm").position.distance(clip.get("right_arm").position), 1e-3f, "遊戲內鎖定保留左側握位");
    }

    @Test
    void leftHandLeavesTheViewRightAfterTheEjectUntilTheNewMagArrives() {
        // {武器, 軌道, 甩匣（秒）, 新匣出現 feed（秒）}
        Object[][] cases = {
            {"glock_17", "reload_tactical", 0.13f, 0.46f}, {"glock_17", "reload_empty", 0.19f, 0.62f},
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
