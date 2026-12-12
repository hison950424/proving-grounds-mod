package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.TickProgressClock;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12：
 *   - 換彈／拉機柄進度逐渲染幀連續前進（伺服器封包抵達時間抖動也不會停格或跳格）；
 *   - 換彈結束時右手跟槍身同步回正：槍身端平那一刻右手已回到握把原位。
 */
class V111FrameRateAnimAndHandReturnTest {

    @Test
    void reloadProgressAdvancesEveryFrameAtAnyRefreshRate() {
        for (int fps : new int[]{60, 144, 240}) {
            TickProgressClock clock = new TickProgressClock();
            Random jitter = new Random(fps);
            int total = 44;
            float dt = 1.0f / fps, time = 0.0f, previous = 0.0f;
            float nominal = dt * 20.0f / total;   // 每幀應前進的進度
            int done = 0;
            float nextPacket = 0.05f;
            while (done < total - 1) {
                float p = clock.update(total - done, total, dt);
                if (time > 0.0f) {
                    float step = p - previous;
                    assertTrue(step > nominal * 0.45f && step < nominal * 1.55f, fps + "fps 第 " + time + " 秒跳格 " + step / nominal);
                }
                previous = p;
                time += dt;
                if (time >= nextPacket) {   // 伺服器每 50ms 倒數一次，封包抵達時間抖動 ±20ms
                    done++;
                    nextPacket = (done + 1) * 0.05f + (jitter.nextFloat() - 0.5f) * 0.04f;
                }
            }
            assertTrue(Math.abs(previous * total - done) < 1.5f, fps + "fps 與伺服器進度差太多 " + (previous * total - done));
        }
    }

    @Test
    void reloadClockHoldsWhenServerStallsAndRestartsCleanly() {
        TickProgressClock clock = new TickProgressClock();
        float p = 0.0f;
        for (int i = 0; i < 240; i++) p = clock.update(34, 44, 1.0f / 60.0f);   // 伺服器停在第 10 tick
        assertTrue(p * 44 <= 12.01f, "伺服器停住時不可自己跑完：" + p * 44);
        assertTrue(clock.update(44, 44, 1.0f / 60.0f) < 0.02f, "新的一次換彈要從頭開始");
        assertTrue(clock.update(14, 44, 1.0f / 60.0f) * 44 >= 29.9f, "落後太多要直接追上");
    }

    @Test
    void rightHandIsHomeTheMomentTheGunLevelsOut() {
        for (String weapon : List.of("glock_17", "m416")) {
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            var idle = anim.evaluateClip("idle", 0f);
            Vector3f restPalm = relative(idle).getTranslation(new Vector3f());
            float restRoll = idle.get("weapon_anchor").rotationDeg.z;
            for (String clip : List.of("reload_tactical", "reload_empty")) {
                float len = anim.getClip(clip).animationLength();
                // 最後一段回正：從尾端往前找到槍身還側著 15° 以上的最後時刻，再往後找第一次端平（1.5° 內）
                float lastTilted = 0f;
                for (float t = 0f; t <= len; t += 1f / 480f) {
                    if (Math.abs(roll(anim, clip, t) - restRoll) > 15f) lastTilted = t;
                }
                float level = lastTilted;
                while (level < len && Math.abs(roll(anim, clip, level) - restRoll) > 1.5f) level += 1f / 480f;
                float away = relative(anim.evaluateClip(clip, lastTilted)).getTranslation(new Vector3f()).distance(restPalm);
                float atLevel = relative(anim.evaluateClip(clip, level + 1f / 120f)).getTranslation(new Vector3f()).distance(restPalm);
                String at = weapon + " " + clip;
                assertTrue(away > 0.3f, at + " 回正途中右手應還在滑回的路上 " + away);
                assertTrue(atLevel < 0.15f, at + " 槍身端平時右手還沒回位，差 " + atLevel + " px（t=" + level + "）");
            }
        }
    }

    private static float roll(BedrockKeyframeAnimator anim, String clip, float t) {
        return anim.evaluateClip(clip, t).get("weapon_anchor").rotationDeg.z;
    }

    /** 右手在槍身局部座標的姿勢。 */
    private static Matrix4f relative(Map<String, BedrockKeyframeAnimator.BonePose> poses) {
        return bone(poses.get("weapon_anchor")).invert().mul(bone(poses.get("right_arm")));
    }

    private static Matrix4f bone(BedrockKeyframeAnimator.BonePose p) {
        return new Matrix4f().translate(p.position)
            .rotateZ((float) Math.toRadians(p.rotationDeg.z))
            .rotateY((float) Math.toRadians(p.rotationDeg.y))
            .rotateX((float) Math.toRadians(p.rotationDeg.x));
    }
}
