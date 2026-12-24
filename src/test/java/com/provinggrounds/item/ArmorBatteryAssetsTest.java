package com.provinggrounds.item;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 護甲電池與 AI 戰術分析儀：模型、貼圖、音效、語言、掉落與 Mixin 設定都要接得起來。 */
final class ArmorBatteryAssetsTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path ASSETS = RES.resolve("assets/provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void chargeModelsAndTexturesExist() throws IOException {
        JsonObject base = json(ASSETS.resolve("models/item/armor_battery.json"));
        double last = 0;
        assertEquals(3, base.getAsJsonArray("overrides").size());
        for (JsonElement e : base.getAsJsonArray("overrides")) {
            JsonObject o = e.getAsJsonObject();
            double used = o.getAsJsonObject("predicate").get("provinggrounds:charge_used").getAsDouble();
            assertTrue(used > last, "overrides 要由小到大，後面的才蓋得過前面的");
            last = used;
            JsonObject model = json(ASSETS.resolve("models/" + o.get("model").getAsString().split(":")[1] + ".json"));
            String texture = model.getAsJsonObject("textures").get("item").getAsString().split(":")[1];
            assertTrue(Files.exists(ASSETS.resolve("textures/" + texture + ".png")), texture);
        }
        assertTrue(Files.exists(ASSETS.resolve("models/item/ai_tactical_analyzer.json")));
    }

    @Test
    void armorSoundsAndSubtitlesExist() throws IOException {
        JsonObject sounds = json(ASSETS.resolve("sounds.json"));
        JsonObject zh = json(ASSETS.resolve("lang/zh_tw.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        for (String id : new String[] { "battery_start", "battery_charge", "battery_complete", "shield_break", "evo_upgrade" }) {
            JsonObject one = sounds.getAsJsonObject("armor." + id);
            assertNotNull(one, id);
            assertTrue(Files.exists(ASSETS.resolve("sounds/armor/" + id + ".ogg")), id);
            if (one.has("subtitle")) {
                assertTrue(zh.has(one.get("subtitle").getAsString()));
                assertTrue(en.has(one.get("subtitle").getAsString()));
            }
        }
        for (String item : new String[] { "armor_battery", "ai_tactical_analyzer" }) {
            assertTrue(zh.has("item.provinggrounds." + item) && en.has("item.provinggrounds." + item), item);
        }
    }

    @Test
    void batteryIsLootableHealingAndAutoChannelMixinIsRegistered() throws IOException {
        assertTrue(Files.readString(RES.resolve("data/provinggrounds/tags/items/healing.json")).contains("provinggrounds:armor_battery"));
        assertTrue(Files.readString(RES.resolve("data/br/loot_tables/pools/medical.json")).contains("provinggrounds:armor_battery"));
        assertTrue(json(RES.resolve("provinggrounds.mixins.json")).getAsJsonArray("client").toString().contains("MultiPlayerGameModeMixin"));
    }
}
