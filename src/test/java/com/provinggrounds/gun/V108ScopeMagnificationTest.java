package com.provinggrounds.gun;

import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.AdsBoltKick;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2026-12 倍鏡真實放大倍率、鏡框高度占比、靈敏度換算與開鏡機械後座。 */
class V108ScopeMagnificationTest {

    private static double fovMultiplier(String id) throws Exception {
        return JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/data/provinggrounds/attachments/" + id + ".json")))
            .getAsJsonObject().get("ads_fov_multiplier").getAsDouble();
    }

    @Test
    void magnificationLadderIsOptical() throws Exception {
        String[] ids = {"scope_2x", "scope_4x", "scope_6x", "scope_8x"};
        double[] mags = {2.0, 4.0, 6.0, 8.0};
        for (int i = 0; i < ids.length; i++) {
            assertEquals(mags[i], AdsOpticTier.magnification(fovMultiplier(ids[i])), mags[i] * 0.005, ids[i]);
        }
        for (String id : new String[]{"red_dot", "compm4", "holo"}) {
            double m = AdsOpticTier.magnification(fovMultiplier(id));
            assertTrue(m >= 1.0 && m <= 1.15, id + " " + m);
        }
    }

    @Test
    void rimHeightShareStaysInRequestedBands() {
        double two = AdsOpticTier.rimOuterFrac("scope_2x");
        assertTrue(two >= 0.42 && two <= 0.48);
        for (String id : new String[]{"scope_4x", "scope_6x", "scope_8x"}) {
            double f = AdsOpticTier.rimOuterFrac(id);
            assertTrue(f >= 0.54 && f <= 0.62, id);
        }
    }

    @Test
    void sensitivityScalesTurnLinearly() {
        double s = 0.5, scaled = AdsOpticTier.scaledSensitivity(s, 0.125);
        assertEquals(Math.pow(s * 0.6 + 0.2, 3) * 0.125, Math.pow(scaled * 0.6 + 0.2, 3), 1e-9);
    }

    @Test
    void boltKickGoesBackThenForwardAndSettles() {
        assertEquals(AdsBoltKick.BACK_PX, AdsBoltKick.offsetPx(0.016f, false), 1e-3f);
        assertTrue(AdsBoltKick.offsetPx(0.042f, false) < 0.0f);
        assertTrue(AdsBoltKick.offsetPx(0.058f, true) < 0.0f, "最後一發有閉鎖前頓");
        assertEquals(0.0f, AdsBoltKick.offsetPx(0.2f, false), 1e-6f);
        assertEquals(0.0f, AdsBoltKick.offsetPx(0.2f, true), 1e-6f);
    }
}
