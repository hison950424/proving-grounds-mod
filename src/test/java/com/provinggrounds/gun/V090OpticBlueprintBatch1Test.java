package com.provinggrounds.gun;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 瞄具批次 1（藍圖重製）：1 倍瞄具寬視窗薄框、倍鏡多段分件、新增 6 倍光學瞄準鏡。 */
public class V090OpticBlueprintBatch1Test {

    private static final Path ASSETS = Path.of("src/main/resources/assets/provinggrounds");
    private static final Path BB = Path.of("assets_src/bbmodel");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    /** 依零件名稱取 [from, to]（Blockbench 工程檔保留名稱）。 */
    private static Map<String, double[]> parts(String bb) throws IOException {
        Map<String, double[]> out = new HashMap<>();
        for (JsonElement e : json(BB.resolve(bb + ".bbmodel")).getAsJsonArray("elements")) {
            JsonObject o = e.getAsJsonObject();
            double[] v = new double[6];
            for (int i = 0; i < 3; i++) {
                v[i] = o.getAsJsonArray("from").get(i).getAsDouble();
                v[i + 3] = o.getAsJsonArray("to").get(i).getAsDouble();
            }
            out.put(o.get("name").getAsString(), v);
        }
        return out;
    }

    private static void assertWideThinWindow(String bb, double maxWall) throws IOException {
        Map<String, double[]> p = parts(bb);
        double[] l = p.get("hood_left"), r = p.get("hood_right"), t = p.get("hood_top");
        double width = r[0] - l[3], height = t[1] - l[1];
        double ratio = width / height;
        assertTrue(ratio >= 1.35 && ratio <= 1.45, bb + " 視窗寬高比 " + ratio);
        assertTrue(l[3] - l[0] <= maxWall && r[3] - r[0] <= maxWall && t[4] - t[1] <= maxWall, bb + " 護罩壁要薄");
    }

    @Test
    void oneXOpticsHaveWideWindowsAndThinWalls() throws IOException {
        assertWideThinWindow("red_dot", 0.16);
        assertWideThinWindow("holo", 0.18);
        Map<String, double[]> holo = parts("holo");
        assertTrue(holo.containsKey("battery_cap_0") && holo.containsKey("armor_top") && holo.containsKey("qd_lever"),
            "EXPS3：右側電池倉、外層裝甲、快拆扳把");
        Map<String, double[]> rmr = parts("red_dot");
        assertTrue(rmr.containsKey("windage_screw_0") && rmr.containsKey("button_up") && rmr.containsKey("button_down"),
            "RMR：側邊調節螺絲與亮度按鍵");
    }

    @Test
    void magnifiedOpticsAreMultiPartAssemblies() throws IOException {
        for (String id : List.of("scope_2x", "scope_4x", "scope_6x", "scope_8x")) {
            Map<String, double[]> p = parts(id);
            assertTrue(p.size() >= 90, id + " 分件數 " + p.size());
            assertTrue(p.keySet().stream().anyMatch(n -> n.startsWith("elev_turret_knob")), id + " 頂部調節塔");
        }
        assertTrue(parts("scope_2x").containsKey("thumb_nut_f_0") && parts("scope_4x").containsKey("thumb_nut_r_0"), "雙鎖緊螺帽底座");
        assertTrue(parts("scope_4x").containsKey("fiber_a"), "ACOG 頂部光纖導光條");
        for (String id : List.of("scope_6x", "scope_8x")) {
            Map<String, double[]> p = parts(id);
            assertTrue(p.containsKey("ring_0_t") && p.containsKey("ring_1_t") && p.containsKey("cant_arm"), id + " 一體式雙鏡環懸臂座");
            assertTrue(p.containsKey("throw_lever") && p.containsKey("mag_ring_t"), id + " 倍率環與撥桿");
            assertTrue(p.containsKey("wind_turret_knob_0"), id + " 側邊風偏塔");
        }
        // PM II 物鏡端口徑最大（喇叭物鏡罩）
        Map<String, double[]> pm = parts("scope_8x");
        assertTrue(pm.get("obj_bell_t")[4] - pm.get("main_front_t")[4] > 0.8, "PM II 喇叭物鏡罩");
    }

    @Test
    void sixPowerScopeIsRegisteredForLongGuns() throws IOException {
        AttachmentDefinition a = GunDefinitionRegistry.parseAttachmentJson("scope_6x",
            json(Path.of("src/main/resources/data/provinggrounds/attachments/scope_6x.json")));
        assertEquals(AttachmentSlot.SCOPE, a.slot());
        assertTrue(a.fitsCategory(WeaponCategory.AR) && a.fitsCategory(WeaponCategory.DMR), "長槍與連狙");
        assertFalse(a.fitsCategory(WeaponCategory.PISTOL));
        assertTrue(AdsOpticTier.isHighPower(a.adsFovMultiplier()), "開鏡到位啟用外圍徑向模糊");
        assertTrue(AdsOpticTier.hasScopeReticle(a.adsFovMultiplier()));
        assertTrue(a.adsFovMultiplier() < 0.2843 && a.adsFovMultiplier() > 0.1432, "介於 4 倍與 8 倍之間");
        assertTrue(AttachmentModelIndex.ORDER.contains("scope_6x"));
        assertEquals(7.0f, AttachmentModelIndex.mountedScope("scope_6x"));
        String item = json(ASSETS.resolve("items/glock_17.json")).toString();
        assertTrue(item.contains("pg_mounted_m416_scope_6x"), "M416 組合模型有 6 倍鏡");
        assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/pg_att_scope_6x.json")));
        JsonObject m416 = json(Path.of("src/main/resources/data/provinggrounds/weapons/m416.json"));
        assertTrue(m416.getAsJsonObject("sockets").getAsJsonObject("optic_viewmodel_fov").has("scope_6x"));
        assertTrue(m416.getAsJsonObject("sockets").getAsJsonObject("optic_eye_offsets").has("scope_6x"));
    }
}
