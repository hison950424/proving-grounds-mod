package com.provinggrounds.gun;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 檔案: AmmoType.java
 * 目的: 計畫書 47-01 原生四大彈藥類型，供 PgAmmoItem 與槍枝 JSON 共用。
 */
public enum AmmoType {
    LIGHT_AMMO("light_ammo", "輕型彈藥", "Light Ammo"),
    HEAVY_AMMO("heavy_ammo", "重型彈藥", "Heavy Ammo"),
    SNIPER_AMMO("sniper_ammo", "狙擊彈藥", "Sniper Ammo"),
    SHOTGUN_AMMO("shotgun_ammo", "霰彈彈藥", "Shotgun Ammo");

    public final String id;
    public final String zhLabel;
    public final String enLabel;

    AmmoType(String id, String zhLabel, String enLabel) {
        this.id = id;
        this.zhLabel = zhLabel;
        this.enLabel = enLabel;
    }

    public static AmmoType fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return LIGHT_AMMO;
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (AmmoType t : values()) {
            if (t.id.equals(norm) || t.name().toLowerCase(Locale.ROOT).equals(norm)) return t;
        }
        return switch (norm) {
            case "light", "medium" -> LIGHT_AMMO;
            case "heavy" -> HEAVY_AMMO;
            case "sniper" -> SNIPER_AMMO;
            case "shotgun" -> SHOTGUN_AMMO;
            default -> throw new IllegalArgumentException("Unknown ammo type: " + raw);
        };
    }
}
