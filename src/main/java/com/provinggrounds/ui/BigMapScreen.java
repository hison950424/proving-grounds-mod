package com.provinggrounds.ui;

import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.client.ClientMapData;
import com.provinggrounds.client.ClientMenuData;
import com.provinggrounds.network.BRStatePacket;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.network.MapTeleportPacket;
import com.provinggrounds.network.MenuDataPacket;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: BigMapScreen.java
 * 目的: 大地圖與大廳地圖預覽（只在客戶端使用）。遊戲中按 M 打開；大廳為大逃殺模式時也可從選單開啟預覽。
 *   顯示：地形俯視圖、進行中的安全區（白）／下一圈（淺藍虛線）／空投／隊友／敵人／自己；
 *         大廳預覽時顯示選定地圖的虛線邊界與地形（若玩家位在該地圖範圍內才顯示自己座標）。
 *   操作：滾輪縮放（以滑鼠位置為中心）、左鍵點一下標點（每人一個）、左鍵按住拖曳移動、一般玩家右鍵回到全圖；
 *         管理員右鍵可開啟選單選擇「傳送到此處（TP）」或「重設全圖視角」。
 *         （或按 F／鍵盤選單鍵）；地圖太多時下拉選單可用滾輪捲動。
 *         非對局中所有玩家都能用上方下拉選單切換預覽任一張大逃殺地圖（只影響自己的畫面）。
 */
public class BigMapScreen extends Screen {

    private static final int BG     = 0xEB0F141E;
    private static final int BORDER = 0xFF2A3344;
    private static final int TEXT_DIM = 0xFFA0A8B8;
    private static final int ACCENT = 0xFFE8D060;
    private static final int CTX_ROW_H = 18;
    private static final int CTX_PAD = 3;

    private int mapX, mapY, mapSize;
    private double viewX, viewZ, span;     // 目前看的範圍（世界座標）
    private double fullX, fullZ, fullSpan; // 全圖範圍
    private int seenMapId = Integer.MIN_VALUE;
    private long seenMapVer = Long.MIN_VALUE;
    private boolean dragging;
    /** 按下左鍵的位置；移動超過幾像素才算拖移，沒超過放開就是標點。 */
    private double pressX, pressY;
    private boolean dragMoved;
    private static final double CLICK_SLOP = 3;

    private boolean ctxOpen;
    private int ctxX, ctxY, ctxW, ctxH;
    private int tpWorldX, tpWorldZ;
    private int ctxMapId = -1;
    @Nullable private String ctxNearestLabel;
    private List<String> ctxLabels = List.of();
    /** 這個畫面開啟後是否已向伺服器要過最新資料。 */
    private boolean requested;
    /** 自己指定預覽的地圖編號（-1 = 依大廳選定地圖）。 */
    private int forcedPreviewMapId;
    private int seenMenuVer = Integer.MIN_VALUE;
    private boolean mapDropOpen;
    private int dropX, dropY, dropW;
    /** 地圖下拉選單：最上面一列是第幾張地圖；最多同時顯示幾列。 */
    private int mapDropScroll;
    private static final int MAX_DROP_ROWS = 10;
    private double lastMouseX = -1, lastMouseY = -1;

    // ── 本地圖特色側欄（第 25 批）──────────────────────────────────────────
    /** 側欄最小寬度；地圖最小邊長（縮小地圖讓出側欄的下限）。 */
    private static final int FEAT_MIN_W = 110, FEAT_MIN_MAP = 170;
    /** 側欄靠在地圖右邊（不蓋住地圖）；畫面太窄放不下時改成「特色」按鈕開關的浮層。 */
    private boolean featDock, featOverlay, featOverlayOpen;
    private int featX, featY, featW, featH;
    private int featScroll, featMaxScroll;
    /** 左欄（地圖選擇＋標題＋特色說明）：側欄靠左時才有；寬度與左邊界。 */
    private int leftX, leftW;
    /** 地圖下拉按鈕的 y 與高（點在按鈕上＝收起選單用）。 */
    private int dropBtnY = 5, dropBtnH = 18;
    /** 這個畫面開啟後是否已依「目前所在位置」自動挑過預覽地圖。 */
    private boolean autoPicked;

    public BigMapScreen() {
        this(-1);
    }

    public BigMapScreen(int forcedPreviewMapId) {
        super(Tr.c("map.screen"));
        this.forcedPreviewMapId = forcedPreviewMapId;
    }

