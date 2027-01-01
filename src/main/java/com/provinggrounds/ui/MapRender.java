package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientMapData;
import com.provinggrounds.network.MapMarkersPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.MapColor;

import javax.annotation.Nullable;

/**
 * 檔案: MapRender.java
 * 目的: 大地圖與小地圖共用的繪圖（只在客戶端使用）。
 *   視窗 = 畫面上一個矩形（x, y, w, h），對應世界上以 (viewX, viewZ) 為左上角、寬 span 格的範圍，北方朝上。
 *   地形：伺服器產生的俯視圖（原版地圖顏色），收到後轉成材質。
 *   疊加：安全區（白）、下一圈（淺藍）、空投（黃）、隊友（隊伍色箭頭＋名字）、倒地隊友（紅白閃）、
 *         隊友看到的敵人（紅，漸淡）、自己（白箭頭）。
 */
public final class MapRender {

    private static final ResourceLocation TEXTURE = new ResourceLocation(ProvingGroundsMod.MOD_ID, "dynamic/br_map");
    @Nullable private static DynamicTexture texture;
    private static long builtVersion = Long.MIN_VALUE;
    private static int builtMap = Integer.MIN_VALUE;

    public static final int ZONE = 0xFFFFFFFF;
    public static final int NEXT_ZONE = 0xFF60C0FF;
    public static final int AIRDROP = 0xFFFFD040;
    public static final int ENEMY = 0xFFE04848;

    private MapRender() {}

    /** 世界 → 畫面的換算。 */
    public record View(int x, int y, int w, int h, double viewX, double viewZ, double span) {
        double px(double wx) { return x + (wx - viewX) / span * w; }
        double pz(double wz) { return y + (wz - viewZ) / span * h; }
        double blocksPerPixel() { return span / w; }
    }

    // ── 地形 ────────────────────────────────────────────────────────────────

    /** 目前的俯視圖（必要時重建材質）；沒有圖回傳 null。 */
    @Nullable
    public static ClientMapData.Image image() {
        if (com.provinggrounds.client.ClientArenaState.active()) return null; // 團隊模式沒有俯視圖（不要畫到大廳選的大逃殺地圖）
        ClientMapData.Image img = ClientMapData.image();
        if (img == null || img.size() <= 0) return null;
        if (img.version() != builtVersion || img.mapId() != builtMap) {
            NativeImage ni = new NativeImage(img.size(), img.size(), true);
            byte[] px = img.pixels();
            for (int z = 0; z < img.size(); z++) {
                for (int x = 0; x < img.size(); x++) {
                    int b = px[z * img.size() + x] & 0xFF;
                    // 沒有資料的格子透明；有資料的用原版地圖顏色（NativeImage 用 ABGR）
                    ni.setPixelRGBA(x, z, b < 4 ? 0 : MapColor.getColorFromPackedId(b));
                }
            }
            if (texture != null && texture.getPixels() != null
                    && texture.getPixels().getWidth() == img.size() && texture.getPixels().getHeight() == img.size()) {
                // 同尺寸：直接換像素重新上傳，不用建新材質
                texture.setPixels(ni);
                texture.upload();
            } else {
                // 尺寸不同（換地圖）：註冊新材質，TextureManager 會自動關閉舊的，這裡不要再 close 一次
                texture = new DynamicTexture(ni);
                Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            }
            builtVersion = img.version();
            builtMap = img.mapId();
        }
        return img;
    }

