package com.provinggrounds.client.anim;

import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
import org.joml.Vector3f;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: RecoilPivot.java
 * 目的: 全武器第一人稱後座旋轉樞軸（槓桿支點，weapon_anchor 骨骼座標，px）。
 *   - 長槍（有槍托）：槍托抵肩墊錨點＝槍身模型最後端（weapon_anchor 底下所有方塊的最大 Z），高度取貼著後端那些方塊的中心。
 *     旋轉時抵肩處幾乎不動，位移隨力臂往前遞增，槍口擺最大。
 *   - 手槍（無槍托）：握把虎口／掌心錨點＝sockets.main_hand_grip（公尺 × 16），以手腕握持點為軸做槍口上翻。
 *   支點直接取自模型幾何與插槽（不在 Java 寫死座標）；每把槍算一次後快取。純邏輯，可單元測試。
 */
public final class RecoilPivot {

    /** 貼著最後端的方塊判定容差（px）。 */
    static final float REAR_TOLERANCE_PX = 0.8f;
    private static final Map<String, Vector3f> CACHE = new ConcurrentHashMap<>();

    private RecoilPivot() {}

    public static boolean usesGripPalm(WeaponDefinition def) {
        return def != null && def.category() == WeaponCategory.PISTOL;
    }

    /** 這把槍的後座支點（px，weapon_anchor 骨骼座標）；回傳新物件，可自由修改。 */
    public static Vector3f pivotPx(BedrockGeoModel geo, WeaponDefinition def) {
        if (def == null) return new Vector3f();
        return new Vector3f(CACHE.computeIfAbsent(def.id(), id -> compute(geo, def)));
    }

    public static void clearCache() {
        CACHE.clear();
    }

    static Vector3f compute(BedrockGeoModel geo, WeaponDefinition def) {
        if (usesGripPalm(def) || geo == null) {
            WeaponDefinition.Vec3f g = def.sockets().mainHandGrip().pos();
            return new Vector3f(g.x() * 16.0f, g.y() * 16.0f, g.z() * 16.0f);
        }
        return buttstockPx(geo);
    }

    /** 長槍槍托抵肩點：weapon_anchor 子樹所有方塊的最後端（+Z＝靠近射手），高度＝貼後端方塊的 Y 中心平均。 */
    public static Vector3f buttstockPx(BedrockGeoModel geo) {
        float maxZ = -Float.MAX_VALUE;
        for (BedrockGeoModel.Bone b : geo.orderedBones()) {
            if (!underWeapon(geo, b)) continue;
            for (BedrockGeoModel.Cube c : b.cubes()) maxZ = Math.max(maxZ, c.origin().z + c.size().z);
        }
        if (maxZ == -Float.MAX_VALUE) return new Vector3f();
        float ySum = 0f;
        int n = 0;
        for (BedrockGeoModel.Bone b : geo.orderedBones()) {
            if (!underWeapon(geo, b)) continue;
            for (BedrockGeoModel.Cube c : b.cubes()) {
                if (c.origin().z + c.size().z >= maxZ - REAR_TOLERANCE_PX) {
                    ySum += c.origin().y + c.size().y * 0.5f;
                    n++;
                }
            }
        }
        return new Vector3f(0f, n > 0 ? ySum / n : 0f, maxZ);
    }

    private static boolean underWeapon(BedrockGeoModel geo, BedrockGeoModel.Bone bone) {
        String name = bone.name();
        for (int guard = 0; name != null && guard < 64; guard++) {
            if ("weapon_anchor".equals(name)) return true;
            BedrockGeoModel.Bone b = geo.getBone(name);
            if (b == null) return false;
            name = b.parent();
        }
        return false;
    }
}
