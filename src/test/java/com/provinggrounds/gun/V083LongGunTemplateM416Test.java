package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** M416 第 1 批：長槍六錨點模板、模型與掛載配件資產、武器數值、物品依槍種分派。 */
class V083LongGunTemplateM416Test {

    private static final Path ASSETS = Path.of("src/main/resources/assets/provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static float[] vec(JsonObject o, String key) {
        JsonArray a = o.getAsJsonArray(key);
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    @Test
    void m416StatsMatchTheRequest() throws IOException {
        WeaponDefinition m = GunDefinitionRegistry.parseWeaponJson("m416",
            json(Path.of("src/main/resources/data/provinggrounds/weapons/m416.json")));
        assertEquals(WeaponCategory.AR, m.category());
        assertEquals(AmmoType.HEAVY_AMMO, m.ammoType(), "使用者選擇：沿用重型彈藥");
        assertEquals(30, m.magazineSize());
        assertTrue(m.rpm() >= 650 && m.rpm() <= 750, "約 700 RPM");
        assertTrue(m.fireModes().contains(FireMode.AUTO) && m.fireModes().contains(FireMode.SEMI), "全自動／單發可切換");
        assertEquals(WeaponDefinition.HandGripPreset.RIFLE_HANDGUARD, m.sockets().offHandHold().preset(), "左手托護木");
    }

    @Test
    void longGunSocketsFollowTheSixAnchorTemplate() throws IOException {
        JsonObject s = json(Path.of("src/main/resources/data/provinggrounds/weapons/m416.json")).getAsJsonObject("sockets");
        for (String key : new String[]{"muzzle_pos", "ejection_pos", "shoulder_pos", "optic_mount_pos"}) {
            assertTrue(s.has(key), "缺少錨點 " + key);
        }
        float[] muzzle = vec(s, "muzzle_pos"), eject = vec(s, "ejection_pos"), shoulder = vec(s, "shoulder_pos");
        float[] optic = vec(s, "optic_mount_pos");
        float[] grip = vec(s.getAsJsonObject("main_hand_grip"), "pos");
        float[] support = vec(s.getAsJsonObject("off_hand_hold"), "pos");
        // -z 朝槍口：槍口 < 左手護木 < 右手握把 < 槍托
        assertTrue(muzzle[2] < support[2] && support[2] < grip[2] && grip[2] < shoulder[2], "前後順序");
        assertTrue(eject[0] > 0f, "拋殼口在右側");
        assertTrue(optic[1] > grip[1] && optic[1] > support[1], "瞄具座在頂部");
        assertTrue(grip[1] < 0f, "右手握把在槍身下方");
    }

    @Test
    void modelTextureAndAllMountedAttachmentsExist() throws IOException {
        assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/m416.json")));
        assertTrue(Files.isRegularFile(ASSETS.resolve("textures/item/m416.png")));
        JsonObject model = json(ASSETS.resolve("models/item/m416.json"));
        int elements = model.getAsJsonArray("elements").size();
        assertTrue(elements >= 50 && elements <= 180, "M416 元件數（藍圖重做後細節增加，上限 180） " + elements);
        JsonObject weapon = json(Path.of("src/main/resources/data/provinggrounds/weapons/m416.json"));
        for (var slot : weapon.getAsJsonObject("allowed_attachments").entrySet()) {
            for (JsonElement aid : slot.getValue().getAsJsonArray()) {
                String name = "pg_mounted_m416_" + aid.getAsString();
                assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/" + name + ".json")), "缺少掛載模型 " + name);
                assertTrue(Files.isRegularFile(ASSETS.resolve("items/" + name + ".json")), "缺少物品定義 " + name);
            }
        }
    }

    @Test
    void gunItemDispatchesM416ByWeaponIdAndKeepsGlockAsFallback() throws IOException {
        JsonObject root = json(ASSETS.resolve("items/glock_17.json")).getAsJsonObject("model");
        assertEquals("minecraft:range_dispatch", root.get("type").getAsString());
        assertEquals("provinggrounds:weapon_id", root.get("property").getAsString());
        String text = root.toString();
        assertTrue(text.contains("provinggrounds:item/m416\""), "M416 槍身");
        assertTrue(text.contains("pg_mounted_m416_scope_4x"), "長槍可掛高倍鏡");
        assertTrue(root.getAsJsonObject("fallback").toString().contains("provinggrounds:item/glock_17\""), "Glock 原組合不變");
        String java = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientModEvents.java"));
        assertTrue(java.contains("case \"m416\" -> 0.8f;"), "weapon_id 屬性 0.8 > 0.75 門檻");
        float threshold = root.getAsJsonArray("entries").get(0).getAsJsonObject().get("threshold").getAsFloat();
        assertEquals(0.75f, threshold, 1e-4f);
    }

    @Test
    void generatorDefinesTheReusableTemplate() throws IOException {
        String py = Files.readString(Path.of("scripts/generate_gun_models.py"));
        for (String anchor : new String[]{"\"main_grip\":", "\"support\":", "\"shoulder\":", "\"optic_rail\":", "\"muzzle\":", "\"ejection\":"}) {
            assertTrue(py.contains(anchor), "LONG_GUN_ANCHORS 缺 " + anchor);
        }
        assertTrue(py.contains("LONG_GUNS = (\"m416\",)"));
        assertTrue(py.contains("def compute_long_gun_sockets("));
        assertTrue(py.contains("def build_mounted_long_gun_attachments("));
    }
}
