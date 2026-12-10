package com.provinggrounds.client.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: BedrockGeoModel.java
 * 目的: 解析 Blockbench 基岩版格式（*.geo.json，format_version 1.12.0）第一人稱雙臂與槍械骨骼幾何：
 *   - 統一骨骼階層：
 *       root -> right_arm（虎口／手腕軸心）-> right_hand / right_forearm / right_upper_arm（大臂可省略，舊模型相容）
 *       root -> left_arm （虎口／手腕軸心）-> left_hand  / left_forearm  / left_upper_arm
 *     小臂與大臂的姿勢由渲染層雙骨骼 IK（FirstPersonArmIk）每幀解算；肩窩錨點是 root 的 locator right_shoulder／left_shoulder。
 *       root -> weapon_anchor -> gun_body -> slide / magazine / muzzle_point
 *   - 同時支援標準 Box UV 與 Per-Face UV，並依玩家 Skin 模型（Steve 4px / Alex 3px）自動適配雙臂尺寸與 UV。
 */
public final class BedrockGeoModel {

    public static final List<String> REQUIRED_STANDARD_BONES = List.of(
        "root",
        "right_arm", "right_forearm", "right_hand",
        "left_arm", "left_forearm", "left_hand",
        "weapon_anchor", "gun_body", "slide", "magazine", "muzzle_point"
    );

    public record Description(
        String identifier,
        int textureWidth,
        int textureHeight,
        float visibleBoundsWidth,
        float visibleBoundsHeight,
        Vector3f visibleBoundsOffset
    ) {}

    public record FaceUv(float u, float v, float uSize, float vSize) {}

    public record Cube(
        Vector3f origin,
        Vector3f size,
        @Nullable Vector3f pivot,
        Vector3f rotationDeg,
        float inflate,
        boolean mirror,
        @Nullable int[] boxUv,
        Map<String, FaceUv> faceUvs,
        @Nullable String armRole,
        float crossSectionScale,
        @Nullable int[] sleeveUv,
        @Nullable float[] skinRows,
        @Nullable List<String> endCaps
    ) {
        public boolean isArmSegment() {
            return armRole != null && !armRole.isBlank();
        }
    }

    public record Bone(
        String name,
        @Nullable String parent,
        Vector3f pivot,
        Vector3f rotationDeg,
        List<Cube> cubes,
        Map<String, Vector3f> locators,
        List<String> childrenNames
    ) {}

    /**
     * 依 Classic（Steve 4px 寬臂）或 Slim（Alex 3px 細臂）換算後的手臂段：幾何（px，沿局部 +Z 往肩膀）＋64x64 皮膚展開。
     *   texU／texV、sleeveU／sleeveV＝手臂（袖子）在皮膚上的區塊左上角（端蓋列），側面 12 列從 texV+boxD 開始；
     *   rowAtZ0／rowAtZ1＝方塊 z0 端與 z1 端對應的側面列（0＝肩、12＝拳），手掌／小臂／大臂接成同一條連續皮膚；
     *   capFist／capShoulder＝z0 端畫拳頭底蓋、z1 端畫肩膀頂蓋（其餘端在關節重疊段內，用該列皮膚封口）；
     *   baseInflate＝皮膚層外擴（重疊段防 Z-fighting），inflate＝袖子層再外擴。
     */
    public record AdaptedArmCube(
        Vector3f origin,
        Vector3f size,
        int texU,
        int texV,
        int boxW,
        int boxH,
        int boxD,
        int sleeveU,
        int sleeveV,
        float inflate,
        float baseInflate,
        float rowAtZ0,
        float rowAtZ1,
        boolean capFist,
        boolean capShoulder
    ) {}

    private static final Map<String, BedrockGeoModel> CACHE = new ConcurrentHashMap<>();

    private final String formatVersion;
    private final Description description;
    private final Map<String, Bone> bonesByName;
    private final List<Bone> orderedBones;

