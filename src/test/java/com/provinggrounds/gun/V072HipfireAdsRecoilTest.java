package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.registry.PgDataComponents;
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

/** 腰射置中（槍管指向畫面中央）與腰射／開鏡雙軌後座。 */
class V072HipfireAdsRecoilTest {

    private static final Path RES = Path.of("src/main/resources");

    private static WeaponDefinition glock() throws IOException {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject();
        return GunDefinitionRegistry.parseWeaponJson("glock_17", obj);
    }

    /** 腰射彈道線在前方 distance 格處相對螢幕中心的偏移（相機空間，+X 右、+Y 上）。 */
    private static Vector3f hipImpact(float side, float idleSec, float distance) throws IOException {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var w = anim.evaluateClip("idle", idleSec).get("weapon_anchor");
        Matrix4f root = new Matrix4f()
            .translate(w.position.x / 16.0f * side, w.position.y / 16.0f, w.position.z / 16.0f)
            .rotateZ((float) Math.toRadians(w.rotationDeg.z * side))
            .rotateY((float) Math.toRadians(w.rotationDeg.y * side))
            .rotateX((float) Math.toRadians(w.rotationDeg.x));
        var socket = glock().sockets().muzzlePos();
        Vector3f muzzle = root.transformPosition(new Vector3f(socket.x() * side, socket.y(), socket.z()));
        Vector3f dir = root.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f));
        return new Vector3f(dir).mul((-distance - muzzle.z) / dir.z).add(muzzle);
    }

    @Test
    void hipHoldSitsNearCentreAndBarrelConvergesOnTheViewLine() throws IOException {
        for (float side : new float[]{1.0f, -1.0f}) {
            for (float idleSec : new float[]{0.0f, 0.6f, 1.2f}) {
                assertTrue(Math.abs(hipImpact(side, idleSec, 5.0f).x) < 0.12f, "5 格左右偏移");
                assertTrue(Math.abs(hipImpact(side, idleSec, 5.0f).y) < 0.19f, "5 格上下偏移");
                Vector3f at20 = hipImpact(side, idleSec, 20.0f);
                assertTrue(Math.hypot(at20.x, at20.y) < 0.10, "20 格交會，實際 " + at20);
                // 交會點之後會偏到另一側（偏左上）；改版前是固定偏右下 0.30 格
                Vector3f at40 = hipImpact(side, idleSec, 40.0f);
                assertTrue(Math.hypot(at40.x, at40.y) < 0.40, "40 格，實際 " + at40);
            }
        }
        // 靠中央但不蓋住準心：照門高度（槍根上方 0.13m）仍低於螢幕中心
        var idle = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json")
            .evaluateClip("idle", 0.0f).get("weapon_anchor");
        assertEquals(2.20f, idle.position.x, 1e-3f);
        assertTrue(idle.position.y / 16.0f + 0.13f < -0.10f);
        assertEquals(WeaponTransformHelper.HIP_TOE_IN_DEG, idle.rotationDeg.y, 1e-3f);
    }

    private static WeaponDefinition sniper() throws IOException {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject();
        obj.addProperty("category", "SR");
        obj.remove("ballistics_profile");
        return GunDefinitionRegistry.parseWeaponJson("test_sniper", obj);
    }

    /** 以固定間隔連開 shots 發（半自動點射），回傳最後的狀態。 */
    private static PgDataComponents.RecoilHeat tap(WeaponDefinition def, int shots, int gapTicks) {
        PgDataComponents.RecoilHeat state = null;
        for (int i = 0; i < shots; i++) {
            state = RecoilAccumulation.afterShot(state, 1000L + (long) i * gapTicks, def.ballisticsProfile().recoil(), 1.0f);
        }
        return state;
    }

    @Test
    void semiAutoRapidTapsAccumulateUpToTheCap() throws IOException {
        WeaponDefinition def = glock();
        var tracks = def.ballisticsProfile().recoil();
        float previous = 0.0f;
        for (int shots = 1; shots <= 12; shots++) {
            float value = tap(def, shots, 5).value(); // 0.25 秒一發，短於 0.35 秒冷卻
            assertTrue(value >= previous && value <= 1.0f, "累積單調且不超過 1");
            previous = value;
        }
        assertEquals(1.0f, previous, 1e-6f);
        assertEquals(0.36f, tap(def, 2, 7).value(), 1e-6f); // 7 tick＝0.35 秒剛好不衰減
        assertEquals(tracks.perShot(), tap(def, 8, 20).value(), 1e-6f); // 慢慢打（1 秒一發）不累積
    }

    @Test
    void accumulationCoolsLinearlyToZeroAndSurvivesOddClocks() throws IOException {
        WeaponDefinition def = glock();
        var tracks = def.ballisticsProfile().recoil();
        var full = tap(def, 12, 5);
        long last = full.lastShotTick();
        assertEquals(1.0f, RecoilAccumulation.cooled(full, last + 7, tracks), 1e-6f);
        assertEquals(0.7f, RecoilAccumulation.cooled(full, last + 10, tracks), 1e-5f); // 超過冷卻 0.15 秒 × 2.0
        assertEquals(0.5f, RecoilAccumulation.cooled(full, last + 12, tracks), 1e-5f);
        assertEquals(0.0f, RecoilAccumulation.cooled(full, last + 17, tracks), 1e-5f);
        assertEquals(0.0f, RecoilAccumulation.cooled(full, last - 100, tracks), 1e-6f, "遊戲刻倒退（換世界）");
        assertEquals(0.0f, RecoilAccumulation.cooled(null, 5, tracks), 1e-6f);
    }

    @Test
    void hipSpreadGrowsOmnidirectionallyWithAccumulation() throws IOException {
        WeaponDefinition def = glock();
        var stats = def.computeEffectiveStats(java.util.List.of());
        double base = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false);
        double cold = RecoilAccumulation.hipSpreadDeg(def, stats, base, 0.0f);
        double half = RecoilAccumulation.hipSpreadDeg(def, stats, base, 0.5f);
        double full = RecoilAccumulation.hipSpreadDeg(def, stats, base, 1.0f);
        assertEquals(base * 0.35 * RecoilAccumulation.HIP_SPREAD_MULTIPLIER, cold, 1e-5);
        assertEquals(base * 2.5 * RecoilAccumulation.HIP_SPREAD_MULTIPLIER, full, 1e-5);
        assertTrue(cold < half && half < full);
        assertEquals(full, RecoilAccumulation.hipSpreadDeg(def, stats, base, 7.0f), 1e-6, "上限鎖定");

        // 圓錐散布：上下左右四個方向都擴到接近上限
        java.util.Random rng = new java.util.Random(7L);
        double up = 0, down = 0, left = 0, right = 0;
        for (int i = 0; i < 4000; i++) {
            Vec3 d = PgBulletBallistics.applyConeSpread(new Vec3(0, 0, -1), full, rng);
            up = Math.max(up, d.y);
            down = Math.min(down, d.y);
            right = Math.max(right, d.x);
            left = Math.min(left, d.x);
        }
        double limit = Math.sin(Math.toRadians(full)) * 0.85;
        assertTrue(up > limit && right > limit && -down > limit && -left > limit);
    }

    @Test
    void sniperHipFireIsAlwaysAtMaximumSpread() throws IOException {
        WeaponDefinition def = sniper();
        var stats = def.computeEffectiveStats(java.util.List.of());
        double standing = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false);
        double prone = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, true, false, false, false);
        double max = stats.hipSpread() * 2.5 * RecoilAccumulation.HIP_SPREAD_MULTIPLIER;
        for (float heat : new float[]{0.0f, 0.3f, 1.0f}) {
            assertEquals(max, RecoilAccumulation.hipSpreadDeg(def, stats, standing, heat), 1e-5);
            assertEquals(max, RecoilAccumulation.hipSpreadDeg(def, stats, prone, heat), 1e-5, "趴下也不能盲狙");
        }
        double ads = PgBulletBallistics.computeSpreadDeg(def, stats, true, false, false, false, false, false);
        assertTrue(ads < max / 10.0, "開鏡不受影響");
    }

    @Test
    void adsClimbRaisesTheViewUpToTheCapThenSettlesBack() {
        AdsClimb climb = new AdsClimb();
        float xRot = 10.0f;
        for (int shot = 0; shot < 12; shot++) {
            climb.kick(0.9f, 6.0f);
            for (int f = 0; f < 9; f++) xRot = climb.frame(xRot, 1.0f / 60.0f, f / 60.0f);
        }
        assertEquals(4.0f, xRot, 0.05f, "往上抬 6 度後封頂");
        for (int f = 0; f < 240; f++) xRot = climb.frame(xRot, 1.0f / 60.0f, 0.15f + f / 60.0f);
        assertEquals(10.0f, xRot, 0.01f, "停火回到原本視角");
        assertEquals(0.0f, climb.totalDeg(), 1e-6f);
    }

    @Test
    void pullingTheMouseDownIsNotUndoneByRecovery() {
        AdsClimb climb = new AdsClimb();
        float xRot = 0.0f;
        climb.kick(3.0f, 6.0f);
        for (int f = 0; f < 60; f++) xRot = climb.frame(xRot, 1.0f / 60.0f, 0.0f);
        assertEquals(-3.0f, xRot, 0.01f);
        xRot += 3.0f; // 玩家自己壓回原位
        for (int f = 0; f < 120; f++) xRot = climb.frame(xRot, 1.0f / 60.0f, 1.0f);
        assertEquals(0.0f, xRot, 0.01f, "不會再被往下拉");
    }

    @Test
    void adsSpreadStaysTinyCompared() throws IOException {
        WeaponDefinition def = glock();
        var stats = def.computeEffectiveStats(java.util.List.of());
        double ads = PgBulletBallistics.computeSpreadDeg(def, stats, true, false, false, false, false, false);
        double hip = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false);
        assertEquals(0.25, ads, 1e-6);
        assertTrue(ads < RecoilAccumulation.hipSpreadDeg(def, stats, hip, 0.0f), "比腰射首發還準");
    }

    @Test
    void recoilTracksComeFromWeaponJsonAndSurviveNetworkSync() throws IOException {
        var tracks = glock().ballisticsProfile().recoil();
        assertEquals(new WeaponDefinition.RecoilTracks(0.35f, 2.5f, 0.18f, 350, 2.0f, 6.0f), tracks);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        glock().ballisticsProfile().write(buf);
        assertEquals(glock().ballisticsProfile(), WeaponDefinition.BallisticsHeatProfile.read(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void visualFireKickNeverBendsTheBallisticLine() throws IOException {
        var anim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        var idle = anim.evaluateClip("idle", 0.0f);
        for (float ads : new float[]{0.0f, 1.0f}) {
            var params = ProceduralBlendLayer.Params.forGlock17(ads, 0.03f, 1.5f, false);
            var delta = ProceduralBlendLayer.fireDelta(anim, "fire", 0.03f);
            var shown = ProceduralBlendLayer.apply(idle, params, delta).get("weapon_anchor");
            var still = ProceduralBlendLayer.apply(idle, params, java.util.Map.of()).get("weapon_anchor");
            var aim = ProceduralBlendLayer.ballisticWeaponPose(shown, idle, params, delta);
            assertEquals(0.0f, still.position.distance(aim.position), 1e-4f);
            assertEquals(0.0f, still.rotationDeg.distance(aim.rotationDeg), 1e-4f);
        }
    }

    @Test
    void firingPathKeepsTheTwoTracksSeparate() throws IOException {
        String service = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/PgWeaponFireService.java"));
        assertTrue(service.contains("MuzzleLine line = MuzzleLine.alongView(aimYaw, aimPitch);"), "腰射與開鏡同走視角中心");
        assertTrue(service.contains("if (!ads) {") && service.contains("RecoilAccumulation.hipSpreadDeg("), "只有腰射吃累積散射");
        assertTrue(service.contains("RecoilAccumulation.addShot(held, def, tick, perShotScale)"), "每次開火都累積");
        String input = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunInput.java"));
        // 2026-12 使用者改規格：腰射與開鏡共用同一套視角後座
        assertTrue(input.contains("ADS_RECOIL.onShot(") && !input.contains("if (isAds) {"), "視角後座不分腰射開鏡");
        assertTrue(!input.contains("triggerCameraMicroShake(-0.22f"), "鏡頭震動只留橫滾");
        assertTrue(input.indexOf("player.setYRot(") == input.lastIndexOf("player.setYRot(")
            && input.contains("float dy = kick.yawRightDeg();"), "只有視角後座左右轉鏡頭");
    }
}