    @Override
    protected void init() {
        int avail = Math.max(64, Math.min(width - 20, height - 44));
        // 右邊要留側欄：兩側空間夠就照舊；不夠就把地圖縮小讓出來（地圖不可被蓋住）；縮到太小才改用按鈕開關的浮層
        featDock = false;
        featOverlay = false;
        int need = FEAT_MIN_W + 22;
        if ((width - avail) / 2 >= need) { mapSize = avail; featDock = true; }
        else if (width - 2 * need >= FEAT_MIN_MAP) { mapSize = width - 2 * need; featDock = true; }
        else { mapSize = avail; featOverlay = true; }
        mapX = (width - mapSize) / 2;
        mapY = 28;
        leftW = featDock ? Math.max(0, Math.min(230, mapX - 18)) : 0;
        leftX = mapX - 10 - leftW;
        if (featDock && leftW < 60) featDock = false; // 左邊放不下：退回浮層
        if (!featDock && !featOverlay) featOverlay = true;
        ctxOpen = false;
        mapDropOpen = false;
        // 每次打開都要一次最新資料：上次可能預覽過別張地圖，要換回大廳選定那張的俯視圖
        if (ClientMenuData.get() == null || (!requested && !isInActiveBR() && forcedPreviewMapId < 0)) {
            PGNetwork.sendToServer(new MenuRequestPacket());
        }
        requested = true;
        autoPickCurrentMap(); // 在某張地圖範圍內就先預覽那一張（排在選單請求之後送，後到的圖才是最後顯示的）
        seenMenuVer = ClientMenuData.version();
        computeFull();
        if (span <= 0) resetView();

        addRenderableWidget(new PGButton(mapX, 5, 60, 18, Tr.c("map.menu"), true, false, () -> {
            PGNetwork.sendToServer(new MenuRequestPacket());
            MainMenuScreen.openLobbyView();
            Minecraft.getInstance().setScreen(new MainMenuScreen());
        }));
        // 比賽中也能調 HUD 版面（設定畫面關掉後回到大地圖）
        addRenderableWidget(new PGButton(mapX + 66, 5, 64, 18, Component.literal("HUD 設定"), false, false,
            () -> Minecraft.getInstance().setScreen(new HudEditScreen(this))));

        // 非對局中所有玩家都可以切換預覽任意一張大逃殺地圖：側欄靠左時放在左欄最上面，否則放上方工具列
        if (!isInActiveBR()) {
            MenuDataPacket menu = ClientMenuData.get();
            if (menu != null && !menu.maps().isEmpty() && featDock) {
                MenuDataPacket.MapEntry cur = currentLobbyMap();
                String curName = cur == null ? "選擇地圖"
                    : "#" + cur.id() + " " + (cur.name().isBlank() ? "地圖" : cur.name());
                dropW = leftW;
                dropX = leftX;
                dropBtnY = mapY;
                dropBtnH = 18;
                dropY = mapY + 20;
                String btnText = font.plainSubstrByWidth(curName, dropW - 18) + " ▾";
                addRenderableWidget(new PGButton(dropX, dropBtnY, dropW, dropBtnH, Component.literal(btnText), mapDropOpen, false, () -> {
                    ctxOpen = false;
                    mapDropOpen = !mapDropOpen;
                }));
            } else if (menu != null && !menu.maps().isEmpty()) {
                int availW = (mapX + mapSize - 66 - 66) - (mapX + 136); // 右邊留給「清除標點」與「關閉」
                if (availW >= 72) {
                    MenuDataPacket.MapEntry cur = currentLobbyMap();
                    String curName = cur == null ? "選擇地圖"
                        : "#" + cur.id() + " " + (cur.name().isBlank() ? "地圖" : cur.name());
                    dropW = Math.min(180, availW);
                    dropX = mapX + 136 + (availW - dropW) / 2;
                    dropY = 25;
                    dropBtnY = 5;
                    dropBtnH = 18;
                    String btnText = font.plainSubstrByWidth(curName, dropW - 18) + " ▾";
                    addRenderableWidget(new PGButton(dropX, 5, dropW, 18, Component.literal(btnText), mapDropOpen, false, () -> {
                        ctxOpen = false;
                        mapDropOpen = !mapDropOpen;
                    }));
                }
            }
        }

        if (featOverlay) { // 畫面太窄：特色說明用按鈕開關（開著才會蓋在地圖上）
            addRenderableWidget(new PGButton(mapX, mapY + mapSize + 2, 46, 13,
                Component.literal(featOverlayOpen ? "特色 ✕" : "特色"), featOverlayOpen, false, () -> {
                    featOverlayOpen = !featOverlayOpen;
                    featScroll = 0;
                    rebuildWidgets();
                }));
        }
        addRenderableWidget(new PGButton(mapX + mapSize - 126, 5, 60, 18, Tr.c("map.clear_mark"), false, false, ClientPing::clearOwnMark));
        addRenderableWidget(new PGButton(mapX + mapSize - 60, 5, 60, 18, Tr.c("map.close"), false, false, this::onClose));
    }

