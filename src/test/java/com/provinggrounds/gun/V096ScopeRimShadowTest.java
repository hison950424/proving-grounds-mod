package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 瞄具準心微縮去毛邊＋高倍鏡開鏡薄鏡框＋外景模糊（動態視差殘影已於 2026-12 移除，見 V104）。
 */
class V096ScopeRimShadowTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path MODELS = RES.resolve("assets/provinggrounds/models/item");
    private static final String[] HIGH = {"scope_2x", "scope_4x", "scope_6x", "scope_8x"};

    private static JsonObject json(Path p) throws Exception {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void rimVariantsExistAndMatchSockets() throws Exception {
        JsonObject rim = json(RES.resolve("data/provinggrounds/weapons/m416.json")).getAsJsonObject("sockets").getAsJsonObject("optic_rim");
        for (String aid : HIGH) {
            assertTrue(AdsOpticTier.hasAdsRim("m416", aid));
            JsonArray r = rim.getAsJsonArray(aid);
            assertEquals(AdsOpticTier.rimOuterFrac(aid) / AdsOpticTier.RIM_RATIO, r.get(0).getAsFloat(), 1e-3f);
            assertEquals(AdsOpticTier.rimOuterFrac(aid), r.get(1).getAsFloat(), 1e-3f);
            String name = AdsOpticTier.rimModel(AttachmentModelIndex.mountedModel("m416", aid));
            assertTrue(Files.isRegularFile(RES.resolve("assets/provinggrounds/items/" + name + ".json")), name);
            int rimParts = 0, emissive = 0;
            for (JsonElement e : json(MODELS.resolve(name + ".json")).getAsJsonArray("elements")) {
                JsonObject el = e.getAsJsonObject();
                if (el.has("light_emission")) emissive++;
                else rimParts++;
            }
            assertTrue(rimParts > 40, name + " 開鏡變體保留倍鏡外部造型（薄框＋調節塔、旋鈕、外殼、底座）：" + rimParts);
            assertTrue(emissive >= 3, name + " 保留分劃");
        }
        assertFalse(AdsOpticTier.hasAdsRim("glock_17", "scope_4x"));
        assertFalse(AdsOpticTier.hasAdsRim("m416", "holo"));
        assertTrue(AdsOpticTier.WINDOW_RADIUS_FRAC > AdsOpticTier.MAX_RIM_OUTER_FRAC * 0.5f, "模糊從薄框外側開始");
    }

    @Test
    void reticlesAreThinSlivers() throws Exception {
        for (String name : new String[]{"pg_att_red_dot", "pg_att_compm4", "pg_att_holo", "pg_att_scope_2x", "pg_att_scope_4x",
            "pg_att_scope_6x", "pg_att_scope_8x", "pg_mounted_red_dot"}) {
            for (JsonElement e : json(MODELS.resolve(name + ".json")).getAsJsonArray("elements")) {
                JsonObject el = e.getAsJsonObject();
                if (!el.has("light_emission")) continue;
                JsonArray f = el.getAsJsonArray("from"), t = el.getAsJsonArray("to");
                float dz = Math.abs(t.get(2).getAsFloat() - f.get(2).getAsFloat());
                assertTrue(dz <= 0.0105f, name + " 分劃要是薄片（避免斜看側面外溢）：" + dz);
                float dx = Math.abs(t.get(0).getAsFloat() - f.get(0).getAsFloat());
                float dy = Math.abs(t.get(1).getAsFloat() - f.get(1).getAsFloat());
                assertTrue(Math.min(dx, dy) <= 0.061f, name + " 線條／紅點要夠細：" + Math.min(dx, dy));
            }
        }
    }
}
