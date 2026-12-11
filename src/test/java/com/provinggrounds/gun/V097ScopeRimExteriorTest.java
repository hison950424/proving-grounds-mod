package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 實機回饋：開鏡到位保留倍鏡完整外部造型（只削內部鏡筒），（視差殘影已於 2026-12 移除，見 V104）。
 */
class V097ScopeRimExteriorTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path MODELS = RES.resolve("assets/provinggrounds/models/item");
    private static final String[] HIGH = {"scope_2x", "scope_4x", "scope_6x", "scope_8x"};

    private static JsonObject json(Path p) throws Exception {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static int solidParts(String model) throws Exception {
        int n = 0;
        for (JsonElement e : json(MODELS.resolve(model + ".json")).getAsJsonArray("elements")) {
            if (!e.getAsJsonObject().has("light_emission")) n++;
        }
        return n;
    }

    // 2026-12 眼距拉遠、鏡框縮到畫面高 43～56%：視窗內的鏡筒零件變多會被削掉，保留的是薄框外圍造型與底座
    @Test
    void adsVariantKeepsMostOfTheExterior() throws Exception {
        for (String aid : HIGH) {
            String full = AttachmentModelIndex.mountedModel("m416", aid);
            int fullParts = solidParts(full);
            int adsParts = solidParts(AdsOpticTier.rimModel(full)) - 16;   // 扣掉 16 段薄框
            assertTrue(adsParts >= fullParts * 0.35, aid + " 外部零件保留太少：" + adsParts + "/" + fullParts);
            assertTrue(adsParts < fullParts, aid + " 內部鏡筒要削掉／拿掉");
        }
    }

    @Test
    void rimReliefMatchesWeaponJson() throws Exception {
        JsonObject rim = json(RES.resolve("data/provinggrounds/weapons/m416.json")).getAsJsonObject("sockets").getAsJsonObject("optic_rim");
        for (String aid : HIGH) {
            JsonArray r = rim.getAsJsonArray(aid);
            assertEquals(7, r.size());
            assertEquals(r.get(2).getAsFloat(), AdsOpticTier.rimReliefM(aid), 1e-4f, aid);
            ScopeRimGeometry.Rim g = ScopeRimGeometry.rimFor("m416", aid);
            assertTrue(g != null, aid + " 客戶端要從 classpath 讀得到薄框中心");
            assertEquals(8.0f, g.x(), 1e-3f, "薄框中心在槍身中線");
            assertTrue(g.innerRadius() > 0.1f && g.innerRadius() < 1.0f);
        }
        assertTrue(ScopeRimGeometry.rimFor("m416", "holo") == null);
        assertTrue(Float.isNaN(AdsOpticTier.rimReliefM("holo")));
    }
}