    private boolean isAdmin() {
        Minecraft mc = Minecraft.getInstance();
        return (mc.player != null && mc.player.hasPermissions(2))
            || (ClientMenuData.get() != null && ClientMenuData.get().isOp());
    }

    private boolean isInActiveBR() {
        byte phase = ClientBRState.get().phase();
        return phase == ClientBRState.PHASE_PLANE || phase == ClientBRState.PHASE_ACTIVE;
    }

    @Nullable
    private MenuDataPacket.MapEntry currentLobbyMap() {
        MenuDataPacket menu = ClientMenuData.get();
        if (menu == null || menu.maps().isEmpty()) return null;
        if (forcedPreviewMapId >= 0) {
            for (MenuDataPacket.MapEntry m : menu.maps()) {
                if (m.id() == forcedPreviewMapId) return m;
            }
        }
        LobbyStatePacket lobby = ClientLobbyData.get();
        if (lobby != null) {
            for (MenuDataPacket.MapEntry m : menu.maps()) {
                if (m.id() == lobby.mapId()) return m;
            }
        }
        return menu.maps().get(0);
    }

    /** 全圖範圍：有俯視圖用圖片範圍，沒有時大廳預覽用選定地圖半徑、比賽中用目前安全區。 */
    private void computeFull() {
        ClientMapData.Image img = MapRender.image();
        if (img != null) {
            fullX = img.minX();
            fullZ = img.minZ();
            fullSpan = (double) img.size() * img.scale();
            seenMapId = img.mapId();
            seenMapVer = img.version();
            return;
        }
        MenuDataPacket.MapEntry lobbyMap = isInActiveBR() ? null : currentLobbyMap();
        if (lobbyMap != null && lobbyMap.radius() > 0) {
            double r = Math.max(64, lobbyMap.radius() * 1.1);
            fullX = lobbyMap.cx() - r;
            fullZ = lobbyMap.cz() - r;
            fullSpan = r * 2;
            seenMapId = lobbyMap.id();
            seenMapVer = 0L;
            return;
        }
        BRStatePacket s = ClientBRState.get();
        double r = Math.max(64, s.radius() > 0 ? s.radius() * 1.1 : 256);
        fullX = s.cx() - r;
        fullZ = s.cz() - r;
        fullSpan = r * 2;
        seenMapId = -1;
        seenMapVer = 0L;
    }

    private void resetView() {
        viewX = fullX;
        viewZ = fullZ;
        span = fullSpan;
    }

    private void openContextMenu(double mx, double my) {
        tpWorldX = (int) Math.floor(viewX + (mx - mapX) / (double) mapSize * span);
        tpWorldZ = (int) Math.floor(viewZ + (my - mapY) / (double) mapSize * span);
        ctxNearestLabel = null;
        double best = 48;
        if (ctxMapId >= 0) {
            for (com.provinggrounds.data.MapRegistry.RegionLabel lb : ClientMapData.labels(ctxMapId)) {
                double d = Math.hypot(lb.x() - (tpWorldX + 0.5), lb.z() - (tpWorldZ + 0.5));
                if (d <= best) { best = d; ctxNearestLabel = lb.name(); }
            }
        }
        ctxLabels = contextLabels();
        int maxW = 0;
        for (String s : ctxLabels) maxW = Math.max(maxW, font.width(s));
        ctxW = maxW + 16;
        ctxH = ctxLabels.size() * CTX_ROW_H + CTX_PAD * 2;
        ctxX = Math.max(4, Math.min(width - ctxW - 4, (int) mx));
        ctxY = Math.max(4, Math.min(height - ctxH - 4, (int) my));
        ctxOpen = true;
    }

