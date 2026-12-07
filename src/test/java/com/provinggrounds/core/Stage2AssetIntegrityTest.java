package com.provinggrounds.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.special.SpecialType;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.48.0 Stage 2：驗證全品項方塊／物品模型與貼圖完整、sounds.json 註冊一致與替換手冊存在。 */
final class Stage2AssetIntegrityTest {

    @Test
    void allRegisteredBlocksAndItemsHaveValidModelsAndTextures() throws Exception {
        Path assets = Path.of("src", "main", "resources", "assets", "provinggrounds");
        Path pgBlocks = Path.of("src", "main", "java", "com", "provinggrounds", "registry", "PGBlocks.java");
        String src = Files.readString(pgBlocks);

        List<String> blockIds = new ArrayList<>();
        Matcher mb = Pattern.compile("(?:BLOCKS\\.register(?:Block|SimpleBlock)?|crate|parkour)\\(\"([a-z0-9_]+)\"").matcher(src);
        while (mb.find()) blockIds.add(mb.group(1));
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            blockIds.add(v.id);
            blockIds.add(v.paneId);
        }

        for (String id : blockIds) {
            Path bs = assets.resolve("blockstates").resolve(id + ".json");
            assertTrue(Files.exists(bs), "Missing blockstate for " + id);
            assertDoesNotThrow(() -> JsonParser.parseString(Files.readString(bs)), "Invalid blockstate JSON: " + id);
        }

        List<String> itemIds = new ArrayList<>(blockIds);
        itemIds.remove("tombstone"); // 墓碑僅存在於世界實體，無獨立掉落物品
        Matcher mi = Pattern.compile("ITEMS\\.register(?:Item)?\\(\"([a-z0-9_]+)\"").matcher(src);
        while (mi.find()) itemIds.add(mi.group(1));
        for (AdminToolItem.Tool t : AdminToolItem.Tool.values()) itemIds.add(t.id);
        for (SpecialType st : SpecialType.values()) itemIds.add(st.id);
        itemIds.add("knockback_shield_held");

        for (String id : itemIds) {
            Path model = assets.resolve("models").resolve("item").resolve(id + ".json");
            assertTrue(Files.exists(model), "Missing item model JSON for " + id);
        }

        // 驗證所有模型 JSON 合法，且引用到的 provinggrounds 貼圖 PNG 與子模型均存在
        try (Stream<Path> s = Files.walk(assets.resolve("models"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".json")).toList()) {
                JsonObject obj = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
                if (obj.has("textures")) {
                    for (var e : obj.getAsJsonObject("textures").entrySet()) {
                        String val = e.getValue().isJsonObject()
                            ? e.getValue().getAsJsonObject().get("sprite").getAsString()
                            : e.getValue().getAsString();
                        if (val.startsWith("provinggrounds:")) {
                            Path tex = assets.resolve("textures").resolve(val.substring("provinggrounds:".length()) + ".png");
                            assertTrue(Files.exists(tex) && Files.size(tex) > 32, "Missing texture " + val + " referenced by " + p);
                        }
                    }
                }
                if (obj.has("overrides")) {
                    for (JsonElement ov : obj.getAsJsonArray("overrides")) {
                        String ref = ov.getAsJsonObject().get("model").getAsString();
                        if (ref.startsWith("provinggrounds:")) {
                            Path sub = assets.resolve("models").resolve(ref.substring("provinggrounds:".length()) + ".json");
                            assertTrue(Files.exists(sub), "Missing override model " + ref + " referenced by " + p);
                        }
                    }
                }
            }
        }
    }

    @Test
    void soundsJsonAndReplacementGuideAreComplete() throws Exception {
        Path soundsFile = Path.of("src", "main", "resources", "assets", "provinggrounds", "sounds.json");
        assertTrue(Files.exists(soundsFile));
        JsonObject root = JsonParser.parseString(Files.readString(soundsFile)).getAsJsonObject();
        assertTrue(root.has("gas_cough"));

        String soundsJava = Files.readString(Path.of("src", "main", "java", "com", "provinggrounds", "registry", "PgSounds.java"));
        Matcher mk = Pattern.compile("reg\\(\"([a-z0-9_.]+)\"\\)").matcher(soundsJava);
        int count = 0;
        while (mk.find()) {
            String key = mk.group(1);
            assertTrue(root.has(key), "sounds.json missing PgSounds entry: " + key);
            assertTrue(root.getAsJsonObject(key).has("sounds"));
            count++;
        }
        assertTrue(count >= 30, "Expected at least 30 registered PgSounds keys");

        Path guide = Path.of("docs", "ASSET_REPLACEMENT_GUIDE.md");
        assertTrue(Files.exists(guide));
        String md = Files.readString(guide);
        assertTrue(md.contains("provinggrounds:glock_17") && md.contains("provinggrounds:armor_battery")
            && md.contains("provinggrounds:ai2") && md.contains("weapon.rifle_fire"));
    }
}
