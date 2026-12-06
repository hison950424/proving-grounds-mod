package com.provinggrounds.ui;

import com.provinggrounds.network.KillNoticePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 檔案: DetailedKillfeedRenderer.java
 * 目的: Phase 4 [P4-02] 右上角詳細擊殺名單統一繪製器（全模式共用：大逃殺、團隊死鬥、據點爭奪、槍王之王、迷你死鬥）。
 *   每行完整呈現：擊殺者名稱(自己/隊友/敵方/系統色) → 武器圖示與精確來源標籤 → 紅色準星爆頭圖示 → [擊倒]/[擊殺] 標籤 → 被擊殺者名稱。
 */
public final class DetailedKillfeedRenderer {

    public record Row(String killer, int killerColor, String victim, int victimColor,
                      ItemStack weapon, String weaponLabel, int flags, long timeMs) {
        public boolean headshot() { return (flags & KillNoticePacket.HEADSHOT) != 0; }
        public boolean knock() { return (flags & KillNoticePacket.KNOCK) != 0; }
    }

    public static final long SHOW_MS = 5000L;
    public static final long FADE_MS = 800L;

    private static final int COLOR_SELF = 0xFFD850;
    private static final int COLOR_ALLY = 0x5CE688;
    private static final int COLOR_ENEMY = 0xFF5C5C;
    private static final int COLOR_SYSTEM = 0xA8B2C2;

    private DetailedKillfeedRenderer() {}

    public static void render(GuiGraphicsExtractor g, Font font, int screenW, int topY, long now, float scale, List<Row> rows) {
        if (rows.isEmpty()) return;
        g.pose().pushMatrix();
        g.pose().translate((float) (screenW - 6), (float) topY);
        g.pose().scale(scale * 0.85f, scale * 0.85f);

        int ly = 0;
        for (Row r : rows) {
            long age = now - r.timeMs();
            if (age > SHOW_MS) continue;
            float fade = age < SHOW_MS - FADE_MS ? 1.0f : Math.max(0f, (SHOW_MS - age) / (float) FADE_MS);
            int alpha = Math.max(5, (int) (255 * fade));
            if (alpha < 8) continue;
            int a = alpha << 24;

            String kn = r.killer().isBlank() ? "系統" : AiTierLabel.decorate(r.killer());
            String vn = AiTierLabel.decorate(r.victim());
            String cause = (r.weaponLabel() == null || r.weaponLabel().isBlank()) ? "[淘汰]" : r.weaponLabel();
            String stateTag = r.knock() ? "[擊倒]" : "[擊殺]";

            int kw = font.width(kn);
            int itemW = r.weapon().isEmpty() ? 0 : 18;
            int cw = font.width(cause);
            int hsW = r.headshot() ? 13 : 0;
            int stW = font.width(stateTag);
            int vw = font.width(vn);

            int total = kw + 5 + itemW + cw + 4 + hsW + stW + 5 + vw + 8;
            int x = -total;

            g.fill(x - 4, ly - 2, 2, ly + 13, ((int) (0xA4 * fade) << 24) | 0x0E131C);
            // 1. 擊殺者名稱
            int kCol = r.killer().isBlank() ? COLOR_SYSTEM : resolveActorColor(r.killer(), r.killerColor());
            g.text(font, kn, x + 2, ly + 2, a | (kCol & 0xFFFFFF), true);
            int cx = x + 2 + kw + 5;

            // 2. 具體武器圖示＋來源標籤
            if (!r.weapon().isEmpty()) {
                g.item(r.weapon(), cx, ly - 2);
                cx += itemW;
            }
            g.text(font, cause, cx, ly + 2, a | 0xDCE4F0, true);
            cx += cw + 4;

            // 3. 爆頭紅色準星圖示（位於武器與狀態／被擊殺者之間）
            if (r.headshot()) {
                drawHeadshotCrosshair(g, cx + 4, ly + 5, a);
                cx += hsW;
            }

            // 4. [擊倒] / [擊殺] 狀態標籤
            int tagCol = r.knock() ? 0xFFA834 : 0xFF5454;
            g.text(font, stateTag, cx, ly + 2, a | tagCol, true);
            cx += stW + 5;

            // 5. 被擊殺者名稱
            int vCol = resolveActorColor(r.victim(), r.victimColor());
            g.text(font, vn, cx, ly + 2, a | (vCol & 0xFFFFFF), true);

            ly += 17;
        }
        g.pose().popMatrix();
    }

    /** 依觀看者視角區分：自己（金黃）、同隊隊友（翠綠）、敵方（珊瑚紅）。 */
    public static int resolveActorColor(String playerName, int fallbackTeamColor) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null) {
            if (playerName.equals(mc.player.getGameProfile().name())) {
                return COLOR_SELF;
            }
            for (Player other : mc.level.players()) {
                if (other.getGameProfile().name().equals(playerName)) {
                    if (mc.player.getTeam() != null && mc.player.getTeam().equals(other.getTeam())) {
                        return COLOR_ALLY;
                    }
                    return COLOR_ENEMY;
                }
            }
        }
        if (fallbackTeamColor != 0 && fallbackTeamColor != 0xFFFFFF) {
            return ClientTeamColors.colorFor(playerName, fallbackTeamColor);
        }
        return COLOR_ENEMY;
    }

    private static void drawHeadshotCrosshair(GuiGraphicsExtractor g, int cx, int cy, int alphaBits) {
        int red = alphaBits | 0xE62828;
        int core = alphaBits | 0xFFF2D0;
        // 外框準星四段缺口圓弧
        g.fill(cx - 3, cy - 4, cx + 4, cy - 3, red);
        g.fill(cx - 3, cy + 3, cx + 4, cy + 4, red);
        g.fill(cx - 4, cy - 3, cx - 3, cy + 4, red);
        g.fill(cx + 3, cy - 3, cx + 4, cy + 4, red);
        // 上下左右十字刻痕＋紅心亮點
        g.fill(cx, cy - 5, cx + 1, cy - 2, red);
        g.fill(cx, cy + 2, cx + 1, cy + 5, red);
        g.fill(cx - 5, cy, cx - 2, cy + 1, red);
        g.fill(cx + 2, cy, cx + 5, cy + 1, red);
        g.fill(cx, cy, cx + 1, cy + 1, core);
    }
}