    /** 右鍵選單：傳送、命名區域、（附近有名稱時）刪除名稱、重設視角。 */
    private List<String> contextLabels() {
        List<String> out = new java.util.ArrayList<>();
        out.add(Tr.t("map.tp_here") + " (" + tpWorldX + ", " + tpWorldZ + ")");
        if (ctxMapId >= 0) {
            out.add(ctxNearestLabel != null ? "修改區域名稱（" + ctxNearestLabel + "）" : "在此命名大區域");
            if (ctxNearestLabel != null) out.add("刪除區域名稱（" + ctxNearestLabel + "）");
        }
        out.add(Tr.t("map.reset_view"));
        return out;
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (mapDropOpen) { // 選單開著時滾輪只捲選單，不縮放底下的地圖
            MenuDataPacket menu = ClientMenuData.get();
            int total = menu != null ? menu.maps().size() : 0;
            mapDropScroll = clampDropScroll(mapDropScroll - (int) Math.signum(delta), total);
            return true;
        }
        ctxOpen = false;
        if (featVisible() && mx >= featX && mx < featX + featW && my >= featY && my < featY + featH) { // 滑鼠在側欄上：捲側欄，不縮放地圖
            featScroll = Math.max(0, Math.min(featMaxScroll, featScroll - (int) Math.signum(delta) * 14));
            return true;
        }
        if (!inMap(mx, my)) return super.mouseScrolled(mx, my, delta);
        double wx = viewX + (mx - mapX) / mapSize * span, wz = viewZ + (my - mapY) / mapSize * span;
        double newSpan = Math.max(48, Math.min(fullSpan, span * (delta > 0 ? 0.8 : 1.25)));
        viewX = wx - (mx - mapX) / mapSize * newSpan;
        viewZ = wz - (my - mapY) / mapSize * newSpan;
        span = newSpan;
        clampView();
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (mapDropOpen) {
            MenuDataPacket menu = ClientMenuData.get();
            List<MenuDataPacket.MapEntry> maps = menu != null ? menu.maps() : List.of();
            int dropH = visibleDropRows(maps.size()) * CTX_ROW_H + CTX_PAD * 2;
            dragging = false;
            if (button == 0 && mx >= dropX && mx < dropX + dropW && my >= dropY && my < dropY + dropH) {
                int idx = mapDropScroll + ((int) my - dropY - CTX_PAD) / CTX_ROW_H;
                mapDropOpen = false;
                if (idx >= 0 && idx < maps.size()) {
                    MenuDataPacket.MapEntry chosen = maps.get(idx);
                    PGButton.playClick(1.0f);
                    forcedPreviewMapId = chosen.id();
                    seenMapId = Integer.MIN_VALUE;
                    PGNetwork.sendToServer(new com.provinggrounds.network.MapPreviewPacket(chosen.id()));
                    rebuildWidgets();
                    return true;
                }
                return true;
            }
            mapDropOpen = false;
            // 點在下拉按鈕本身＝關閉選單；不往下傳，否則按鈕會再把選單打開
            if (mx >= dropX && mx < dropX + dropW && my >= dropBtnY && my < dropBtnY + dropBtnH) return true;
            super.mouseClicked(mx, my, button);
            return true;
        }
        if (ctxOpen) {
            dragging = false;
            if (button == 0 && mx >= ctxX && mx < ctxX + ctxW && my >= ctxY && my < ctxY + ctxH) {
                int row = ((int) my - ctxY - CTX_PAD) / CTX_ROW_H;
                ctxOpen = false;
                int last = ctxLabels.size() - 1;
                if (row == 0) {
                    PGButton.playClick(1.0f);
                    PGNetwork.sendToServer(new MapTeleportPacket(tpWorldX, tpWorldZ));
                    onClose();
                    return true;
                }
                if (row == last) {
                    PGButton.playClick(1.0f);
                    resetView();
                    return true;
                }
                if (row == 1 && ctxMapId >= 0) {
                    PGButton.playClick(1.0f);
                    double lx = tpWorldX + 0.5, lz = tpWorldZ + 0.5;
                    if (ctxNearestLabel != null) {
                        for (com.provinggrounds.data.MapRegistry.RegionLabel lb : ClientMapData.labels(ctxMapId)) {
                            if (lb.name().equals(ctxNearestLabel)) { lx = lb.x(); lz = lb.z(); break; }
                        }
                    }
                    Minecraft.getInstance().setScreen(new RegionLabelScreen(this, ctxMapId, lx, lz,
                        ctxNearestLabel != null ? ctxNearestLabel : ""));
                    return true;
                }
                if (row == 2 && ctxNearestLabel != null && ctxMapId >= 0) {
                    PGButton.playClick(1.0f);
                    PGNetwork.sendToServer(new com.provinggrounds.network.MapLabelActionPacket(ctxMapId, true, 0, 0, ctxNearestLabel));
                    return true;
                }
                return true;
            }
            if (button == 1 && inMap(mx, my) && isAdmin()) {
                openContextMenu(mx, my);
                return true;
            }
            ctxOpen = false;
            super.mouseClicked(mx, my, button);
            return true; // 關閉選單的這一下不穿透到地圖（不會誤標點或拖曳）
        }

        if (super.mouseClicked(mx, my, button)) return true;
        if (!inMap(mx, my)) return false;
        if (button == 1) {
            dragging = false;
            if (isAdmin()) openContextMenu(mx, my);
            else resetView();
            return true;
        }
        if (button == 0) {
            dragging = true;
            dragMoved = false;
            pressX = mx;
            pressY = my;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (ctxOpen || mapDropOpen) return true;
        if (dragging && button == 0) {
            if (!dragMoved && Math.hypot(mx - pressX, my - pressY) <= CLICK_SLOP) return true;
            dragMoved = true;
            viewX -= dx / mapSize * span;
            viewZ -= dy / mapSize * span;
            clampView();
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && !ctxOpen && !mapDropOpen && dragging && !dragMoved && inMap(mx, my)) {
            MapRender.View v = new MapRender.View(mapX, mapY, mapSize, mapSize, viewX, viewZ, span);
            if (MapRender.hitsOwnMark(v, pressX, pressY)) ClientPing.clearOwnMark(); // 再點一次自己的標點＝刪除
            else ClientPing.markOnMap(viewX + (pressX - mapX) / mapSize * span, viewZ + (pressY - mapY) / mapSize * span);
        }
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    /** 下拉選單實際顯示幾列（受畫面高度限制）。 */
    private int visibleDropRows(int total) {
        return Math.min(total, Math.max(1, Math.min(MAX_DROP_ROWS, (height - dropY - 12) / CTX_ROW_H)));
    }

    private int clampDropScroll(int scroll, int total) {
        return Math.max(0, Math.min(Math.max(0, total - visibleDropRows(total)), scroll));
    }

    private void clampView() {
        viewX = Math.max(fullX, Math.min(fullX + fullSpan - span, viewX));
        viewZ = Math.max(fullZ, Math.min(fullZ + fullSpan - span, viewZ));
    }

    private boolean inMap(double mx, double my) {
        return mx >= mapX && mx < mapX + mapSize && my >= mapY && my < mapY + mapSize;
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (ctxOpen || mapDropOpen || !inMap(mouseX, mouseY)) MapRender.clearHover(); else MapRender.setHover(mouseX, mouseY);
        if (ClientMenuData.version() != seenMenuVer) {
            rebuildWidgets();
        }
        renderBackground(g);
        boolean activeBR = isInActiveBR();
        MenuDataPacket.MapEntry lobbyMap = activeBR ? null : currentLobbyMap();
        ClientMapData.Image rawImg = MapRender.image();
        ClientMapData.Image curImg = (!activeBR && lobbyMap != null && rawImg != null && rawImg.mapId() != lobbyMap.id())
            ? null : rawImg;
        int curId = curImg != null ? curImg.mapId() : (lobbyMap != null ? lobbyMap.id() : -1);
        long curVer = curImg != null ? curImg.version() : 0L;
        if (fullSpan <= 0 || curId != seenMapId || curVer != seenMapVer) {
            computeFull();
            resetView();
        }

        g.fill(mapX - 2, mapY - 2, mapX + mapSize + 2, mapY + mapSize + 2, BORDER);
        g.fill(mapX - 1, mapY - 1, mapX + mapSize + 1, mapY + mapSize + 1, BG);

        MapRender.View v = new MapRender.View(mapX, mapY, mapSize, mapSize, viewX, viewZ, span);
        g.enableScissor(mapX, mapY, mapX + mapSize, mapY + mapSize);
        if (curImg != null) MapRender.drawTerrain(g, v);
        else {
            g.fill(v.x(), v.y(), v.x() + v.w(), v.y() + v.h(), 0xFF1A1F28);
        }
        BRStatePacket s = ClientBRState.get();
        if (curId >= 0) MapRender.drawHotZones(g, font, v, ClientMapData.hot(curId)); // 物資熱點（第 21 批）：最底層
        Entity cam = Minecraft.getInstance().getCameraEntity();
        if (activeBR) {
            if (s.nextRadius() >= 0) MapRender.drawCircle(g, v, s.nextCx(), s.nextCz(), s.nextRadius(), MapRender.NEXT_ZONE, 2 * 0.65f, true); // 下一圈 = 白圈粗度的 65%（計畫書 6 A11）
            ClientBRState.SmoothCircle sc = ClientBRState.smoothCircle();
            MapRender.drawCircle(g, v, sc.cx(), sc.cz(), sc.radius(), MapRender.ZONE, 2, false);
            MapRender.drawMarkers(g, font, v, true);
            if (cam != null && s.selfState() != ClientBRState.SELF_NONE && s.selfState() != ClientBRState.SELF_DEAD) {
                MapRender.drawSelf(g, font, v, cam.getX(), cam.getZ(), cam.getYRot());
            }
        } else {
            if (lobbyMap != null && lobbyMap.radius() > 0) {
                MapRender.drawCircle(g, v, lobbyMap.cx(), lobbyMap.cz(), lobbyMap.radius(), MapRender.ZONE, 1.5f, true);
            }
            MapRender.drawMarks(g, font, v, true); // 標點最先畫＝在祭壇、人物、區域名稱的下層
            if (curId >= 0) MapRender.drawAltarMarkers(g, v, ClientMapData.altars(curId));
            if (cam != null && cam.getX() >= fullX && cam.getX() <= fullX + fullSpan
                    && cam.getZ() >= fullZ && cam.getZ() <= fullZ + fullSpan) {
                MapRender.drawSelf(g, font, v, cam.getX(), cam.getZ(), cam.getYRot());
            }
        }
        if (curId >= 0) MapRender.drawRegionLabels(g, font, v, ClientMapData.labels(curId));
        MapRender.drawMarkLabel(g, font, v);
        MapRender.clearHover(); // 小地圖沒有滑鼠，不能殘留
        ctxMapId = curId;
        if (ctxOpen) {
            int px = (int) Math.round(v.px(tpWorldX + 0.5));
            int pz = (int) Math.round(v.pz(tpWorldZ + 0.5));
            int ox = px - font.width("◆") / 2;
            for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                g.drawString(font, "◆", ox + d[0], pz - 4 + d[1], 0xFF000000, false);
            }
            g.drawString(font, "◆", ox, pz - 4, ACCENT, false);
        }
        g.disableScissor();

        // 標題、座標、說明
        String mainTitle = !activeBR && lobbyMap != null ? Tr.t("map.preview_title", lobbyMap.name()) : Tr.t("map.title");
        String noImgNote = curImg == null ? Tr.t("map.no_image").trim() : null;
        int leftBottom = 0;
        if (featDock) {
            boolean hasSel = !activeBR && ClientMenuData.get() != null && !ClientMenuData.get().maps().isEmpty();
            leftBottom = renderLeftTitle(g, mainTitle, noImgNote, mapY + (hasSel ? 22 : 0));
        } else {
            renderMapTitle(g, mainTitle, noImgNote);
        }
        String keyLabel = ClientModEvents.OPEN_MENU.getTranslatedKeyMessage().getString();
        String help = Tr.t(isAdmin() ? "map.help_admin" : "map.help", keyLabel);
        if (inMap(mouseX, mouseY)) {
            int wx = ctxOpen ? tpWorldX : (int) Math.floor(viewX + (mouseX - mapX) / (double) mapSize * span);
            int wz = ctxOpen ? tpWorldZ : (int) Math.floor(viewZ + (mouseY - mapY) / (double) mapSize * span);
            help = "X " + wx + "  Z " + wz + "｜" + help;
        }
        int helpX = (width - font.width(help)) / 2;
        if (featOverlay) { // 左下角有「特色」按鈕：說明文字讓開並裁短
            helpX = Math.max(helpX, mapX + 52);
            help = font.plainSubstrByWidth(help, Math.max(0, width - helpX - 4));
        }
        g.drawString(font, help, helpX, mapY + mapSize + 5, TEXT_DIM, false);
        if (featDock) {
            featX = leftX;
            featW = leftW;
            featY = leftBottom + 6;
            featH = mapY + mapSize - featY;
        } else if (featOverlay && featOverlayOpen) {
            featX = mapX + 8;
            featY = mapY + 8;
            featW = Math.min(mapSize - 16, 230);
            featH = mapSize - 16;
        }
        if (featVisible()) renderFeatures(g, curId, featOverlay);
        super.render(g, mouseX, mouseY, partialTick);

        if (ctxOpen) renderContextMenu(g, mouseX, mouseY);
        if (mapDropOpen) renderMapDropdown(g, mouseX, mouseY);
    }

    private boolean featVisible() {
        return (featDock || (featOverlay && featOverlayOpen)) && featW >= 60 && featH >= 60;
    }

    /** 本地圖特色側欄：標題與內文（內文依側欄寬度自動換行，內容超過高度可用滾輪捲動）。文字由伺服器依實際設定組好。 */
    private void renderFeatures(GuiGraphics g, int mapId, boolean overlay) {
        int x = featX, y = featY, w = featW, h = featH;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER);
        g.fill(x, y, x + w, y + h, overlay ? 0xF4121824 : BG);
        g.drawString(font, "本地圖特色", x + 6, y + 5, ACCENT, false);
        g.fill(x + 4, y + 16, x + w - 4, y + 17, BORDER);
        int top = y + 20, viewH = h - 24;
        List<com.provinggrounds.data.MapFeatures.Item> items = mapId >= 0 ? ClientMapData.features(mapId) : null;
        if (items == null || items.isEmpty()) {
            g.drawString(font, items == null ? "載入中…" : "（這張地圖沒有說明）", x + 6, top, TEXT_DIM, false);
            featMaxScroll = 0;
            featScroll = 0;
            return;
        }
        int innerW = Math.max(40, w - 18);
        g.enableScissor(x + 1, top - 2, x + w - 1, y + h - 2);
        int cy = top - featScroll;
        for (com.provinggrounds.data.MapFeatures.Item it : items) {
            g.drawString(font, it.title(), x + 6, cy, ACCENT, false);
            cy += 11;
            for (FormattedCharSequence line : font.split(Component.literal(it.text()), innerW)) {
                g.drawString(font, line, x + 6, cy, 0xFFD8DEE9, false);
                cy += 10;
            }
            cy += 7;
        }
        g.disableScissor();
        int contentH = cy + featScroll - top;
        featMaxScroll = Math.max(0, contentH - viewH);
        featScroll = Math.max(0, Math.min(featMaxScroll, featScroll));
        if (featMaxScroll > 0) { // 捲軸
            int trackH = viewH;
            int barH = Math.max(10, trackH * viewH / contentH);
            int barY = top + (trackH - barH) * featScroll / featMaxScroll;
            g.fill(x + w - 5, top, x + w - 3, top + trackH, 0x35FFFFFF);
            g.fill(x + w - 5, barY, x + w - 3, barY + barH, ACCENT);
        }
    }

