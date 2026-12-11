package com.provinggrounds.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.neoforged.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 檔案: CrosshairConfig.java
 * 目的: 計畫書 v0.52.0 (16) 自訂動態準心配置、幾何渲染核心、預設模板與分享代碼編解碼引擎。
 *   支援中心圓點（開關／大小）、四向準心線段（開關／長度／粗細／基礎間隙）、黑框描邊、
 *   動態移動與後座力擴散開關、RGBA 調色盤，以及 `PGXH:v1:...` 一鍵複製／匯入分享代碼。
 */
public final class CrosshairConfig {

    public boolean showDot;
    public int dotSize;
    public boolean showArms;
    public int armLength;
    public int armThickness;
    public int innerGap;
    public boolean outline;
    public boolean dynamicSpread;
    public int colorArgb;

    public CrosshairConfig(boolean showDot, int dotSize, boolean showArms,
                           int armLength, int armThickness, int innerGap,
                           boolean outline, boolean dynamicSpread, int colorArgb) {
        this.showDot = showDot;
        this.dotSize = dotSize;
        this.showArms = showArms;
        this.armLength = armLength;
        this.armThickness = armThickness;
        this.innerGap = innerGap;
        this.outline = outline;
        this.dynamicSpread = dynamicSpread;
        this.colorArgb = colorArgb;
        clamp();
    }

    public CrosshairConfig copy() {
        return new CrosshairConfig(showDot, dotSize, showArms, armLength, armThickness, innerGap, outline, dynamicSpread, colorArgb);
    }

    public void clamp() {
        dotSize = Mth.clamp(dotSize, 1, 4);
        armLength = Mth.clamp(armLength, 2, 18);
        armThickness = Mth.clamp(armThickness, 1, 5);
        innerGap = Mth.clamp(innerGap, 1, 16);
        int a = (colorArgb >>> 24) & 0xFF;
        if (a < 16) colorArgb = (0xE6 << 24) | (colorArgb & 0x00FFFFFF);
    }

    // ── 預設風格模板 ──────────────────────────────────────────────────────────

    public static CrosshairConfig presetDefault() {
        return new CrosshairConfig(true, 2, true, 5, 1, 4, true, true, 0xE6F4F8FB);
    }

    public static CrosshairConfig presetProGreen() {
        return new CrosshairConfig(false, 1, true, 5, 2, 3, true, false, 0xFF28F06E);
    }

    public static CrosshairConfig presetDotOnly() {
        return new CrosshairConfig(true, 2, false, 4, 1, 3, true, false, 0xFF38BDF8);
    }

    public static CrosshairConfig presetMinimal() {
        return new CrosshairConfig(false, 1, true, 4, 1, 2, false, true, 0xC8FFFFFF);
    }

    // ── 分享代碼編碼／解析 (`PGXH:v1:...`) ───────────────────────────────────

    public String encodeShareCode() {
        clamp();
        return String.format(Locale.ROOT, "PGXH:v1:%d:%d:%d:%d:%d:%d:%d:%d:%08X",
            showDot ? 1 : 0, dotSize,
            showArms ? 1 : 0, armLength, armThickness, innerGap,
            outline ? 1 : 0, dynamicSpread ? 1 : 0, colorArgb);
    }

    @Nullable
    public static CrosshairConfig decodeShareCode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        String[] parts = raw.trim().split(":");
        if (parts.length != 11 || !"PGXH".equalsIgnoreCase(parts[0]) || !"v1".equalsIgnoreCase(parts[1])) {
            return null;
        }
        try {
            boolean dot = Integer.parseInt(parts[2]) != 0;
            int dotSz = Integer.parseInt(parts[3]);
            boolean arms = Integer.parseInt(parts[4]) != 0;
            int len = Integer.parseInt(parts[5]);
            int thick = Integer.parseInt(parts[6]);
            int gap = Integer.parseInt(parts[7]);
            boolean out = Integer.parseInt(parts[8]) != 0;
            boolean dyn = Integer.parseInt(parts[9]) != 0;
            int argb = (int) Long.parseLong(parts[10], 16);
            return new CrosshairConfig(dot, dotSz, arms, len, thick, gap, out, dyn, argb);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    // ── 本地檔案持久化（客戶端獨立保存） ─────────────────────────────────────

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    @Nullable private static volatile CrosshairConfig active;

    private static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve("provinggrounds-crosshair.json");
    }

