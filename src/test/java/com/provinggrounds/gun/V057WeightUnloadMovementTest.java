package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.AirInertia;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.core.MoveInputMath;
import com.provinggrounds.registry.PgDataComponents;
import io.netty.buffer.Unpooled;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 第一批：腰射持槍點、走路／靜走／空中慣性、長按 R 退彈、舉槍最高優先、武器重量。 */
class V057WeightUnloadMovementTest {

    private static final String ANIMS = "assets/provinggrounds/animations/glock_17.animation.json";

    private static BedrockKeyframeAnimator animator() {
        return BedrockKeyframeAnimator.loadFromResources(ANIMS);
    }

    @Test
    void hipHoldMovedForwardAndTowardCentre() {
        Vector3f p = animator().evaluateClip("idle", 0f).get("weapon_anchor").position;
        float inward = 1f - p.x / 4.16f;
        assertTrue(inward >= 0.45f && inward <= 0.50f, "向中心靠攏 45~50%：" + inward);
        float forwardMeters = (-p.z - 15.32f) / 16f;
        assertTrue(forwardMeters >= 0.04f && forwardMeters <= 0.06f, "往前 4~6 公分：" + forwardMeters);
    }

    @Test
    void quietWalkIsSameSpeedInEveryDirection() {
        float s = (float) Math.sqrt(0.5);
        float[][] dirs = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}, {s, s}, {-s, s}, {s, -s}, {-s, -s}};
        for (float speed : new float[]{0.6f, 1.0f}) {
            float sneak = speed == 1.0f ? 0.3f : 1.0f;
            for (float[] d : dirs) {
                float[] in = MoveInputMath.equalSpeedInput(d[0], d[1], speed);
                assertEquals(speed * 0.98f * sneak, MoveInputMath.vanillaOutputLength(in[0], in[1], sneak), 1e-4f);
            }
        }
    }

    @Test
    void sprintMomentumIsDroppedWhenSlowingDown() {
        double limit = MoveInputMath.steadySpeedLimit(0.6, 0.1);
        double[] v = MoveInputMath.clampHorizontal(0.12, 0.09, limit);
        assertEquals(limit, Math.hypot(v[0], v[1]), 1e-9);
        assertEquals(0.12 / 0.09, v[0] / v[1], 1e-9);
        assertArrayEquals(new double[]{0.01, 0.0}, MoveInputMath.clampHorizontal(0.01, 0.0, limit), 1e-12);
    }

    @Test
    void airInertiaSinksWhenRisingAndFloatsWhenFalling() {
        AirInertia rise = new AirInertia();
        AirInertia fall = new AirInertia();
        for (int i = 0; i < 20; i++) {
            rise.update(0.42f, false, 0.016f);
            fall.update(-0.6f, false, 0.016f);
        }
        assertTrue(rise.offsetPx() < -0.1f && rise.pitchDeg() < -0.3f);
        assertTrue(fall.offsetPx() > 0.1f && fall.pitchDeg() > 0.3f);
        assertTrue(Math.abs(rise.offsetPx()) <= AirInertia.MAX_OFFSET_PX);
        assertTrue(Math.abs(fall.pitchDeg()) <= AirInertia.MAX_PITCH_DEG);
        for (int i = 0; i < 120; i++) fall.update(-0.08f, true, 0.016f);
        assertEquals(0f, fall.offsetPx(), 0.01f);
    }

    @Test
    void airInertiaKeepsHandsRigidOnTheGun() {
        Map<String, BedrockKeyframeAnimator.BonePose> idle = animator().evaluateClip("idle", 0f);
        var moved = ProceduralBlendLayer.applyAirInertia(idle, -0.4f, -1.5f);
        for (String arm : new String[]{"right_arm", "left_arm"}) {
            float before = idle.get(arm).position.distance(idle.get("weapon_anchor").position);
            float after = moved.get(arm).position.distance(moved.get("weapon_anchor").position);
            assertEquals(before, after, 1e-3f);
        }
    }

    @Test
    void holdKeyGateSeparatesTapFromHold() {
        HoldKeyGate gate = new HoldKeyGate();
        assertEquals(HoldKeyGate.Action.NONE, gate.update(true, true, 1000));
        assertEquals(HoldKeyGate.Action.TAP, gate.update(false, false, 1200));
        assertEquals(HoldKeyGate.Action.NONE, gate.update(true, true, 2000));
        assertEquals(HoldKeyGate.Action.NONE, gate.update(true, false, 2399));
        assertEquals(HoldKeyGate.Action.HOLD, gate.update(true, false, 2400));
        assertEquals(HoldKeyGate.Action.NONE, gate.update(true, false, 3000));
        assertEquals(HoldKeyGate.Action.NONE, gate.update(false, false, 3100));
        assertEquals(HoldKeyGate.Action.TAP, gate.update(false, true, 3200), "兩次 tick 之間的極短點按");
    }

    @Test
    void unloadStateSurvivesCountdownAndNetworkAndClears() {
        PgDataComponents.GunState gun = new PgDataComponents.GunState(
            "glock_17", 18, "SEMI", 0, 0, false, Map.of(), true).withUnload(28, 28, true);
        PgDataComponents.GunState ticking = gun.withReload(20, 28, true);
        assertTrue(ticking.unloading());
        assertFalse(ticking.isReadyToFire());
        var buf = Unpooled.buffer();
        PgDataComponents.GunState.STREAM_CODEC.encode(buf, ticking);
        assertEquals(ticking, PgDataComponents.GunState.STREAM_CODEC.decode(buf));
        assertFalse(ticking.withoutReload().unloading());
        assertFalse(ticking.withoutReload().withReload(26, 26, false).unloading());
    }

    @Test
    void unloadClipsMatchServerTimingAndAudioCues() throws Exception {
        BedrockKeyframeAnimator a = animator();
        assertEquals(ReloadTimeline.UNLOAD_LENGTH_SEC, a.getClip("unload").animationLength(), 1e-3f);
        assertEquals(ReloadTimeline.UNLOAD_MAG_ONLY_LENGTH_SEC, a.getClip("unload_mag").animationLength(), 1e-3f);
        assertEquals(28, ReloadTimeline.unloadTicks(true));
        assertEquals(18, ReloadTimeline.unloadTicks(false));
        assertEquals(ProceduralBlendLayer.SLIDE_BLOWBACK_PX,
            a.evaluateClip("unload", 1.39f).get("slide").position.z, 1e-2f, "清膛後滑套鎖在後方");
        assertTrue(a.evaluateClip("unload", 0.58f).get("magazine").position.length() > 10f, "彈匣已抽離");
        JsonObject cues = JsonParser.parseString(Files.readString(Path.of("assets_src/audio_cues.json"))).getAsJsonObject();
        JsonObject unload = cues.getAsJsonObject("unload");
        assertEquals(ReloadTimeline.UNLOAD_MAG_RELEASE_SEC, unload.get("mag_release").getAsFloat(), 1e-3f);
        assertEquals(ReloadTimeline.UNLOAD_SLIDE_PULL_SEC, unload.get("slide_pull").getAsFloat(), 1e-3f);
        assertEquals(ReloadTimeline.UNLOAD_SLIDE_LOCK_SEC, unload.get("slide_slam").getAsFloat(), 1e-3f);
        assertFalse(cues.getAsJsonObject("unload_mag").has("slide_pull"));
    }

    @Test
    void weightScalesEveryHandlingTime() {
        assertEquals(0.24f, WeaponHandling.sprintInSec(1.0f), 1e-6f);
        for (float w = 0.6f; w <= 2.0f; w += 0.1f) {
            float in = WeaponHandling.sprintInSec(w);
            assertTrue(in >= 0.22f && in <= 0.35f);
            assertTrue(WeaponHandling.sprintOutSec(w) <= in);
        }
        assertEquals(26, WeaponHandling.scaleTicks(26, 1.0f));
        assertTrue(WeaponHandling.scaleTicks(26, 1.5f) > 26);
        assertTrue(WeaponHandling.adsSpeedPerSec(3, 1.5f) < WeaponHandling.adsSpeedPerSec(3, 1.0f));
        assertTrue(WeaponHandling.equipLockTicks(1.7f) > WeaponHandling.equipLockTicks(1.0f));
        assertEquals(17, WeaponHandling.equipLockTicks(1.0f));
        assertTrue(WeaponHandling.actionSoundPitch(1.5f) < 1f);
        assertEquals(0f, WeaponHandling.heavyCurve(0f), 1e-6f);
        assertEquals(1f, WeaponHandling.heavyCurve(1f), 1e-6f);
        assertTrue(WeaponHandling.heavyCurve(0.15f) < 0.05f, "起步沉重");
        for (WeaponCategory c : WeaponCategory.values()) {
            assertTrue(WeaponDefinition.AnimationProfile.defaultsFor(c).weightFactor() >= 1.0f);
        }
    }

    @Test
    void equipLockBlocksUntilFinished() {
        EquipLock lock = new EquipLock();
        UUID id = UUID.randomUUID();
        lock.lock(id, 100, WeaponHandling.equipLockTicks(1.0f));
        assertTrue(lock.isLocked(id, 100));
        assertTrue(lock.isLocked(id, 116));
        assertFalse(lock.isLocked(id, 117));
        assertFalse(lock.isLocked(id, 5), "重生後 tickCount 歸零");
        lock.lock(id, 200, 13);
        lock.clear(id);
        assertFalse(lock.isLocked(id, 201));
    }

    @Test
    void interruptedCrossFadeContinuesFromCurrentPose() {
        BedrockKeyframeAnimator a = animator();
        a.transitionTo("idle", 0f, true);
        a.transitionTo("sprint", 0.3f, false, true);
        Vector3f mid = new Vector3f(a.advance(0.15f).get("weapon_anchor").position);
        a.transitionTo("idle", 0.2f, false, true);
        Vector3f after = a.advance(0.0f).get("weapon_anchor").position;
        assertEquals(0f, mid.distance(after), 1e-3f);
    }
}