    private void renderMapDropdown(GuiGraphics g, int mouseX, int mouseY) {
        MenuDataPacket menu = ClientMenuData.get();
        List<MenuDataPacket.MapEntry> maps = menu != null ? menu.maps() : List.of();
        if (maps.isEmpty()) return;
        int curId = currentLobbyMap() != null ? currentLobbyMap().id() : -1;
        int visRows = visibleDropRows(maps.size());
        mapDropScroll = clampDropScroll(mapDropScroll, maps.size());
        int dropH = visRows * CTX_ROW_H + CTX_PAD * 2;
        g.fill(dropX - 1, dropY - 1, dropX + dropW + 1, dropY + dropH + 1, BORDER);
        g.fill(dropX, dropY, dropX + dropW, dropY + dropH, 0xF5121824);
        for (int r = 0; r < visRows; r++) {
            MenuDataPacket.MapEntry m = maps.get(mapDropScroll + r);
            int ry = dropY + CTX_PAD + r * CTX_ROW_H;
            boolean sel = m.id() == curId;
            boolean hov = mouseX >= dropX && mouseX < dropX + dropW && mouseY >= ry && mouseY < ry + CTX_ROW_H;
            if (sel) g.fill(dropX + 2, ry, dropX + dropW - 2, ry + CTX_ROW_H, 0x45E8D060);
            else if (hov) g.fill(dropX + 2, ry, dropX + dropW - 2, ry + CTX_ROW_H, 0x26FFFFFF);
            String label = font.plainSubstrByWidth("#" + m.id() + " " + (m.name().isBlank() ? "地圖" : m.name()), dropW - 14);
            g.drawString(font, label, dropX + 7, ry + 5, sel ? ACCENT : (hov ? 0xFFFFFFFF : TEXT_DIM), false);
        }
        if (maps.size() > visRows) { // 捲軸
            int barH = Math.max(8, dropH * visRows / maps.size());
            int barY = dropY + (dropH - barH) * mapDropScroll / Math.max(1, maps.size() - visRows);
            g.fill(dropX + dropW - 3, dropY + 2, dropX + dropW - 1, dropY + dropH - 2, 0x35FFFFFF);
            g.fill(dropX + dropW - 3, barY, dropX + dropW - 1, barY + barH, ACCENT);
        }
    }