    private BedrockGeoModel(String formatVersion, Description description,
                            Map<String, Bone> bonesByName, List<Bone> orderedBones) {
        this.formatVersion = formatVersion;
        this.description = description;
        this.bonesByName = Collections.unmodifiableMap(bonesByName);
        this.orderedBones = Collections.unmodifiableList(orderedBones);
    }

    @Nullable
    public static BedrockGeoModel loadFromResources(String resourcePath) {
        return CACHE.computeIfAbsent(resourcePath, path -> {
            try (InputStream is = BedrockGeoModel.class.getClassLoader().getResourceAsStream(path)) {
                if (is == null) return null;
                try (InputStreamReader r = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                    return parse(JsonParser.parseReader(r).getAsJsonObject());
                }
            } catch (Exception ignored) {
                return null;
            }
        });
    }

    /** 清空模型快取（F3+T 熱重載）。 */
    public static void clearCache() {
        CACHE.clear();
    }

    public static BedrockGeoModel parse(String json) {
        return parse(JsonParser.parseString(json).getAsJsonObject());
    }

    public static BedrockGeoModel parse(JsonObject root) {
        String fmt = root.has("format_version") ? root.get("format_version").getAsString() : "1.12.0";
        JsonArray geos = root.getAsJsonArray("minecraft:geometry");
        if (geos == null || geos.isEmpty()) {
            throw new IllegalArgumentException("Missing minecraft:geometry array in .geo.json");
        }
        JsonObject geo = geos.get(0).getAsJsonObject();
        JsonObject descObj = geo.has("description") ? geo.getAsJsonObject("description") : new JsonObject();
        Description desc = new Description(
            descObj.has("identifier") ? descObj.get("identifier").getAsString() : "geometry.unknown",
            descObj.has("texture_width") ? descObj.get("texture_width").getAsInt() : 64,
            descObj.has("texture_height") ? descObj.get("texture_height").getAsInt() : 64,
            descObj.has("visible_bounds_width") ? descObj.get("visible_bounds_width").getAsFloat() : 2.0f,
            descObj.has("visible_bounds_height") ? descObj.get("visible_bounds_height").getAsFloat() : 2.0f,
            readVec3(descObj, "visible_bounds_offset", 0, 0, 0)
        );

        Map<String, List<String>> childMap = new LinkedHashMap<>();
        record RawBone(String name, @Nullable String parent, Vector3f pivot, Vector3f rot,
                       List<Cube> cubes, Map<String, Vector3f> locators) {}
        List<RawBone> raws = new ArrayList<>();
        JsonArray bonesArr = geo.getAsJsonArray("bones");
        if (bonesArr != null) {
            for (JsonElement el : bonesArr) {
                JsonObject bo = el.getAsJsonObject();
                String name = bo.get("name").getAsString();
                String parent = bo.has("parent") ? bo.get("parent").getAsString() : null;
                Vector3f pivot = readVec3(bo, "pivot", 0, 0, 0);
                Vector3f rot = readVec3(bo, "rotation", 0, 0, 0);

                List<Cube> cubes = new ArrayList<>();
                if (bo.has("cubes") && bo.get("cubes").isJsonArray()) {
                    for (JsonElement ce : bo.getAsJsonArray("cubes")) {
                        cubes.add(parseCube(ce.getAsJsonObject()));
                    }
                }
                Map<String, Vector3f> locators = new LinkedHashMap<>();
                if (bo.has("locators") && bo.get("locators").isJsonObject()) {
                    for (var entry : bo.getAsJsonObject("locators").entrySet()) {
                        if (entry.getValue().isJsonArray()) {
                            locators.put(entry.getKey(), readArrVec3(entry.getValue().getAsJsonArray(), 0, 0, 0));
                        } else if (entry.getValue().isJsonObject()) {
                            locators.put(entry.getKey(), readVec3(entry.getValue().getAsJsonObject(), "offset", 0, 0, 0));
                        }
                    }
                }
                raws.add(new RawBone(name, parent, pivot, rot, List.copyOf(cubes), Collections.unmodifiableMap(locators)));
                if (parent != null) {
                    childMap.computeIfAbsent(parent, k -> new ArrayList<>()).add(name);
                }
            }
        }

        Map<String, Bone> map = new LinkedHashMap<>();
        List<Bone> list = new ArrayList<>(raws.size());
        for (RawBone rb : raws) {
            List<String> kids = childMap.getOrDefault(rb.name(), List.of());
            Bone b = new Bone(rb.name(), rb.parent(), rb.pivot(), rb.rot(), rb.cubes(), rb.locators(), List.copyOf(kids));
            map.put(rb.name(), b);
            list.add(b);
        }
        return new BedrockGeoModel(fmt, desc, map, list);
    }

