package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V080：第一人稱走路／衝刺的手部與槍械晃動，相位鎖定 walkDist，與腳步聲 1:1 同拍。
 * 腳步聲規則照抄 26.3 原版：moveDist 每 tick 加「水平位移 × 0.6」，超過 nextStep 響一聲，nextStep＝(int)moveDist＋1。
 */
class V080GaitFootstepSyncTest {

    private static final float EPS = 1e-4f;

    /** 依原版規則模擬：回傳每聲腳步響起時「該 tick 移動後」的 walkDist，以及腳步聲跨過的整數點。 */
    private static List<float[]> simulateFootsteps(float blocksPerTick, int ticks) {
        List<float[]> steps = new ArrayList<>();
        float walkDist = 0.0f;
        float moveDist = 0.0f;
        float nextStep = 1.0f;
        for (int t = 0; t < ticks; t++) {
            float added = blocksPerTick * 0.6f;
            float before = walkDist;
            walkDist += added;  // LocalPlayer.move → addWalkedDistance
            moveDist += added;  // Entity.applyMovementEmissionAndPlaySound
            if (moveDist > nextStep) {
                steps.add(new float[] { before, walkDist, (float) Math.floor(moveDist) });
                nextStep = (int) moveDist + 1;
            }
        }
        return steps;
    }

    @Test
    void everyFootstepLandsOnTheBottomOfTheDipAndAtASwayExtreme() {
        // 走路約 0.216、衝刺約 0.28、疾跑加速 0.36 格／tick：不論速度，每聲腳步都對到最低點與擺動極值
        for (float speed : new float[] { 0.10f, 0.216f, 0.28f, 0.36f }) {
            List<float[]> steps = simulateFootsteps(speed, 400);
            assertTrue(steps.size() > 10, "有腳步聲 speed=" + speed);
            float lastSway = 0.0f;
            for (float[] s : steps) {
                float stepPoint = s[2];
                assertTrue(stepPoint > s[0] - EPS && stepPoint <= s[1] + EPS, "腳步聲在跨過整數點的那個 tick 響");
                float theta = GaitPhase.theta(stepPoint, 0.0f);
                assertEquals(-1.0f, GaitPhase.dip(theta), EPS, "腳步聲＝下沉最低點 speed=" + speed);
                float sway = GaitPhase.sway(theta);
                assertEquals(1.0f, Math.abs(sway), EPS, "腳步聲＝左右擺動極值");
                if (lastSway != 0.0f) assertEquals(-lastSway, sway, EPS, "左右腳交替");
                lastSway = sway;
            }
        }
    }

    @Test
    void oneDipPerFootstepAndOneFullSwayPerTwoFootsteps() {
        for (float speed : new float[] { 0.13f, 0.216f, 0.28f }) {
            int minima = 0, swayPeaks = 0;
            float walk = 0.0f;
            float prevDip = 0.0f, prevPrevDip = 0.0f;
            float prevSway = 0.0f, prevPrevSway = 0.0f;
            int frames = 0;
            // 以 60 fps 渲染插值取樣 20 秒
            for (int tick = 0; tick < 400; tick++) {
                float o = walk;
                walk += speed * 0.6f;
                for (int f = 0; f < 3; f++) {
                    float theta = GaitPhase.theta(GaitPhase.walkDistLerp(o, walk, f / 3.0f), 0.0f);
                    float dip = GaitPhase.dip(theta);
                    float sway = GaitPhase.sway(theta);
                    if (frames >= 2) {
                        if (prevDip < prevPrevDip && prevDip <= dip) minima++;
                        if (prevSway > prevPrevSway && prevSway >= sway && prevSway > 0.0f) swayPeaks++;
                    }
                    prevPrevDip = prevDip; prevDip = dip;
                    prevPrevSway = prevSway; prevSway = sway;
                    frames++;
                }
            }
            int footsteps = simulateFootsteps(speed, 400).size();
            assertTrue(Math.abs(minima - footsteps) <= 1, "下沉次數＝腳步聲次數 speed=" + speed + " " + minima + "/" + footsteps);
            assertTrue(Math.abs(swayPeaks * 2 - footsteps) <= 2, "左擺一次＝兩聲腳步 speed=" + speed + " " + swayPeaks + "/" + footsteps);
        }
    }

    @Test
    void phaseDependsOnlyOnDistanceNotOnTime() {
        // 相同 walkDist → 相同相位（停下來就停在原地，不會自己跑）
        float a = GaitPhase.theta(12.37f, 0.0f);
        float b = GaitPhase.theta(12.37f, 0.0f);
        assertEquals(a, b, 0.0f);
        // 走路與衝刺同一個係數：一聲腳步＝相位前進 π（取 sin 比較避開迴圈邊界）
        for (float d : new float[] { 0.1f, 3.3f, 1000.25f }) {
            float t0 = GaitPhase.theta(d, 0.0f);
            float t1 = GaitPhase.theta(d + 1.0f, 0.0f);
            assertEquals(-GaitPhase.sway(t0), GaitPhase.sway(t1), 1e-3f, "走 1 單位＝半圈 d=" + d);
            assertEquals(GaitPhase.dip(t0), GaitPhase.dip(t1), 1e-3f);
        }
        // 長時間遊玩 walkDist 很大也不失準
        assertEquals(-1.0f, GaitPhase.dip(GaitPhase.theta(250000.0f, 0.0f)), 1e-3f);
        // 插值
        assertEquals(1.5f, GaitPhase.walkDistLerp(1.0f, 2.0f, 0.5f), EPS);
        // 爬梯造成 moveDist 比 walkDist 多 0.3：腳步聲改在 walkDist＝0.7 響，最低點也跟著移過去
        assertEquals(-1.0f, GaitPhase.dip(GaitPhase.theta(0.7f, 0.3f)), EPS);
    }