    /** 左欄的地圖標題框（在地圖選擇按鈕下面）；回傳框底的 y，特色說明接在它下面。 */
    private int renderLeftTitle(GuiGraphics g, String mainTitle, @Nullable String subTitle, int y) {
        int maxTextW = leftW - 12;
        List<FormattedCharSequence> mainLines = font.split(Component.literal(mainTitle), maxTextW);
        List<FormattedCharSequence> subLines = (subTitle != null && !subTitle.isEmpty())
            ? font.split(Component.literal(subTitle), maxTextW) : List.of();
        int boxH = (mainLines.size() + subLines.size()) * 11 + 8;
        g.fill(leftX - 1, y - 1, leftX + leftW + 1, y + boxH + 1, BORDER);
        g.fill(leftX, y, leftX + leftW, y + boxH, BG);
        int ty = y + 5;
        for (FormattedCharSequence line : mainLines) {
            g.drawString(font, line, leftX + 6, ty, ACCENT, false);
            ty += 11;
        }
        for (FormattedCharSequence line : subLines) {
            g.drawString(font, line, leftX + 6, ty, TEXT_DIM, false);
            ty += 11;
        }
        return y + boxH;
    }

    /** 玩家所在位置落在某張大逃殺地圖範圍內（水平距離不超過半徑、主世界）就預覽那一張；重疊時取最靠中心的。選單資料還沒到就等下次。 */
    private void autoPickCurrentMap() {
        if (autoPicked || forcedPreviewMapId >= 0 || isInActiveBR()) return;
        MenuDataPacket menu = ClientMenuData.get();
        if (menu == null) return;
        autoPicked = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        int best = -1;
        double bestRatio = 2.0;
        for (MenuDataPacket.MapEntry m : menu.maps()) {
            if (m.radius() <= 0) continue;
            double ratio = Math.hypot(mc.player.getX() - m.cx(), mc.player.getZ() - m.cz()) / m.radius();
            if (ratio <= 1.0 && ratio < bestRatio) { bestRatio = ratio; best = m.id(); }
        }
        if (best < 0) return;
        forcedPreviewMapId = best;
        seenMapId = Integer.MIN_VALUE;
        PGNetwork.sendToServer(new com.provinggrounds.network.MapPreviewPacket(best));
    }

