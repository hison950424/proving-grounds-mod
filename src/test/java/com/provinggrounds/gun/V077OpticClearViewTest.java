package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V077：瞄具去鏡片玻璃（純外框＋自發光瞄準點）與開鏡分級視覺（1x 純縮放／2x 以上周邊模糊＋暗角）。
 */
public class V077OpticClearViewTest {

    private static final Path RES = Path.of("src", "main", "resources");
    private static final Path MODELS = RES.resolve("assets/provinggrounds/models/item");
    /** 已移除的鏡片玻璃格 UV（模型裡不可再出現）。 */
    private static final double[] LENS_UV = {8.2, 8.2, 11.8, 11.8};
    private static final List<String> OPTIC_MODELS = List.of(
        "pg_att_red_dot", "pg_att_scope_2x", "pg_att_scope_4x", "pg_att_scope_6x", "pg_att_scope_8x", "pg_mounted_red_dot", "pg_scope");

    private static JsonObject read(Path p) throws Exception {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static boolean isLensUv(JsonArray uv) {
        for (int i = 0; i < 4; i++) {
            if (Math.abs(uv.get(i).getAsDouble() - LENS_UV[i]) > 1e-6) return false;
        }
        return true;
    }

    @Test
    void opticModelsHaveNoLensGlassAndHaveEmissiveReticle() throws Exception {
        for (String name : OPTIC_MODELS) {
            JsonObject m = read(MODELS.resolve(name + ".json"));
            int emissive = 0;
            for (JsonElement e : m.getAsJsonArray("elements")) {
                JsonObject el = e.getAsJsonObject();
                for (var face : el.getAsJsonObject("faces").entrySet()) {
                    JsonArray uv = face.getValue().getAsJsonObject().getAsJsonArray("uv");
                    assertFalse(isLensUv(uv), name + " 仍有鏡片玻璃面片");
                }
                if (el.has("light_emission")) {
                    assertEquals(15, el.get("light_emission").getAsInt(), name + " 瞄準點要全亮");
                    emissive++;
                }
            }
            assertTrue(emissive >= 1, name + " 缺自發光瞄準點");
        }
        // 全息（2x）：八邊形外環 8 段＋中心點
        int holo = 0;
        for (JsonElement e : read(MODELS.resolve("pg_att_scope_2x.json")).getAsJsonArray("elements")) {
            if (e.getAsJsonObject().has("light_emission")) holo++;
        }
        assertEquals(9, holo, "全息瞄準鏡應為細外環 8 段＋中心點");
    }

    @Test
    void lensTileIsFullyTransparentInAttachmentAtlas() throws Exception {
        BufferedImage img = ImageIO.read(RES.resolve("assets/provinggrounds/textures/item/pg_att_scope_4x.png").toFile());
        int px = (int) (10.0 / 16.0 * img.getWidth());
        int alpha = (img.getRGB(px, px) >>> 24) & 0xFF;
        assertEquals(0, alpha, "舊鏡片玻璃格應全透明，不再有霧面材質");
    }

    @Test
    void scopeTubesAreHollowSoTheViewIsUnobstructed() throws Exception {
        // 沿 z 軸看穿 4x／8x 筒身中心線時，不可有任何非自發光零件擋住
        // 瞄具批次 1：各倍鏡光軸高度改為 SCOPE*_CY（八角鏡筒），RMR 視窗中心 8.175
        assertClearBore("pg_att_scope_4x", 8.0, 8.75);
        assertClearBore("pg_att_scope_6x", 8.0, 9.0);
        assertClearBore("pg_att_scope_8x", 8.0, 8.6);
        assertClearBore("pg_att_scope_2x", 8.0, 8.9);
        assertClearBore("pg_att_red_dot", 8.0, 8.175);
        assertClearBore("pg_att_holo", 8.0, 9.975);
    }

    private static void assertClearBore(String name, double x, double y) throws Exception {
        for (JsonElement e : read(MODELS.resolve(name + ".json")).getAsJsonArray("elements")) {
            JsonObject el = e.getAsJsonObject();
            if (el.has("light_emission") || el.has("rotation")) continue;
            JsonArray f = el.getAsJsonArray("from"), t = el.getAsJsonArray("to");
            boolean hit = f.get(0).getAsDouble() < x && x < t.get(0).getAsDouble()
                && f.get(1).getAsDouble() < y && y < t.get(1).getAsDouble();
            assertFalse(hit, name + " 視窗被零件擋住: " + el.get("from") + " -> " + el.get("to"));
        }
    }

    @Test
    void oneXOpticsOnlyZoomWhileHighPowerGetsPeripheralBlur() {
        // 紅點 0.9、手槍機瞄 0.88、狙擊機瞄 0.80：純縮放
        for (double f : new double[]{0.9, 0.88, 0.80}) {
            assertFalse(AdsOpticTier.isHighPower(f));
            assertEquals(0, AdsOpticTier.peripheralBlurLevel(f, 1.0f, true));
        }
        // 2x 周邊 100% 清晰，不模糊
        assertTrue(AdsOpticTier.isHighPower(0.552));
        assertEquals(0, AdsOpticTier.peripheralBlurLevel(0.552, 1.0f, true));
        // 4x 以上：到位才模糊
        for (double f : new double[]{0.45, 0.2843, 0.1906, 0.1432}) {
            assertTrue(AdsOpticTier.isHighPower(f));
            assertEquals(0, AdsOpticTier.peripheralBlurLevel(f, 0.5f, true), "還沒開鏡到位不模糊");
            assertEquals(0, AdsOpticTier.peripheralBlurLevel(f, 0.85f, true));
            assertEquals(AdsOpticTier.BLUR_LEVELS, AdsOpticTier.peripheralBlurLevel(f, 1.0f, true));
            assertEquals(0, AdsOpticTier.peripheralBlurLevel(f, 1.0f, false), "設定關閉＝純縮放");
        }
        // 淡入段數遞增
        int prev = 0;
        for (float p = 0.85f; p <= 1.0001f; p += 0.01f) {
            int lvl = AdsOpticTier.peripheralBlurLevel(0.2843, Math.min(1.0f, p), true);
            assertTrue(lvl >= prev && lvl <= AdsOpticTier.BLUR_LEVELS);
            prev = lvl;
        }
        assertFalse(AdsOpticTier.hasScopeReticle(0.68));
        assertTrue(AdsOpticTier.hasScopeReticle(0.24));
        assertNull(AdsOpticTier.postEffectPath(0));
    }

    @Test
    void postEffectsAndShaderExistAndMixinRegistered() throws Exception {
        assertTrue(Files.isRegularFile(RES.resolve("assets/provinggrounds/shaders/post/ads_peripheral_blur.fsh")));
        for (int i = 1; i <= AdsOpticTier.BLUR_LEVELS; i++) {
            JsonObject pe = read(RES.resolve("assets/provinggrounds/post_effect/" + AdsOpticTier.postEffectPath(i) + ".json"));
            JsonArray passes = pe.getAsJsonArray("passes");
            assertEquals(2, passes.size());
            for (JsonElement p : passes) {
                assertEquals("provinggrounds:post/ads_peripheral_blur",
                    p.getAsJsonObject().get("fragment_shader").getAsString());
            }
        }
        String mixins = Files.readString(RES.resolve("provinggrounds.mixins.json"));
        assertTrue(mixins.contains("\"GameRendererAdsBlurMixin\""));
    }
}