    @Test
    void walkAndSprintClipsBottomOutExactlyOnTheFootstep() {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        for (String clip : List.of("walk", "sprint")) {
            float len = anim.getClip(clip).animationLength();
            float stepTime = GaitPhase.clipTime(GaitPhase.theta(4.0f, 0.0f), len);
            float otherStep = GaitPhase.clipTime(GaitPhase.theta(5.0f, 0.0f), len);
            var land = anim.evaluateClip(clip, stepTime).get("weapon_anchor");
            var otherLand = anim.evaluateClip(clip, otherStep).get("weapon_anchor");
            float minY = Float.MAX_VALUE, minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            for (int i = 0; i <= 200; i++) {
                var p = anim.evaluateClip(clip, len * i / 200.0f).get("weapon_anchor").position;
                minY = Math.min(minY, p.y);
                minX = Math.min(minX, p.x);
                maxX = Math.max(maxX, p.x);
            }
            assertEquals(minY, land.position.y, 0.004f, clip + "：腳步聲那刻是最低點");
            assertEquals(minY, otherLand.position.y, 0.004f, clip + "：下一聲腳步也是最低點");
            float lo = Math.min(land.position.x, otherLand.position.x);
            float hi = Math.max(land.position.x, otherLand.position.x);
            assertEquals(minX, lo, 0.004f, clip + "：一腳落地擺到一側極值");
            assertEquals(maxX, hi, 0.004f, clip + "：另一腳落地擺到另一側極值");
        }
    }

    @Test
    void fallbackPathFollowsTheSamePhaseAndRestsWhenStillOrAirborne() {
        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        WeaponDefinition.Vec3f eye = new WeaponDefinition.Vec3f(0.0f, 0.092f, 0.0f);
        float stepTheta = GaitPhase.theta(3.0f, 0.0f);
        float midTheta = GaitPhase.theta(3.5f, 0.0f);
        // 走路：腳步那刻比兩步中間低
        float yStep = gunY(disp, eye, stepTheta, 1.0f, 0.0f);
        float yMid = gunY(disp, eye, midTheta, 1.0f, 0.0f);
        assertTrue(yStep < yMid - 0.004f, "走路腳步那刻最低 " + yStep + " / " + yMid);
        // 衝刺：腳步那刻比兩步中間低
        float sStep = gunY(disp, eye, stepTheta, 1.0f, 1.0f);
        float sMid = gunY(disp, eye, midTheta, 1.0f, 1.0f);
        assertTrue(sStep < sMid - 0.01f, "衝刺腳步那刻最低 " + sStep + " / " + sMid);
        // 靜止或騰空（moveSpeed、sprintBlend 已平滑歸零）：相位怎麼變都不晃
        Vector3f a = gunPos(disp, eye, stepTheta, 0.0f, 0.0f);
        Vector3f b = gunPos(disp, eye, midTheta, 0.0f, 0.0f);
        assertEquals(0.0f, a.distance(b), 1e-6f, "停下／騰空不播步態晃動");
    }

    private static float gunY(WeaponTransformHelper.FirstPersonDisplayTransform disp, WeaponDefinition.Vec3f eye,
                              float theta, float speed, float sprint) {
        return gunPos(disp, eye, theta, speed, sprint).y;
    }

    private static Vector3f gunPos(WeaponTransformHelper.FirstPersonDisplayTransform disp, WeaponDefinition.Vec3f eye,
                                   float theta, float speed, float sprint) {
        WeaponTransformHelper.FirstPersonMotionState s = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, -1.0f, 18f, 0.0f,
            theta, speed, sprint, 0.0f, 0.0f);
        Matrix4f m = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, s);
        return m.getTranslation(new Vector3f());
    }

    @Test
    void clientDrivesTheGaitFromWalkDistInsteadOfATimer() throws IOException {
        String gun = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertTrue(gun.contains("getInterpolatedWalkDistance(partialTick)"), "用渲染插值後的 walkDist");
        assertTrue(gun.contains("GaitPhase.theta("), "統一步態相位");
        assertFalse(gun.contains("walkAnimation.position"), "不再用原版肢體擺動（比腳步聲快）");
        assertFalse(gun.contains("movePhase = (movePhase + "), "步態不再用時間自己跑");
        assertTrue(gun.contains("GaitPhase.clipTime(gaitTheta, sprintClip.animationLength())"), "衝刺軌道鎖相位");
        assertTrue(gun.contains("GaitPhase.clipTime(gaitTheta, walkClip.animationLength())"), "走路軌道鎖相位");
        String helper = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/WeaponTransformHelper.java"));
        assertFalse(helper.contains("s.movePhase() * 1.12f"), "衝刺不再倍頻");
        assertFalse(helper.contains("s.movePhase() * 2.0f"), "走路垂直不再倍頻成 sin(2θ)");
    }
}
