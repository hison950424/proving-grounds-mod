package com.provinggrounds.client;

import com.provinggrounds.client.anim.AdsLockPunch;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.DampedEase;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2026-12 全武器第一人稱張力升級：極速爆發＋8%～12% 慣性過衝＋沉穩鎖定、換彈側翻與衝量、開鏡鎖定頓點。 */
class V098SnappyForceCurveTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";
    private static final String M416 = "assets/provinggrounds/animations/m416.animation.json";

    private static BedrockKeyframeAnimator.BonePose gun(BedrockKeyframeAnimator a, String clip, float t) {
        return a.evaluateClip(clip, t).get("weapon_anchor");
    }

    @Test
    void sharedCurveSnapsOvershootsAboutTenPercentAndSettles() {
        assertTrue(DampedEase.ARRIVE_OVERSHOOT >= 0.08f && DampedEase.ARRIVE_OVERSHOOT <= 0.12f);
        // 極速爆發：前 10% 時間就走完超過一半
        assertTrue(DampedEase.arrive(0.10f) > 0.55f, "爆發 " + DampedEase.arrive(0.10f));
        float peak = 0f;
        for (int i = 0; i <= 200; i++) peak = Math.max(peak, DampedEase.arrive(i / 200f));
        assertEquals(1.0f + DampedEase.ARRIVE_OVERSHOOT, peak, 1e-4f);
        // 鎖定：過衝後單調收回、不再低於 1（不來回彈）
        for (int i = 41; i <= 100; i++) assertTrue(DampedEase.arrive(i / 100f) >= 1.0f - 1e-6f);
    }

    @Test
    void drawRaisesFromBelowAndOvershootsAboveRestBeforeLocking() {
        for (String path : new String[]{GLOCK, M416}) {
            BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(path);
            var rest = gun(a, "idle", 0f);
            var start = gun(a, "raise", 0f);
            assertTrue(rest.position.y - start.position.y > 12f, path + " 從下方大幅抬升");
            assertTrue(start.rotationDeg.x < -30f, path + " 起手槍口朝下");
            float len = a.getClip("raise").animationLength();
            float maxY = -1e9f, maxPitch = -1e9f;
            for (int i = 0; i <= 60; i++) {
                var p = gun(a, "raise", len * i / 60f);
                maxY = Math.max(maxY, p.position.y);
                maxPitch = Math.max(maxPitch, p.rotationDeg.x);
            }
            assertTrue(maxY > rest.position.y + 0.8f, path + " 過衝越過持槍點 " + (maxY - rest.position.y));
            assertTrue(maxPitch > rest.rotationDeg.x + 2.5f, path + " 槍口越過準星基準線");
            assertEquals(rest.position.y, gun(a, "raise", len).position.y, 0.01f, path + " 鎖定回持槍點");
        }
    }

    @Test
    void reloadTiltsThirtyFiveToFortyFiveDegrees() {
        for (String path : new String[]{GLOCK, M416}) {
            BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(path);
            float rest = gun(a, "idle", 0f).rotationDeg.z;
            float len = a.getClip("reload_tactical").animationLength();
            float roll = Math.abs(gun(a, "reload_tactical", len * 0.30f).rotationDeg.z - rest);
            assertTrue(roll >= 35f && roll <= 45f, path + " 側翻 " + roll);
        }
    }

    @Test
    void m416MagLockPunchesUpward() {
        BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(M416);
        float len = a.getClip("reload_tactical").animationLength();
        float seated = len * 0.64f;
        float base = gun(a, "reload_tactical", seated).position.y;
        assertTrue(gun(a, "reload_tactical", seated + 0.022f).position.y - base > 1.0f, "插匣鎖定向上頂撞");
        float release = len * 0.10f;
        float before = gun(a, "reload_tactical", release).position.y;
        assertTrue(gun(a, "reload_tactical", release + 0.025f).position.y < before - 0.3f, "退匣向下頓挫");
    }

    @Test
    void boltReleaseRingsLaterally() {
        BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(M416);
        float len = a.getClip("reload_empty").animationLength();
        float slam = len * 0.858f;
        float yaw0 = gun(a, "reload_empty", slam).rotationDeg.y;
        float yawPeak = gun(a, "reload_empty", slam + 0.010f).rotationDeg.y;
        float yawBack = gun(a, "reload_empty", slam + 0.032f).rotationDeg.y;
        assertTrue(yawPeak - yaw0 > 1.5f, "橫向震動 " + (yawPeak - yaw0));
        assertTrue(yawBack - yaw0 < 0f, "反向過衝後歸位 " + (yawBack - yaw0));
    }

    @Test
    void adsLockPunchFiresOnceAlongTheBoreAndSettles() {
        AdsLockPunch p = new AdsLockPunch();
        float peak = 0f, last = 0f;
        float ads = 0f;
        for (int f = 0; f < 60; f++) {
            ads = Math.min(1f, ads + 0.08f);
            last = p.update(ads, 1f / 120f);
            peak = Math.max(peak, last);
        }
        assertEquals(AdsLockPunch.PEAK_PX, peak, 0.03f, "抵肩頓點峰值");
        assertTrue(last < peak * 0.05f, "沉穩收回 " + last);
        // 維持開鏡不會重複觸發
        for (int f = 0; f < 30; f++) assertTrue(p.update(1f, 1f / 120f) <= last + 1e-5f);
    }

    @Test
    void returnJoltIsShortAndStopsWithinTheFireWindow() {
        assertEquals(0f, ProceduralBlendLayer.returnJoltWeight(0.05f), 0f);
        assertEquals(1f, ProceduralBlendLayer.returnJoltWeight(ProceduralBlendLayer.SLIDE_RETURN_END + 0.006f), 1e-4f);
        assertTrue(ProceduralBlendLayer.returnJoltWeight(ProceduralBlendLayer.SLIDE_RETURN_END + 0.020f) < 0f);
        assertEquals(0f, ProceduralBlendLayer.returnJoltWeight(0.14f), 0f);
        Map<String, BedrockKeyframeAnimator.BonePose> idle = new LinkedHashMap<>();
        idle.put("weapon_anchor", new BedrockKeyframeAnimator.BonePose());
        var hip = ProceduralBlendLayer.applyReturnJolt(idle, ProceduralBlendLayer.SLIDE_RETURN_END + 0.006f, false, 0f, 0.12f,
            new org.joml.Vector3f()).get("weapon_anchor");
        assertTrue(hip.position.z < -0.2f && hip.rotationDeg.x < -0.5f, "腰射往前一頓、槍口微點頭");
        var locked = ProceduralBlendLayer.applyReturnJolt(idle, ProceduralBlendLayer.SLIDE_RETURN_END + 0.006f, true, 0f, 0.12f,
            new org.joml.Vector3f()).get("weapon_anchor");
        assertEquals(0f, locked.position.z, 0f, "最後一發停在後方不頓");
    }
}
