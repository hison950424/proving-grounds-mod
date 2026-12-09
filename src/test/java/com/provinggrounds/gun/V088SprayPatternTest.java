package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.SprayView;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 《特戰英豪》式腰射彈道：垂直封頂、左右定點飄移與停留、回正、雙端決定性、槍身 40% 跟隨。 */
class V088SprayPatternTest {

    private static final Path RES = Path.of("src/main/resources");

    private static WeaponDefinition load(String id) throws IOException {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/" + id + ".json"))).getAsJsonObject();
        return GunDefinitionRegistry.parseWeaponJson(id, obj);
    }

    @Test
    void weaponJsonParametersMatchSpec() throws IOException {
        assertEquals(new SprayPattern.Profile(6.5f, 1.15f, 3.8f, 240, 460, 18.0f, 340, 5),
            load("m416").ballisticsProfile().spray());
        assertEquals(new SprayPattern.Profile(3.2f, 0.95f, 1.6f, 200, 380, 14.0f, 220, 3),
            load("glock_17").ballisticsProfile().spray());
    }

    @Test
    void profileSurvivesNetworkSync() throws IOException {
        var bp = load("m416").ballisticsProfile();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        bp.write(buf);
        assertEquals(bp, WeaponDefinition.BallisticsHeatProfile.read(buf));
        assertEquals(0, buf.readableBytes());
    }

    /** 每刻一發（50ms 以內視為連射）連射 n 發，回傳每發偏移。 */
    private static float[][] spray(WeaponDefinition def, int shots, int ticksPerShot, SprayPattern.State start) {
        float[][] out = new float[shots][];
        SprayPattern.State s = start;
        for (int i = 0; i < shots; i++) {
            SprayPattern.Shot shot = SprayPattern.fire(s, 1000L + (long) i * ticksPerShot,
                def.ballisticsProfile().spray(), def.fireIntervalMs());
            out[i] = new float[] {shot.pitch(), shot.yaw()};
            s = shot.next();
        }
        return out;
    }

    @Test
    void firstShotIsExactAndPitchCaps() throws IOException {
        WeaponDefinition m416 = load("m416");
        float[][] r = spray(m416, 40, 2, null);
        assertEquals(0f, r[0][0], 1e-6f);
        assertEquals(0f, r[0][1], 1e-6f);
        assertEquals(1.15f, r[1][0], 1e-5f);
        for (int i = 1; i < r.length; i++) assertTrue(r[i][0] >= r[i - 1][0] - 1e-6f, "垂直只上不下");
        assertEquals(6.5f, r[r.length - 1][0], 1e-5f, "封頂");
    }

    @Test
    void yawDriftsToFixedPointsHoldsAndSwitches() throws IOException {
        WeaponDefinition m416 = load("m416");
        float[][] r = spray(m416, 200, 2, null);
        int holdsLeft = 0, holdsRight = 0, flips = 0;
        float prevDir = 0f;
        for (int i = 1; i < r.length; i++) {
            assertTrue(Math.abs(r[i][1]) <= 3.8f + 1e-5f, "不超過定點");
            if (Math.abs(r[i][1] - 3.8f) < 1e-5f && Math.abs(r[i - 1][1] - 3.8f) < 1e-5f) holdsRight++;
            if (Math.abs(r[i][1] + 3.8f) < 1e-5f && Math.abs(r[i - 1][1] + 3.8f) < 1e-5f) holdsLeft++;
            float d = Math.signum(r[i][1] - r[i - 1][1]);
            if (d != 0f && prevDir != 0f && d != prevDir) flips++;
            if (d != 0f) prevDir = d;
            // 每發最多橫移 18°/s × 射速間隔
            assertTrue(Math.abs(r[i][1] - r[i - 1][1]) <= 18.0f * m416.fireIntervalMs() / 1000.0 + 1e-4);
        }
        assertTrue(holdsLeft > 0 && holdsRight > 0, "左右兩個定點都有鉗制停留");
        assertTrue(flips >= 3, "不定時換向");
    }

