package com.provinggrounds.ui;

import com.provinggrounds.client.ArenaCampPreview;
import com.provinggrounds.data.BRMapGenerator;
import com.provinggrounds.network.AdminPanelPacket;
import com.provinggrounds.network.MapPickPacket;
import com.provinggrounds.network.MenuDataPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 檔案: AdminPanelScreen.java
 * 目的: 管理員控制台工具（右鍵開啟）。採四頁籤清晰分區：
 *   - 分頁 1「大逃殺地圖」：左側單選指定地圖（或全部 5 張），右側自由勾選重製區域。
 *   - 分頁 2「團隊場地」：場地切換、生成／重建「黑曜地堡」，以及「重生點保護區」即時編輯器
 *     （支援圓形／方形、滾輪微調、以目前站位一鍵抓取邊界／半徑、世界 3D 預覽開關與 2D 即時俯視尺寸圖）。
 *   - 分頁 3「建圖工具」：整合浮空文字、物資點、建築放置與復原工具。
 *   - 分頁 4「系統維護」：方塊還原、重置回大廳、重載設定與統計查詢。
 */
public class AdminPanelScreen extends Screen {

    private static final int BG       = 0xEB0F141E;
    private static final int PANEL    = 0xCC161E2C;
    private static final int BORDER   = 0xFF2A3344;
    private static final int ACCENT   = 0xFFE8D060;
    private static final int TEXT     = 0xFFEAECEF;
    private static final int DIM      = 0xFF9AA4B4;
    private static final int GREEN    = 0xFF55E68A;
    private static final int RED_COL  = 0xFFFF5555;
    private static final int BLUE_COL = 0xFF55B8FF;
    private static final int ROW_SEL  = 0x45E8D060;
    private static final int ROW_HOV  = 0x24FFFFFF;

    private enum Tab { BR_MAP, ARENA, TOOLS, SYSTEM }

    private record WheelTarget(int x, int y, int w, int h, int sideIdx) {}

    private final AdminPanelPacket info;
    private String currentArenaId;
    private Tab tab = Tab.BR_MAP;
    /** -1 = 全部 5 張預設地圖；>= 0 = info.brMaps() 索引。 */
    private int selectedMapIdx;
    private int mapScroll = 0;
    private long deleteConfirmUntil = 0L;
    private long glassConfirmUntil = 0L;

    private boolean layerMajor = true;
    private boolean layerSmall = true;
    private boolean layerWild  = true;
    private boolean layerCover = true;

    private boolean campSquare;
    private int campRadius = 25;
    private boolean campEditBlue = false;
    /** 方形保護四邊長度（順序：北 -Z、南 +Z、西 -X、東 +X）。 */
    private final int[] campRed = { 25, 25, 25, 25 };
    private final int[] campBlue = { 25, 25, 25, 25 };

    private final List<WheelTarget> wheelTargets = new ArrayList<>();
    private String campFeedback = "";
    private long campFeedbackUntil = 0L;

    private int left, top, panelW, panelH;
    private int bodyTop, bodyBottom, listX, listW, rightX, rightW;

    private AdminPanelScreen(AdminPanelPacket info) {
        super(Component.literal("PG 管理員控制台"));
        this.info = info;
        this.currentArenaId = info.activeArenaId();
        this.selectedMapIdx = info.brMaps().isEmpty() ? -1 : 0;
        loadFromPreviewSaved();
    }

    private void loadFromPreviewSaved() {
        this.campSquare = ArenaCampPreview.savedSquare();
        this.campRadius = ArenaCampPreview.savedRadius();
        int[] sr = ArenaCampPreview.savedRedCopy();
        int[] sb = ArenaCampPreview.savedBlueCopy();
        System.arraycopy(sr, 0, this.campRed, 0, 4);
        System.arraycopy(sb, 0, this.campBlue, 0, 4);
    }

    private static String encodeSideCsv(int[] a) {
        return a[0] + "," + a[1] + "," + a[2] + "," + a[3];
    }

    public static void open(AdminPanelPacket info) {
        Minecraft.getInstance().setScreen(new AdminPanelScreen(info));
    }