    /** 畫地形（只畫視窗與圖片重疊的部分，避免材質重複）。 */
    public static void drawTerrain(GuiGraphics g, View v) {
        g.fill(v.x(), v.y(), v.x() + v.w(), v.y() + v.h(), 0xFF1A1F28);
        ClientMapData.Image img = image();
        if (img == null) {
            drawGrid(g, v);
            return;
        }
        double imgX0 = img.minX(), imgZ0 = img.minZ(), imgSpan = (double) img.size() * img.scale();
        double wx0 = Math.max(v.viewX(), imgX0), wz0 = Math.max(v.viewZ(), imgZ0);
        double wx1 = Math.min(v.viewX() + v.span(), imgX0 + imgSpan), wz1 = Math.min(v.viewZ() + v.span(), imgZ0 + imgSpan);
        if (wx1 <= wx0 || wz1 <= wz0) return;
        int sx0 = (int) Math.floor(v.px(wx0)), sz0 = (int) Math.floor(v.pz(wz0));
        int sx1 = (int) Math.ceil(v.px(wx1)), sz1 = (int) Math.ceil(v.pz(wz1));
        float u = (float) ((wx0 - imgX0) / img.scale()), t = (float) ((wz0 - imgZ0) / img.scale());
        int uw = Math.max(1, (int) Math.round((wx1 - wx0) / img.scale()));
        int vh = Math.max(1, (int) Math.round((wz1 - wz0) / img.scale()));
        g.blit(TEXTURE, sx0, sz0, sx1 - sx0, sz1 - sz0, u, t, uw, vh, img.size(), img.size());
    }

    /** 沒有俯視圖時畫 100 格一條的格線。 */
    private static void drawGrid(GuiGraphics g, View v) {
        int step = 100;
        for (double wx = Math.ceil(v.viewX() / step) * step; wx < v.viewX() + v.span(); wx += step) {
            int sx = (int) v.px(wx);
            g.fill(sx, v.y(), sx + 1, v.y() + v.h(), 0x40FFFFFF);
        }
        for (double wz = Math.ceil(v.viewZ() / step) * step; wz < v.viewZ() + v.span(); wz += step) {
            int sz = (int) v.pz(wz);
            g.fill(v.x(), sz, v.x() + v.w(), sz + 1, 0x40FFFFFF);
        }
    }

    // ── 圈 ──────────────────────────────────────────────────────────────────

    /**
     * 效能（spark 實測）：GuiGraphics.fill() 平常每呼叫一次就送一次繪圖指令給顯示卡；圈是上千個小點，
     * 所以用 drawManaged 把整個圈合成一次送出。標記、自己的箭頭也一樣。
     */
    public static void drawCircle(GuiGraphics g, View v, double cx, double cz, double r, int color, float thickness, boolean dashed) {
        g.drawManaged(() -> drawCircle0(g, v, cx, cz, r, color, thickness, dashed));
    }

