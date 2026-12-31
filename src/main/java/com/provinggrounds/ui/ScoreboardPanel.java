package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientArenaState;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.network.ArenaStatePacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 檔案: ScoreboardPanel.java
 * 目的: 戰績面板（只在客戶端；計畫書 5 的 E2）。團隊死鬥／佔點／槍王之王中，按住「戰績」鍵（預設 Caps Lock）
 *   在畫面右側顯示所有人的擊殺、死亡（團隊死鬥、佔點另外顯示金錢），放開就關閉。
 *   Caps Lock 是鎖定鍵：判斷用 GLFW 的按下／放開事件（KeyMapping.isDown），不看大小寫鎖定燈號。
 *   如果某台電腦放開事件不可靠，可把 [hud] scoreboard_toggle 設成 true：改成按一下開、再按一下關（不會自動淡出），
 *   或在按鍵設定把「戰績」改綁到普通按鍵。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ScoreboardPanel {

    public static final KeyMapping KEY = new KeyMapping("key.provinggrounds.scoreboard", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_CAPS_LOCK, "key.categories.provinggrounds");

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, w, h) -> render(g, w, h);

    private static boolean toggled;

    private ScoreboardPanel() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        while (KEY.consumeClick()) if (PGClientConfig.CLIENT.scoreboardToggle.get()) toggled = !toggled;
        if (!ClientArenaState.active() && !com.provinggrounds.client.ClientBRState.active()
            && com.provinggrounds.network.VenueBoardPacket.latest().isEmpty()) toggled = false;
    }

    private static boolean showing() {
        return PGClientConfig.CLIENT.scoreboardToggle.get() ? toggled : KEY.isDown();
    }

    private static void render(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !showing()) return;
        if (!ClientArenaState.active()) {
            if (com.provinggrounds.client.ClientBRState.active()) renderBr(g, w, h); // 大逃殺也可以開（計畫書 6 B1）
            else renderVenue(g, w, h); // 大廳的迷你死鬥戰績
            return;
        }
        ArenaStatePacket s = ClientArenaState.get();
        Font font = mc.font;
        boolean money = s.board().stream().anyMatch(r -> r.money() >= 0);
        boolean knocks = s.board().stream().anyMatch(r -> r.knockAssists() >= 0); // 有倒地：分擊殺助攻、倒地助攻兩欄
        int cMoney = money ? 38 : 0, rowH = 10, pw = 176 + cMoney + (knocks ? 26 : 0);
        int ph = 16 + s.board().size() * rowH;
        float scale = PGClientConfig.CLIENT.hudScale.get().floatValue();
        if (!HudLayout.enabled(HudLayout.El.SCOREBOARD)) return; // 位置、大小可在「HUD 介面設定」自訂
        // 面板高度跟人數有關：以自訂方框的右邊、垂直中心為準
        HudLayout.Box box = HudLayout.box(HudLayout.El.SCOREBOARD, w, h);
        scale *= HudLayout.scale(HudLayout.El.SCOREBOARD);
        float right = box.x() + box.w(), midY = box.y() + box.h() / 2f;
        HudLayout.beginAlpha(g, HudLayout.El.SCOREBOARD); // 文字／背景透明度（HUD 介面設定）
        g.pose().pushPose();
        g.pose().translate(right - pw * scale, Math.max(4, Math.min(h - ph * scale - 4, midY - ph * scale / 2)), 0);
        g.pose().scale(scale, scale, 1);
        g.fill(0, 0, pw, ph, 0xA00F141E);
        int cM = pw - 6, cN = pw - 26 - cMoney, cA = cN - (knocks ? 32 : 0), cD = cA - 22, cK = cD - 22;
        g.drawString(font, "戰績", 6, 4, 0xFFE8D060, false);
        g.drawString(font, "殺", cK, 4, 0xFFA0A8B8, false);
        g.drawString(font, "死", cD, 4, 0xFFA0A8B8, false);
        g.drawString(font, knocks ? "殺助" : "助", cA, 4, 0xFFA0A8B8, false);
        if (knocks) g.drawString(font, "倒助", cN, 4, 0xFFA0A8B8, false);
        if (money) g.drawString(font, "金錢", cM - font.width("金錢"), 4, 0xFFA0A8B8, false);
        int y = 15;
        String me = mc.player.getGameProfile().getName();
        for (ArenaStatePacket.Row r : s.board()) {
            if (r.name().equals(me)) g.fill(2, y - 1, pw - 2, y + rowH - 1, 0x30FFFFFF);
            int nameColor = r.online() ? 0xFF000000 | r.color() : 0xFF808080;
            String name = r.online() ? AiTierLabel.fit(font, r.name(), cK - 10) : font.plainSubstrByWidth(r.name() + "（離線）", cK - 10);
            g.drawString(font, name, 6, y, nameColor, false);
            g.drawString(font, String.valueOf(r.kills()), cK, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.deaths()), cD, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.assists()), cA, y, 0xFFFFFFFF, false);
            if (knocks) g.drawString(font, String.valueOf(Math.max(0, r.knockAssists())), cN, y, 0xFFFFFFFF, false);
            if (money && r.money() >= 0) {
                String m = "$" + r.money();
                g.drawString(font, m, cM - font.width(m), y, 0xFF4CC864, false);
            }
            y += rowH;
        }
        g.pose().popPose();
        g.flush();
        HudLayout.endAlpha(g);
    }

    /** 迷你死鬥戰績（大廳）：名字、殺、死、助。沒資料（還沒有人打過）就不畫。 */
    private static void renderVenue(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        var rows = com.provinggrounds.network.VenueBoardPacket.latest();
        if (rows.isEmpty() || !HudLayout.enabled(HudLayout.El.SCOREBOARD)) return;
        Font font = mc.font;
        int rowH = 10, pw = 176, ph = 16 + rows.size() * rowH;
        float scale = PGClientConfig.CLIENT.hudScale.get().floatValue() * HudLayout.scale(HudLayout.El.SCOREBOARD);
        HudLayout.Box box = HudLayout.box(HudLayout.El.SCOREBOARD, w, h);
        float right = box.x() + box.w(), midY = box.y() + box.h() / 2f;
        HudLayout.beginAlpha(g, HudLayout.El.SCOREBOARD);
        g.pose().pushPose();
        g.pose().translate(right - pw * scale, Math.max(4, Math.min(h - ph * scale - 4, midY - ph * scale / 2)), 0);
        g.pose().scale(scale, scale, 1);
        g.fill(0, 0, pw, ph, 0xA00F141E);
        int cA = pw - 12, cD = cA - 22, cK = cD - 22;
        g.drawString(font, "迷你死鬥戰績", 6, 4, 0xFFE8D060, false);
        g.drawString(font, "殺", cK, 4, 0xFFA0A8B8, false);
        g.drawString(font, "死", cD, 4, 0xFFA0A8B8, false);
        g.drawString(font, "助", cA, 4, 0xFFA0A8B8, false);
        int y = 15;
        String me = mc.player.getGameProfile().getName();
        for (var r : rows) {
            if (r.name().equals(me)) g.fill(2, y - 1, pw - 2, y + rowH - 1, 0x30FFFFFF);
            g.drawString(font, AiTierLabel.fit(font, r.name(), cK - 10), 6, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.kills()), cK, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.deaths()), cD, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.assists()), cA, y, 0xFFFFFFFF, false);
            y += rowH;
        }
        g.pose().popPose();
        g.flush();
        HudLayout.endAlpha(g);
    }

    /** 大逃殺戰績：名字（隊伍顏色）、擊殺、狀態（存活／倒地／陣亡）、被祭壇救回的次數。 */
    private static void renderBr(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        var rows = com.provinggrounds.network.BRBoardPacket.latest();
        if (rows.isEmpty() || !HudLayout.enabled(HudLayout.El.SCOREBOARD)) return;
        Font font = mc.font;
        int rowH = 10, pw = 252, ph = 16 + rows.size() * rowH;
        float scale = PGClientConfig.CLIENT.hudScale.get().floatValue() * HudLayout.scale(HudLayout.El.SCOREBOARD);
        HudLayout.Box box = HudLayout.box(HudLayout.El.SCOREBOARD, w, h);
        float right = box.x() + box.w(), midY = box.y() + box.h() / 2f;
        HudLayout.beginAlpha(g, HudLayout.El.SCOREBOARD);
        g.pose().pushPose();
        g.pose().translate(right - pw * scale, Math.max(4, Math.min(h - ph * scale - 4, midY - ph * scale / 2)), 0);
        g.pose().scale(scale, scale, 1);
        g.fill(0, 0, pw, ph, 0xA00F141E);
        int cK = pw - 150, cKa = pw - 128, cNa = pw - 100, cS = pw - 70, cA = pw - 6;
        g.drawString(font, "大逃殺戰績", 6, 4, 0xFFE8D060, false);
        g.drawString(font, "殺", cK, 4, 0xFFA0A8B8, false);
        g.drawString(font, "殺助", cKa, 4, 0xFFA0A8B8, false);
        g.drawString(font, "倒助", cNa, 4, 0xFFA0A8B8, false);
        g.drawString(font, "狀態", cS, 4, 0xFFA0A8B8, false);
        g.drawString(font, "祭壇", cA - font.width("祭壇"), 4, 0xFFA0A8B8, false);
        int y = 15;
        String me = mc.player.getGameProfile().getName();
        for (var r : rows) {
            if (r.name().equals(me)) g.fill(2, y - 1, pw - 2, y + rowH - 1, 0x30FFFFFF);
            boolean dead = r.state() == com.provinggrounds.network.BRBoardPacket.DEAD;
            int nameColor = dead ? 0xFF707070 : 0xFF000000 | r.color();
            g.drawString(font, AiTierLabel.fit(font, r.name(), cK - 10), 6, y, nameColor, false);
            g.drawString(font, String.valueOf(r.kills()), cK, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.assists()), cKa, y, 0xFFFFFFFF, false);
            g.drawString(font, String.valueOf(r.knockAssists()), cNa, y, 0xFFFFFFFF, false);
            String st = dead ? "陣亡" : r.state() == com.provinggrounds.network.BRBoardPacket.DOWNED ? "倒地" : "存活";
            int stColor = dead ? 0xFFE04848 : r.state() == com.provinggrounds.network.BRBoardPacket.DOWNED ? 0xFFE8C040 : 0xFF4CC864;
            g.drawString(font, st, cS, y, stColor, false);
            String alt = r.altarRevived() > 0 ? "已用 ×" + r.altarRevived() : "－";
            g.drawString(font, alt, cA - font.width(alt), y, r.altarRevived() > 0 ? 0xFFE8D060 : 0xFF6A7384, false);
            y += rowH;
        }
        g.pose().popPose();
        g.flush();
        HudLayout.endAlpha(g);
    }
}
