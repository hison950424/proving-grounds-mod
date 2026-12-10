package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 開鏡薄框在開鏡變體模型裡的位置（純邏輯，不碰 net.minecraft.client）。
 * <p>
 * 資料來源＝武器 JSON {@code sockets.optic_rim.<瞄具>}：[內緣比例, 外緣比例, 眼距 m, 中心 BB x, y, z, 內緣半徑 BB]
 * （產生器 long_gun_optic_rim_fracs 寫入）。客戶端從 classpath 直接讀（與 WeaponTransformHelper 讀模型 display 同一招），
 * 不經網路同步、協定不變。客戶端畫薄框模型的當下，把這個中心點經 PoseStack（含晃動、走路起伏、後座、彈道跟隨）
 * ＋物品 display 變換投影到畫面，視差殘影的圓形裁切就永遠對準鏡框。
 */
public final class ScopeRimGeometry {

    /** 中心（BB 單位 0..16）與內緣半徑（BB 單位）。 */
    public record Rim(float x, float y, float z, float innerRadius) {}

    private static final Map<String, Map<String, Rim>> CACHE = new ConcurrentHashMap<>();

    private ScopeRimGeometry() {}

    /** 這把槍裝這個瞄具的薄框資料；沒有回傳 null。 */
    public static Rim rimFor(String weaponId, String scopeId) {
        if (weaponId == null || scopeId == null) return null;
        return CACHE.computeIfAbsent(weaponId, ScopeRimGeometry::load).get(scopeId);
    }

    private static Map<String, Rim> load(String weaponId) {
        String path = "data/provinggrounds/weapons/" + weaponId + ".json";
        try (InputStream is = ScopeRimGeometry.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) return Map.of();
            return parse(JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** 解析武器 JSON 根物件的 sockets.optic_rim（單元測試直接呼叫）。 */
    public static Map<String, Rim> parse(JsonObject root) {
        if (!root.has("sockets") || !root.get("sockets").isJsonObject()) return Map.of();
        JsonObject sockets = root.getAsJsonObject("sockets");
        if (!sockets.has("optic_rim") || !sockets.get("optic_rim").isJsonObject()) return Map.of();
        JsonObject m = sockets.getAsJsonObject("optic_rim");
        java.util.HashMap<String, Rim> out = new java.util.HashMap<>();
        for (String key : m.keySet()) {
            if (!m.get(key).isJsonArray()) continue;
            JsonArray a = m.getAsJsonArray(key);
            if (a.size() < 7) continue;
            out.put(key, new Rim(a.get(3).getAsFloat(), a.get(4).getAsFloat(), a.get(5).getAsFloat(), a.get(6).getAsFloat()));
        }
        return Map.copyOf(out);
    }
}