    private static Cube parseCube(JsonObject co) {
        Vector3f origin = readVec3(co, "origin", 0, 0, 0);
        Vector3f size = readVec3(co, "size", 1, 1, 1);
        Vector3f pivot = co.has("pivot") ? readVec3(co, "pivot", 0, 0, 0) : null;
        Vector3f rot = readVec3(co, "rotation", 0, 0, 0);
        float inflate = co.has("inflate") ? co.get("inflate").getAsFloat() : 0.0f;
        boolean mirror = co.has("mirror") && co.get("mirror").getAsBoolean();

        int[] boxUv = null;
        Map<String, FaceUv> faceUvs = new LinkedHashMap<>();
        if (co.has("uv")) {
            JsonElement uvEl = co.get("uv");
            if (uvEl.isJsonArray()) {
                JsonArray a = uvEl.getAsJsonArray();
                boxUv = new int[]{a.get(0).getAsInt(), a.get(1).getAsInt()};
            } else if (uvEl.isJsonObject()) {
                for (var entry : uvEl.getAsJsonObject().entrySet()) {
                    JsonObject fo = entry.getValue().getAsJsonObject();
                    JsonArray uv = fo.getAsJsonArray("uv");
                    JsonArray uvSize = fo.getAsJsonArray("uv_size");
                    faceUvs.put(entry.getKey(), new FaceUv(
                        uv.get(0).getAsFloat(), uv.get(1).getAsFloat(),
                        uvSize.get(0).getAsFloat(), uvSize.get(1).getAsFloat()
                    ));
                }
            }
        }
        String armRole = co.has("arm_role") ? co.get("arm_role").getAsString() : null;
        float crossScale = co.has("cross_section_scale") ? co.get("cross_section_scale").getAsFloat() : FirstPersonArmIk.CROSS_SECTION_SCALE;
        int[] sleeveUv = null;
        if (co.has("sleeve_uv") && co.get("sleeve_uv").isJsonArray()) {
            JsonArray sa = co.getAsJsonArray("sleeve_uv");
            sleeveUv = new int[]{sa.get(0).getAsInt(), sa.get(1).getAsInt()};
        }
        float[] skinRows = null;
        if (co.has("skin_rows") && co.get("skin_rows").isJsonArray()) {
            JsonArray ra = co.getAsJsonArray("skin_rows");
            skinRows = new float[]{ra.get(0).getAsFloat(), ra.get(1).getAsFloat()};
        }
        List<String> endCaps = null;
        if (co.has("end_caps") && co.get("end_caps").isJsonArray()) {
            List<String> caps = new ArrayList<>();
            for (JsonElement e : co.getAsJsonArray("end_caps")) caps.add(e.getAsString());
            endCaps = List.copyOf(caps);
        }
        return new Cube(origin, size, pivot, rot, inflate, mirror, boxUv,
            Collections.unmodifiableMap(faceUvs), armRole, crossScale, sleeveUv, skinRows, endCaps);
    }