    /** 伺服器回傳最新保護區與場地重生點後，保留視窗不關閉並即時刷新介面與世界預覽。 */
    public static void onCampSynced(String arenaId, String payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AdminPanelScreen scr) {
            boolean mapChanged = arenaId != null && !arenaId.isBlank() && !arenaId.equals(scr.currentArenaId);
            if (arenaId != null && !arenaId.isBlank()) {
                scr.currentArenaId = arenaId;
            }
            scr.loadFromPreviewSaved();
            if (scr.tab == Tab.ARENA) {
                scr.syncDraftToPreview();
            }
            scr.campFeedback = mapChanged ? "已切換場地並載入保護區尺寸" : "✓ 已套用儲存並同步世界預覽";
            scr.campFeedbackUntil = System.currentTimeMillis() + 4000L;
            scr.init();
        }
    }

    @Override
    protected void init() {
        panelW = Math.min(536, width - 16);
        panelH = Math.min(350, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        bodyTop = top + 34;
        bodyBottom = top + panelH - 28;
        listX = left + 10;
        listW = Math.min(168, panelW / 3);
        rightX = listX + listW + 10;
        rightW = left + panelW - 10 - rightX;

        clearWidgets();
        wheelTargets.clear();

        // 頂部 4 個分頁按鈕 + 關閉
        int tabY = top + 8;
        addRenderableWidget(new PGButton(left + 10, tabY, 88, 18, Component.literal("大逃殺地圖"),
            tab == Tab.BR_MAP, false, () -> switchTab(Tab.BR_MAP)));
        addRenderableWidget(new PGButton(left + 102, tabY, 76, 18, Component.literal("團隊場地"),
            tab == Tab.ARENA, false, () -> switchTab(Tab.ARENA)));
        addRenderableWidget(new PGButton(left + 182, tabY, 76, 18, Component.literal("建圖工具"),
            tab == Tab.TOOLS, false, () -> switchTab(Tab.TOOLS)));
        addRenderableWidget(new PGButton(left + 262, tabY, 76, 18, Component.literal("系統維護"),
            tab == Tab.SYSTEM, false, () -> switchTab(Tab.SYSTEM)));
        addRenderableWidget(new PGButton(left + panelW - 64, tabY, 54, 18, Component.literal("關閉"),
            false, false, this::onClose));

        // 底部狀態列右側常駐「取消目前作業」按鈕
        boolean hasJob = info.jobStatus() != null && !info.jobStatus().isBlank() && !info.jobStatus().contains("閒置");
        addBtn(left + panelW - 96, bodyBottom + 7, 86, 16, "取消目前作業", hasJob, hasJob, () -> exec("br_cancel", ""));

        if (tab == Tab.ARENA) {
            syncDraftToPreview();
        } else {
            ArenaCampPreview.clearDraft();
        }

        switch (tab) {
            case BR_MAP -> initBrTab();
            case ARENA -> initArenaTab();
            case TOOLS -> initToolsTab();
            case SYSTEM -> initSystemTab();
        }
    }

    private void switchTab(Tab next) {
        if (tab == next) return;
        tab = next;
        init();
    }

    private void syncDraftToPreview() {
        ArenaCampPreview.setDraft(campSquare, campRadius, campRed, campBlue);
    }

    @Override
    public void onClose() {
        ArenaCampPreview.clearDraft();
        super.onClose();
    }

    // ── 分頁 1：大逃殺地圖 ──────────────────────────────────────────────────

    private void initBrTab() {
        int x = rightX + 8;
        int w = rightW - 16;
        int hw = (w - 6) / 2;

        int y = bodyTop + 20;
        addToggle(x, y, hw, "大區域", layerMajor, () -> { layerMajor = !layerMajor; init(); });
        addToggle(x + hw + 6, y, hw, "小區域", layerSmall, () -> { layerSmall = !layerSmall; init(); });
        y += 22;
        addToggle(x, y, hw, "野區微據點", layerWild, () -> { layerWild = !layerWild; init(); });
        addToggle(x + hw + 6, y, hw, "小掩體", layerCover, () -> { layerCover = !layerCover; init(); });

        y += 38;
        int mask = currentMask();
        boolean hasSelection = mask != 0 && (!info.brMaps().isEmpty());
        String targetArg = selectedMapIdx < 0
            ? "all:" + mask
            : info.brMaps().get(Math.min(selectedMapIdx, info.brMaps().size() - 1)).id() + ":" + mask;
        String regenLabel = selectedMapIdx < 0
            ? "重製全部 5 張圖"
            : "重製 #" + currentMapId() + " 選定區域";
        int altarW = Math.min(76, w / 3);
        addBtn(x, y, w - altarW - 4, 20, regenLabel, true, hasSelection, () -> exec("br_regen_layers", targetArg));
        // 只重新分佈復活祭壇，建築與物資點不動
        String altarArg = (selectedMapIdx < 0 ? "all" : String.valueOf(currentMapId())) + ":" + BRMapGenerator.LAYER_ALTAR;
        addBtn(x + w - altarW, y, altarW, 20, "只搬祭壇", false, !info.brMaps().isEmpty(), () -> exec("br_regen_layers", altarArg));

        y += 22;
        int tw = (w - 8) / 3;
        String relightAction = selectedMapIdx < 0 ? "br_relight" : "br_relight_one";
        String relightArg = selectedMapIdx < 0 ? "" : String.valueOf(currentMapId());
        addBtn(x, y, tw, 18, selectedMapIdx < 0 ? "修復全部光照" : "修復光照", false, !info.brMaps().isEmpty(),
            () -> exec(relightAction, relightArg));
        addBtn(x + tw + 4, y, tw, 18, "修復無形方塊", false, true,
            () -> exec("sync_chunks", selectedMapIdx < 0 ? "" : String.valueOf(currentMapId())));
        addBtn(x + (tw + 4) * 2, y, w - (tw + 4) * 2, 18, "重繪俯視圖", false, selectedMapIdx >= 0 && !info.brMaps().isEmpty(),
            () -> exec("br_render", String.valueOf(currentMapId())));

        y += 22;
        boolean hasSingleMap = selectedMapIdx >= 0 && !info.brMaps().isEmpty();
        addBtn(x, y, tw, 18, "查看大地圖", false, hasSingleMap, () -> {
            int id = currentMapId();
            PGNetwork.sendToServer(AdminPanelPacket.run("br_preview", String.valueOf(id)));
            Minecraft.getInstance().setScreen(new BigMapScreen(id));
        });
        addBtn(x + tw + 4, y, tw, 18, "傳送至此圖", false, hasSingleMap,
            () -> exec("br_tp", String.valueOf(currentMapId())));
        boolean confirming = hasSingleMap && System.currentTimeMillis() < deleteConfirmUntil;
        String delLabel = !hasSingleMap ? "刪除地圖"
            : confirming ? "⚠ 確認刪除"
            : "刪除 #" + currentMapId();
        addBtn(x + (tw + 4) * 2, y, w - (tw + 4) * 2, 18, delLabel, confirming, hasSingleMap, () -> {
            if (System.currentTimeMillis() < deleteConfirmUntil) {
                deleteConfirmUntil = 0L;
                exec("br_delete", String.valueOf(currentMapId()));
            } else {
                deleteConfirmUntil = System.currentTimeMillis() + 4000L;
                init();
            }
        });

        y += 34;
        addBtn(x, y, w, 18, "一鍵新建全部 5 張大逃殺地圖", false, true, () -> exec("br_gen_all", ""));
        y += 22;
        int bw = (w - 16) / 5;
        String[] sizes = { "300", "400", "500", "600", "700" };
        for (int i = 0; i < sizes.length; i++) {
            String sz = sizes[i];
            addBtn(x + i * (bw + 4), y, bw, 16, sz + "格", false, true, () -> exec("br_gen_one", sz));
        }
    }

    // ── 分頁 2：團隊場地與重生點保護設定 ────────────────────────────────────

    private void initArenaTab() {
        int x = left + 16;
        int w = panelW - 32;
        int hw = (w - 8) / 2;

        // 頂端右側：常駐世界 3D 預覽框開關（不關窗）
        boolean pinned = ArenaCampPreview.isPinnedInWorld();
        addBtn(left + panelW - 142, bodyTop + 4, 126, 16,
            pinned ? "關窗保留世界框：開" : "關窗保留世界框：關", pinned, true, () -> {
                ArenaCampPreview.togglePinnedInWorld();
                init();
            });

        // 場地切換列（切換後不關窗，立刻同步該地圖的保護區尺寸與重生點）
        int y = bodyTop + 26;
        int col = 0;
        for (MenuDataPacket.ArenaMapEntry am : info.arenaMaps()) {
            boolean isActive = am.id().equals(currentArenaId);
            int bx = x + (col % 2) * (hw + 8);
            int by = y + (col / 2) * 21;
            addBtn(bx, by, hw, 18, (isActive ? "● " : "") + am.name(), isActive, !isActive,
                () -> PGNetwork.sendToServer(AdminPanelPacket.run("arena_select", am.id())));
            col++;
        }

        // 場地操作（整併為單排 4 顆精簡按鈕）
        int rows = Math.max(1, (info.arenaMaps().size() + 1) / 2);
        int ay = y + rows * 21 + 4;
        int qGap = 4;
        int qw = (w - qGap * 3) / 4;
        addBtn(x, ay, qw, 18, "生成黑曜地堡", true, true, () -> exec("arena_gen", ""));
        addBtn(x + qw + qGap, ay, qw, 18, "原地重建地堡", false, true, () -> exec("arena_regen", ""));
        addBtn(x + (qw + qGap) * 2, ay, qw, 18, "傳送至此場地", false, true, () -> exec("arena_tp", currentArenaId));
        addBtn(x + (qw + qGap) * 3, ay, w - (qw + qGap) * 3, 18, "場地詳情", false, true, () -> exec("arena_info", ""));

        // ── 重生點保護區設定（左欄控制 + 右欄即時 2D 俯視尺寸圖） ──
        int sepY = ay + 24;
        int leftW = Math.min(308, w - 188);
        int cy = sepY + 18;

        Runnable applyCamp = () -> PGNetwork.sendToServer(AdminPanelPacket.run("arena_camp",
            currentArenaId + ":" + (campSquare ? "s" : "c") + ":" + campRadius
                + ":" + encodeSideCsv(campRed) + ":" + encodeSideCsv(campBlue)));

        boolean dirty = ArenaCampPreview.isDirty();
        var mc = Minecraft.getInstance();
        double px = mc.player != null ? mc.player.getX() : 0;
        double pz = mc.player != null ? mc.player.getZ() : 0;
        boolean hasPlayer = mc.player != null;

        if (!campSquare) {
            int shapeW = 94;
            int applyW = 104;
            int resetW = Math.max(70, leftW - shapeW - applyW - 8);
            addBtn(x, cy, shapeW, 18, "形狀：圓形", false, true, () -> { campSquare = true; init(); });
            addBtn(x + shapeW + 4, cy, resetW, 18, "重設 25 格", false, campRadius != 25, () -> {
                campRadius = 25;
                init();
            });
            addBtn(x + leftW - applyW, cy, applyW, 18, dirty ? "● 套用儲存" : "套用儲存", true, true, applyCamp);

            // 圓形半徑步進 + 滾輪區
            int ry = cy + 28;
            int b10 = 32, b5 = 28, b1 = 24;
            int valW = Math.max(58, leftW - (b10 + b5 + b1) * 2 - 12);
            int bx = x;
            addBtn(bx, ry, b10, 20, "-10", false, campRadius > 2, () -> adjustCircle(-10));
            bx += b10 + 2;
            addBtn(bx, ry, b5, 20, "-5", false, campRadius > 2, () -> adjustCircle(-5));
            bx += b5 + 2;
            addBtn(bx, ry, b1, 20, "-1", false, campRadius > 2, () -> adjustCircle(-1));
            bx += b1 + 2;
            addBtn(bx, ry, valW, 20, campRadius + " 格", false, false, () -> {});
            wheelTargets.add(new WheelTarget(bx, ry, valW, 20, -1));
            bx += valW + 2;
            addBtn(bx, ry, b1, 20, "+1", false, campRadius < 128, () -> adjustCircle(1));
            bx += b1 + 2;
            addBtn(bx, ry, b5, 20, "+5", false, campRadius < 128, () -> adjustCircle(5));
            bx += b5 + 2;
            addBtn(bx, ry, leftW - (bx - x), 20, "+10", false, campRadius < 128, () -> adjustCircle(10));

            // 依站位算半徑（紅／藍各一顆）
            int py = ry + 26;
            int rDist = hasPlayer ? ArenaCampPreview.computeCircleFromPlayer(ArenaCampPreview.redSpawns(), px, pz) : -1;
            int bDist = hasPlayer ? ArenaCampPreview.computeCircleFromPlayer(ArenaCampPreview.blueSpawns(), px, pz) : -1;
            int phw = (leftW - 4) / 2;
            addBtn(x, py, phw, 20,
                rDist > 0 ? "依站位距紅隊：" + rDist + " 格" : "靠近紅隊可抓半徑",
                rDist > 0, rDist > 0, () -> { campRadius = rDist; init(); });
            addBtn(x + phw + 4, py, leftW - phw - 4, 20,
                bDist > 0 ? "依站位距藍隊：" + bDist + " 格" : "靠近藍隊可抓半徑",
                bDist > 0, bDist > 0, () -> { campRadius = bDist; init(); });
        } else {
            // 第一行：形狀 / 隊伍切換 / 套用儲存
            int shapeW = 86;
            int teamW = 92;
            int applyW = Math.max(96, leftW - shapeW - teamW - 8);
            addBtn(x, cy, shapeW, 18, "形狀：方形", true, true, () -> { campSquare = false; init(); });
            addBtn(x + shapeW + 4, cy, teamW, 18, campEditBlue ? "編輯：藍隊" : "編輯：紅隊", true, true, () -> {
                campEditBlue = !campEditBlue;
                init();
            });
            addBtn(x + leftW - applyW, cy, applyW, 18, dirty ? "● 套用儲存" : "套用儲存", true, true, applyCamp);

            String otherName = campEditBlue ? "紅" : "藍";
            int[] cur = campEditBlue ? campBlue : campRed;
            int[] other = campEditBlue ? campRed : campBlue;

            // 第二行：對稱鏡像與四邊統一
            int my = cy + 21;
            int mw = (leftW - 9) / 4;
            addBtn(x, my, mw, 17, "東西→" + otherName, false, true, () -> {
                other[0] = cur[0]; other[1] = cur[1]; other[2] = cur[3]; other[3] = cur[2];
                campFeedback = "已將" + (campEditBlue ? "藍" : "紅") + "隊東西鏡像套用至" + otherName + "隊（記得按套用儲存）";
                campFeedbackUntil = System.currentTimeMillis() + 3000L;
                init();
            });
            addBtn(x + mw + 3, my, mw, 17, "對角→" + otherName, false, true, () -> {
                other[0] = cur[1]; other[1] = cur[0]; other[2] = cur[3]; other[3] = cur[2];
                campFeedback = "已 180° 對角鏡像套用至" + otherName + "隊（記得按套用儲存）";
                campFeedbackUntil = System.currentTimeMillis() + 3000L;
                init();
            });
            addBtn(x + (mw + 3) * 2, my, mw, 17, "南北→" + otherName, false, true, () -> {
                other[0] = cur[1]; other[1] = cur[0]; other[2] = cur[2]; other[3] = cur[3];
                campFeedback = "已南北鏡像套用至" + otherName + "隊（記得按套用儲存）";
                campFeedbackUntil = System.currentTimeMillis() + 3000L;
                init();
            });
            addBtn(x + (mw + 3) * 3, my, leftW - (mw + 3) * 3, 17, "四邊統一", false, true, () -> {
                int v = cur[0];
                Arrays.fill(cur, v);
                campFeedback = "已將四邊統一為 " + v + " 格";
                campFeedbackUntil = System.currentTimeMillis() + 2500L;
                init();
            });

            // 4 行清楚方位調整（北 -Z / 南 +Z / 西 -X / 東 +X），每列附「設到這」
            List<Vec3> activeSpawns = campEditBlue ? ArenaCampPreview.blueSpawns() : ArenaCampPreview.redSpawns();
            String[] sideNames = { "北 -Z", "南 +Z", "西 -X", "東 +X" };
            int lblW = 54, b5 = 26, b1 = 22, setW = 58;
            int valW = Math.max(48, leftW - (lblW + 2 + b5 + 2 + b1 + 2 + b1 + 2 + b5 + 3 + setW));
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                int ry = my + 21 + i * 20;
                int val = cur[idx];
                int atPlayer = hasPlayer ? ArenaCampPreview.computeSideFromPlayer(activeSpawns, px, pz, idx) : -1;

                addBtn(x, ry, lblW, 18, sideNames[idx], atPlayer > 0, false, () -> {});
                int bx = x + lblW + 2;
                addBtn(bx, ry, b5, 18, "-5", false, val > 1, () -> adjustSide(cur, idx, -5));
                bx += b5 + 2;
                addBtn(bx, ry, b1, 18, "-1", false, val > 1, () -> adjustSide(cur, idx, -1));
                bx += b1 + 2;
                addBtn(bx, ry, valW, 18, val + " 格", false, false, () -> {});
                wheelTargets.add(new WheelTarget(bx, ry, valW, 18, idx));
                bx += valW + 2;
                addBtn(bx, ry, b1, 18, "+1", false, val < 128, () -> adjustSide(cur, idx, 1));
                bx += b1 + 2;
                addBtn(bx, ry, b5, 18, "+5", false, val < 128, () -> adjustSide(cur, idx, 5));
                bx += b5 + 3;
                addBtn(bx, ry, leftW - (bx - x), 18,
                    atPlayer > 0 ? "設為 " + atPlayer : "未在此側",
                    atPlayer > 0 && atPlayer != val, atPlayer > 0,
                    () -> { cur[idx] = atPlayer; init(); });
            }

            // 最底下：全自動依站位抓最近隊伍＋方向
            int smartY = my + 21 + 4 * 20 + 2;
            ArenaCampPreview.SideTarget st = hasPlayer ? ArenaCampPreview.detectPlayerSideTarget(px, pz) : null;
            String smartLabel = st != null
                ? String.format("一鍵抓目前站位：【%s隊 %s】→ %d 格",
                    st.team() == 0 ? "紅" : "藍", sideNames[st.sideIdx()], st.distance())
                : "站在紅或藍基地外圍方向即可一鍵抓取邊界";
            addBtn(x, smartY, leftW, 18, smartLabel, st != null, st != null, () -> {
                if (st == null) return;
                campEditBlue = (st.team() == 1);
                int[] targetArr = campEditBlue ? campBlue : campRed;
                targetArr[st.sideIdx()] = st.distance();
                campFeedback = String.format("已設定%s隊 %s 為 %d 格（請按套用儲存）",
                    campEditBlue ? "藍" : "紅", sideNames[st.sideIdx()], st.distance());
                campFeedbackUntil = System.currentTimeMillis() + 3500L;
                init();
            });
        }
    }

    private void adjustCircle(int delta) {
        campRadius = ArenaCampPreview.clampRadius(campRadius + delta);
        init();
    }

    private void adjustSide(int[] arr, int idx, int delta) {
        arr[idx] = ArenaCampPreview.clampSide(arr[idx] + delta);
        init();
    }

    // ── 分頁 3：建圖工具 ────────────────────────────────────────────────────

    private void initToolsTab() {
        int x = left + 18;
        int w = panelW - 36;
        int tw = (w - 12) / 3;
        int hw = (w - 8) / 2;

        int y = bodyTop + 22;
        addBtn(x, y, tw, 20, "新增浮空文字", true, true, () -> exec("tool_float_text", ""));
        addBtn(x + tw + 6, y, tw, 20, "刪除最近文字", false, true, () -> exec("tool_text_eraser", ""));
        addBtn(x + (tw + 6) * 2, y, tw, 20, "復原刪除文字", false, true, () -> exec("tool_text_undo", ""));

        y += 42;
        addBtn(x, y, tw, 20, "顯示／隱藏物資點", true, true, () -> exec("tool_spawn_viewer", ""));
        addBtn(x + tw + 6, y, tw, 20, "轉換舊箱子標記", false, true, () -> exec("tool_crate_converter", ""));
        addBtn(x + (tw + 6) * 2, y, tw, 20, "繪製地圖俯視圖", false, true, () -> exec("tool_map_painter", ""));
        y += 24;
        addBtn(x, y, hw, 18, "領取：物資點放置工具", false, true, () -> exec("tool_give_one", "spawn_placer"));
        addBtn(x + hw + 8, y, hw, 18, "領取：物資點移除工具", false, true, () -> exec("tool_give_one", "spawn_remover"));

        y += 40;
        addBtn(x, y, tw, 20, "選擇建築藍圖", true, true, () -> exec("tool_building_pick", ""));
        addBtn(x + tw + 6, y, tw, 20, "復原最近建築", false, true, () -> exec("tool_building_undo", ""));
        addBtn(x + (tw + 6) * 2, y, tw, 20, "領取：建築放置器", false, true, () -> exec("tool_give_one", "building_placer"));
    }

    // ── 分頁 4：系統維護 ────────────────────────────────────────────────────

    private void initSystemTab() {
        int x = left + 18;
        int w = panelW - 36;
        int hw = (w - 8) / 2;

        int y = bodyTop + 26;
        addBtn(x, y, hw, 22, "立即還原比賽破壞方塊", true, true, () -> exec("glass_restore", ""));
        addBtn(x + hw + 8, y, hw, 22, "重置遊戲狀態回大廳", false, true, () -> exec("reset", ""));
        y += 28;
        addBtn(x, y, hw, 20, "修復附近無形方塊", false, true, () -> exec("sync_chunks", ""));
        // 更換全伺服器玻璃不能復原：要按兩下
        boolean glassConfirming = System.currentTimeMillis() < glassConfirmUntil;
        addBtn(x + hw + 8, y, hw, 20, glassConfirming ? "⚠ 不能復原，已備份請再按" : "一鍵更換全伺服器玻璃", glassConfirming, true, () -> {
            if (System.currentTimeMillis() < glassConfirmUntil) {
                glassConfirmUntil = 0L;
                exec("glass_migrate_all", "");
            } else {
                glassConfirmUntil = System.currentTimeMillis() + 6000L;
                init();
            }
        });

        y += 42;
        addBtn(x, y, hw, 22, "重載伺服器設定檔", false, true, () -> exec("reload", ""));
        addBtn(x + hw + 8, y, hw, 22, "查看模式與物資統計", false, true, () -> exec("status", ""));
        y += 28;
        addBtn(x, y, w, 22, "領取全套管理工具（含控制台）", true, true, () -> exec("give_tools", ""));
    }

    private void addToggle(int x, int y, int w, String label, boolean on, Runnable act) {
        String text = (on ? "[✓] " : "[ ] ") + label;
        addBtn(x, y, w, 18, text, on, true, act);
    }

    private void addBtn(int x, int y, int w, int h, String label, boolean accent, boolean active, Runnable act) {
        PGButton b = new PGButton(x, y, w, h, Component.literal(label), accent, false, act);
        b.active = active;
        addRenderableWidget(b);
    }

    private int currentMask() {
        int m = 0;
        if (layerMajor) m |= BRMapGenerator.LAYER_MAJOR;
        if (layerSmall) m |= BRMapGenerator.LAYER_SMALL;
        if (layerWild)  m |= BRMapGenerator.LAYER_WILD;
        if (layerCover) m |= BRMapGenerator.LAYER_COVER;
        return m;
    }

    private int currentMapId() {
        if (selectedMapIdx < 0 || selectedMapIdx >= info.brMaps().size()) return -1;
        return info.brMaps().get(selectedMapIdx).id();
    }

    private void exec(String action, String arg) {
        PGNetwork.sendToServer(AdminPanelPacket.run(action, arg));
        onClose();
    }

    // ── 滑鼠互動 ────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (tab == Tab.BR_MAP && button == 0 && mx >= listX && mx < listX + listW && my >= bodyTop + 18 && my < bodyBottom) {
            int row = ((int) my - (bodyTop + 20) + mapScroll) / 24;
            int totalRows = info.brMaps().size() + (info.brMaps().isEmpty() ? 0 : 1);
            if (row >= 0 && row < totalRows) {
                selectedMapIdx = (row == info.brMaps().size()) ? -1 : row;
                deleteConfirmUntil = 0L;
                PGButton.playClick(1.0f);
                init();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (tab == Tab.BR_MAP && mx >= listX && mx < listX + listW && my >= bodyTop + 18 && my < bodyBottom) {
            int totalH = (info.brMaps().size() + 1) * 24;
            int viewH = bodyBottom - (bodyTop + 20);
            int maxScroll = Math.max(0, totalH - viewH);
            mapScroll = Math.max(0, Math.min(maxScroll, mapScroll + (delta > 0 ? -20 : 20)));
            return true;
        }
        if (tab == Tab.ARENA) {
            for (WheelTarget wt : wheelTargets) {
                if (mx >= wt.x() && mx < wt.x() + wt.w() && my >= wt.y() && my < wt.y() + wt.h()) {
                    int step = (delta > 0 ? 1 : -1) * (hasShiftDown() ? 5 : 1);
                    if (wt.sideIdx() < 0) {
                        adjustCircle(step);
                    } else {
                        int[] cur = campEditBlue ? campBlue : campRed;
                        adjustSide(cur, wt.sideIdx(), step);
                    }
                    PGButton.playClick(1.05f);
                    return true;
                }
            }
        }
        return super.mouseScrolled(mx, my, delta);
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.fill(left, top + 29, left + panelW, top + 30, BORDER);
        g.fill(left, bodyBottom + 4, left + panelW, bodyBottom + 5, BORDER);

        switch (tab) {
            case BR_MAP -> renderBrTab(g, mouseX, mouseY);
            case ARENA -> renderArenaTab(g, mouseX, mouseY);
            case TOOLS -> renderToolsTab(g);
            case SYSTEM -> renderSystemTab(g);
        }

        String status = font.plainSubstrByWidth("目前作業：" + info.jobStatus(), panelW - 116);
        g.drawString(font, status, left + 12, bodyBottom + 11, DIM, false);
        super.render(g, mouseX, mouseY, partial);
    }

    private void renderBrTab(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(listX - 1, bodyTop - 1, listX + listW + 1, bodyBottom + 1, BORDER);
        g.fill(listX, bodyTop, listX + listW, bodyBottom, PANEL);
        g.drawString(font, "選擇重製地圖", listX + 6, bodyTop + 5, ACCENT, false);
        g.fill(listX + 4, bodyTop + 16, listX + listW - 4, bodyTop + 17, BORDER);

        g.enableScissor(listX + 1, bodyTop + 18, listX + listW - 1, bodyBottom - 1);
        if (info.brMaps().isEmpty()) {
            g.drawString(font, "尚未登記地圖", listX + 8, bodyTop + 26, DIM, false);
            g.drawString(font, "請於右側新建", listX + 8, bodyTop + 38, DIM, false);
        } else {
            int totalRows = info.brMaps().size() + 1;
            for (int i = 0; i < totalRows; i++) {
                int ry = bodyTop + 20 + i * 24 - mapScroll;
                if (ry + 24 < bodyTop + 18 || ry > bodyBottom) continue;
                boolean isAll = i == info.brMaps().size();
                boolean sel = isAll ? (selectedMapIdx == -1) : (selectedMapIdx == i);
                boolean hov = mouseX >= listX && mouseX < listX + listW && mouseY >= ry && mouseY < ry + 22;
                if (sel) {
                    g.fill(listX + 2, ry, listX + listW - 2, ry + 22, ROW_SEL);
                    g.fill(listX + 2, ry, listX + 4, ry + 22, ACCENT);
                } else if (hov) {
                    g.fill(listX + 2, ry, listX + listW - 2, ry + 22, ROW_HOV);
                }
                if (isAll) {
                    g.drawString(font, "全部 5 張預設地圖", listX + 8, ry + 3, sel ? ACCENT : TEXT, false);
                    g.drawString(font, "依序批次重製", listX + 8, ry + 13, DIM, false);
                } else {
                    MapPickPacket.Entry m = info.brMaps().get(i);
                    String title = font.plainSubstrByWidth("#" + m.id() + " " + (m.name().isBlank() ? "未命名" : m.name()), listW - 14);
                    g.drawString(font, title, listX + 8, ry + 3, sel ? ACCENT : TEXT, false);
                    g.drawString(font, "物資點 " + m.points() + " 個", listX + 8, ry + 13, DIM, false);
                }
            }
        }
        g.disableScissor();

        g.fill(rightX - 1, bodyTop - 1, rightX + rightW + 1, bodyBottom + 1, BORDER);
        g.fill(rightX, bodyTop, rightX + rightW, bodyBottom, PANEL);

        g.drawString(font, "1. 勾選要重製的區域（會先刪除舊區域再重做）", rightX + 8, bodyTop + 6, ACCENT, false);
        g.drawString(font, "2. 執行重製／維護／刪除", rightX + 8, bodyTop + 66, DIM, false);
        g.fill(rightX + 8, bodyTop + 146, rightX + rightW - 8, bodyTop + 147, BORDER);
        g.drawString(font, "3. 從零新建地圖", rightX + 8, bodyTop + 151, DIM, false);
    }

    private void renderArenaTab(GuiGraphics g, int mouseX, int mouseY) {
        int x = left + 10;
        int w = panelW - 20;
        g.fill(x - 1, bodyTop - 1, x + w + 1, bodyBottom + 1, BORDER);
        g.fill(x, bodyTop, x + w, bodyBottom, PANEL);

        String activeLabel = info.arenaMaps().stream()
            .filter(a -> a.id().equals(currentArenaId))
            .map(MenuDataPacket.ArenaMapEntry::name)
            .findFirst().orElse(ArenaCampPreview.mapName());
        g.drawString(font, "目前團隊場地：" + activeLabel, x + 8, bodyTop + 8, ACCENT, false);

        int rows = Math.max(1, (info.arenaMaps().size() + 1) / 2);
        int ay = bodyTop + 26 + rows * 21 + 4;
        int sepY = ay + 24;
        g.fill(x + 8, sepY, x + w - 8, sepY + 1, BORDER);

        boolean dirty = ArenaCampPreview.isDirty();
        g.drawString(font, "重生點保護區（滾輪可微調數值｜背景即時預覽）", x + 8, sepY + 5, ACCENT, false);
        String syncBadge = dirty ? "● 未套用" : "✓ 已套用";
        int badgeColor = dirty ? ACCENT : GREEN;
        g.drawString(font, syncBadge, left + panelW - 20 - font.width(syncBadge), sepY + 5, badgeColor, false);

        // 左欄補充說明（圓形模式目前大小或操作提示）
        int ix = left + 16;
        int iw = panelW - 32;
        int leftW = Math.min(308, iw - 188);
        int cy = sepY + 18;
        if (!campSquare) {
            String curText = String.format("目前大小：圓形 半徑 %d 格（直徑 %d 格，紅藍共用）", campRadius, campRadius * 2);
            g.drawString(font, curText, ix, cy + 92, TEXT, false);
            g.drawString(font, "提示：在數字框上滾動滾輪可 ±1（按住 Shift ±5）", ix, cy + 105, DIM, false);
        }

        // 回饋訊息條
        if (!campFeedback.isEmpty() && System.currentTimeMillis() < campFeedbackUntil) {
            g.drawString(font, font.plainSubstrByWidth(campFeedback, leftW), ix, bodyBottom - 13, GREEN, false);
        }

        // 滾輪框懸停高亮外框
        for (WheelTarget wt : wheelTargets) {
            boolean hov = mouseX >= wt.x() && mouseX < wt.x() + wt.w() && mouseY >= wt.y() && mouseY < wt.y() + wt.h();
            if (hov) {
                g.fill(wt.x(), wt.y(), wt.x() + wt.w(), wt.y() + 1, ACCENT);
                g.fill(wt.x(), wt.y() + wt.h() - 1, wt.x() + wt.w(), wt.y() + wt.h(), ACCENT);
            }
        }

        // 右欄：即時 2D 俯視尺寸圖＋精確總寬×深數字
        int mapX = ix + leftW + 8;
        int mapW = iw - leftW - 8;
        int mapY = cy;
        int mapH = Math.max(118, bodyBottom - mapY - 6);
        renderCampMinimapCard(g, mapX, mapY, mapW, mapH);
    }

    private void renderCampMinimapCard(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xCC0D121B);
        g.fill(x, y, x + w, y + 1, BORDER);
        g.fill(x, y + h - 1, x + w, y + h, BORDER);
        g.fill(x, y, x + 1, y + h, BORDER);
        g.fill(x + w - 1, y, x + w, y + h, BORDER);

        g.drawString(font, "即時俯視尺寸圖 (上北)", x + 6, y + 5, ACCENT, false);

        int padTop = 18;
        int padBot = 46;
        int boxH = Math.max(48, h - padTop - padBot);
        int boxW = w - 20;
        int cx0 = x + 10;
        int cy0 = y + padTop;
        int cx1 = cx0 + boxW;
        int cy1 = cy0 + boxH;
        g.fill(cx0, cy0, cx1, cy1, 0xFF0A0E16);
        // 中心十字軸
        int midX = (cx0 + cx1) / 2;
        int midY = (cy0 + cy1) / 2;
        g.fill(cx0, midY, cx1, midY + 1, 0x30FFFFFF);
        g.fill(midX, cy0, midX + 1, cy1, 0x30FFFFFF);
        g.drawString(font, "N", midX - 2, cy0 + 2, 0x80EAECEF, false);
        g.drawString(font, "S", midX - 2, cy1 - 9, 0x80EAECEF, false);
        g.drawString(font, "W", cx0 + 2, midY - 4, 0x80EAECEF, false);
        g.drawString(font, "E", cx1 - 8, midY - 4, 0x80EAECEF, false);

        List<Vec3> rs = ArenaCampPreview.redSpawns();
        List<Vec3> bs = ArenaCampPreview.blueSpawns();
        ArenaCampPreview.BoundsBox rb = ArenaCampPreview.teamBoundsBox(rs, campSquare, campRadius, campRed);
        ArenaCampPreview.BoundsBox bb = ArenaCampPreview.teamBoundsBox(bs, campSquare, campRadius, campBlue);

        if (rb != null || bb != null) {
            double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
            double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            if (rb != null) {
                minX = Math.min(minX, rb.minX()); maxX = Math.max(maxX, rb.maxX());
                minZ = Math.min(minZ, rb.minZ()); maxZ = Math.max(maxZ, rb.maxZ());
            }
            if (bb != null) {
                minX = Math.min(minX, bb.minX()); maxX = Math.max(maxX, bb.maxX());
                minZ = Math.min(minZ, bb.minZ()); maxZ = Math.max(maxZ, bb.maxZ());
            }
            double span = Math.max(12.0, Math.max(maxX - minX, maxZ - minZ));
            double mapMidX = (minX + maxX) * 0.5;
            double mapMidZ = (minZ + maxZ) * 0.5;
            double scale = (Math.min(boxW, boxH) - 10) / span;

            drawMinimapZone(g, rb, campSquare, mapMidX, mapMidZ, midX, midY, scale, 0x55FF3A3A, RED_COL, rs);
            drawMinimapZone(g, bb, campSquare, mapMidX, mapMidZ, midX, midY, scale, 0x553DA6FF, BLUE_COL, bs);

            var mc = Minecraft.getInstance();
            if (mc.player != null) {
                int px = midX + (int) Math.round((mc.player.getX() - mapMidX) * scale);
                int pz = midY + (int) Math.round((mc.player.getZ() - mapMidZ) * scale);
                if (px >= cx0 + 2 && px <= cx1 - 3 && pz >= cy0 + 2 && pz <= cy1 - 3) {
                    g.fill(px - 2, pz - 2, px + 2, pz + 2, GREEN);
                }
            }
        } else {
            g.drawString(font, "無重生點資料", cx0 + 16, midY - 4, DIM, false);
        }

        // 下方精確尺寸文字摘要
        int ty = y + h - 41;
        String rSum = "紅：" + ArenaCampPreview.formatSizeSummary(rs, campSquare, campRadius, campRed);
        String bSum = "藍：" + ArenaCampPreview.formatSizeSummary(bs, campSquare, campRadius, campBlue);
        g.drawString(font, font.plainSubstrByWidth(rSum, w - 10), x + 6, ty, RED_COL, false);
        g.drawString(font, font.plainSubstrByWidth(bSum, w - 10), x + 6, ty + 11, BLUE_COL, false);
        String savedTxt = "已存：" + (ArenaCampPreview.savedSquare()
            ? ("方形 " + (campEditBlue
                ? ("藍N" + ArenaCampPreview.savedBlueCopy()[0] + "/S" + ArenaCampPreview.savedBlueCopy()[1] + "/W" + ArenaCampPreview.savedBlueCopy()[2] + "/E" + ArenaCampPreview.savedBlueCopy()[3])
                : ("紅N" + ArenaCampPreview.savedRedCopy()[0] + "/S" + ArenaCampPreview.savedRedCopy()[1] + "/W" + ArenaCampPreview.savedRedCopy()[2] + "/E" + ArenaCampPreview.savedRedCopy()[3])))
            : ("圓形 R=" + ArenaCampPreview.savedRadius()));
        g.drawString(font, font.plainSubstrByWidth(savedTxt, w - 10), x + 6, ty + 23, DIM, false);
    }

    private void drawMinimapZone(GuiGraphics g, @Nullable ArenaCampPreview.BoundsBox box, boolean square,
                                 double mapMidX, double mapMidZ, int midX, int midY, double scale,
                                 int fillCol, int borderCol, List<Vec3> spawns) {
        if (box == null) return;
        int x0 = midX + (int) Math.round((box.minX() - mapMidX) * scale);
        int x1 = midX + (int) Math.round((box.maxX() - mapMidX) * scale);
        int z0 = midY + (int) Math.round((box.minZ() - mapMidZ) * scale);
        int z1 = midY + (int) Math.round((box.maxZ() - mapMidZ) * scale);
        if (x1 <= x0) x1 = x0 + 1;
        if (z1 <= z0) z1 = z0 + 1;
        if (square) {
            g.fill(x0, z0, x1, z1, fillCol);
            g.fill(x0, z0, x1, z0 + 1, borderCol);
            g.fill(x0, z1 - 1, x1, z1, borderCol);
            g.fill(x0, z0, x0 + 1, z1, borderCol);
            g.fill(x1 - 1, z0, x1, z1, borderCol);
        } else {
            // 圓形：用近似圓／削角輪廓明確區分於方形
            int rx = Math.max(1, (x1 - x0) / 2);
            int rz = Math.max(1, (z1 - z0) / 2);
            int cx = (x0 + x1) / 2;
            int cz = (z0 + z1) / 2;
            for (int dz = -rz; dz <= rz; dz++) {
                double ny = rz > 0 ? dz / (double) rz : 0;
                double nxMax = Math.sqrt(Math.max(0.0, 1.0 - ny * ny));
                int halfSpan = Math.max(1, (int) Math.round(rx * nxMax));
                g.fill(cx - halfSpan, cz + dz, cx + halfSpan + 1, cz + dz + 1, fillCol);
                g.fill(cx - halfSpan, cz + dz, cx - halfSpan + 1, cz + dz + 1, borderCol);
                g.fill(cx + halfSpan, cz + dz, cx + halfSpan + 1, cz + dz + 1, borderCol);
            }
        }
        for (Vec3 s : spawns) {
            int sx = midX + (int) Math.round((s.x - mapMidX) * scale);
            int sz = midY + (int) Math.round((s.z - mapMidZ) * scale);
            g.fill(sx - 1, sz - 1, sx + 1, sz + 1, 0xFFFFFFFF);
        }
    }

    private void renderToolsTab(GuiGraphics g) {
        int x = left + 10;
        int w = panelW - 20;
        g.fill(x - 1, bodyTop - 1, x + w + 1, bodyBottom + 1, BORDER);
        g.fill(x, bodyTop, x + w, bodyBottom, PANEL);

        g.drawString(font, "浮空文字工具", x + 8, bodyTop + 8, ACCENT, false);
        g.fill(x + 8, bodyTop + 48, x + w - 8, bodyTop + 49, BORDER);
        g.drawString(font, "物資生成點與地圖工具（需準星指方塊者可單獨領取）", x + 8, bodyTop + 52, ACCENT, false);
        g.fill(x + 8, bodyTop + 112, x + w - 8, bodyTop + 113, BORDER);
        g.drawString(font, "建築生成與復原工具", x + 8, bodyTop + 116, ACCENT, false);
    }

    private void renderSystemTab(GuiGraphics g) {
        int x = left + 10;
        int w = panelW - 20;
        g.fill(x - 1, bodyTop - 1, x + w + 1, bodyBottom + 1, BORDER);
        g.fill(x, bodyTop, x + w, bodyBottom, PANEL);

        g.drawString(font, "對戰與背景任務維護", x + 8, bodyTop + 10, ACCENT, false);
        g.fill(x + 8, bodyTop + 84, x + w - 8, bodyTop + 85, BORDER);
        g.drawString(font, "伺服器設定與管理工具", x + 8, bodyTop + 92, ACCENT, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