    private void renderMapTitle(GuiGraphics g, String mainTitle, @Nullable String subTitle) {
        int sideSpace = mapX - 14;
        if (sideSpace >= 64) {
            int maxTextW = sideSpace - 12;
            List<FormattedCharSequence> mainLines = font.split(Component.literal(mainTitle), maxTextW);
            List<FormattedCharSequence> subLines = (subTitle != null && !subTitle.isEmpty())
                ? font.split(Component.literal(subTitle), maxTextW) : List.of();
            int maxLineW = 0;
            for (FormattedCharSequence line : mainLines) maxLineW = Math.max(maxLineW, font.width(line));
            for (FormattedCharSequence line : subLines) maxLineW = Math.max(maxLineW, font.width(line));
            int boxW = Math.min(sideSpace, maxLineW + 12);
            int totalLines = mainLines.size() + subLines.size();
            int boxH = totalLines * 11 + 8;
            int bx = Math.max(6, mapX - 8 - boxW);
            int by = mapY;
            g.fill(bx - 1, by - 1, bx + boxW + 1, by + boxH + 1, BORDER);
            g.fill(bx, by, bx + boxW, by + boxH, BG);
            int ty = by + 5;
            for (FormattedCharSequence line : mainLines) {
                g.drawString(font, line, bx + 6, ty, ACCENT, false);
                ty += 11;
            }
            for (FormattedCharSequence line : subLines) {
                g.drawString(font, line, bx + 6, ty, TEXT_DIM, false);
                ty += 11;
            }
            return;
        }

        String fullTitle = mainTitle + (subTitle != null && !subTitle.isEmpty() ? " " + subTitle : "");
        int gapLeft = mapX + 136;
        int gapRight = mapX + mapSize - 66;
        int gapW = gapRight - gapLeft;
        if (gapW >= 24) {
            String clipped = font.width(fullTitle) > gapW
                ? font.plainSubstrByWidth(fullTitle, Math.max(0, gapW - font.width("…"))) + "…"
                : fullTitle;
            int tx = gapLeft + (gapW - font.width(clipped)) / 2;
            g.drawString(font, clipped, tx, 10, ACCENT, false);
        } else {
            int maxW = Math.max(16, mapSize - 12);
            String clipped = font.width(fullTitle) > maxW
                ? font.plainSubstrByWidth(fullTitle, Math.max(0, maxW - font.width("…"))) + "…"
                : fullTitle;
            int pillW = font.width(clipped) + 8;
            int bx = mapX + 4;
            int by = mapY + 4;
            g.fill(bx, by, bx + pillW, by + 13, 0xC00F141E);
            g.drawString(font, clipped, bx + 4, by + 3, ACCENT, false);
        }
    }

