package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.WallRaise;
import com.provinggrounds.ui.ClientGunAnim;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 2026-12 第三批：貼牆自動舉槍避讓（WallRaise）＋腰射實際著彈點準心（ImpactCrosshair）。
 */
class V107WallRaiseImpactCrosshairTest {

    private static float restDepth(String id) {
        BedrockGeoModel geo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + id + ".geo.json");
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
            "assets/provinggrounds/animations/" + id + ".animation.json");
        return ClientGunAnim.restMuzzleDepth(anim.evaluateClip("idle", 0f).get("weapon_anchor"), geo,
            new WeaponDefinition.Vec3f(0f, 0f, -0.5f), 1f);
    }

    @Test
    void triggerDistanceFollowsTheRealWeaponLength() {
        float m416 = WallRaise.triggerDistance(restDepth("m416"));
        float glock = WallRaise.triggerDistance(restDepth("glock_17"));
        assertTrue(m416 > glock + 0.2f, "步槍觸發距離較長: M416 " + m416 + " / Glock " + glock);
        assertTrue(glock > 0.6f && glock < 1.6f, "Glock 觸發距離合理 " + glock);
        assertTrue(m416 < 2.2f, "M416 觸發距離合理 " + m416);
    }

    @Test
    void raiseGrowsAsTheWallGetsCloser() {
        float trig = 1.2f;
        assertEquals(0f, WallRaise.targetFor(Float.POSITIVE_INFINITY, trig));
        assertEquals(0f, WallRaise.targetFor(1.3f, trig));
        float prev = 0f;
        for (float d = 1.19f; d >= 0f; d -= 0.05f) {
            float t = WallRaise.targetFor(d, trig);
            assertTrue(t >= prev - 1e-6f, "越近舉越高 @" + d);
            prev = t;
        }
        assertEquals(1f, WallRaise.targetFor(trig * WallRaise.FULL_RAISE_FRACTION, trig), 1e-5f, "貼近就舉到頂");
        // 舉到頂：槍口上仰、往上、往胸前收
        assertTrue(WallRaise.rotationDeg(1f).x > 40f);
        assertTrue(WallRaise.offsetPx(1f).y > 0f && WallRaise.offsetPx(1f).z > 0f);
    }

    @Test
    void raisesFastThenLowersWithTheSharedTenPercentOvershootCurve() {
        WallRaise r = new WallRaise();
        for (int i = 0; i < 12; i++) r.update(1f, 1f / 60f);
        assertTrue(r.value() > 0.9f, "0.2 秒內幾乎舉到頂 " + r.value());
        assertTrue(r.blocksAds(), "大幅舉起禁止開鏡");
        float min = 1f;
        float t = 0f;
        while (t < WallRaise.LOWER_SEC + 0.05f) {
            r.update(0f, 1f / 120f);
            min = Math.min(min, r.value());
            t += 1f / 120f;
        }
        assertEquals(0f, r.value(), 1e-5f, "放平鎖定在持槍姿勢");
        assertTrue(min < -0.05f && min > -0.15f, "過衝約 10%: " + min);
        assertFalse(r.blocksAds(), "放平後可以開鏡");
    }

    @Test
    void adsBlockHasHysteresis() {
        WallRaise r = new WallRaise();
        for (int i = 0; i < 60; i++) r.update(0.5f, 1f / 60f);
        assertTrue(r.blocksAds());
        for (int i = 0; i < 60; i++) r.update(0.3f, 1f / 60f);
        assertTrue(r.blocksAds(), "介於兩個門檻之間維持禁止，不來回閃");
        for (int i = 0; i < 60; i++) r.update(0.1f, 1f / 60f);
        assertFalse(r.blocksAds());
    }

    @Test
    void projectionPutsTheViewLineAtTheCenter() {
        double[] eye = {0, 64, 0}, f = {0, 0, -1}, u = {0, 1, 0}, rt = {1, 0, 0};
        float[] c = ImpactCrosshair.project(eye, f, u, rt, new double[]{0, 64, -30}, 70.5f, 480, 270);
        assertEquals(240f, c[0], 1e-3f);
        assertEquals(135f, c[1], 1e-3f);
        // 右上方的點落在畫面右上
        float[] p = ImpactCrosshair.project(eye, f, u, rt, new double[]{1, 65, -10}, 70.5f, 480, 270);
        assertTrue(p[0] > 240f && p[1] < 135f);
        double expectY = 135.0 * (1.0 - (1.0 / 10.0) / Math.tan(Math.toRadians(70.5 / 2)));
        assertEquals(expectY, p[1], 1e-3);
        // 相機後方不投影
        assertEquals(0f, ImpactCrosshair.project(eye, f, u, rt, new double[]{0, 64, 5}, 70.5f, 480, 270)[2]);
    }

    @Test
    void obstructionMeansTheBarrelStopsShortOfWhatYouAreLookingAt() {
        assertFalse(ImpactCrosshair.obstructed(Double.POSITIVE_INFINITY, 40, false, 0f), "槍管沒撞到東西");
        assertFalse(ImpactCrosshair.obstructed(39.8, 40, true, 0f), "打到同一面牆，只是腰射略偏");
        assertTrue(ImpactCrosshair.obstructed(1.2, 40, true, 0f), "槍口前面有轉角掩體");
        assertTrue(ImpactCrosshair.obstructed(12, Double.POSITIVE_INFINITY, true, 0f), "看天空但槍管打到掩體邊緣");
        assertTrue(ImpactCrosshair.obstructed(Double.POSITIVE_INFINITY, 40, false, 0.5f), "貼牆舉槍中");
    }

    @Test
    void crosshairEasesBackAndLocksOntoTheCenter() {
        float[] shown = {300f, 80f};
        for (int i = 0; i < 40; i++) shown = ImpactCrosshair.follow(shown, 240f, 135f, 240f, 135f, 1f / 60f);
        assertEquals(240f, shown[0], 0f, "完全重合中心");
        assertEquals(135f, shown[1], 0f);
        float[] moving = ImpactCrosshair.follow(new float[]{240f, 135f}, 300f, 135f, 240f, 135f, 1f / 60f);
        assertTrue(moving[0] > 240f && moving[0] < 300f, "平滑移到著彈點");
    }

    @Test
    void wiringKeepsHitscanServerSideAndBlocksAds() throws IOException {
        String hud = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunHudAndAds.java"));
        assertTrue(hud.contains("!com.provinggrounds.client.anim.WallRaise.LOCAL.blocksAds()"), "貼牆舉槍禁止開鏡");
        assertTrue(hud.contains("ClientGunAnim.currentMuzzleLine(lp)"), "準心沿伺服器同一條彈道線");
        assertTrue(hud.contains("renderBlockedMarker"), "槍口受阻提示");
        String anim = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertTrue(anim.contains("aimBase = ProceduralBlendLayer.applyWeaponOffsetAbout(Map.of(\"weapon_anchor\", aimBase)"),
            "舉槍時彈道跟著槍管");
    }
}
