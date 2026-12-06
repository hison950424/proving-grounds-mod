package com.provinggrounds.ui;

import com.provinggrounds.network.S2CHitMarkerPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 檔案: PgHitMarkerHud.java
 * 目的: 計畫書 47-04 準心命中標記與音效（白標肉身、護甲對應色標、碎甲強化標與爆頭紅標）。
 */
public final class PgHitMarkerHud {

    private static final long DURATION_MS = 180L;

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
            float pitch = switch (kind) {
                case S2CHitMarkerPacket.KIND_HEADSHOT -> 1.55f;
                case S2CHitMarkerPacket.KIND_ARMOR_BREAK -> 0.85f;
                case S2CHitMarkerPacket.KIND_ARMOR -> 1.25f;
                default -> 1.05f;
            };
            mc.player.playSound(SoundEvents.ARROW_HIT_PLAYER, fatal ? 0.55f : 0.40f, pitch);
        }
    }

    public static final GuiLayer OVERLAY = (gfx, partialTick) -> {
        int sw = gfx.guiWidth(), sh = gfx.guiHeight();
        long elapsed = System.currentTimeMillis() - triggerMs;
        if (elapsed < 0 || elapsed > DURATION_MS) return;

        float fade = 1.0f - (elapsed / (float) DURATION_MS);
        int alpha = Math.max(0, Math.min(255, Math.round(fade * 255.0f)));
        int col = (alpha << 24) | (lastColor & 0x00FFFFFF);

        int cx = sw / 2;
        int cy = sh / 2;
        int gap = lastKind == S2CHitMarkerPacket.KIND_ARMOR_BREAK ? 5 : 4;
        int len = (lastKind == S2CHitMarkerPacket.KIND_HEADSHOT || lastFatal) ? 6 : 4;

        drawDiag(gfx, cx, cy, -1, -1, gap, len, col);
        drawDiag(gfx, cx, cy, 1, -1, gap, len, col);
        drawDiag(gfx, cx, cy, -1, 1, gap, len, col);
        drawDiag(gfx, cx, cy, 1, 1, gap, len, col);
    };

    private static void drawDiag(GuiGraphicsExtractor gfx, int cx, int cy, int sx, int sy, int gap, int len, int col) {
        for (int i = gap; i < gap + len; i++) {
            int px = cx + sx * i;
            int py = cy + sy * i;
            gfx.fill(px, py, px + 1, py + 1, col);
        }
    }
}
