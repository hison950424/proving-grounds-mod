package com.provinggrounds.gun;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 檔案: FireMode.java
 * 目的: 計畫書 47-01 原生槍枝射擊模式（全自動／三連發／單發）。
 */
public enum FireMode {
    AUTO("AUTO", "全自動"),
    BURST("BURST", "三連發"),
    SEMI("SEMI", "半自動");

    public final String code;
    public final String zhLabel;

    FireMode(String code, String zhLabel) {
        this.code = code;
        this.zhLabel = zhLabel;
    }

    public static FireMode fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return SEMI;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "AUTO", "FULL_AUTO" -> AUTO;
            case "BURST", "3_BURST", "TRIPLE" -> BURST;
            case "SEMI", "SINGLE" -> SEMI;
            default -> throw new IllegalArgumentException("Unknown fire mode: " + raw);
        };
    }
}
