package com.provinggrounds.ui;

import com.provinggrounds.network.S2CHitMarkerPacket;
import com.provinggrounds.registry.PgSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 檔案: PgHitMarkerHud.java
 * 目的: 計畫書 47-04 準心命中標記與音效（白標肉身、護甲對應色標、碎甲強化標與爆頭紅標）。
 */
public final class PgHitMarkerHud {

    private static final long DURATION_MS = 190L;

    private static volatile long triggerMs;
    private static volatile byte lastKind;
    private static volatile int lastColor = 0xFFFFFFFF;
    private static volatile boolean lastFatal;

    private PgHitMarkerHud() {}

    public static void trigger(byte kind, int tierColor, boolean fatal) {
        lastKind = kind;
        lastColor = switch (kind) {
            case S2CHitMarkerPacket.KIND_HEADSHOT -> 0xFFFF3B30;
            case S2CHitMarkerPacket.KIND_ARMOR, S2CHitMarkerPacket.KIND_ARMOR_BREAK -> tierColor | 0xFF000000;
            default -> 0xFFFFFFFF;
        };
        lastFatal = fatal;
        triggerMs = System.currentTimeMillis();

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            boolean headshot = kind == S2CHitMarkerPacket.KIND_HEADSHOT;
            float pitch = switch (kind) {
                case S2CHitMarkerPacket.KIND_HEADSHOT -> fatal ? 1.08f : 1.0f;
                case S2CHitMarkerPacket.KIND_ARMOR_BREAK -> 0.88f;
                case S2CHitMarkerPacket.KIND_ARMOR -> 1.10f;
                default -> 1.0f;
            };
            mc.player.playSound(
                headshot ? PgSounds.WEAPON_HIT_HEADSHOT.get() : PgSounds.WEAPON_HIT_BODY.get(),
                fatal ? 0.72f : 0.55f,
                pitch
            );
        }
    }

    public static final GuiLayer OVERLAY = (gfx, partialTick) -> {
        int sw = gfx.guiWidth(), sh = gfx.guiHeight();
        long elapsed = System.currentTimeMillis() - triggerMs;
        if (elapsed < 0 || elapsed > DURATION_MS) return;

        float t = elapsed / (float) DURATION_MS;
        float fade = 1.0f - t;
        int alpha = Math.max(0, Math.min(255, Math.round(fade * 255.0f)));
        int col = (alpha << 24) | (lastColor & 0x00FFFFFF);
        int outlineAlpha = Math.max(0, Math.min(180, Math.round(fade * 170.0f)));
        int outline = (outlineAlpha << 24);

        int cx = sw / 2;
        int cy = sh / 2;
        int popOffset = Math.round((1.0f - t) * 2.2f);
        int gap = (lastKind == S2CHitMarkerPacket.KIND_ARMOR_BREAK ? 5 : 4) + popOffset;
        int len = (lastKind == S2CHitMarkerPacket.KIND_HEADSHOT || lastFatal) ? 6 : 4;

        drawDiag(gfx, cx, cy, -1, -1, gap, len, col, outline);
        drawDiag(gfx, cx, cy, 1, -1, gap, len, col, outline);
        drawDiag(gfx, cx, cy, -1, 1, gap, len, col, outline);
        drawDiag(gfx, cx, cy, 1, 1, gap, len, col, outline);
    };

    private static void drawDiag(GuiGraphicsExtractor gfx, int cx, int cy, int sx, int sy, int gap, int len, int col, int outline) {
        for (int i = gap; i < gap + len; i++) {
            int px = cx + sx * i;
            int py = cy + sy * i;
            gfx.fill(px - 1, py, px + 2, py + 1, outline);
            gfx.fill(px, py - 1, px + 1, py + 2, outline);
        }
        for (int i = gap; i < gap + len; i++) {
            int px = cx + sx * i;
            int py = cy + sy * i;
            gfx.fill(px, py, px + 1, py + 1, col);
        }
    }
}