    private void renderContextMenu(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(ctxX - 1, ctxY - 1, ctxX + ctxW + 1, ctxY + ctxH + 1, BORDER);
        g.fill(ctxX, ctxY, ctxX + ctxW, ctxY + ctxH, 0xF5121824);
        String[] labels = ctxLabels.toArray(new String[0]);
        int last = labels.length - 1;
        for (int i = 0; i < labels.length; i++) {
            int ry = ctxY + CTX_PAD + i * CTX_ROW_H;
            boolean hovered = mouseX >= ctxX && mouseX < ctxX + ctxW && mouseY >= ry && mouseY < ry + CTX_ROW_H;
            if (hovered) g.fill(ctxX + 2, ry, ctxX + ctxW - 2, ry + CTX_ROW_H, 0x40E8D060);
            int color = i == 0 ? (hovered ? 0xFFFFEA80 : ACCENT)
                : i == last ? (hovered ? 0xFFFFFFFF : TEXT_DIM)
                : (hovered ? 0xFFB0F0FF : 0xFF80D0F0);
            g.drawString(font, labels[i], ctxX + 8, ry + 5, color, false);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && (ctxOpen || mapDropOpen)) {
            ctxOpen = false;
            mapDropOpen = false;
            return true;
        }
        if ((keyCode == 70 || keyCode == 348) && isAdmin()) { // F 或鍵盤選單鍵：在滑鼠位置開管理員選單
            boolean over = inMap(lastMouseX, lastMouseY);
            mapDropOpen = false;
            dragging = false;
            openContextMenu(over ? lastMouseX : mapX + mapSize / 2.0, over ? lastMouseY : mapY + mapSize / 2.0);
            return true;
        }
        if (ClientModEvents.OPEN_MENU.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
