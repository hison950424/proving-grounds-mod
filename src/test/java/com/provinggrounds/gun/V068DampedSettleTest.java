package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.DampedEase;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 第一人稱動畫：快衝擊 -> 微幅過衝 -> 指數阻尼回正。 */
public class V068DampedSettleTest {

    private final BedrockKeyframeAnimator anim =
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");

    private BedrockKeyframeAnimator.BonePose gun(String clip, float t) {
        return anim.evaluateClip(clip, t).get("weapon_anchor");
    }

    @Test
    void arriveOvershootsSlightlyThenEasesIntoTheTarget() {
        assertEquals(0.0f, DampedEase.arrive(0.0f), 1e-6f);
        assertEquals(1.0f + DampedEase.ARRIVE_OVERSHOOT, DampedEase.arrive(DampedEase.ARRIVE_SPLIT), 1e-6f);
        assertEquals(1.0f, DampedEase.arrive(1.0f), 1e-6f);
        float previous = DampedEase.arrive(DampedEase.ARRIVE_SPLIT);
        for (int i = 51; i <= 100; i++) {
            float now = DampedEase.arrive(i / 100.0f);
            assertTrue(now <= previous + 1e-6f && now >= 1.0f - 1e-6f, "單調收回 " + i);
            previous = now;
        }
        assertTrue(DampedEase.arrive(0.98f) - 1.0f < 0.002f, "收尾幾乎沒有速度");
    }

    /** raise 整條就是一段回正，用它確認生成腳本與 Java 的曲線一致。 */
    @Test
    void raiseClipFollowsTheSharedCurve() {
        // 2026-12 手腕上甩（V099）：抬升段改為 Fast-Snap 爆發（snap01），起步就全速、0.10 秒到手腕側倒點
        float from = gun("raise", 0.0f).position.y;
        float cocked = gun("raise", 0.10f).position.y;
        for (int i = 0; i <= 6; i++) {
            float t = i / 60.0f;
            float u = t / 0.10f;
            float snap = 1.0f - (1.0f - u) * (1.0f - u) * (1.0f - u);
            assertEquals(from + (cocked - from) * snap, gun("raise", t).position.y, 0.05f, "t=" + t);
        }
    }

    @Test
    void everyReturningClipEndsAtRestWithoutResidualSpeed() {
        var rest = gun("idle", 0.0f);
        for (String clip : List.of("equip", "raise", "reload_tactical", "reload_empty", "unload", "unload_mag",
                "inspect", "melee")) {
            float length = anim.getClip(clip).animationLength();
            var end = gun(clip, length);
            assertEquals(0.0f, end.position.distance(rest.position), 0.01f, clip);
            assertEquals(0.0f, end.rotationDeg.distance(rest.rotationDeg), 0.05f, clip);
            var before = gun(clip, length - 1.0f / 60.0f);
            assertTrue(before.position.distance(end.position) < 0.08f, clip + " 結尾位移速度");
            assertTrue(before.rotationDeg.distance(end.rotationDeg) < 0.8f, clip + " 結尾旋轉速度");
        }
    }

    /** 撞擊點：0.03 秒到峰值，反向過衝一點，再單調收回撞擊前的位置。 */
    @Test
    void impactsKickOvershootAndDampBack() {
        assertImpact("reload_tactical", 0.832f, 0.030f, 0.055f, 0.08f, 9.5f); // 1.00 秒起整把槍回正
        assertImpact("reload_empty", 1.216f, 0.030f, 0.055f, 0.025f, 9.5f); // 1.326 秒起轉向拉滑套
        assertImpact("unload", 0.26f, 0.035f, 0.06f, 0.14f, 3.0f);
    }

    private void assertImpact(String clip, float at, float attack, float swing, float recover, float pitch) {
        float base = gun(clip, at).rotationDeg.x;
        assertEquals(pitch, gun(clip, at + attack).rotationDeg.x - base, 0.05f, clip + " 峰值");
        float trough = gun(clip, at + attack + swing).rotationDeg.x - base;
        assertTrue(trough < -0.1f * pitch && trough > -0.3f * pitch, clip + " 過衝 " + trough);
        float previous = trough;
        for (int i = 1; i <= 20; i++) {
            float now = gun(clip, at + attack + swing + recover * i / 20.0f).rotationDeg.x - base;
            assertTrue(now >= previous - 0.02f && now <= 0.02f, clip + " 阻尼收回 " + now);
            previous = now;
        }
    }

    @Test
    void sprintOutPassesTheHoldPoseThenSettles() {
        BedrockKeyframeAnimator player =
            BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        player.transitionTo("sprint", 0.0f, true);
        player.setTimeSec(0.14f); // 弧線最低點
        float from = player.sampleCurrent().get("weapon_anchor").position.y;
        player.settleTo("idle", 0.16f);
        assertEquals(from, player.sampleCurrent().get("weapon_anchor").position.y, 1e-3f, "起點接續");
        float highest = from;
        for (int i = 0; i < 16; i++) {
            player.advanceCrossFadeOnly(0.01f);
            highest = Math.max(highest, player.sampleCurrent().get("weapon_anchor").position.y);
        }
        float rest = gun("idle", 0.0f).position.y;
        assertTrue(highest > rest + 0.02f && highest < rest + 0.2f, "微幅過衝 " + highest);
        player.advanceCrossFadeOnly(0.02f);
        assertEquals(rest, player.sampleCurrent().get("weapon_anchor").position.y, 1e-3f);
    }
}
