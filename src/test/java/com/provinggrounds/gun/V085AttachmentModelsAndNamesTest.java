package com.provinggrounds.gun;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 批次 B：寫實型號命名、全配件 512 貼圖、5 款無玻璃自發光瞄具、M416 折疊照門／彈匣轉折。 */
class V085AttachmentModelsAndNamesTest {

    private static final Path ASSETS = Path.of("src/main/resources/assets/provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void attachmentsUseRealModelNames() throws IOException {
        Map<String, String> zh = Map.ofEntries(
            Map.entry("red_dot", "RMR 微型紅點瞄準鏡"), Map.entry("compm4", "CompM4 內紅點瞄準鏡"),
            Map.entry("holo", "EXPS3 全息瞄準鏡"), Map.entry("scope_2x", "2 倍稜鏡瞄準鏡"),
            Map.entry("scope_4x", "ACOG 4 倍光學瞄準鏡"), Map.entry("scope_8x", "PM II 8 倍狙擊瞄準鏡"),
            Map.entry("scope_6x", "6 倍光學瞄準鏡"),
            Map.entry("pistol_suppressor", "Osprey 9mm 消音器"), Map.entry("suppressor", "SOCOM556 戰術消音器"),
            Map.entry("compensator", "SFMB 槍口制退器"), Map.entry("vertical_grip", "RVG 戰術垂直握把"),
            Map.entry("angled_grip", "AFG-2 戰術斜角握把"), Map.entry("laser_sight", "PEQ-15 雷射指示器"),
            Map.entry("pistol_extended_mag", "Glock 33 發擴容彈匣"), Map.entry("extended_mag", "PMAG 40 發擴容彈匣"));
        JsonObject lang = json(ASSETS.resolve("lang/zh_tw.json"));
        JsonObject en = json(ASSETS.resolve("lang/en_us.json"));
        zh.forEach((id, name) -> {
            assertEquals(name, lang.get("item.provinggrounds.attachment." + id).getAsString(), id);
            String eng = en.get("item.provinggrounds.attachment." + id).getAsString();
            assertTrue(eng.contains(name.split(" ")[0]), "英文名要有同一個型號：" + id + " → " + eng);
        });
    }

    @Test
    void everyAttachmentIconIs512() throws IOException {
        for (String id : AttachmentModelIndex.ORDER) {
            JsonObject model = json(ASSETS.resolve("models/item/pg_att_" + id + ".json"));
            assertEquals(512, model.getAsJsonArray("texture_size").get(0).getAsInt(), id);
            BufferedImage img = ImageIO.read(ASSETS.resolve("textures/item/pg_att_" + id + ".png").toFile());
            assertEquals(512, img.getWidth(), id);
            assertEquals(512, img.getHeight(), id);
        }
    }

    @Test
    void fiveOpticsHaveGlowingReticleAndNoGlass() throws IOException {
        for (String id : List.of("red_dot", "compm4", "holo", "scope_4x", "scope_6x", "scope_8x", "scope_2x")) {
            JsonObject model = json(ASSETS.resolve("models/item/pg_att_" + id + ".json"));
            int glow = 0;
            for (JsonElement el : model.getAsJsonArray("elements")) {
                JsonObject o = el.getAsJsonObject();
                if (o.has("light_emission") && o.get("light_emission").getAsInt() == 15) glow++;
                assertFalse(o.has("name") && o.get("name").getAsString().contains("lens"), id + " 不可有鏡片");
            }
            assertTrue(glow >= 1, id + " 要有自發光準心");
        }
        // ACOG 紅色 V 形刻度、PM II 密位十字：自發光件較多
        assertTrue(countGlow("scope_4x") >= 5, "ACOG V 形＋測距刻度");
        assertTrue(countGlow("scope_8x") >= 9, "PM II 密位十字＋密位點");
        assertTrue(countGlow("scope_6x") >= 5, "6 倍細十字＋紅色中心點");
        String py = Files.readString(Path.of("scripts/generate_gun_models.py"));
        assertTrue(py.contains("size=512, gunmetal=True"), "配件貼圖走 512 冷鋼材質");
        // 4x、8x 開鏡周邊模糊（FOV 倍率 ≤ 0.75 才會啟用）
        for (String id : List.of("scope_4x", "scope_6x", "scope_8x")) {
            AttachmentDefinition a = GunDefinitionRegistry.parseAttachmentJson(id,
                json(Path.of("src/main/resources/data/provinggrounds/attachments/" + id + ".json")));
            assertTrue(a.adsFovMultiplier() <= 0.75, id);
        }
    }

    private static int countGlow(String id) throws IOException {
        int n = 0;
        for (JsonElement el : json(ASSETS.resolve("models/item/pg_att_" + id + ".json")).getAsJsonArray("elements")) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("light_emission")) n++;
        }
        return n;
    }

    @Test
    void m416IronSightsFoldWhenAnyOpticIsMounted() throws IOException {
        JsonObject m416 = json(ASSETS.resolve("items/glock_17.json")).getAsJsonObject("model")
            .getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonObject("model");
        JsonObject sights = m416.getAsJsonArray("models").get(1).getAsJsonObject();
        assertEquals("provinggrounds:mounted_scope", sights.get("property").getAsString());
        assertEquals("provinggrounds:item/m416_sights_up",
            sights.getAsJsonObject("fallback").get("model").getAsString(), "沒裝瞄具：照門豎起");
        JsonObject first = sights.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals(0.5f, first.get("threshold").getAsFloat(), 1e-4f);
        assertEquals("provinggrounds:item/m416_sights_folded", first.getAsJsonObject("model").get("model").getAsString());
        for (String aid : List.of("compm4", "holo", "scope_2x", "scope_4x", "scope_6x", "scope_8x")) {
            assertTrue(AttachmentModelIndex.mountedScope(aid) >= 1.0f, aid + " 會讓照門放平");
        }
        // 放平的照門比豎起的矮
        assertTrue(maxY("m416_sights_folded") < maxY("m416_sights_up") - 0.5);
        assertTrue(maxY("m416_sights_folded") <= 10.75, "放平後不高出導軌太多");
    }

    private static double maxY(String model) throws IOException {
        double y = -99;
        for (JsonElement el : json(ASSETS.resolve("models/item/" + model + ".json")).getAsJsonArray("elements")) {
            y = Math.max(y, el.getAsJsonObject().getAsJsonArray("to").get(1).getAsDouble());
        }
        return y;
    }

    @Test
    void m416MagazineBendsFromTheUpperRearEdge() throws IOException {
        JsonObject lower = null, upper = null;
        for (JsonElement el : json(ASSETS.resolve("models/item/m416.json")).getAsJsonArray("elements")) {
            JsonObject o = el.getAsJsonObject();
            String n = o.has("name") ? o.get("name").getAsString() : "";
            if (n.equals("mag_lower")) lower = o;
            if (n.equals("mag_upper")) upper = o;
        }
        String py = Files.readString(Path.of("scripts/generate_gun_models.py"));
        assertTrue(py.contains("MAG_KNEE = [8.0, 4.20, 8.70]"), "轉折軸在上段後下緣");
        if (lower != null && upper != null) {
            assertEquals(upper.getAsJsonArray("from").get(1).getAsDouble(), lower.getAsJsonArray("to").get(1).getAsDouble(), 1e-6);
            assertEquals(upper.getAsJsonArray("to").get(2).getAsDouble(), lower.getAsJsonArray("to").get(2).getAsDouble(), 1e-6);
        }
        assertTrue(py.contains("(88, 93, 102)"), "上機匣冷鋼暗一階");
    }
}
