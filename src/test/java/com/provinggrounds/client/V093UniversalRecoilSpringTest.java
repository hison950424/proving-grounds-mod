package com.provinggrounds.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.client.anim.ViewmodelRecoilSpring;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.RecoilClass;
import com.provinggrounds.gun.WeaponDefinition;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2026-12 全武器通用槍身後座：臨界阻尼彈簧（無隨機顫抖）、依口徑分級上跳、射擊間隔內回正、開鏡分級。 */
class V093UniversalRecoilSpringTest {

    private static WeaponDefinition load(String id) throws Exception {
        JsonObject obj = JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/data/provinggrounds/weapons/" + id + ".json"))).getAsJsonObject();
        return GunDefinitionRegistry.parseWeaponJson(id, obj);
    }

    @Test
    void kickValuesComeFromJsonByCaliber() throws Exception {
        var m = load("m416").animationProfile();
        var g = load("glock_17").animationProfile();
        assertEquals(1.0f, m.hipKickPitchDeg(), 1e-6f);
        assertEquals(1.25f, g.hipKickPitchDeg(), 1e-6f);
        assertFalse(m.highRecoilViewmodelPitch());
        assertFalse(g.highRecoilViewmodelPitch());
        assertEquals(RecoilClass.STANDARD, m.recoilClass());
    }

    @Test
    void singleShotPeaksAtKickAndSettlesWithinInterval() {
        for (double interval : new double[] {60000.0 / 700.0, 60000.0 / 450.0}) {
            ViewmodelRecoilSpring s = new ViewmodelRecoilSpring();
            s.onShot(0.7f, 0.55f, interval);
            float peak = 0f, prev = 0f;
            boolean neverNegative = true;
            for (int ms = 1; ms <= (int) interval; ms++) {
                var o = s.update(0.001f);
                peak = Math.max(peak, o.pitchDeg());
                if (o.pitchDeg() < -1e-5f || o.backPx() < -1e-5f) neverNegative = false;
                prev = o.pitchDeg();
            }
            assertEquals(0.7f, peak, 0.03f, "峰值＝口徑上跳");
            assertTrue(neverNegative, "臨界阻尼：單向、不回彈過頭");
            assertTrue(prev < 0.7f * 0.08f, "一個射擊間隔內回正：" + prev);
        }
    }

    @Test
    void sustainedFireStaysBoundedAndDeterministic() {
        ViewmodelRecoilSpring a = new ViewmodelRecoilSpring(), b = new ViewmodelRecoilSpring();
        double iv = 60000.0 / 700.0;
        float max = 0f;
        for (int shot = 0; shot < 40; shot++) {
            a.onShot(0.7f, 0.55f, iv);
            b.onShot(0.7f, 0.55f, iv);
            for (int f = 0; f < 6; f++) {
                var oa = a.update((float) (iv / 6000.0));
                var ob = b.update((float) (iv / 6000.0));
                assertEquals(oa, ob, "沒有隨機成分");
                max = Math.max(max, oa.pitchDeg());
            }
        }
        assertTrue(max < 0.7f * 1.2f, "連射不越疊越高：" + max);
    }

    @Test
    void adsKeepsZButSuppressesPitchForStandard() {
        var idle = new java.util.LinkedHashMap<String, com.provinggrounds.client.anim.BedrockKeyframeAnimator.BonePose>();
        idle.put("weapon_anchor", new com.provinggrounds.client.anim.BedrockKeyframeAnimator.BonePose());
        var off = new ViewmodelRecoilSpring.Offset(0.7f, 0.5f);
        var hip = ProceduralBlendLayer.applyRecoilSpring(idle, off, 0f, RecoilClass.STANDARD.adsViewmodelPitchKeep).get("weapon_anchor");
        var ads = ProceduralBlendLayer.applyRecoilSpring(idle, off, 1f, RecoilClass.STANDARD.adsViewmodelPitchKeep).get("weapon_anchor");
        var heavy = ProceduralBlendLayer.applyRecoilSpring(idle, off, 1f, RecoilClass.HEAVY.adsViewmodelPitchKeep).get("weapon_anchor");
        assertEquals(0.7f, hip.rotationDeg.x, 1e-5f);
        assertEquals(0.7f * 0.12f, ads.rotationDeg.x, 1e-5f);
        assertEquals(0.7f, heavy.rotationDeg.x, 1e-5f);
        assertEquals(0.5f * ProceduralBlendLayer.ADS_BACK_BOOST, ads.position.z, 1e-5f, "開鏡 Z 軸抵肩完整且加重");
        assertEquals(0f, ads.rotationDeg.y, 0f);
        assertEquals(0f, ads.rotationDeg.z, 0f);
    }
}
