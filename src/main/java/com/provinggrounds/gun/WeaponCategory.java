package com.provinggrounds.gun;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 檔案: WeaponCategory.java
 * 目的: 計畫書 47-02 原生槍枝分類列舉（AR / SMG / SR / DMR / SG / PISTOL）。
 */
public enum WeaponCategory {
    AR("ar", "突擊步槍", "Assault Rifle", 0.0f),
    SMG("smg", "衝鋒槍", "SMG", 0.1f),
    SR("sr", "狙擊槍", "Sniper Rifle", 0.2f),
    DMR("dmr", "精確射手步槍", "Marksman Rifle", 0.3f),
    SG("sg", "霰彈槍", "Shotgun", 0.4f),
    PISTOL("pistol", "手槍", "Pistol", 0.5f);

    public final String key;
    public final String zhLabel;
    public final String enLabel;
    public final float modelPredicate;

    WeaponCategory(String key, String zhLabel, String enLabel, float modelPredicate) {
        this.key = key;
        this.zhLabel = zhLabel;
        this.enLabel = enLabel;
        this.modelPredicate = modelPredicate;
    }

    public boolean isSidearm() {
        return this == PISTOL;
    }

    public static WeaponCategory fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return AR;
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        return switch (norm) {
            case "AR", "RIFLE", "ASSAULT_RIFLE" -> AR;
            case "SMG", "SUBMACHINE_GUN" -> SMG;
            case "SR", "SNIPER", "SNIPER_RIFLE" -> SR;
            case "DMR", "MARKSMAN", "MARKSMAN_RIFLE" -> DMR;
            case "SG", "SHOTGUN" -> SG;
            case "PISTOL", "SIDEARM", "HANDGUN" -> PISTOL;
            default -> throw new IllegalArgumentException("Unknown weapon category: " + raw);
        };
    }
}
