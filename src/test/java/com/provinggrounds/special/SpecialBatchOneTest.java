package com.provinggrounds.special;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SpecialBatchOneTest.java  目的: 特殊道具清單與資源（名稱、模型、貼圖、戰利品、標籤）都接得上，以及可用次數與反彈規則。 */
class SpecialBatchOneTest {

    private static final List<SpecialType> NEW = List.of(SpecialType.DASH, SpecialType.GRAPPLE_HOOK, SpecialType.GIANT_FORM,
        SpecialType.SHRINK_FORM, SpecialType.UPDRAFT, SpecialType.SPRING_PAD, SpecialType.PHASE_TUNNEL);

    @Test
    void newTypesAreAppendedSoOldOrdinalsStay() {
        assertEquals(105, SpecialType.values().length);
        assertEquals(61, SpecialType.MIMIC.ordinal(), "舊道具的順序不能動（地雷與封包存的是順序）");
        for (SpecialType t : NEW) assertTrue(t.ordinal() > SpecialType.MIMIC.ordinal(), t.id);
    }

    @Test
    void useCounts() {
        assertEquals(3, SpecialType.GRAPPLE_HOOK.maxUses());
        for (SpecialType t : List.of(SpecialType.DASH, SpecialType.SNOW_WALL, SpecialType.SPRING_SHOES, SpecialType.DECOY,
            SpecialType.LAND_MINE, SpecialType.RECON_MINE, SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE)) assertEquals(2, t.maxUses(), t.id);
        assertEquals(1, SpecialType.GIANT_FORM.maxUses());
        assertEquals(1, SpecialType.WARP_PEARL.maxUses());
    }

    @Test
    void onlyNewBallsBounceUntilLanding() {
        Set<SpecialType> expected = Set.of(SpecialType.UPDRAFT, SpecialType.SPRING_PAD, SpecialType.QUICK_CEMENT, SpecialType.FREEZE_BOMB, SpecialType.STATIC_COIL);
        for (SpecialType t : SpecialType.values()) {
            assertEquals(expected.contains(t), t.bouncesUntilLanding(), t.id);
            if (t.bouncesUntilLanding()) assertTrue(t.isBounceBall(), t.id);
        }
    }

    @Test
    void dashCoversAboutTenBlocks() {
        assertEquals(10.0, Plan15Specials.DASH_TICKS * Plan15Specials.DASH_SPEED, 1e-9);
    }

    @Test
    void packedZoneMatchesClientDecoding() {
        int a = ZoneFx.pack(ZoneFx.CYLINDER, 1.5, 17, ZoneFx.CYAN);
        assertTrue(a >= 0);
        assertEquals(ZoneFx.CYLINDER, a & 7);
        assertEquals(1.5f, ((a >> 3) & 255) / 4f);
        assertEquals(17f, ((a >> 11) & 63) / 2f);
        assertEquals(ZoneFx.CYAN, (a >>> 17) & 0xFFF);
    }

    @Test
    void everyTypeHasResources() throws IOException {
        JsonObject zh = json("assets/provinggrounds/lang/zh_tw.json"), en = json("assets/provinggrounds/lang/en_us.json");
        Set<String> loot = new HashSet<>();
        for (JsonElement e : json("data/br/loot_tables/special.json").getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries")) {
            assertTrue(loot.add(e.getAsJsonObject().get("name").getAsString()), "戰利品表重複：" + e);
        }
        JsonArray tag = json("data/provinggrounds/tags/items/special.json").getAsJsonArray("values");
        for (SpecialType t : SpecialType.values()) {
            String key = "item.provinggrounds." + t.id;
            assertTrue(zh.has(key) && zh.has(key + ".desc"), "缺中文：" + t.id);
            assertTrue(en.has(key) && en.has(key + ".desc"), "缺英文：" + t.id);
            assertNotNull(url("assets/provinggrounds/models/item/" + t.id + ".json"), "缺模型：" + t.id);
            assertTrue(loot.contains("provinggrounds:" + t.id), "戰利品表缺：" + t.id);
            assertTrue(tag.contains(new com.google.gson.JsonPrimitive("provinggrounds:" + t.id)), "標籤缺：" + t.id);
        }
        for (SpecialType t : NEW) {
            assertEquals(t.zh, zh.get("item.provinggrounds." + t.id).getAsString());
            assertEquals(t.desc, zh.get("item.provinggrounds." + t.id + ".desc").getAsString());
            String tex = json("assets/provinggrounds/models/item/" + t.id + ".json").getAsJsonObject("textures").get("layer0").getAsString();
            assertNotNull(url("assets/provinggrounds/textures/" + tex.substring(tex.indexOf(':') + 1) + ".png"), "缺貼圖：" + t.id);
        }
        for (String fx : List.of("giant", "shrunk")) {
            assertTrue(zh.has("effect.provinggrounds." + fx) && en.has("effect.provinggrounds." + fx), fx);
            assertNotNull(url("assets/provinggrounds/textures/mob_effect/" + fx + ".png"), fx);
        }
    }

    private static java.net.URL url(String path) { return SpecialBatchOneTest.class.getClassLoader().getResource(path); }

    private static JsonObject json(String path) throws IOException {
        try (InputStream in = SpecialBatchOneTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
