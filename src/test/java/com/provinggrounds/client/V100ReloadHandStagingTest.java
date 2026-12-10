package com.provinggrounds.client;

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
 *   - 右手（2026-12 修正方向）：換彈全程手掌留在畫面右側（含衝擊最多比腰射握位往左 1 px），前臂末端永遠在手掌右側、
 *     從畫面右下方伸進來，不跨越槍身到螢幕左側（上一版前臂剛性跟著槍身偏航被甩到 x≈-4 px）；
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
    void rightHandStaysOnTheRightSideOfTheScreenWhileTilted() {
        for (String weapon : List.of("glock_17", "m416")) {
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            var idle = anim.evaluateClip("idle", 0f);
            Vector3f restPalm = palm(idle);
            Vector3f rest = idle.get("weapon_anchor").rotationDeg;
            float maxTilt = 0f;
            for (String clip : List.of("reload_tactical", "reload_empty")) {
                float len = anim.getClip(clip).animationLength();
                for (int i = 0; i <= 240; i++) {
                    float t = len * i / 240f;
                    var poses = anim.evaluateClip(clip, t);
                    Vector3f r = poses.get("weapon_anchor").rotationDeg;
                    maxTilt = Math.max(maxTilt, Math.abs(r.z - rest.z));
                    Vector3f p = palm(poses);
                    Vector3f f = forearmEnd(poses);
                    String at = weapon + " " + clip + "@" + t;
                    // 支點補位 0.6 px＋甩匣／碰井口等衝擊的短暫橫移，總計不超過 1 px，且手掌始終在畫面右半邊
                    assertTrue(p.x >= restPalm.x - 1.0f && p.x > 1.0f, at + " 右手掌往左橫移 " + (restPalm.x - p.x) + " px");
                    assertTrue(f.x >= p.x + 0.2f, at + " 右前臂往左跨越槍身 " + (p.x - f.x) + " px");
                    assertTrue(f.x > 0.5f, at + " 右前臂末端跑到螢幕中線左側 x=" + f.x);
                }
            }
            // 槍身側翻角仍完整保留（M416 約 40°、Glock 側傾）
            assertTrue(maxTilt > 35f, weapon + " 換彈側翻角被改小 " + maxTilt);
        }
    }

    private static Vector3f palm(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        return new Vector3f(poses.get("right_arm").position);
    }

    private static Vector3f forearmEnd(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        var a = poses.get("right_arm");
        return bone(a.position, a.rotationDeg).transformPosition(new Vector3f(0f, 0f, 10f));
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
