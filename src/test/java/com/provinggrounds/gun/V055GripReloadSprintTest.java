package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證：
 *   1. 腰射槍口朝正前方；衝刺／步行／待機雙手與槍身握持點相對靜止（含軌道混成期間）
 *   2. 換彈與上膛時右手剛性鎖定、彈匣沿彈匣井軸向、75% 停頓、拉滑套左手 1:1、快速復進
 *   3. 開火後 15 tick 禁跑計時
 */
public class V055GripReloadSprintTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";

    private final BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(GLOCK);

    private Map<String, BedrockKeyframeAnimator.BonePose> at(String clip, float t) {
        return anim.evaluateClip(clip, t);
    }

    /** 手臂位置換算到槍身局部座標：數值不變代表手沒有離開握持點。 */
    private static Vector3f inGunSpace(Map<String, BedrockKeyframeAnimator.BonePose> poses, String arm) {
        var w = poses.get("weapon_anchor");
        return new Matrix4f()
            .translate(w.position.x, w.position.y, w.position.z)
            .rotateZ((float) Math.toRadians(w.rotationDeg.z))
            .rotateY((float) Math.toRadians(w.rotationDeg.y))
            .rotateX((float) Math.toRadians(w.rotationDeg.x))
            .invert()
            .transformPosition(new Vector3f(poses.get(arm).position));
    }

    private void assertHandsOnGrip(Map<String, BedrockKeyframeAnimator.BonePose> poses, List<String> arms, String where) {
        for (String arm : arms) {
            float drift = inGunSpace(poses, arm).distance(inGunSpace(at("idle", 0.0f), arm));
            assertTrue(drift < 0.1f, where + " " + arm + " 偏離握持點 " + drift + " px");
        }
    }

    @Test
    void hipFirePointsStraightForwardAndRightHandSitsOnGripCentreline() {
        var idle = at("idle", 0.0f);
        assertEquals(0.42f, idle.get("weapon_anchor").rotationDeg.y, 1e-3f, "腰射偏航：槍管微內傾指向畫面中央");
        assertEquals(0.0f, idle.get("weapon_anchor").rotationDeg.z, 1e-3f, "腰射橫滾");
        float lateral = inGunSpace(idle, "right_arm").x;
        assertTrue(lateral > 0.2f && lateral < 0.4f, "右手應在握把中線略偏右: " + lateral);
    }

    @Test
    void sprintWalkIdleKeepBothHandsLockedToTheGun() {
        for (String clip : List.of("idle", "walk", "sprint")) {
            float length = anim.getClip(clip).animationLength();
            for (int i = 0; i <= 40; i++) {
                float t = length * i / 40.0f;
                assertHandsOnGrip(at(clip, t), List.of("right_arm", "left_arm"), clip + "@" + t);
            }
        }
        // 衝刺改為戰術收槍（High-Ready）：槍身整體轉向，握姿鎖定由上面的 assertHandsOnGrip 保證
        for (int i = 0; i <= 40; i++) {
            var now = at("sprint", anim.getClip("sprint").animationLength() * i / 40.0f).get("weapon_anchor");
            var rest = at("idle", 0.0f).get("weapon_anchor");
            assertEquals(20.0f, now.rotationDeg.y - rest.rotationDeg.y, 4.2f, "衝刺偏航只隨擺錘慣性擺動（±4°）");
            assertEquals(12.0f, now.rotationDeg.z - rest.rotationDeg.z, 5.7f, "衝刺橫滾只隨擺錘擺動（±5.5°）");
        }
        assertTrue(at("idle", 0.0f).get("right_arm").rotationDeg.x <= 15.0f, "平行滿握：右前臂接近槍身軸線");
    }

    @Test
    void crossFadeBetweenSprintAndIdleCannotSeparateHands() {
        BedrockKeyframeAnimator player = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        player.transitionTo("sprint", 0.12f, false);
        for (String next : List.of("sprint", "idle", "walk", "sprint")) {
            player.transitionTo(next, 0.12f, false);
            for (int i = 0; i < 12; i++) {
                var locked = ProceduralBlendLayer.lockHandsToWeapon(
                    player.advance(1.0f / 60.0f), at("idle", 0.0f), player.currentState());
                assertHandsOnGrip(locked, List.of("right_arm", "left_arm"), "混成到 " + next);
            }
        }
    }

    @Test
    void rightHandStaysRigidThroughReloadAndChambering() {
        for (int i = 0; i <= 200; i++) {
            float t = anim.getClip("equip").animationLength() * i / 200.0f;
            assertHandsOnGrip(at("equip", t), List.of("right_arm"), "equip@" + t);
        }
        // 換彈（2026-12 第四版）：右手掌心只沿槍身 +X 平移到握把右側外緣（產生器 reload_palm_clearance 依 geo 算出 1.80 px（手臂截面 0.56）：
        // 手掌＋前臂零穿模再留 0.05 px），高度與前後位置不離開握把；絕不往左滑（零穿模本身由 V100 對 geo 方塊逐點驗證）
        Vector3f idleGrip = inGunSpace(at("idle", 0.0f), "right_arm");
        for (String clip : List.of("reload_tactical", "reload_empty")) {
            float length = anim.getClip(clip).animationLength();
            for (int i = 0; i <= 200; i++) {
                float t = length * i / 200.0f;
                Vector3f d = inGunSpace(at(clip, t), "right_arm").sub(idleGrip);
                assertTrue(Math.abs(d.y) < 0.1f && Math.abs(d.z) < 0.1f, clip + "@" + t + " 右手離開握把 " + d);
                assertTrue(d.x >= -0.02f && d.x <= GLOCK_RELOAD_PALM_OUTWARD + 0.02f, clip + "@" + t + " 右手只往握把右側外緣平移 " + d.x);
            }
            assertEquals(GLOCK_RELOAD_PALM_OUTWARD, inGunSpace(at(clip, length * 0.5f), "right_arm").x - idleGrip.x, 0.02f,
                clip + " 中段掌心貼握把右側外緣");
        }
    }

    /** Glock 換彈掌心沿槍身 +X 的外移量（px）＝產生器 RELOAD_PALM_OUTWARD["glock_17"]。 */
    static final float GLOCK_RELOAD_PALM_OUTWARD = 1.80f;   // 2026-12 手臂截面 0.72→0.56 後重算（舊 2.15）

    @Test
    void magazineTravelsAlongTheWellAxisWithPauseBeforeTheSlap() {
        for (String clip : List.of("reload_tactical", "reload_empty")) {
            float length = anim.getClip(clip).animationLength();
            for (int i = 0; i <= 300; i++) {
                float t = length * i / 300.0f;
                Vector3f p = at(clip, t).get("magazine").position;
                // 插匣 Magwell Indexing（v0.87）：只有新彈匣上來到側滑對正完成前可以帶 0.35 px 側偏
                boolean tactical = clip.equals("reload_tactical");
                float gone = tactical ? 0.42f : 0.56f, insert = tactical ? 0.65f : 1.00f;
                boolean indexing = t > gone && t < insert + 0.036f;
                // 戰術換彈 L 型雙彈匣交接（2026-12）：0.52～0.585 手腕帶著兩支彈匣轉 90°，這段舊彈匣不在井軸上
                if (tactical && t > 0.515f && t < 0.590f) continue;
                assertEquals(0.0f, p.x, indexing ? 0.351f : 1e-3f, clip + " 彈匣不得左右偏");
                assertEquals(p.y * -0.3827f, p.z * 0.9239f, 2e-3f, clip + " 彈匣須沿彈匣井軸向");
            }
        }
        // 插到 75%（剩 0.93 px）後停住，再一次拍到底
        for (float[] window : new float[][]{{0.722f, 0.808f}, {1.082f, 1.188f}}) {
            String clip = window[0] < 1.0f ? "reload_tactical" : "reload_empty";
            assertTrue(window[1] - window[0] >= 0.08f, "停頓時間");
            float a = at(clip, window[0]).get("magazine").position.length();
            float b = at(clip, window[1]).get("magazine").position.length();
            assertEquals(0.93f, a, 0.03f, clip);
            assertEquals(a, b, 0.01f, clip + " 停頓中彈匣不動");
        }
        assertEquals(0.0f, at("reload_tactical", 0.832f).get("magazine").position.length(), 1e-3f);
        assertEquals(0.0f, at("reload_empty", 1.216f).get("magazine").position.length(), 1e-3f);
        float seatedY = at("reload_empty", 1.216f).get("weapon_anchor").position.y;
        assertTrue(at("reload_empty", 1.246f).get("weapon_anchor").position.y - seatedY > 0.7f, "鎖定後槍身上彈");
    }

    @Test
    void slideRackIsBoundOneToOneWithTheSupportHandAndSnapsShutFast() {
        assertRack("reload_empty", 1.465f, 1.595f, 1.60f, 1.65f);
        assertRack("equip", 0.385f, 0.515f, 0.52f, 0.57f);
    }

    @Test
    void rackingTiltsTheGunInwardAndTheSupportHandComesFromTheLeft() {
        for (var sample : List.of(Map.entry("reload_empty", 1.50f), Map.entry("equip", 0.43f))) {
            var poses = at(sample.getKey(), sample.getValue());
            float roll = poses.get("weapon_anchor").rotationDeg.z;
            assertTrue(roll >= 35.0f && roll <= 45.0f, sample.getKey() + " 向內傾角: " + roll);
            assertTrue(inGunSpace(poses, "left_arm").x < -1.0f, sample.getKey() + " 左手應在槍的左側");
        }
    }

    private void assertRack(String clip, float from, float to, float release, float closed) {
        var start = at(clip, from);
        Vector3f palm = inGunSpace(start, "left_arm").sub(0.0f, 0.0f, start.get("slide").position.z);
        for (int i = 0; i <= 30; i++) {
            float t = from + (to - from) * i / 30.0f;
            var poses = at(clip, t);
            Vector3f now = inGunSpace(poses, "left_arm").sub(0.0f, 0.0f, poses.get("slide").position.z);
            assertTrue(now.distance(palm) < 0.08f, clip + "@" + t + " 左手與滑套脫節 " + now.distance(palm));
        }
        assertTrue(at(clip, release).get("slide").position.z > 2.0f, clip + " 拉到底定格");
        assertEquals(0.0f, at(clip, closed).get("slide").position.z, 1e-3f, clip + " 復進");
        assertTrue(closed - release <= 0.0601f, "復進需在 0.06 秒內");
    }

    @Test
    void bunchedShotPacketsAllCountButSustainedRateIsStillCapped() {
        FireRateGate gate = new FireRateGate();
        UUID id = UUID.randomUUID();
        long interval = 100_000_000L;
        // 連射中三發封包因抖動擠在同一瞬間
        assertTrue(gate.tryAcquire(id, 1_000_000_000L, interval));
        assertTrue(gate.tryAcquire(id, 1_000_000_001L, interval));
        assertTrue(gate.tryAcquire(id, 1_000_000_002L, interval));
        assertFalse(gate.tryAcquire(id, 1_000_000_003L, interval), "超出容許量要擋下");
        // 每毫秒都嘗試一秒鐘：成立次數仍受射速限制
        int accepted = 0;
        for (long t = 2_000_000_000L; t < 3_000_000_000L; t += 1_000_000L) {
            if (gate.tryAcquire(id, t, interval)) accepted++;
        }
        assertTrue(accepted >= 10 && accepted <= 12, "一秒成立 " + accepted);
        // 慢射速武器不得因容許量而瞬間連發兩發以上
        FireRateGate slow = new FireRateGate();
        assertTrue(slow.tryAcquire(id, 0L, 1_500_000_000L));
        assertFalse(slow.tryAcquire(id, 1_000_000L, 1_500_000_000L));
    }

    @Test
    void muzzleSmokeStaysSmallFaintAndShortLived() {
        assertTrue(MuzzleSmokeCurve.LIFE_MS <= 300L);
        assertTrue(MuzzleSmokeCurve.alpha(0.0f, 1.0f, 0.0f) <= 0.25f);
        assertTrue(MuzzleSmokeCurve.alpha(0.0f, 1.0f, 1.0f) < 0.08f, "開鏡時更淡");
        assertEquals(0.0f, MuzzleSmokeCurve.alpha(1.0f, 1.0f, 0.0f));
        assertTrue(MuzzleSmokeCurve.radius(1.0f) <= 0.05f);
    }

    @Test
    void reloadSoundMarksLineUpWithTheKeyframes() {
        float tactical = ReloadTimeline.TACTICAL_LENGTH_SEC;
        float empty = ReloadTimeline.EMPTY_LENGTH_SEC;
        assertEquals(tactical, anim.getClip("reload_tactical").animationLength(), 1e-3f);
        assertEquals(empty, anim.getClip("reload_empty").animationLength(), 1e-3f);
        assertEquals(0.0f, at("reload_tactical", ReloadTimeline.MAG_SLAP * tactical).get("magazine").position.length(), 0.06f);
        assertEquals(0.0f, at("reload_empty", ReloadTimeline.MAG_SLAP * empty).get("magazine").position.length(), 0.06f);
        assertEquals(3.7f, at("reload_tactical", ReloadTimeline.MAG_INSERT_TACTICAL * tactical).get("magazine").position.length(), 0.1f);
        assertEquals(3.7f, at("reload_empty", ReloadTimeline.MAG_INSERT_EMPTY * empty).get("magazine").position.length(), 0.1f);
        assertEquals(1.911f, at("reload_empty", ReloadTimeline.SLIDE_PULL * empty).get("slide").position.z, 0.05f);
        assertTrue(at("reload_empty", ReloadTimeline.SLIDE_SLAM * empty).get("slide").position.z < 2.0f);
        assertEquals(0.0f, at("equip", ReloadTimeline.EQUIP_SLIDE_PULL_SEC).get("slide").position.z, 0.05f);
        assertTrue(at("equip", ReloadTimeline.EQUIP_SLIDE_SLAM_SEC).get("slide").position.z < 1.6f);
    }

    @Test
    void shotsLockSprintForFifteenTicksAndEachShotRestartsTheTimer() {
        SprintLockout lock = new SprintLockout(SprintLockout.LOCK_TICKS);
        UUID id = UUID.randomUUID();
        assertEquals(15, SprintLockout.LOCK_TICKS);
        assertTrue(lock.filterSprint(true, id, 100), "沒開過槍可以跑");

        lock.onShot(id, 100);
        for (int t = 100; t < 115; t++) assertFalse(lock.filterSprint(true, id, t), "tick " + t + " 應禁跑");
        assertTrue(lock.filterSprint(true, id, 115), "滿 15 tick 恢復");

        lock.onShot(id, 200);
        lock.onShot(id, 210); // 連發刷新
        assertTrue(lock.isLocked(id, 224));
        assertFalse(lock.isLocked(id, 225));

        assertFalse(lock.filterSprint(false, id, 300), "解除衝刺的呼叫永遠照做");
        assertFalse(lock.isLocked(UUID.randomUUID(), 201), "只鎖開槍的人");
        assertFalse(lock.isLocked(id, 3), "重生後 tickCount 歸零不得卡住");
    }
}