    /**
     * 用真正的螢幕像素畫圈（粗細可以是小數個介面像素，例如下一圈 = 白圈的 65%）。
     * thickness：介面像素；dashed：虛線（每段約 6 個介面像素）。
     */
    private static void drawCircle0(GuiGraphics g, View v, double cx, double cz, double r, int color, float thickness, boolean dashed) {
        if (r <= 0) return;
        double pr = r / v.blocksPerPixel();
        double scx = v.px(cx), scz = v.pz(cz);
        // 整個圓都在視窗外（例如小地圖只看得到圈內一小塊）就不用畫
        if (scx + pr < v.x() || scx - pr > v.x() + v.w() || scz + pr < v.y() || scz - pr > v.y() + v.h()) return;
        if (pr > Math.hypot(v.w(), v.h()) + Math.hypot(scx - (v.x() + v.w() / 2.0), scz - (v.y() + v.h() / 2.0))) return; // 視窗整個在圓內
        double gs = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        int tp = Math.max(1, (int) Math.round(thickness * gs)); // 螢幕像素的粗細
        double prPx = pr * gs;
        int n = (int) Math.max(48, Math.min(4000, prPx * 2 * Math.PI / Math.max(1.0, tp * 0.6)));
        double dashPx = 6 * gs;
        double vx0 = v.x() * gs - tp, vy0 = v.y() * gs - tp, vx1 = (v.x() + v.w()) * gs, vy1 = (v.y() + v.h()) * gs;
        g.pose().pushPose();
        g.pose().scale((float) (1 / gs), (float) (1 / gs), 1);
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            if (dashed && ((int) (a * prPx / dashPx)) % 2 == 1) continue;
            int sx = (int) Math.round((scx + Math.cos(a) * pr) * gs - tp / 2.0);
            int sz = (int) Math.round((scz + Math.sin(a) * pr) * gs - tp / 2.0);
            // 只畫落在視窗裡的點（小地圖上大圈的大部分點都在外面，省下大量繪圖）
            if (sx < vx0 || sx > vx1 || sz < vy0 || sz > vy1) continue;
            g.fill(sx, sz, sx + tp, sz + tp, color);
        }
        g.pose().popPose();
    }

    // ── 標記 ────────────────────────────────────────────────────────────────

    public static void drawMarkers(GuiGraphics g, Font font, View v, boolean names) {
        g.drawManaged(() -> drawMarkers0(g, font, v, names)); // 合成一次繪圖（見 drawCircle）
    }

    private static void drawMarkers0(GuiGraphics g, Font font, View v, boolean names) {
        drawMarks0(g, font, v, names); // 標點最先畫＝在所有人物、地標、名字的下層
        long now = System.currentTimeMillis();
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        boolean hideMates = me != null && me.hasEffect(com.provinggrounds.special.SpecialRegistry.FRIEND_OR_FOE.get()); // 敵我不分：隱藏隊友標記
        for (MapMarkersPacket.Marker m : ClientMapData.markers()) {
            int sx = (int) v.px(m.x()), sz = (int) v.pz(m.z());
            switch (m.kind()) {
                case MapMarkersPacket.AIRDROP -> airdropBox(g, sx, sz);
                case MapMarkersPacket.ALTAR, MapMarkersPacket.ALTAR_COOLDOWN -> altarIcon(g, sx, sz, m.kind() == MapMarkersPacket.ALTAR);
                case MapMarkersPacket.BELL, MapMarkersPacket.BELL_RUNG, MapMarkersPacket.BELL_RINGING -> {
                    boolean ringing = m.kind() == MapMarkersPacket.BELL_RINGING;
                    boolean rung = m.kind() == MapMarkersPacket.BELL_RUNG;
                    boolean on = (now / 250) % 2 == 0;
                    if (ringing) { // 正在敲響：閃爍光圈，不受「顯示名稱」開關影響
                        g.fill(sx - 9, sz - 9, sx + 10, sz + 10, on ? 0xAAFF3030 : 0x88FF9020);
                        g.fill(sx - 7, sz - 7, sx + 8, sz + 8, on ? 0xCCFF6040 : 0xCCFFB040);
                    }
                    bellIcon(g, sx, sz, rung);
                    if (ringing) {
                        String t = "正在敲響！";
                        g.drawString(font, t, sx - font.width(t) / 2, sz + 8, on ? 0xFFFF5050 : 0xFFFFE060, true);
                    } else if (names) {
                        g.drawString(font, rung ? "已敲響" : "鐘樓", sx - font.width(rung ? "已敲響" : "鐘樓") / 2, sz + 6,
                            rung ? 0xFFB0B0B0 : 0xFFFFD060, true);
                    }
                }
                case MapMarkersPacket.GATE_OPEN, MapMarkersPacket.GATE_CLOSED -> {
                    boolean open = m.kind() == MapMarkersPacket.GATE_OPEN;
                    gateIcon(g, sx, sz, open);
                    if (names) {
                        String t = m.name() + (open ? "（開）" : "（關）");
                        g.drawString(font, t, sx - font.width(t) / 2, sz + 6, open ? 0xFF80F080 : 0xFFFF7060, true);
                    }
                }
                case MapMarkersPacket.CARGO -> cargoIcon(g, sx, sz);
                case MapMarkersPacket.PORT, MapMarkersPacket.PORT_BUSY -> {
                    boolean busy = m.kind() == MapMarkersPacket.PORT_BUSY;
                    shipIcon(g, sx, sz, busy && (now / 400) % 2 == 0 ? 0xFFFFD040 : 0xFF50C8F0);
                    if (names) g.drawString(font, m.name(), sx - font.width(m.name()) / 2, sz + 7, busy ? 0xFFFFE070 : 0xFF90DCF8, true);
                }
                case MapMarkersPacket.BALLOON_READY, MapMarkersPacket.BALLOON_BUSY -> {
                    boolean ready = m.kind() == MapMarkersPacket.BALLOON_READY;
                    balloonIcon(g, sx, sz, ready ? 0xFFFF8030 : 0xFF8A8A8A);
                    if (names) {
                        String t = ready ? "氣球站" : "氣球站（使用／冷卻中）";
                        g.drawString(font, t, sx - font.width(t) / 2, sz + 7, ready ? 0xFFFFB070 : 0xFFB0B0B0, true);
                    }
                }
                case MapMarkersPacket.AIRDROP_FALLING -> { if ((now / 300) % 2 == 0) airdropBox(g, sx, sz); }
                case MapMarkersPacket.ENEMY -> {
                    float alpha = 1f - Math.min(1f, m.age() / 60f) * 0.7f;
                    arrow(g, font, sx, sz, m.yaw(), withAlpha(ENEMY, alpha), ENEMY_RING_IN, ENEMY_RING_OUT); // V-07：敵人高對比外框
                }
                case MapMarkersPacket.TEAMMATE_DOWNED -> {
                    if (hideMates) break;
                    int c = (now / 300) % 2 == 0 ? ENEMY : 0xFFFFFFFF;
                    box(g, sx, sz, 2, c);
                    if (names) label(g, font, sx, sz, Tr.t("map.downed_name", m.name()), c);
                }
                default -> { // 隊友（一律藍色，使用者回饋）、觀戰時的所有玩家（照隊伍顏色）
                    if (hideMates && m.kind() == MapMarkersPacket.TEAMMATE) break;
                    int c = 0xFF000000 | (m.kind() == MapMarkersPacket.TEAMMATE ? ClientTeamColors.MATE : m.color());
                    arrow(g, font, sx, sz, m.yaw(), c, MATE_RING_IN, MATE_RING_OUT); // V-07：隊友高對比外框
                    if (names) label(g, font, sx, sz, m.name(), c);
                }
            }
        }
        // 被害妄想症（計畫書 9）：假敵人紅點
        for (var f : com.provinggrounds.special.client.ClientPlan9Specials.fakeEnemies()) {
            int sx = (int) v.px(f.x()), sz = (int) v.pz(f.z());
            float alpha = 1f - Math.min(1f, f.age() / 60f) * 0.7f;
            arrow(g, font, sx, sz, f.yaw(), withAlpha(ENEMY, alpha), ENEMY_RING_IN, ENEMY_RING_OUT);
        }
        drawDeaths0(g, font, v, names);
        // 強力發光的目標（特殊物品）：閃爍的紅點，外圈白框
        for (com.provinggrounds.network.GlowSyncPacket.Entry e : com.provinggrounds.special.client.ClientSpecial.mapTargets()) {
            int sx = (int) v.px(e.x()), sz = (int) v.pz(e.z());
            box(g, sx, sz, 3, 0xFFFFFFFF);
            box(g, sx, sz, 2, (now / 250) % 2 == 0 ? 0xFFFF3030 : 0xFFB00000);
        }
    }

    /** 地圖標點目前的滑鼠位置（介面座標；只有大地圖會設，小地圖沒有滑鼠）。-1e9＝沒有。 */
    private static double hoverX = -1e9, hoverZ = -1e9;
    /** 滑鼠移到標點上（距離內）算「指到」：標點放大並顯示隊內編號、名字與距離。 */
    private static final double MARK_HIT = 6;

    public static void setHover(double mx, double my) { hoverX = mx; hoverZ = my; }

    public static void clearHover() { hoverX = -1e9; hoverZ = -1e9; }

    /** (sx, sz) 這個介面座標是否點在自己的標點上（再點一次自己的標點＝刪除）。 */
    public static boolean hitsOwnMark(View v, double sx, double sz) {
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return false;
        for (com.provinggrounds.network.MapMarkSyncPacket.Mark m : ClientPing.marks()) {
            if (!m.owner().equals(me.getUUID())) continue;
            if (Math.hypot(v.px(m.x()) - sx, v.pz(m.z()) - sz) <= MARK_HIT) return true;
        }
        return false;
    }

    /** 地圖標點（每人一個、不會過期）：小菱形（自己黃色、隊友藍色），畫在所有人物、地標與文字的下層；滑鼠指到才放大並顯示隊內編號。 */
    public static void drawMarks(GuiGraphics g, Font font, View v, boolean names) {
        g.drawManaged(() -> drawMarks0(g, font, v, names));
    }

    private static void drawMarks0(GuiGraphics g, Font font, View v, boolean names) {
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return;
        boolean hideMates = me.hasEffect(com.provinggrounds.special.SpecialRegistry.FRIEND_OR_FOE.get());
        com.provinggrounds.network.MapMarkSyncPacket.Mark hovered = names ? hoveredMark(v) : null;
        for (com.provinggrounds.network.MapMarkSyncPacket.Mark m : ClientPing.marks()) {
            boolean self = m.owner().equals(me.getUUID());
            if (hideMates && !self) continue;
            int sx = (int) v.px(m.x()), sz = (int) v.pz(m.z());
            if (sx < v.x() - 8 || sx > v.x() + v.w() + 8 || sz < v.y() - 8 || sz > v.y() + v.h() + 8) continue;
            int c = 0xFF000000 | (self ? 0xFFE040 : ClientTeamColors.MATE);
            boolean big = m == hovered;
            markGlyph(g, font, sx, sz, big ? 1.5f : 0.7f, c);
        }
    }

    /** 標點圖形：和 3D 畫面上的標點同一個「◆」字元，黑色描邊；scale 小＝平常、大＝滑鼠指到。 */
    private static void markGlyph(GuiGraphics g, Font font, int cx, int cy, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(scale, scale, 1f);
        int ox = -font.width("◆") / 2;
        for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
            g.drawString(font, "◆", ox + d[0], -4 + d[1], 0xFF000000, false);
        }
        g.drawString(font, "◆", ox, -4, color, false);
        g.pose().popPose();
    }

    /** 滑鼠指到的標點（重疊時取最近的；沒有滑鼠或沒指到＝null）。 */
    private static com.provinggrounds.network.MapMarkSyncPacket.Mark hoveredMark(View v) {
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        if (me == null || hoverX < -1e8) return null;
        boolean hideMates = me.hasEffect(com.provinggrounds.special.SpecialRegistry.FRIEND_OR_FOE.get());
        com.provinggrounds.network.MapMarkSyncPacket.Mark hovered = null;
        double best = MARK_HIT;
        for (com.provinggrounds.network.MapMarkSyncPacket.Mark m : ClientPing.marks()) {
            if (hideMates && !m.owner().equals(me.getUUID())) continue;
            double d = Math.hypot(v.px(m.x()) - hoverX, v.pz(m.z()) - hoverZ);
            if (d <= best) { best = d; hovered = m; }
        }
        return hovered;
    }

    /** 指到的標點的文字「#隊內編號 名字 (距離m)」：最後畫，不被其他東西蓋住（只有大地圖用）。 */
    public static void drawMarkLabel(GuiGraphics g, Font font, View v) {
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        com.provinggrounds.network.MapMarkSyncPacket.Mark h = hoveredMark(v);
        if (me == null || h == null) return;
        int sx = (int) v.px(h.x()), sz = (int) v.pz(h.z());
        int c = 0xFF000000 | (h.owner().equals(me.getUUID()) ? 0xFFE040 : ClientTeamColors.MATE);
        int dist = (int) Math.round(Math.hypot(h.x() - me.getX(), h.z() - me.getZ()));
        String text = Tr.t("map.mark_hover", h.number(), h.name(), dist);
        g.drawString(font, text, sx - font.width(text) / 2, sz - 18, c, true);
    }

    /** 大廳預覽：畫重生祭壇（伺服器以 MapLabelsPacket 同步，不會過期）。 */
    public static void drawAltarMarkers(GuiGraphics g, View v, java.util.List<net.minecraft.core.BlockPos> altars) {
        if (altars.isEmpty()) return;
        g.drawManaged(() -> {
            for (net.minecraft.core.BlockPos a : altars) {
                int sx = (int) v.px(a.getX() + 0.5), sz = (int) v.pz(a.getZ() + 0.5);
                if (sx < v.x() - 4 || sx > v.x() + v.w() + 4 || sz < v.y() - 4 || sz > v.y() + v.h() + 4) continue;
                altarIcon(g, sx, sz, true);
            }
        });
    }

    /** 物資熱點大區域（第 21 批）：半透明橘色圓盤＋虛線外框＋「熱點」字樣，畫在祭壇與人物下層。 */
    public static void drawHotZones(GuiGraphics g, Font font, View v, java.util.List<com.provinggrounds.data.HotZones.Zone> zones) {
        if (zones.isEmpty()) return;
        g.drawManaged(() -> {
            for (com.provinggrounds.data.HotZones.Zone z : zones) {
                double pr = z.r() / v.blocksPerPixel();
                double scx = v.px(z.x()), scz = v.pz(z.z());
                if (scx + pr < v.x() || scx - pr > v.x() + v.w() || scz + pr < v.y() || scz - pr > v.y() + v.h()) continue;
                int top = (int) Math.max(v.y(), Math.floor(scz - pr)), bot = (int) Math.min(v.y() + v.h(), Math.ceil(scz + pr));
                for (int row = top; row < bot; row++) {
                    double dz = row + 0.5 - scz;
                    double half = Math.sqrt(Math.max(0, pr * pr - dz * dz));
                    int x0 = (int) Math.max(v.x(), Math.floor(scx - half)), x1 = (int) Math.min(v.x() + v.w(), Math.ceil(scx + half));
                    if (x1 > x0) g.fill(x0, row, x1, row + 1, 0x2EFF8A1F);
                }
            }
        });
        for (com.provinggrounds.data.HotZones.Zone z : zones) drawCircle(g, v, z.x(), z.z(), z.r(), 0xFFFF8A1F, 1.5f, true);
        g.drawManaged(() -> {
            for (com.provinggrounds.data.HotZones.Zone z : zones) {
                int sx = (int) v.px(z.x()), sz = (int) v.pz(z.z());
                if (sx < v.x() || sx > v.x() + v.w() || sz < v.y() || sz > v.y() + v.h()) continue;
                String text = "熱點";
                int tx = sx - font.width(text) / 2, ty = sz + 8;
                for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) g.drawString(font, text, tx + d[0], ty + d[1], 0xFF000000, false);
                g.drawString(font, text, tx, ty, 0xFFFFB347, false);
            }
        });
    }

    /** 大區域名稱：粗體、黑色描邊，畫在區域中心。 */
    public static void drawRegionLabels(GuiGraphics g, Font font, View v, java.util.List<com.provinggrounds.data.MapRegistry.RegionLabel> labels) {
        if (labels.isEmpty()) return;
        g.drawManaged(() -> {
            for (com.provinggrounds.data.MapRegistry.RegionLabel lb : labels) {
                int sx = (int) v.px(lb.x()), sz = (int) v.pz(lb.z());
                if (sx < v.x() || sx > v.x() + v.w() || sz < v.y() || sz > v.y() + v.h()) continue;
                net.minecraft.network.chat.Component text = net.minecraft.network.chat.Component.literal(lb.name())
                    .withStyle(net.minecraft.ChatFormatting.BOLD);
                int tw = font.width(text);
                int tx = sx - tw / 2, ty = sz - 4;
                for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    g.drawString(font, text, tx + d[0], ty + d[1], 0xFF000000, false);
                }
                g.drawString(font, text, tx, ty, 0xFFFFF2C0, false);
            }
        });
    }

    /** 復活祭壇：紫色十字（冷卻中是灰色），外圈黑框。 */
    private static void altarIcon(GuiGraphics g, int x, int z, boolean ready) {
        int c = ready ? 0xFFB070FF : 0xFF808080;
        g.fill(x - 1, z - 4, x + 2, z + 4, 0xFF000000);
        g.fill(x - 3, z - 2, x + 4, z + 1, 0xFF000000);
        g.fill(x, z - 3, x + 1, z + 3, c);
        g.fill(x - 2, z - 1, x + 3, z, c);
    }

    /** 鐘樓圖示（第 25 批）：金色小鐘；已敲響（損壞）改灰色並畫紅叉。 */
    /** 山吹城機關：開＝綠色門框，關＝紅色門板。 */
    private static void gateIcon(GuiGraphics g, int x, int z, boolean open) {
        int c = open ? 0xFF50D050 : 0xFFE04838;
        g.fill(x - 5, z - 5, x + 6, z + 5, 0xFF000000);
        g.fill(x - 4, z - 4, x + 5, z - 2, c);
        if (open) {
            g.fill(x - 4, z - 2, x - 2, z + 4, c);
            g.fill(x + 3, z - 2, x + 5, z + 4, c);
        } else {
            for (int i = -4; i <= 4; i += 2) g.fill(x + i, z - 2, x + i + 1, z + 4, c);
            g.fill(x - 4, z, x + 5, z + 1, c);
        }
    }

    /** 物資貨櫃：橘色小長方形。 */
    private static void cargoIcon(GuiGraphics g, int x, int z) {
        g.fill(x - 3, z - 2, x + 4, z + 3, 0xFF000000);
        g.fill(x - 2, z - 1, x + 3, z + 2, 0xFFFF9020);
        g.fill(x, z - 1, x + 1, z + 2, 0xFFB05808);
    }

    private static void shipIcon(GuiGraphics g, int x, int z, int c) {
        g.fill(x - 6, z, x + 7, z + 2, 0xFF000000);   // 甲板
        g.fill(x - 5, z + 1, x + 6, z + 5, 0xFF000000);
        g.fill(x - 4, z - 5, x + 1, z + 1, 0xFF000000); // 船艛
        g.fill(x - 5, z + 1, x + 6, z + 2, c);
        g.fill(x - 4, z + 2, x + 5, z + 4, c);
        g.fill(x - 3, z - 4, x, z + 1, c);
        g.fill(x + 2, z - 1, x + 5, z + 1, c);
    }

    private static void balloonIcon(GuiGraphics g, int x, int z, int c) {
        g.fill(x - 2, z - 6, x + 3, z + 2, 0xFF000000);
        g.fill(x - 4, z - 5, x + 5, z, 0xFF000000);
        g.fill(x - 1, z - 5, x + 2, z + 1, c);
        g.fill(x - 3, z - 4, x + 4, z - 1, c);
        g.fill(x - 1, z + 2, x + 2, z + 5, 0xFF000000);
        g.fill(x, z + 3, x + 1, z + 4, 0xFFE0C080);
    }

    private static void bellIcon(GuiGraphics g, int x, int z, boolean rung) {
        int c = rung ? 0xFF8A8A8A : 0xFFFFC040;
        g.fill(x - 1, z - 5, x + 2, z - 4, 0xFF000000);   // 頂環
        g.fill(x - 3, z - 4, x + 4, z + 3, 0xFF000000);   // 外框
        g.fill(x - 4, z + 2, x + 5, z + 4, 0xFF000000);
        g.fill(x - 2, z - 3, x + 3, z + 2, c);            // 鐘身
        g.fill(x - 3, z + 2, x + 4, z + 3, c);            // 鐘口
        g.fill(x, z + 4, x + 1, z + 5, 0xFF000000);       // 鐘舌
        if (rung) {
            for (int i = -3; i <= 3; i++) {
                g.fill(x + i, z + i - 1, x + i + 1, z + i, 0xFFE04040);
                g.fill(x + i, z - i - 1, x + i + 1, z - i, 0xFFE04040);
            }
        }
    }

    /** 自己：綠色箭頭、四周加黑色邊框（計畫書 5 的 E1，比較好認）。 */
    public static void drawSelf(GuiGraphics g, Font font, View v, double x, double z, float yaw) {
        g.drawManaged(() -> drawSelf0(g, font, v, x, z, yaw)); // 合成一次繪圖（見 drawCircle）
    }

    private static void drawSelf0(GuiGraphics g, Font font, View v, double x, double z, float yaw) {
        int sx = (int) v.px(x), sz = (int) v.pz(z);
        g.pose().pushPose();
        g.pose().translate(sx, sz, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(yaw + 180));
        int ox = -font.width("▲") / 2;
        for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}}) {
            g.drawString(font, "▲", ox + d[0], -4 + d[1], 0xFF000000, false); // 黑色邊框
        }
        g.drawString(font, "▲", ox, -4, 0xFF3CE05A, false);
        g.pose().popPose();
    }


    /** 隊友：白色內框＋黑色外框；敵人：黑色內框＋亮紅外框（V-07，任何地形底色都清楚）。 */
    private static final int MATE_RING_IN = 0xFFFFFFFF, MATE_RING_OUT = 0xFF000000;
    private static final int ENEMY_RING_IN = 0xFF000000, ENEMY_RING_OUT = 0xFFFF2020;

    /** 箭頭（▲ 字元旋轉）：yaw 0 = 朝南（畫面下方）。ringIn／ringOut 是 1、2 像素寬的內外描邊。 */
    private static void arrow(GuiGraphics g, Font font, int sx, int sz, float yaw, int color, int ringIn, int ringOut) {
        g.pose().pushPose();
        g.pose().translate(sx, sz, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(yaw + 180));
        int ox = -font.width("▲") / 2;
        for (int r = 2; r >= 1; r--) {
            int ring = r == 2 ? ringOut : ringIn;
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    g.drawString(font, "▲", ox + dx, -4 + dy, ring, false);
                }
            }
        }
        g.drawString(font, "▲", ox, -4, color, false);
        g.pose().popPose();
    }

    /** 同隊隊友的死亡位置：骷髏＋「[陣亡] 玩家名稱」（V-06；固定螢幕像素大小）。 */
    private static void drawDeaths0(GuiGraphics g, Font font, View v, boolean names) {
        for (com.provinggrounds.network.MapDeathMarkSyncPacket.Mark m : ClientPing.deaths()) {
            int sx = (int) v.px(m.x()), sz = (int) v.pz(m.z());
            if (sx < v.x() - 40 || sx > v.x() + v.w() + 40 || sz < v.y() - 20 || sz > v.y() + v.h() + 20) continue;
            outlinedText(g, font, "☠", sx - font.width("☠") / 2, sz - 4, 0xFFFFFFFF);
            if (!names) continue; // 小地圖只畫圖示
            String text = Tr.t("map.death_label", m.name());
            g.drawString(font, text, sx - font.width(text) / 2, sz - 15, 0xFFFF6060, true);
        }
    }

    private static void outlinedText(GuiGraphics g, Font font, String s, int x, int y, int color) {
        for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}}) {
            g.drawString(font, s, x + d[0], y + d[1], 0xFF000000, false);
        }
        g.drawString(font, s, x, y, color, false);
    }

    /** 空投標記：原本的方塊（半徑 3）縮成 35%（AIRDROP_SCALE）。像素不能切一半，所以用縮放畫。 */
    private static final float AIRDROP_SCALE = 0.35f;

    private static void airdropBox(GuiGraphics g, int sx, int sz) {
        g.pose().pushPose();
        g.pose().translate(sx, sz, 0);
        g.pose().scale(AIRDROP_SCALE, AIRDROP_SCALE, 1);
        box(g, 0, 0, 3, AIRDROP);
        g.pose().popPose();
    }

    private static void box(GuiGraphics g, int sx, int sz, int r, int color) {
        g.fill(sx - r - 1, sz - r - 1, sx + r + 1, sz + r + 1, 0xFF000000);
        g.fill(sx - r, sz - r, sx + r, sz + r, color);
    }

    private static void label(GuiGraphics g, Font font, int sx, int sz, String text, int color) {
        g.drawString(font, text, sx - font.width(text) / 2, sz - 14, color, true);
    }

    private static int withAlpha(int argb, float a) {
        int alpha = Math.max(40, (int) (((argb >>> 24) & 0xFF) * a));
        return (alpha << 24) | (argb & 0xFFFFFF);
    }
}
