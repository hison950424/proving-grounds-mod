package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 開鏡自然眼距、去除高倍鏡雙準心、開鏡後座改為視角雙軸驅動＋槍模不疊左右偏航。
 */
class V091AdsEyeReliefRecoilTest {

    private static final Path RES = Path.of("src/main/resources");

    private static JsonObject json(Path p) throws Exception {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void longGunEyeReliefPulledBackAndViewmodelNotClamped() throws Exception {
        JsonObject s = json(RES.resolve("data/provinggrounds/weapons/m416.json")).getAsJsonObject("sockets");
        // 機瞄眼點 z 越小＝槍離眼睛越遠；自然眼距後槍身至少在眼前 0.40 m
        float ironZ = s.getAsJsonArray("ads_eye_offset").get(2).getAsFloat();
        assertTrue(-1.1575f + ironZ < -0.40f, "機瞄開鏡槍身要離眼睛夠遠");
        JsonObject fov = s.getAsJsonObject("optic_viewmodel_fov");
        for (String aid : fov.keySet()) {
            float f = fov.get(aid).getAsFloat();
            assertTrue(f > 0.05f && f < 1.0f, aid + " 槍身 FOV 倍率被鉗制：" + f);
        }
    }

    @Test
    void blurClearZoneMatchesPostEffectJson() throws Exception {
        for (int i = 1; i <= AdsOpticTier.BLUR_LEVELS; i++) {
            String txt = Files.readString(RES.resolve("assets/provinggrounds/post_effect/ads_blur_" + i + ".json"));
            JsonObject root = JsonParser.parseString(txt).getAsJsonObject();
            for (var pass : root.getAsJsonArray("passes")) {
                for (var u : pass.getAsJsonObject().getAsJsonObject("uniforms").getAsJsonArray("AdsBlurConfig")) {
                    JsonObject o = u.getAsJsonObject();
                    if (!o.get("name").getAsString().equals("ShapeParams")) continue;
                    assertEquals(AdsOpticTier.WINDOW_RADIUS_FRAC, o.getAsJsonArray("value").get(1).getAsFloat(), 1e-4f);
                }
            }
        }
    }

    @Test
    void adsFireKickHasNoLateralYawOnViewmodel() {
        assertEquals(1.0f, ProceduralBlendLayer.recoilLateralScale(0.0f), 1e-6f, "腰射保留左右後座");
        assertEquals(0.0f, ProceduralBlendLayer.recoilLateralScale(1.0f), 1e-6f, "開鏡左右只由視角旋轉表現");
        for (int i = 1; i <= 100; i++) {
            float a = ProceduralBlendLayer.recoilLateralScale((i - 1) / 100.0f);
            float b = ProceduralBlendLayer.recoilLateralScale(i / 100.0f);
            assertTrue(b <= a && a - b < 0.05f, "隨開鏡進度平滑漸變");
        }
        // 開鏡抵肩後座力度維持完整（不壓到 25%～30%）
        assertEquals(ProceduralBlendLayer.ADS_KICK_SCALE, ProceduralBlendLayer.recoilAdsScale(1.0f), 1e-6f);
    }

    @Test
    void adsRecoilDrivesCameraOnBothAxesWithoutReturn() {
        AdsRecoil r = new AdsRecoil(7);
        SprayPattern.Profile hip = SprayPattern.Profile.defaultsFor(WeaponCategory.AR);
        float up = 0f, right = 0f;
        long t = 1000L;
        for (int shot = 0; shot < 20; shot++) {
            r.onShot(t, 0.8f, hip, 1.0f, 75.0);
            for (int f = 0; f < 5; f++) {
                t += 15L;
                AdsRecoil.Delta d = r.frame(t, 0.015f);
                up += d.pitchUpDeg();
                right += d.yawRightDeg();
            }
        }
        assertTrue(up > 15.0f, "垂直上揚無上限持續累加：" + up);
        float upAtStop = up;
        for (int f = 0; f < 200; f++) {
            t += 15L;
            AdsRecoil.Delta d = r.frame(t, 0.015f);
            up += d.pitchUpDeg();
            right += d.yawRightDeg();
        }
        assertTrue(up >= upAtStop, "停火後不往下回正");
        assertEquals(20 * 0.8f, up, 0.01f, "每發上揚 100% 套用到視角、停火後完整保留");
    }
}
