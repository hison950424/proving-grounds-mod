package com.provinggrounds.gun;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 檔案: AttachmentSlot.java
 * 目的: 計畫書 47-01 原生槍枝五大配件槽位（SCOPE / MUZZLE / GRIP / MAGAZINE / STOCK）。
 */
public enum AttachmentSlot {
    SCOPE("scope", "瞄具", "Scope"),
    MUZZLE("muzzle", "槍口", "Muzzle"),
    GRIP("grip", "握把", "Grip"),
    MAGAZINE("magazine", "彈匣", "Magazine"),
    STOCK("stock", "槍托", "Stock");

    public final String key;
    public final String zhLabel;
    public final String enLabel;

    AttachmentSlot(String key, String zhLabel, String enLabel) {
        this.key = key;
        this.zhLabel = zhLabel;
        this.enLabel = enLabel;
    }

    @Nullable
    public static AttachmentSlot fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "SCOPE", "OPTIC", "SIGHT" -> SCOPE;
            case "MUZZLE", "BARREL" -> MUZZLE;
            case "GRIP", "UNDERBARREL" -> GRIP;
            case "MAGAZINE", "MAG", "EXTENDED_MAG" -> MAGAZINE;
            case "STOCK" -> STOCK;
            default -> null;
        };
    }
}