    @Test
    void serverAndClientPredictionAreIdentical() throws IOException {
        WeaponDefinition glock = load("glock_17");
        float[][] a = spray(glock, 60, 3, null);
        float[][] b = spray(glock, 60, 3, null);
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i][0], b[i][0], 0f);
            assertEquals(a[i][1], b[i][1], 0f);
        }
        // 客戶端預測器與伺服器走同一個狀態機
        SprayView view = new SprayView();
        SprayPattern.State server = null;
        for (int i = 0; i < 30; i++) {
            long tick = 500L + i * 3L;
            SprayPattern.Shot s = SprayPattern.fire(server, tick, glock.ballisticsProfile().spray(), glock.fireIntervalMs());
            server = s.next();
            SprayPattern.Shot c = view.onShotSent("0:glock_17", null, tick, 10_000L + i * 150L,
                glock.ballisticsProfile().spray(), glock.fireIntervalMs());
            assertEquals(s.pitch(), c.pitch(), 0f);
            assertEquals(s.yaw(), c.yaw(), 0f);
        }
    }

    @Test
    void recoveryReturnsToZeroAfterRecoveryTime() throws IOException {
        WeaponDefinition m416 = load("m416");
        var p = m416.ballisticsProfile().spray();
        SprayPattern.State s = null;
        for (int i = 0; i < 12; i++) s = SprayPattern.fire(s, 100L + i * 2L, p, m416.fireIntervalMs()).next();
        double iv = m416.fireIntervalMs();
        SprayPattern.State half = SprayPattern.settle(s, iv + 170, p, iv);
        assertTrue(half.pitch() > 0f && half.pitch() < s.pitch(), "回正途中");
        SprayPattern.State done = SprayPattern.settle(s, iv + 341, p, iv);
        assertEquals(0f, done.pitch(), 0f);
        assertEquals(0f, done.yaw(), 0f);
        // 停火超過回正時間後再開火：首發又是準的
        SprayPattern.Shot again = SprayPattern.fire(s, s.lastShotTick() + 9L, p, iv);
        assertEquals(0f, again.pitch(), 0f);
        assertEquals(0f, again.yaw(), 0f);
    }

    @Test
    void rotateInViewMatchesFirstPersonMatrix() {
        float viewYaw = 37f, viewPitch = -12f, pUp = 4.2f, yRight = -2.7f;
        Vec3 fwd = Vec3.directionFromRotation(viewPitch, viewYaw);
        Vec3 out = SprayPattern.rotateInView(fwd, viewYaw, viewPitch, pUp, yRight);
        // 相機空間同一套矩陣作用在 (0,0,-1)
        Vector3f cam = new Matrix4f().rotateY((float) Math.toRadians(-yRight)).rotateX((float) Math.toRadians(pUp))
            .transformDirection(new Vector3f(0, 0, -1));
        double yaw = Math.toRadians(viewYaw);
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 up = right.cross(fwd);
        Vec3 expect = right.scale(cam.x).add(up.scale(cam.y)).add(fwd.scale(-cam.z));
        assertEquals(0.0, out.distanceTo(expect), 2e-4); // JOML 為 float
        assertTrue(out.dot(up) > 0, "往上");
        assertTrue(out.dot(right) < 0, "yRight 為負＝往左");
        double ang = Math.toDegrees(Math.acos(Math.min(1.0, out.dot(fwd))));
        assertEquals(Math.hypot(pUp, yRight), ang, 0.05);
    }

    @Test
    void firstPersonFollowsFortyPercentWithRoll() throws IOException {
        WeaponDefinition m416 = load("m416");
        var p = m416.ballisticsProfile().spray();
        SprayView view = new SprayView();
        SprayPattern.Shot last = null;
        long now = 0L;
        for (int i = 0; i < 20; i++) {
            now = 1000L + i * 100L;
            last = view.onShotSent("0:m416", null, 200L + i * 2L, now, p, m416.fireIntervalMs());
        }
        SprayView.Pose pose = SprayView.Pose.ZERO;
        for (int f = 0; f < 60; f++) pose = view.update("0:m416", null, 238L, now, 0.016f, p, m416.fireIntervalMs(), 1f);
        SprayPattern.State settled = SprayPattern.settle(last.next(), 0, p, m416.fireIntervalMs());
        assertEquals(settled.pitch() * 0.40f, pose.pitchDeg(), 1e-4f);
        assertEquals(settled.yaw() * 0.40f, pose.yawDeg(), 1e-4f);
        assertEquals(pose.yawDeg() * 0.35f, pose.rollDeg(), 1e-5f);
        // 限速：一幀 16ms 最多轉 480°/s × 0.016
        SprayView fresh = new SprayView();
        fresh.onShotSent("0:m416", null, 300L, 5000L, p, m416.fireIntervalMs());
        SprayView.Pose one = fresh.update("0:m416", null, 300L, 5000L, 0.001f, p, m416.fireIntervalMs(), 1f);
        assertTrue(Math.abs(one.pitchDeg()) <= 0.48f + 1e-5f);
        // 開鏡（hipMix 0）阻尼回正
        SprayView.Pose ads = pose;
        for (int f = 0; f < 120; f++) ads = view.update("0:m416", null, 238L, now, 0.016f, p, m416.fireIntervalMs(), 0f);
        assertEquals(0f, ads.pitchDeg(), 1e-5f);
    }
}
