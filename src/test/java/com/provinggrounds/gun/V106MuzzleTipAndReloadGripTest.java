package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.ui.ClientGunAnim;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 2026-12 第二批：
 * 1. 槍口火光／曳光起點＝每幀實際畫出的 3D 槍口尖端（muzzle_point 骨骼）：記錄時扣掉原版視角晃動、換到世界時
 *    讓它在世界 FOV 下投影到跟手持物 FOV 下同一個畫面位置；邏輯命中射線不碰這裡。
 * 2. M416 換彈右手掌往後退到握把正側面並加大間隙（相對姿勢與零穿模由 V100 逐點驗證）。
 */
class V106MuzzleTipAndReloadGripTest {

    @Test
    void recordedTipIsTheRenderedMuzzleInUnbobbedHudCameraSpace() {
        // 原版視角晃動放在 PoseStack 起點：要扣掉，不然世界相機也晃一次會重複
        Matrix4f base = new Matrix4f().translate(0.013f, -0.021f, 0.0f).rotateZ(0.02f);
        Matrix4f tipInCam = new Matrix4f().translate(0.21f, -0.17f, -0.93f).rotateY(0.10f);
        Matrix4f muzzleMat = new Matrix4f(base).mul(tipInCam);
        MuzzleTipTracker.record("m416", base, muzzleMat, 1000L);
        Vector3f tip = MuzzleTipTracker.latestTip("m416", 1100L);
        assertNotNull(tip);
        assertEquals(0.21f, tip.x, 1e-5f);
        assertEquals(-0.17f, tip.y, 1e-5f);
        assertEquals(-0.93f, tip.z, 1e-5f);
        Vector3f dir = MuzzleTipTracker.latestDir("m416", 1100L);
        assertEquals(-Math.sin(0.10), dir.x, 1e-4, "槍管朝向跟著槍");
        assertNull(MuzzleTipTracker.latestTip("glock_17", 1100L), "換槍後舊記錄不用");
        assertNull(MuzzleTipTracker.latestTip("m416", 1000L + MuzzleTipTracker.STALE_MS + 1L), "太舊不用");
        MuzzleTipTracker.clear();
        assertNull(MuzzleTipTracker.latestTip("m416", 1100L));
    }

    @Test
    void worldTipProjectsOntoTheSamePixelAsTheRenderedMuzzle() {
        float hudFov = 70.0f, worldFov = 70.5f * 0.85f;   // 開鏡時世界 FOV 縮小，手持物 FOV 固定
        float scale = WeaponTransformHelper.hudToWorldProjectionScale(hudFov, worldFov);
        float aspect = 16f / 9f;
        Vector3f hud = new Vector3f(0.18f, -0.14f, -0.86f);
        Vector4f a = new Matrix4f().perspective((float) Math.toRadians(hudFov), aspect, 0.05f, 100f)
            .transform(new Vector4f(hud, 1f));
        // 相機在原點朝 -Z（世界座標＝相機座標）
        double[] w = MuzzleTipTracker.hudToWorld(new double[]{0, 0, 0}, new double[]{0, 0, -1},
            new double[]{0, 1, 0}, new double[]{1, 0, 0}, hud, scale);
        Vector4f b = new Matrix4f().perspective((float) Math.toRadians(worldFov), aspect, 0.05f, 100f)
            .transform(new Vector4f((float) w[0], (float) w[1], (float) w[2], 1f));
        assertEquals(a.x / a.w, b.x / b.w, 1e-4f, "畫面水平位置一致");
        assertEquals(a.y / a.w, b.y / b.w, 1e-4f, "畫面垂直位置一致");
        // 相機轉向任意方向時沿相機基底展開
        double[] v = MuzzleTipTracker.hudToWorld(new double[]{10, 64, -3}, new double[]{1, 0, 0},
            new double[]{0, 1, 0}, new double[]{0, 0, 1}, new Vector3f(0f, 0f, -2f), 1f);
        assertArrayEquals(new double[]{12, 64, -3}, v, 1e-9);
    }

    @Test
    void flashAnchorIsTheMuzzleBoneTipAndMatchesTheWeaponSocket() throws IOException {
        for (String id : new String[]{"m416", "glock_17"}) {
            BedrockGeoModel geo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + id + ".geo.json");
            assertNotNull(geo.getBone("muzzle_point"), id + " 要有 muzzle_point 骨骼");
            JsonArray socket = JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources/data/provinggrounds/weapons/" + id + ".json")))
                .getAsJsonObject().getAsJsonObject("sockets").getAsJsonArray("muzzle_pos");
            WeaponDefinition.Vec3f fallback = new WeaponDefinition.Vec3f(0f, 0f, 0f);
            WeaponDefinition.Vec3f tip = ClientGunAnim.muzzleBoneSocket(geo, fallback, 1f);
            assertEquals(socket.get(1).getAsFloat(), tip.y(), 2e-3f, id + " 骨骼與掛點高度一致");
            assertEquals(socket.get(2).getAsFloat(), tip.z(), 2e-3f, id + " 骨骼與掛點前後一致");
            assertTrue(tip.z() < -0.3f, id + " 槍口在槍身最前端");
            WeaponDefinition.Vec3f mirrored = ClientGunAnim.muzzleBoneSocket(geo, fallback, -1f);
            assertEquals(-tip.x(), mirrored.x(), 1e-6f, "左手持槍鏡像");
        }
        assertSame(null, ClientGunAnim.muzzleBoneSocket(null, null, 1f));
    }

    @Test
    void localTracersStartAtTheRenderedTipButHitscanStaysOnTheCrosshair() throws IOException {
        String fx = Files.readString(Path.of("src/main/java/com/provinggrounds/client/ClientGunEffectsRenderer.java"));
        assertTrue(fx.contains("ClientGunAnim.computeWorldMuzzleTip(sp, pkt.weaponId(), sockets.muzzlePos())"),
            "本人第一人稱曳光從畫出來的槍口出發");
        String anim = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertTrue(anim.contains("MuzzleTipTracker.record(weaponId, eventBase, rendered.muzzleMatrix()"), "每幀記錄畫出的槍口");
        assertTrue(anim.contains("renderFirstPersonMuzzleFlashInHandPose(\n                        pose, collector, handLight, flashAt)"),
            "第一人稱火光綁 muzzle_point 骨骼");
        // 伺服器命中判定不讀視覺槍口
        try (var files = Files.walk(Path.of("src/main/java/com/provinggrounds"))) {
            files.filter(p -> p.toString().endsWith(".java"))
                .filter(p -> !p.toString().contains("ui") && !p.toString().contains("client"))
                .filter(p -> !p.getFileName().toString().equals("MuzzleTipTracker.java"))
                .forEach(p -> {
                    try {
                        assertFalse(Files.readString(p).contains("MuzzleTipTracker"), p + " 不可讀視覺槍口");
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
        }
    }

    @Test
    void m416ReloadPalmBacksOffTheMagwellOntoTheGripSide() throws IOException {
        String gen = Files.readString(Path.of("scripts/generate_gun_models.py"));
        assertTrue(gen.contains("RELOAD_PALM_BACK = {\"m416\": 1.00}"), "M416 掌心往槍托方向退 1 px");
        assertTrue(gen.contains("RELOAD_PALM_CLEAR_MARGIN_BY = {\"m416\": 0.30}"), "M416 手掌與握把側面留 0.30 px");
    }
}