    public static CrosshairConfig get() {
        if (active != null) return active;
        CrosshairConfig loaded = null;
        try {
            Path p = configPath();
            if (Files.isRegularFile(p)) {
                loaded = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), CrosshairConfig.class);
            }
        } catch (Throwable ignored) {}
        if (loaded == null) loaded = presetDefault();
        loaded.clamp();
        active = loaded;
        return loaded;
    }

    public static void setAndSave(CrosshairConfig next) {
        if (next == null) return;
        next.clamp();
        active = next.copy();
        try {
            Path p = configPath();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(active), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }

    // ── 準心繪製引擎（局內 HUD 與預覽視窗共用） ───────────────────────────────

    public static void renderAt(GuiGraphicsExtractor gfx, int cx, int cy, double spreadDeg, float bloom, CrosshairConfig cfg) {
        if (cfg == null) cfg = get();
        int dynExtra = cfg.dynamicSpread ? Mth.clamp((int) Math.round((spreadDeg + bloom) * 3.8), 0, 26) : 0;
        draw(gfx, cx, cy, Mth.clamp(cfg.innerGap + dynExtra, 1, 34), cfg);
    }

    /** 腰射用：四向內緣＝基本間距＋散射半徑（GUI px），上限畫面高的四分之一。 */
    public static void renderAtRadius(GuiGraphicsExtractor gfx, int cx, int cy, float radiusPx, CrosshairConfig cfg) {
        if (cfg == null) cfg = get();
        int extra = cfg.dynamicSpread ? Math.round(radiusPx) : 0;
        draw(gfx, cx, cy, Mth.clamp(cfg.innerGap + extra, 1, Math.max(34, gfx.guiHeight() / 4)), cfg);
    }

    private static void draw(GuiGraphicsExtractor gfx, int cx, int cy, int gap, CrosshairConfig cfg) {
        int col = cfg.colorArgb;
        int alpha = (col >>> 24) & 0xFF;
        int outlineAlpha = Math.round(alpha * 0.72f);
        int outCol = outlineAlpha << 24;

        if (cfg.showDot) {
            int halfNeg = cfg.dotSize / 2;
            int halfPos = cfg.dotSize - halfNeg;
            drawRect(gfx, cx - halfNeg, cy - halfNeg, cx + halfPos, cy + halfPos, col, cfg.outline ? outCol : 0);
        }

        if (cfg.showArms) {
            int t = cfg.armThickness;
            int len = cfg.armLength;
            int tNeg = t / 2;
            int tPos = t - tNeg;
            int oCol = cfg.outline ? outCol : 0;
            // 上
            drawRect(gfx, cx - tNeg, cy - gap - len, cx + tPos, cy - gap, col, oCol);
            // 下
            drawRect(gfx, cx - tNeg, cy + gap + (t == 1 ? 1 : 0), cx + tPos, cy + gap + (t == 1 ? 1 : 0) + len, col, oCol);
            // 左
            drawRect(gfx, cx - gap - len, cy - tNeg, cx - gap, cy + tPos, col, oCol);
            // 右
            drawRect(gfx, cx + gap + (t == 1 ? 1 : 0), cy - tNeg, cx + gap + (t == 1 ? 1 : 0) + len, cy + tPos, col, oCol);
        }
    }

    private static void drawRect(GuiGraphicsExtractor gfx, int x0, int y0, int x1, int y1, int col, int outlineCol) {
        if (outlineCol != 0) {
            gfx.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, outlineCol);
        }
        gfx.fill(x0, y0, x1, y1, col);
    }
}
