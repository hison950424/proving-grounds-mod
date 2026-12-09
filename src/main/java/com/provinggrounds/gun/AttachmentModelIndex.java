package com.provinggrounds.gun;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/**
 * 配件模型對照（純邏輯、雙端可用；與 scripts/generate_gun_models.py 的 ATTACHMENT_ID_ORDER／long_gun_item_model 一一對應）。
 * <ul>
 *   <li>{@link #ORDER}：配件物品圖示的 attachment_id 範圍屬性（排序後索引 × 0.1）。</li>
 *   <li>mounted_* 屬性值：同一部位「該槍自己的那一款」共用同一個值（例如手槍消音器與步槍消音器都是 2），
 *       Glock 組合模型與長槍組合模型各自決定畫哪個模型。</li>
 *   <li>{@link #mountedModel}：第一人稱 Bedrock 路徑疊加的掛載模型名稱。</li>
 * </ul>
 */
public final class AttachmentModelIndex {

    /** 依字母排序（產生器 sorted(ATTACHMENTS)）；新增配件時兩邊同改。 */
    public static final List<String> ORDER = List.of(
        "angled_grip", "compensator", "compm4", "drum_mag", "extended_mag", "holo", "laser_sight",
        "lightweight_stock", "pistol_extended_mag", "pistol_suppressor", "precision_mag", "red_dot",
        "scope_2x", "scope_4x", "scope_6x", "scope_8x", "suppressor", "tactical_stock", "vertical_grip"
    );

    /** Glock 17 沿用 v0.52 的掛載模型檔名（手槍件對應到同一組 Glock 模型）。 */
    private static final Map<String, String> GLOCK_MOUNTED = Map.of(
        "red_dot", "pg_mounted_red_dot",
        "compensator", "pg_mounted_compensator",
        "pistol_suppressor", "pg_mounted_suppressor",
        "laser_sight", "pg_mounted_laser_sight",
        "pistol_extended_mag", "pg_mounted_extended_mag"
    );

    private AttachmentModelIndex() {}

    /** 物品圖示 attachment_id 屬性值；未知回傳 -1。 */
    public static float iconValue(@Nullable String aid) {
        int i = aid == null ? -1 : ORDER.indexOf(aid);
        return i < 0 ? -1.0f : i * 0.1f;
    }

    public static float mountedScope(@Nullable String aid) {
        if (aid == null) return 0.0f;
        return switch (aid) {
            case "red_dot" -> 1.0f;     // RMR（手槍）
            case "scope_2x" -> 2.0f;
            case "scope_4x" -> 3.0f;
            case "scope_8x" -> 4.0f;
            case "compm4" -> 5.0f;      // 全尺寸紅點（長槍）
            case "holo" -> 6.0f;        // 全息（長槍）
            case "scope_6x" -> 7.0f;    // 6 倍光學（長槍、連狙；瞄具批次 1 新增，接在最後避免舊值位移）
            default -> 0.0f;
        };
    }

    public static float mountedMuzzle(@Nullable String aid) {
        if ("compensator".equals(aid)) return 1.0f;
        if ("suppressor".equals(aid) || "pistol_suppressor".equals(aid)) return 2.0f;
        return 0.0f;
    }

    public static float mountedGrip(@Nullable String aid) {
        if ("angled_grip".equals(aid)) return 1.0f;
        if ("laser_sight".equals(aid)) return 2.0f;
        if ("vertical_grip".equals(aid)) return 3.0f;
        return 0.0f;
    }

    public static float mountedMagazine(@Nullable String aid) {
        return "extended_mag".equals(aid) || "pistol_extended_mag".equals(aid) ? 1.0f : 0.0f;
    }

    /** 第一人稱疊加用的掛載模型名稱；沒有對應模型回傳 null。 */
    @Nullable
    public static String mountedModel(@Nullable String weaponId, @Nullable String aid) {
        if (weaponId == null || aid == null || aid.isBlank()) return null;
        if ("glock_17".equals(weaponId)) return GLOCK_MOUNTED.get(aid);
        return "pg_mounted_" + weaponId + "_" + aid;
    }

    /** 彈匣類配件：第一人稱要綁在 magazine 骨骼上，換彈時跟著彈匣一起拔出、插回。 */
    public static boolean followsMagazineBone(@Nullable AttachmentSlot slot) {
        return slot == AttachmentSlot.MAGAZINE;
    }
}