    /**
     * 依玩家 Skin 骨架（slim=Alex 3px / wide=Steve 4px）適配手臂段寬度與 64x64 皮膚 UV。
     * 新模型（有 skin_rows）：長度與皮膚列取自 geo（產生器是唯一來源）；舊模型：手掌 z -2..2、前臂 z 2..10。
     */
    public static AdaptedArmCube adaptArmCubeForSkin(Cube cube, boolean slim) {
        int pxW = slim ? 3 : 4;
        float cross = cube.crossSectionScale() > 0.05f ? cube.crossSectionScale() : FirstPersonArmIk.CROSS_SECTION_SCALE;
        float w = pxW * cross;
        float h = 4.0f * cross;
        String role = cube.armRole() == null ? "" : cube.armRole();
        boolean hand = role.endsWith("_hand");
        boolean upper = role.endsWith("_upper_arm");
        boolean left = role.startsWith("left_");

        float zOrigin, zLen, row0, row1, baseInflate;
        boolean capFist, capShoulder;
        if (cube.skinRows() != null) {
            zOrigin = cube.origin().z;
            zLen = cube.size().z;
            row0 = cube.skinRows()[0];
            row1 = cube.skinRows()[1];
            baseInflate = cube.inflate();
            List<String> caps = cube.endCaps() == null ? List.of() : cube.endCaps();
            capFist = caps.contains("fist");
            capShoulder = caps.contains("shoulder");
        } else {
            // 舊模型：虎口樞紐對齊，手部 (4px) 為近掌端，前臂 (8px) 沿 +Z 向後方延伸
            zLen = hand ? 4.0f : 8.0f;
            zOrigin = hand ? -2.0f : 2.0f;
            row0 = hand ? 12.0f : 8.0f;
            row1 = hand ? 8.0f : 0.0f;
            baseInflate = 0.0f;
            capFist = hand;
            capShoulder = !hand;
        }
        Vector3f origin = new Vector3f(-w * 0.5f, -h * 0.5f, zOrigin);
        Vector3f size = new Vector3f(w, h, zLen);

        int baseU = left ? 32 : 40;
        int baseV = left ? 48 : 16;
        int sleeveU = left ? 48 : 40;
        int sleeveV = left ? 48 : 32;
        return new AdaptedArmCube(origin, size, baseU, baseV, pxW, 12, 4, sleeveU, sleeveV,
            0.25f * cross, baseInflate, row0, row1, capFist, capShoulder);
    }

    public boolean hasStandardHierarchy() {
        for (String req : REQUIRED_STANDARD_BONES) {
            if (!bonesByName.containsKey(req)) return false;
        }
        return "root".equals(bonesByName.get("right_arm").parent())
            && "right_arm".equals(bonesByName.get("right_forearm").parent())
            && "right_arm".equals(bonesByName.get("right_hand").parent())
            && "root".equals(bonesByName.get("left_arm").parent())
            && "left_arm".equals(bonesByName.get("left_forearm").parent())
            && "left_arm".equals(bonesByName.get("left_hand").parent())
            && "root".equals(bonesByName.get("weapon_anchor").parent())
            && "weapon_anchor".equals(bonesByName.get("gun_body").parent())
            && "gun_body".equals(bonesByName.get("slide").parent())
            && "gun_body".equals(bonesByName.get("magazine").parent())
            && "gun_body".equals(bonesByName.get("muzzle_point").parent());
    }

    public String formatVersion() { return formatVersion; }
    public Description description() { return description; }
    @Nullable public Bone getBone(String name) { return bonesByName.get(name); }
    public Map<String, Bone> bones() { return bonesByName; }
    public List<Bone> orderedBones() { return orderedBones; }

    private static Vector3f readVec3(JsonObject obj, String key, float dx, float dy, float dz) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return new Vector3f(dx, dy, dz);
        return readArrVec3(obj.getAsJsonArray(key), dx, dy, dz);
    }

    private static Vector3f readArrVec3(JsonArray arr, float dx, float dy, float dz) {
        if (arr.size() < 3) return new Vector3f(dx, dy, dz);
        return new Vector3f(arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat());
    }
}
