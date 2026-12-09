package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V074SlideCycleTest.java
 * 目的: 開火滑套時間軸：0~20ms 瞬間後衝 → 20~35ms 後止點頓點 → 35~75ms 復進撞回 → 反彈；
 *   撞回閉鎖時槍身往前一頓（滑套先動、槍身跟隨）；最後一發停在後方。
 */
class V074SlideCycleTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";
    private static final float TRAVEL = ProceduralBlendLayer.SLIDE_BLOWBACK_PX;
    private final BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(GLOCK);

    private float slide(String clip, float sec) {
        return anim.evaluateClip(clip, sec).get("slide").position.z;
    }

    private float weaponZ(String clip, float sec) {
        return anim.evaluateClip(clip, sec).get("weapon_anchor").position.z;
    }

    @Test
    void slideSnapsBackHoldsThenSpringsHome() {
        assertEquals(0.0f, slide("fire", 0.0f), 1e-4f);
        assertTrue(slide("fire", 0.0025f) > 0.4f * TRAVEL, "第一個 2.5ms 就拉開四成以上，不是線性慢滑");
        assertTrue(slide("fire", 0.010f) > 0.9f * TRAVEL, "10ms 已接近後止點");
        for (float t = 0.020f; t <= 0.035f; t += 0.0025f) {
            assertEquals(TRAVEL, slide("fire", t), 1e-3f, "後止點頓住露膛：" + t);
        }
        float last = TRAVEL;
        float lastStep = 0.0f;
        for (float t = 0.0375f; t <= 0.0751f; t += 0.0025f) {
            float z = slide("fire", t);
            assertTrue(z < last, "復進一路往前");
            assertTrue(last - z >= lastStep - 1e-3f, "越回越快（復進簧張力）");
            lastStep = last - z;
            last = z;
        }
        assertEquals(0.0f, slide("fire", 0.075f), 1e-3f, "75ms 撞回閉鎖");
        float bounce = slide("fire", 0.080f);
        assertTrue(bounce > 0.05f && bounce < 0.12f, "閉鎖反彈小幅往後");
        assertEquals(0.0f, slide("fire", 0.1f), 1e-3f);
        assertEquals(0.0f, slide("fire", 0.2f), 1e-3f);
    }

    @Test
    void lastShotLocksSlideBack() {
        assertTrue(slide("fire_last", 0.0025f) > 0.4f * TRAVEL);
        for (float t : new float[] { 0.02f, 0.05f, 0.1f, 0.23f }) {
            assertEquals(TRAVEL, slide("fire_last", t), 1e-3f, "空倉停在後方：" + t);
        }
    }

    @Test
    void slideLeadsAndLockupJoltsTheBodyForward() {
        // 滑套 20ms 已到底，槍身後座 30ms 才到峰值
        assertTrue(weaponZ("fire", 0.020f) < weaponZ("fire", 0.030f), "滑套先動、槍身跟隨");
        // 撞回閉鎖後槍身比沒有撞擊的同一條後座曲線更靠前
        float diff = weaponZ("fire_last", 0.081f) - weaponZ("fire", 0.081f);
        assertTrue(diff > 0.12f && diff < 0.35f, "閉鎖前衝 " + diff);
        float pitchDiff = anim.evaluateClip("fire_last", 0.081f).get("weapon_anchor").rotationDeg.x
            - anim.evaluateClip("fire", 0.081f).get("weapon_anchor").rotationDeg.x;
        assertTrue(pitchDiff > 0.4f && pitchDiff < 1.3f, "槍口微點頭 " + pitchDiff);
        // 撞擊收乾淨，之後與原後座曲線一致；撞擊前也不受影響
        assertEquals(weaponZ("fire_last", 0.2f), weaponZ("fire", 0.2f), 2e-3f);
        assertEquals(weaponZ("fire_last", 0.05f), weaponZ("fire", 0.05f), 2e-3f);
    }

    @Test
    void fallbackFormulaMatchesTheClip() {
        for (float t = 0.0f; t <= 0.12f; t += 0.0025f) {
            assertEquals(ProceduralBlendLayer.slideBlowback(t, false), slide("fire", t), 0.02f, "fire " + t);
            assertEquals(ProceduralBlendLayer.slideBlowback(t, true), slide("fire_last", t), 0.02f, "fire_last " + t);
        }
    }
}
