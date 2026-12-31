package com.provinggrounds.ui;

import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.client.ClientMenuData;
import com.provinggrounds.core.SquadValidator;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.LobbyManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.CirclePreset;
import com.provinggrounds.network.LobbyActionPacket;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.network.MenuDataPacket;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: MainMenuScreen.java
 * 目的: 主選單（只在客戶端使用）。按 M 打開。CS2 / Valorant 深色風格。
 *   首頁：開始遊戲大按鈕＋三類（地圖：場地選擇／預覽大逃殺地圖；資料：圖文教學與道具圖鑑／伺服器數據；設定：HUD 介面設定），底部戰績欄。以介面大小 3 排版（ClientGuiScale 固定）。
 *   大廳頁（所有人都看得到，資料由伺服器 LobbyStatePacket 即時同步）：
 *     左欄：地圖、縮圈、一般／競技、分隊方式、隊伍數、自動分隊、全部移出隊伍（只有管理員能改）
 *     右欄：各隊名單（✔ = 已準備）。點隊伍標題 = 加入那一隊；
 *           管理員把玩家名字拖到另一隊（含孤狼、未分隊、觀戰）即可換隊；或先點名字選取、再點隊伍標題。
 *     底部：準備（登機倒數中可「取消準備」退出本局）／加入遊戲、開始（遊戲中管理員看到「結束遊戲」，按兩次才執行）、強制開始／取消倒數、返回。
 *   所有操作都送 LobbyActionPacket，權限由伺服器檢查。
 */
public class MainMenuScreen extends Screen {

    private static final int BG       = 0xEB0F141E; // #0F141E，透明度 92%
    private static final int BORDER   = 0xFF2A3344;
    private static final int ACCENT   = 0xFFE8D060;
    private static final int TEXT     = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFFA0A8B8;
    private static final int WARN     = 0xFFE0A048;
    private static final int READY    = 0xFF4CC864;
    private static final int SELECT   = 0x60E8D060;
    private static final int ROW_H = 12;
    /** 介面大小 3 為基準：內容從標題列下方開始；設定列間距 20、按鈕高 16（按鈕之間留 4 格空隙）。 */
    private static final int CONTENT_Y = 44, PITCH = 20, BTN_H = 16;

    private enum View { HOME, MODES, VENUES, LOBBY }

    // 記住上次的畫面與選取（同一次遊戲啟動期間）
    private static View view = View.HOME;
    @Nullable private static UUID selected;
    /** 「結束遊戲」第一次按下後，這個時間點之前再按一次才會真的結束。 */
    private static long endConfirmUntil = 0;
    private boolean wasConfirming;

    private int panelW, panelH, left, top;
    private int listX, listY, listW, listH, scroll;
    /** 大廳頁左欄（設定）放不下時可以用滾輪捲動：可視範圍與內容高度。 */
    private static int leftScroll;
    private int leftW = 170, leftTop, leftBottom, leftContentH;
    private final List<Row> rows = new ArrayList<>();
    /** 右側 AI 分隊欄（一般大逃殺且 AI 開啟時，名單分成左玩家、右 AI 兩欄）。 */
    private final List<Row> aiList = new ArrayList<>();
    private int aiScroll;
    /** 管理員點選的 AI 隊。 */
    private static int selectedAiTeam;
    /** AI 欄的特殊列：AI 孤狼、建立新 AI 隊；玩家欄的建立新隊伍。 */
    private static final int AI_SOLO_ROW = -4, AI_NEW_ROW = -5, NEW_TEAM_ROW = -6;
    /** 團隊死鬥／佔點的 AI 欄：自動平均分配、指定紅隊、指定藍隊。 */
    private static final int AI_AUTO_ROW = -7, AI_RED_ROW = -8, AI_BLUE_ROW = -9;
    private int seenMenu = -1, seenLobby = -1, seenGear = -1;

    /** 名單的一列：隊伍標題（entry 為 null）或玩家。team：1.. 隊伍、0 孤狼、-1 未分隊、-2 觀戰。 */
    private record Row(int team, String label, int color, @Nullable LobbyStatePacket.Entry entry) {}

    public MainMenuScreen() {
        super(Tr.c("menu.screen"));
    }

    /** 從大地圖的「選單」按鈕打開時，直接顯示大廳頁（結束遊戲、加入遊戲在這裡）。 */
    public static void openLobbyView() {
        view = View.LOBBY;
    }

    /** 從訓練場選槍畫面的「選單」按鈕打開時，直接顯示場地選擇頁（要換去迷你死鬥等場地）。 */
    public static void openVenuesView() {
        view = View.VENUES;
    }

    @Override
    protected void init() {
        // 介面大小 3（1920×1080 時畫面是 640×360）：面板 500×320；小視窗時縮到畫面內，放不下的部分可以捲動
        panelW = Math.min(500, width - 24);
        panelH = Math.min(320, height - 20);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        seenMenu = ClientMenuData.version();
        seenLobby = ClientLobbyData.version();
        seenGear = com.provinggrounds.client.ClientDomGear.version();
        switch (view) {
            case HOME -> initHome();
            case MODES -> initModes();
            case VENUES -> initVenues();
            default -> initLobby();
        }
    }

    // ── 首頁 ────────────────────────────────────────────────────────────────

    /** 首頁分類小標題（x、y、名稱、寬度）：initHome 排版時填入，renderHomeFooter 畫出。 */
    private final List<Object[]> homeHeads = new ArrayList<>();

    /** 首頁：「開始遊戲」大按鈕，下面分三類（地圖、資料、設定）；同一頁加分類小標題，不多點一層。 */
    private void initHome() {
        homeHeads.clear();
        int w = Math.min(240, panelW - 28), x = left + (panelW - w) / 2;
        int y = top + CONTENT_Y + 2;
        addRenderableWidget(new PGButton(x, y, w, 22, Component.literal("開始遊戲"), true, false, () -> switchTo(View.MODES)));
        y += 22 + 10;
        // 地圖
        homeHeads.add(new Object[] { x, y, "地圖", w });
        y += 12;
        addRenderableWidget(new PGButton(x, y, w, 18, Component.literal("場地選擇"), false, false, () -> switchTo(View.VENUES)));
        y += 22;
        LobbyStatePacket lobby = ClientLobbyData.get();
        if (lobby != null && lobby.inLobby() && lobby.gameModeOrdinal() == GameManager.GameMode.BATTLE_ROYALE.ordinal()) {
            MenuDataPacket menu = ClientMenuData.get();
            MenuDataPacket.MapEntry map = menu != null ? findMap(menu.maps(), lobby.mapId()) : null;
            String label = map != null ? "預覽大逃殺地圖（" + map.name() + "）" : "預覽大逃殺地圖";
            addRenderableWidget(new PGButton(x, y, w, 18, Component.literal(label), false, false, () -> {
                PGNetwork.sendToServer(new MenuRequestPacket());
                if (minecraft != null) minecraft.setScreen(new BigMapScreen());
            }));
            y += 22;
        }
        y += 6;
        // 資料
        homeHeads.add(new Object[] { x, y, "資料", w });
        y += 12;
        int half = (w - 6) / 2;
        int guide = w * 2 / 5, stats = w / 3; // 三個按鈕同一列，小視窗也不會把下面的按鈕擠出面板
        addRenderableWidget(new PGButton(x, y, guide, 18, Component.literal("圖文教學與道具圖鑑"), false, false,
            () -> minecraft.setScreen(new GuideBookScreen(this))));
        addRenderableWidget(new PGButton(x + guide + 6, y, stats, 18, Component.literal("查看伺服器數據"), false, false,
            () -> minecraft.setScreen(new ServerStatsScreen(this))));
        addRenderableWidget(new PGButton(x + guide + stats + 12, y, w - guide - stats - 12, 18, Component.literal("成就"), false, false,
            () -> minecraft.setScreen(new AchievementScreen(this))));
        y += 22 + 6;
        // 設定
        homeHeads.add(new Object[] { x, y, "設定", w });
        y += 12;
        addRenderableWidget(new PGButton(x, y, half, 18, Component.literal("HUD 介面設定"), false, false,
            () -> minecraft.setScreen(new HudEditScreen(this))));
        addRenderableWidget(new PGButton(x + half + 6, y, w - half - 6, 18, Component.literal("遊戲設定（閃光顏色）"), false, false,
            () -> minecraft.setScreen(new ClientSettingsScreen(this))));
    }

    /** 開始遊戲 → 選模式。管理員在大廳時點了就換成這個模式；其他人點了看目前的大廳。 */
    private void initModes() {
        int w = Math.min(240, panelW - 28), x = left + (panelW - w) / 2;
        MenuDataPacket menu = ClientMenuData.get();
        LobbyStatePacket lobby = ClientLobbyData.get();
        boolean canEdit = menu != null && menu.isOp() && lobby != null && lobby.inLobby();
        int current = lobby != null ? lobby.gameModeOrdinal() : GameManager.GameMode.BATTLE_ROYALE.ordinal();
        GameManager.GameMode[] modes = { GameManager.GameMode.BATTLE_ROYALE, GameManager.GameMode.TDM, GameManager.GameMode.DOM, GameManager.GameMode.GK };
        String[] keys = { "mode.br", "mode.tdm", "mode.dom", "mode.gk" };
        int y = top + CONTENT_Y + 4;
        for (int i = 0; i < modes.length; i++) {
            GameManager.GameMode m = modes[i];
            boolean selected = m.ordinal() == current;
            PGButton b = new PGButton(x, y, w, 20, Tr.c(keys[i]), selected, false, () -> {
                if (canEdit && !selected) send(LobbyManager.Action.SET_GAME_MODE, m.ordinal());
                switchTo(View.LOBBY);
            });
            if (selected) b.withTag("目前");
            else if (!canEdit) b.active = false;
            addRenderableWidget(b);
            y += 28;
        }
        addBackButton(View.HOME);
    }

    /** 左下角「返回」（各頁共用的位置與大小）。 */
    private void addBackButton(View to) {
        addRenderableWidget(new PGButton(left + 12, top + panelH - 23, 72, BTN_H, Tr.c("common.back"), false, false,
            () -> switchTo(to)));
    }

    /** 場地選擇：伺服器設定裡的場地（大廳、訓練場、迷你死鬥、跑庫塔…），點了就傳送。 */
    private void initVenues() {
        MenuDataPacket menu = ClientMenuData.get();
        List<String> venues = menu != null ? menu.venues() : List.of();
        boolean op = menu != null && menu.isOp();
        numericInputs.clear();
        // 管理員：右邊多一欄「迷你死鬥設定」（原本錯放在大逃殺與團隊模式的大廳頁）；其他人版面不變
        int sw = op ? Math.max(150, Math.min(190, panelW * 2 / 5)) : 0;
        int areaW = op ? panelW - 28 - sw - 12 : panelW - 28; // 場地按鈕可用的寬度
        int cols = venues.size() > 4 && areaW >= 220 ? 2 : 1;
        int bw = Math.min(200, (areaW - (cols - 1) * 10) / cols);
        int x = op ? left + 14 : left + (panelW - (cols * bw + (cols - 1) * 10)) / 2;
        int maxRows = Math.max(1, (panelH - CONTENT_Y - 34) / 26); // 放不下的場地不顯示（場地通常不多）
        int miniRow = -1; // 迷你死鬥那顆按鈕所在的列，設定欄對齊它
        for (int i = 0; i < venues.size() && i / cols < maxRows; i++) {
            int col = i % cols, rowI = i / cols;
            final int index = i;
            if (miniRow < 0 && venues.get(i).contains("迷你死鬥")) miniRow = rowI;
            addRenderableWidget(new PGButton(x + col * (bw + 10), top + CONTENT_Y + 4 + rowI * 26, bw, 18, Component.literal(venues.get(i)), i == 0, false, () -> {
                send(LobbyManager.Action.GOTO_VENUE, index);
                onClose();
            }));
        }
        if (op) {
            // 設定欄（section 標題＋三列），可用的 y 範圍與大廳左欄相同；沒有捲動，放不下的列會被隱藏（leftVisible）
            leftW = sw;
            leftTop = top + CONTENT_Y;
            leftBottom = top + panelH - 36;
            settingRows.clear();
            sections.clear();
            sectionNames.clear();
            int sx = left + panelW - 14 - sw;
            int need = 12 + 3 * PITCH; // 標題＋三列
            int y = leftTop + 4 + Math.max(0, miniRow) * 26;
            y = Math.max(leftTop + 4, Math.min(y, leftBottom - need));
            section(sx, y, "迷你死鬥設定");
            y += 12;
            miniDmRows(sx, y, sw, ClientLobbyData.get());
        }
        addBackButton(View.HOME);
    }

    // ── 大廳頁 ──────────────────────────────────────────────────────────────

    private void initLobby() {
        MenuDataPacket menu = ClientMenuData.get();
        LobbyStatePacket lobby = ClientLobbyData.get();
        boolean op = menu != null && menu.isOp();
        boolean canEdit = op && lobby != null && lobby.inLobby();
        LobbyStatePacket.Entry me = self(lobby);

        // 左欄：設定（簡化版：「標籤 ＋ 值」一列一項；管理員在大廳時值是按鈕，點一下切換；其他人只看文字）
        leftW = Math.min(184, (int) (panelW * 0.38));
        leftTop = top + CONTENT_Y;
        leftBottom = top + panelH - 36;
        int sx = left + 12, sw = leftW, y = leftTop - leftScroll; // 左欄可以捲動：y 先減掉捲動量
        settingRows.clear();
        sections.clear();
        sectionNames.clear();
        numericInputs.clear();
        List<MenuDataPacket.MapEntry> maps = menu != null ? menu.maps() : List.of();
        MenuDataPacket.MapEntry map = findMap(maps, lobby != null ? lobby.mapId() : -1);
        CirclePreset preset = lobby != null ? CirclePreset.values()[lobby.presetOrdinal()] : CirclePreset.STANDARD;
        BattleRoyaleMode.Variant variant = lobby != null ? BattleRoyaleMode.Variant.values()[lobby.variantOrdinal()] : BattleRoyaleMode.Variant.NORMAL;
        com.provinggrounds.core.WeaponMode weapon = com.provinggrounds.core.WeaponMode.byOrdinal(lobby != null ? lobby.weaponModeOrdinal() : 0);
        boolean special = lobby == null || lobby.special();
        LobbyManager.TeamMode teamMode = lobby != null ? LobbyManager.TeamMode.values()[lobby.teamModeOrdinal()] : LobbyManager.TeamMode.FREE;
        int teamCount = lobby != null ? lobby.teamCount() : 4;

        GameManager.GameMode gm = lobby != null ? GameManager.GameMode.values()[lobby.gameModeOrdinal()] : GameManager.GameMode.BATTLE_ROYALE;
        section(sx, y, "比賽");
        y += 12;
        if (gm != GameManager.GameMode.BATTLE_ROYALE) {
            y = arenaRows(sx, y, sw, gm, lobby, canEdit, teamMode, variant == BattleRoyaleMode.Variant.COMPETITIVE && gm != GameManager.GameMode.GK);
        } else {
        boolean comp = variant == BattleRoyaleMode.Variant.COMPETITIVE;
        y = choice(sx, y, sw, "地圖", comp ? "隨機（競技）" : map == null ? "（無）" : map.name(), maps.stream().map(MenuDataPacket.MapEntry::name).toList(),
            // 地圖清單還沒同步到（剛加入）時 map 是 null；不可變清單的 indexOf(null) 會丟例外讓客戶端當掉
            map == null ? -1 : maps.indexOf(map), canEdit && maps.size() > 1 && !comp, i -> {
                if (i >= 0 && i < maps.size()) send(LobbyManager.Action.SET_MAP, maps.get(i).id());
            });
        setting(sx, y, sw, "預覽大逃殺地圖", map != null && !comp, () -> {
            PGNetwork.sendToServer(new MenuRequestPacket());
            if (minecraft != null) minecraft.setScreen(new BigMapScreen());
        });
        y += PITCH;
        com.provinggrounds.modes.br.RankSystem.Queue rq = com.provinggrounds.modes.br.RankSystem.Queue.byOrdinal(lobby != null ? lobby.rankQueueOrdinal() : 0);
        y = choice(sx, y, sw, "縮圈", (comp ? "慢速（競技鎖定）" : preset.displayName + "・約 " + estimateText(preset, lobby)),
            java.util.Arrays.stream(CirclePreset.values()).map(p -> p.displayName).toList(), preset.ordinal(), canEdit && !comp,
            i -> send(LobbyManager.Action.SET_PRESET, i));
        if (!comp && preset == CirclePreset.CUSTOM && lobby != null && lobby.customCircle().length >= 5) {
            // 自訂縮圈（計畫書 6 D2、計畫書 10 可直接輸入數字）：－ 輸入框 ＋
            int[] cc = lobby.customCircle();
            y = stepper(sx, y, sw, "階段數", cc[0] + " 階", canEdit, 1, cc[0], LobbyManager.Action.SET_CIRCLE_STAGES, false);
            y = stepper(sx, y, sw, "每階段", cc[1] + " 秒", canEdit, 15, cc[1], LobbyManager.Action.SET_CIRCLE_INTERVAL, false);
            y = stepper(sx, y, sw, "圈速度", "×" + String.format("%.1f", cc[2] / 10.0), canEdit, 1, cc[2], LobbyManager.Action.SET_CIRCLE_SPEED, true);
            y = stepper(sx, y, sw, "開場等", cc[3] + " 秒", canEdit, 15, cc[3], LobbyManager.Action.SET_CIRCLE_WAIT, false);
            y = stepper(sx, y, sw, "最後圈", cc[4] + "%", canEdit, 5, cc[4], LobbyManager.Action.SET_CIRCLE_FINAL, false);
            if (cc.length >= 6) y = stepper(sx, y, sw, "決賽圈", cc[5] + " 秒", canEdit, 15, cc[5], LobbyManager.Action.SET_CIRCLE_HOLD, false);
        }
        y = choice(sx, y, sw, "玩法", variant.displayName, java.util.Arrays.stream(BattleRoyaleMode.Variant.values()).map(v -> v.displayName).toList(),
            variant.ordinal(), canEdit, i -> send(LobbyManager.Action.SET_VARIANT, i));
        if (comp) {
            y = choice(sx, y, sw, "排位", rq.displayName + "（" + rq.teamSize + "人）",
                java.util.Arrays.stream(com.provinggrounds.modes.br.RankSystem.Queue.values())
                    .map(q -> q.displayName + "（" + q.teamSize + "人）").toList(),
                rq.ordinal(), canEdit, i -> send(LobbyManager.Action.SET_RANK_QUEUE, i));
        }
        y = choice(sx, y, sw, "槍械", weapon.displayName, java.util.Arrays.stream(com.provinggrounds.core.WeaponMode.values()).map(m -> m.displayName).toList(),
            weapon.ordinal(), canEdit, i -> send(LobbyManager.Action.SET_WEAPON_MODE, i));
        y = choice(sx, y, sw, "特殊道具", comp ? "關（競技鎖定）" : (special ? "開" : "關"), OFF_ON, special ? 1 : 0, canEdit && !comp, i -> send(LobbyManager.Action.SET_SPECIAL, i));
        boolean ff = lobby != null && lobby.friendlyFire();
        y = choice(sx, y, sw, "友軍誤傷", comp ? "開（競技鎖定）" : (ff ? "開" : "關"), OFF_ON, ff ? 1 : 0, canEdit && !comp, i -> send(LobbyManager.Action.SET_FRIENDLY_FIRE, i));
        int tod = lobby == null ? 0 : lobby.timeOfDay();
        String[] todNames = { "白天", "晚霞", "晚上" };
        y = choice(sx, y, sw, "時間", comp || tod > 2 ? "隨機（競技）" : todNames[Math.max(0, tod)], List.of(todNames), Math.max(0, Math.min(2, tod)), canEdit && !comp,
            i -> send(LobbyManager.Action.SET_TIME_OF_DAY, i));
        int blockDamage = lobby == null ? 1 : lobby.blockDamage(); // 爆炸炸毀方塊（比賽結束自動還原；計畫書 6 D3）
        String[] bdNames = { "關", "全部", "只有槍械", "只有投擲物" };
        int bd = Math.max(0, Math.min(3, blockDamage));
        y = choice(sx, y, sw, "炸毀方塊", comp ? "全部（鎖定）" : bdNames[bd], List.of(bdNames), bd, canEdit && !comp, i -> send(LobbyManager.Action.SET_BLOCK_DAMAGE, i));
        y = aiRows(sx, y + 6, sw, lobby, canEdit, comp, rq);
        }
        y += 6;
        section(sx, y, "隊伍");
        y += 12;
        boolean twoTeams = gm == GameManager.GameMode.TDM || gm == GameManager.GameMode.DOM;
        if (twoTeams) {
            y = choice(sx, y, sw, "分隊", teamMode.displayName, TEAM_MODES, teamMode.ordinal(), canEdit,
                i -> send(LobbyManager.Action.SET_TEAM_MODE, i));
            y = row(sx, y, sw, "隊伍", "紅藍兩隊", false, () -> {});
            if (canEdit) {
                setting(sx, y, sw, Tr.t("lobby.auto_balance"), true, () -> send(LobbyManager.Action.AUTO_BALANCE, 0));
                y += PITCH + 2;
            }
        } else {
        y = choice(sx, y, sw, "分隊", teamMode.displayName, TEAM_MODES, teamMode.ordinal(), canEdit,
            i -> send(LobbyManager.Action.SET_TEAM_MODE, i));
        if (canEdit) {
            // 隊數：－ 數字輸入框 ＋（0 = 全體孤狼，計畫書 10 支援直接輸入數字）
            y = stepper(sx, y, sw, "隊數", teamCount == 0 ? "全體孤狼" : String.valueOf(teamCount), true, 1, teamCount, LobbyManager.Action.SET_TEAM_COUNT, false);
            int half = (sw - 6) / 2;
            setting(sx, y, half, Tr.t("lobby.auto_balance"), true, () -> send(LobbyManager.Action.AUTO_BALANCE, 0));
            setting(sx + sw - half, y, half, Tr.t("lobby.clear_teams"), true, () -> send(LobbyManager.Action.CLEAR_TEAMS, 0));
            y += PITCH + 2;
        } else {
            y = row(sx, y, sw, "隊數", teamCount == 0 ? "全體孤狼" : String.valueOf(teamCount), false, () -> {});
        }
        }

        // 管理員：選取玩家後可以取消選取（移動玩家改用拖移或「點玩家 → 點隊伍標題」）
        LobbyStatePacket.Entry sel = find(lobby, selected);
        if (op && sel != null) {
            setting(sx, y, sw, Tr.t("lobby.deselect"), true, () -> { selected = null; rebuildWidgets(); });
            y += PITCH;
        }
        leftContentH = y + leftScroll - leftTop;
        if (leftScroll > maxLeftScroll()) { leftScroll = maxLeftScroll(); rebuildWidgets(); return; } // 內容變少了：捲回來

        // 右欄：名單（下方留兩行給提示文字，底部按鈕不會蓋到提示）
        listX = sx + sw + 12;
        listY = top + CONTENT_Y;
        listW = left + panelW - 12 - listX;
        listH = Math.max(ROW_H * 3, (top + panelH - 60 - listY) / ROW_H * ROW_H);
        buildRows(lobby);

        // 底部按鈕（小一點、間距 8；最寬 84）
        int by = top + panelH - 23, bw = Math.min(84, (panelW - 24 - 24) / 4), bx = left + 12;
        boolean inLobby = lobby != null && lobby.inLobby();
        if (me != null && me.spectator()) {
            PGButton join = new PGButton(bx, by, bw, BTN_H,
                Tr.c(me.joinPending() ? "lobby.join_pending" : inLobby ? "lobby.join_game" : "lobby.join_after"), true, false,
                () -> send(LobbyManager.Action.JOIN_GAME, 0));
            join.active = !me.joinPending();
            addRenderableWidget(join);
        } else {
            // 登機倒數期間（已開局、還沒上飛機）也能按「取消準備」退出這一局
            boolean preparing = ClientBRState.get().phase() == ClientBRState.PHASE_PREPARING;
            boolean ready = me != null && (me.ready() || preparing);
            PGButton r = new PGButton(bx, by, bw, BTN_H, Tr.c(ready ? "lobby.unready" : "lobby.ready"), !ready, false,
                () -> send(LobbyManager.Action.TOGGLE_READY, 0));
            r.active = (inLobby || preparing) && me != null;
            addRenderableWidget(r);
        }
        boolean counting = lobby != null && (lobby.countdownSeconds() >= 0 || lobby.draftPhase() != LobbyManager.DRAFT_NONE);
        if (op && lobby != null && !inLobby) {
            // 遊戲進行中：開始鍵換成「結束遊戲」，要按兩次（3 秒內）才會執行
            boolean confirming = System.currentTimeMillis() < endConfirmUntil;
            PGButton end = new PGButton(bx + (bw + 8), by, bw, BTN_H, Tr.c(confirming ? "lobby.end_confirm" : "lobby.end"), true, false, () -> {
                if (System.currentTimeMillis() < endConfirmUntil) {
                    endConfirmUntil = 0;
                    send(LobbyManager.Action.END_GAME, 0);
                } else {
                    endConfirmUntil = System.currentTimeMillis() + 3000;
                }
                rebuildWidgets();
            });
            addRenderableWidget(end);
        }
        // 計畫書 7 A2：大廳不再有「開始」按鈕（全員準備自動開始，或管理員按「強制所有人準備」）
        // 全員都已準備時不顯示「強制所有人準備」（倒數中仍顯示「取消倒數」）
        boolean allReady = lobby != null
            && lobby.players().stream().anyMatch(e -> !e.spectator())
            && lobby.players().stream().filter(e -> !e.spectator()).allMatch(LobbyStatePacket.Entry::ready);
        if (op && (counting || !allReady)) {
            PGButton force = new PGButton(bx + 2 * (bw + 8), by, bw, BTN_H, Tr.c(counting ? "lobby.cancel_countdown" : "lobby.force_start"), false, false,
                () -> send(counting ? LobbyManager.Action.CANCEL_COUNTDOWN : LobbyManager.Action.FORCE_START, 0));
            force.active = canEdit;
            addRenderableWidget(force);
        }
        addRenderableWidget(new PGButton(bx + 3 * (bw + 8), by, bw, BTN_H, Tr.c("common.back"), false, false,
            () -> switchTo(View.MODES)));
    }

    // ── AI 敵人（大逃殺）─────────────────────────────────────────────────────
    /** 一般模式：準備加入幾位 AI（只存在自己的畫面上）。 */
    private static int aiCountDraft = 4;
    /** 競技模式：準備加入幾隊。 */
    private static int aiTeamDraft = 1;

    private int aiRows(int sx, int y, int sw, @Nullable LobbyStatePacket lobby, boolean canEdit, boolean comp,
                       com.provinggrounds.modes.br.RankSystem.Queue rq) {
        boolean on = lobby != null && lobby.aiEnabled();
        int count = lobby != null ? lobby.ais().size() : 0;
        section(sx, y, "AI 敵人");
        y += 12;
        y = choice(sx, y, sw, "AI 敵人", on ? "開（已加入 " + count + "）" : "關", OFF_ON, on ? 1 : 0, canEdit,
            i -> send(LobbyManager.Action.SET_AI_ENABLED, i));
        if (!on || !canEdit) return y;
        if (comp) {

            y = countRow(sx, y, sw, "AI 隊數", 1, Math.max(1, com.provinggrounds.modes.br.ai.AiRoster.maxAi() / rq.teamSize), aiTeamDraft,
                v -> { aiTeamDraft = v; refresh(); }); // 每隊 rq.teamSize 人
            setting(sx, y, sw, "確認加入 AI 隊伍", true, () -> send(LobbyManager.Action.ADD_AI_TEAMS, aiTeamDraft));
            y += PITCH;
        } else {
            int size = Math.max(1, lobby.aiSquadSize());
            y = countRow(sx, y, sw, "AI 每隊", 1, Math.max(4, size), size, v -> send(LobbyManager.Action.SET_AI_SQUAD, v)); // 1＝孤狼
            y = countRow(sx, y, sw, "AI 人數", 1, com.provinggrounds.modes.br.ai.AiRoster.maxAi(), aiCountDraft,
                v -> { aiCountDraft = v; refresh(); });
            setting(sx, y, sw, "加入 AI 敵人", true, () -> send(LobbyManager.Action.ADD_AI, aiCountDraft));
            y += PITCH;
            setting(sx, y, sw, "建立 AI 隊（" + aiCountDraft + " 位）", true, () -> send(LobbyManager.Action.AI_NEW_TEAM, aiCountDraft));
            y += PITCH;
            int team = selectedAiTeam;
            if (team > 0 && lobby.ais().stream().anyMatch(a -> a.team() == team)) {
                int half = (sw - 6) / 2;
                setting(sx, y, half, "選取隊 +1", true, () -> send(LobbyManager.Action.AI_TEAM_ADD, team));
                setting(sx + sw - half, y, half, "解散該隊", true, () -> {
                    send(LobbyManager.Action.AI_TEAM_REMOVE, team);
                    selectedAiTeam = 0;
                });
                y += PITCH;
            }
        }
        y = choice(sx, y, sw, "AI 強度", comp ? "惡夢（競技鎖定）" : TIERS_ALL.get(Math.max(0, Math.min(TIERS_ALL.size() - 1, lobby.aiTier()))), TIERS_ALL, lobby.aiTier(), canEdit && !comp,
            i -> send(LobbyManager.Action.SET_AI_TIER, i));
        if (selected != null && lobby.ais().stream().anyMatch(a -> a.id().equals(selected))) {
            UUID id = selected;
            int own = lobby.ais().stream().filter(a -> a.id().equals(id)).findFirst().map(LobbyStatePacket.AiEntry::tier).orElse(-1);
            List<String> oneTiers = lobby.aiTier() == 0 ? TIERS_ONE_DEFAULT : TIERS_ONE;
            y = choice(sx, y, sw, "選取的 AI", oneTiers.get(own + 1), oneTiers, own + 1, canEdit,
                i -> send(LobbyManager.Action.SET_AI_TIER_ONE, i - 1, id));
            setting(sx, y, sw, comp ? "移除選取的 AI 隊" : "移除選取的 AI", true, () -> {
                send(LobbyManager.Action.REMOVE_AI, 0, id);
                selected = null;
            });
            y += PITCH;
        }
        if (count > 0) {
            setting(sx, y, sw, "移除全部 AI", true, () -> send(LobbyManager.Action.CLEAR_AI, 0));
            y += PITCH;
        }
        return y;
    }

    /** 只改自己畫面上數值的 －／＋ 列。 */
    private int localStepper(int x, int y, int w, String label, String value, Runnable minus, Runnable plus) {
        settingRows.add(new SettingRow(x, y, label, null));
        int bw = 16;
        setting(x + LABEL_W, y, bw, "－", true, () -> { minus.run(); rebuildWidgets(); });
        setting(x + LABEL_W + bw + 2, y, Math.max(24, w - LABEL_W - 2 * bw - 4), value, false, () -> {});
        setting(x + w - bw, y, bw, "＋", true, () -> { plus.run(); rebuildWidgets(); });
        return y + PITCH;
    }

    /** 迷你死鬥的管理員設定：特殊道具掉落、全員護甲等級。 */
    private int miniDmRows(int sx, int y, int sw, @Nullable LobbyStatePacket lobby) {
        boolean md = lobby != null && lobby.minidmSpecial();
        y = choice(sx, y, sw, "迷你死鬥道具", md ? "開" : "關", OFF_ON, md ? 1 : 0, true, i -> send(LobbyManager.Action.SET_MINIDM_SPECIAL, i));
        y = armorRow(sx, y, sw, "迷你死鬥護甲", lobby == null ? 0 : lobby.minidmArmor(), true, LobbyManager.Action.SET_MINIDM_ARMOR);
        int max = Math.min(16, com.provinggrounds.modes.br.ai.AiRoster.maxAi());
        return countRow(sx, y, sw, "迷你死鬥 AI", 0, max, lobby == null ? 0 : lobby.minidmAi(), v -> send(LobbyManager.Action.SET_MINIDM_AI, v)); // 0＝關
    }

    /** 數量列套用後重建畫面（只在這個畫面還開著時；關閉時的補送不重建）。 */
    private void refresh() {
        if (minecraft != null && minecraft.screen == this) rebuildWidgets();
    }

    private int armorRow(int sx, int y, int sw, String label, int level, boolean editable, LobbyManager.Action action) {
        List<String> names = List.of(com.provinggrounds.core.MatchArmor.NAMES);
        int cur = Math.max(0, Math.min(names.size() - 1, level));
        return choice(sx, y, sw, label, names.get(cur), names, cur, editable, i -> send(action, i));
    }

    /** 團隊死鬥／佔點／槍王之王的設定列（值左右各一個 －／＋）。 */
    private int arenaRows(int sx, int y, int sw, GameManager.GameMode gm, @Nullable LobbyStatePacket lobby, boolean canEdit, LobbyManager.TeamMode teamMode, boolean comp) {
        var a = lobby != null ? lobby.arena() : new com.provinggrounds.modes.arena.ArenaManager.Settings(100, 10, 1000, 1, false, 2);
        y = row(sx, y, sw, "模式", Tr.t(gm == GameManager.GameMode.TDM ? "mode.tdm" : gm == GameManager.GameMode.DOM ? "mode.dom" : "mode.gk"), false, () -> {});
        {
            MenuDataPacket menuData = ClientMenuData.get();
            List<MenuDataPacket.ArenaMapEntry> arenaMaps = menuData != null ? menuData.arenaMaps() : List.of();
            if (!arenaMaps.isEmpty()) {
                String curId = lobby != null ? lobby.arenaMapId() : "default";
                List<String> names = new java.util.ArrayList<>();
                int idx = 0;
                for (int i = 0; i < arenaMaps.size(); i++) {
                    names.add(arenaMaps.get(i).name());
                    if (arenaMaps.get(i).id().equalsIgnoreCase(curId)) idx = i;
                }
                y = choice(sx, y, sw, "場地", names.get(idx), names, idx, canEdit && names.size() > 1,
                    i -> send(LobbyManager.Action.SET_ARENA_MAP, i));
            }
        }
        if (gm != GameManager.GameMode.GK) { // 槍王之王沒有競技
            y = choice(sx, y, sw, "玩法", comp ? "競技" : "一般", java.util.List.of("一般", "競技"), comp ? 1 : 0, canEdit,
                i -> send(LobbyManager.Action.SET_VARIANT, i));
            if (comp) y = row(sx, y, sw, "競技規則", "兩隊人數必須相同", false, () -> {});
        }
        switch (gm) {
            case TDM -> {
                y = stepper(sx, y, sw, "目標擊殺", String.valueOf(a.tdmKills()), canEdit, 10, a.tdmKills(), LobbyManager.Action.SET_TDM_KILLS, false);
                y = stepper(sx, y, sw, "時間", a.tdmMinutes() + " 分", canEdit, 1, a.tdmMinutes(), LobbyManager.Action.SET_TDM_MINUTES, false);
                y = armorRow(sx, y, sw, "全員護甲", a.tdmArmor(), canEdit, LobbyManager.Action.SET_TDM_ARMOR);
            }
            case DOM -> y = stepper(sx, y, sw, "目標分數", String.valueOf(a.domScore()), canEdit, 100, a.domScore(), LobbyManager.Action.SET_DOM_SCORE, false);
            case GK -> y = stepper(sx, y, sw, "擊殺倍率", "×" + a.gkMultiplier(), canEdit, 1, a.gkMultiplier(), LobbyManager.Action.SET_GK_MULTIPLIER, false);
            default -> {}
        }
        boolean downedOn = a.downed(); // 計畫書 7 E：團隊模式倒地（只有管理員能改，預設關）
        y = choice(sx, y, sw, "倒地", comp ? "開（競技鎖定）" : downedOn ? "開" : "關", OFF_ON, (downedOn || comp) ? 1 : 0, canEdit && !comp, i -> send(LobbyManager.Action.SET_ARENA_DOWNED, i));
        boolean ff = lobby != null && lobby.friendlyFire(); // 計畫書 9：所有模式皆可設定友軍誤傷（只影響槍械子彈）
        y = choice(sx, y, sw, "友軍誤傷", ff ? "開" : "關", OFF_ON, ff ? 1 : 0, canEdit, i -> send(LobbyManager.Action.SET_FRIENDLY_FIRE, i));
        boolean special = lobby == null || lobby.special(); // 特殊道具模式
        y = choice(sx, y, sw, "特殊道具", comp ? "關（競技鎖定）" : special ? "開" : "關", OFF_ON, special && !comp ? 1 : 0, canEdit && !comp, i -> send(LobbyManager.Action.SET_SPECIAL, i));
        // 計畫書 10：移除「我的職業」「我的特殊道具」下拉選單，改為「更改職業」「更改特殊道具」按鈕（點開專用視覺化 UI）
        if (gm == GameManager.GameMode.TDM || gm == GameManager.GameMode.DOM) { // 佔點也是自選槍（沒有職業）
            LobbyStatePacket.Entry me = self(lobby);
            setting(sx, y, sw, "更改配槍", me != null && !me.spectator() && lobby.inLobby(), () -> {
                if (minecraft != null) minecraft.setScreen(new GunLoadoutScreen(GunLoadoutScreen.Mode.PICK, this));
            });
            y += PITCH;
        }
        if (gm == GameManager.GameMode.TDM || gm == GameManager.GameMode.DOM) y = arenaAiRows(sx, y + 6, sw, lobby, canEdit, comp);
        return y;

    }

    /** 團隊死鬥／佔點的 AI 設定：AI 不分小隊，開局時跟真人一起平均分到紅藍；強度沿用大逃殺的設定。 */
    private int arenaAiRows(int sx, int y, int sw, @Nullable LobbyStatePacket lobby, boolean canEdit, boolean comp) {
        boolean on = lobby != null && lobby.aiEnabled();
        int count = lobby != null ? lobby.ais().size() : 0;
        section(sx, y, "AI 隊友與敵人");
        y += 12;
        y = choice(sx, y, sw, "AI", on ? "開（已加入 " + count + "）" : "關", OFF_ON, on ? 1 : 0, canEdit,
            i -> send(LobbyManager.Action.SET_AI_ENABLED, i));
        if (!on || !canEdit) return y;
        y = countRow(sx, y, sw, "AI 人數", 1, com.provinggrounds.modes.br.ai.AiRoster.maxAi(), aiCountDraft,
            v -> { aiCountDraft = v; refresh(); });
        setting(sx, y, sw, "加入 AI", true, () -> send(LobbyManager.Action.ADD_AI, aiCountDraft));
        y += PITCH;
        y = choice(sx, y, sw, "AI 強度", comp ? "惡夢（競技鎖定）" : TIERS_ALL.get(Math.max(0, Math.min(TIERS_ALL.size() - 1, lobby.aiTier()))), TIERS_ALL, lobby.aiTier(), canEdit && !comp,
            i -> send(LobbyManager.Action.SET_AI_TIER, i));
        if (count > 0) {
            setting(sx, y, sw, "移除全部 AI", true, () -> send(LobbyManager.Action.CLEAR_AI, 0));
            y += PITCH;
        }
        return y;
    }

    /** 數字類設定（計畫書 10）：中間為可直接輸入數字的輸入框，左右保留 －／＋ 微調；按 Enter 或移開焦點即套用。 */
    private record NumericInput(net.minecraft.client.gui.components.EditBox box, boolean decimal, LobbyManager.Action action, int current,
                                @Nullable java.util.function.IntConsumer apply, int min, int max) {
        NumericInput(net.minecraft.client.gui.components.EditBox box, boolean decimal, LobbyManager.Action action, int current) {
            this(box, decimal, action, current, null, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
    }
    private final List<NumericInput> numericInputs = new ArrayList<>();

    /** 拉桿：拖曳時即時更新旁邊輸入框的數字，放開滑鼠才套用（避免拖曳過程一直送封包或重建畫面）。 */
    private final class CountSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        private final int min, max, start;
        private final java.util.function.IntConsumer onDrag, onDone;

        CountSlider(int x, int y, int w, int min, int max, int cur, java.util.function.IntConsumer onDrag, java.util.function.IntConsumer onDone) {
            super(x, y, w, BTN_H, Component.empty(), (double) (cur - min) / Math.max(1, max - min));
            this.min = min;
            this.max = max;
            this.start = cur;
            this.onDrag = onDrag;
            this.onDone = onDone;
        }

        int intValue() { return min + (int) Math.round(this.value * Math.max(1, max - min)); }

        @Override protected void updateMessage() {}

        @Override protected void applyValue() { onDrag.accept(intValue()); }

        @Override public void onRelease(double mx, double my) {
            int v = intValue();
            if (v != start) onDone.accept(v);
        }

        @Override public void renderWidget(GuiGraphics g, int mx, int my, float pt) {
            int ty = getY() + BTN_H / 2 - 1;
            g.fill(getX(), ty, getX() + width, ty + 3, BORDER);
            int hx = getX() + (int) (this.value * (width - 5));
            g.fill(getX(), ty, hx, ty + 3, 0xFF8A7A30);
            g.fill(hx, getY() + 2, hx + 5, getY() + BTN_H - 2, isHoveredOrFocused() ? TEXT : ACCENT);
        }
    }

    /**
     * 數量列：標籤＋拉桿＋可直接輸入數字的輸入框（拉桿放開、輸入框按 Enter 或點別處即套用 apply；數字限制在 min～max）。
     * 用在 AI 人數、隊數這類「選數量」的地方。回傳下一列的 y。
     */
    private int countRow(int x, int y, int w, String label, int min, int max, int cur, java.util.function.IntConsumer apply) {
        max = Math.max(max, min);
        cur = Math.max(min, Math.min(max, cur));
        settingRows.add(new SettingRow(x, y, label, null));
        int boxW = 32, gap = 4, sx = x + LABEL_W, sw = Math.max(20, w - LABEL_W - boxW - gap);
        var box = new net.minecraft.client.gui.components.EditBox(font, sx + sw + gap, y + 1, boxW, BTN_H - 2, Component.literal(label));
        box.setValue(String.valueOf(cur));
        box.setMaxLength(3);
        box.setFilter(s -> s.matches("[0-9]*"));
        box.setBordered(true);
        boolean vis = leftVisible(y, BTN_H);
        box.setVisible(vis);
        var slider = new CountSlider(sx, y, sw, min, max, cur, v -> box.setValue(String.valueOf(v)), apply);
        slider.visible = vis;
        slider.active = max > min;
        addRenderableWidget(slider);
        addRenderableWidget(box);
        numericInputs.add(new NumericInput(box, false, null, cur, apply, min, max));
        return y + PITCH;
    }

    private int stepper(int x, int y, int w, String label, String value, boolean editable, int step, int current,
                        LobbyManager.Action action, boolean decimal) {
        if (!editable) return row(x, y, w, label, value, false, () -> {});
        settingRows.add(new SettingRow(x, y, label, null));
        int bw = 16, vx = x + LABEL_W + bw + 2, vw = w - LABEL_W - 2 * bw - 4;
        setting(x + LABEL_W, y, bw, "－", true, () -> send(action, current - step));
        var box = new net.minecraft.client.gui.components.EditBox(font, vx, y + 1, Math.max(24, vw), BTN_H - 2, Component.literal(label));
        box.setValue(decimal ? String.format("%.1f", current / 10.0) : String.valueOf(current));
        box.setMaxLength(8);
        box.setFilter(s -> decimal ? s.matches("[0-9.]*") : s.matches("[0-9]*"));
        box.setVisible(leftVisible(y, BTN_H));
        box.setBordered(true);
        addRenderableWidget(box);
        numericInputs.add(new NumericInput(box, decimal, action, current));
        setting(x + w - bw, y, bw, "＋", true, () -> send(action, current + step));
        return y + PITCH;
    }

    /** 把所有被修改過的數字輸入框送出給伺服器。 */
    private void commitNumericInputs() {
        for (NumericInput ni : new ArrayList<>(numericInputs)) { // 套用數量列時可能重建畫面（會清空 numericInputs），所以走複本
            String raw = ni.box().getValue().trim();
            if (raw.isEmpty()) continue;
            try {
                int parsed = ni.decimal() ? (int) Math.round(Double.parseDouble(raw) * 10.0) : Integer.parseInt(raw);
                if (ni.apply() != null) parsed = Math.max(ni.min(), Math.min(ni.max(), parsed)); // 數量列：限制在上下限內
                if (parsed == ni.current()) continue;
                if (ni.apply() != null) ni.apply().accept(parsed);
                else send(ni.action(), parsed);
            } catch (NumberFormatException ignored) {}
        }
    }

    private boolean isTypingNumber() {
        for (NumericInput ni : numericInputs) if (ni.box().isFocused()) return true;
        return false;
    }

    /** 設定列（畫面上要畫的文字）：label = 左邊的標籤；value = 只讀時畫的值（null = 這一列是按鈕）。 */
    private record SettingRow(int x, int y, @Nullable String label, @Nullable String value) {}
    private final List<SettingRow> settingRows = new ArrayList<>();
    private final List<int[]> sections = new ArrayList<>();
    private final List<String> sectionNames = new ArrayList<>();
    private static final int LABEL_W = 52;

    private void section(int x, int y, String name) {
        if (sections.size() == sectionNames.size() && sectionNames.contains(name)) {
            int i = sectionNames.indexOf(name);
            sections.set(i, new int[] { x, y });
            return;
        }
        sections.add(new int[] { x, y });
        sectionNames.add(name);
    }

    private static final List<String> OFF_ON = List.of("關", "開");
    /** AI 強度（順序＝AiDifficultyResolver.Tier）。 */
    private static final List<String> TIERS = java.util.Arrays.stream(com.provinggrounds.modes.br.ai.AiDifficultyResolver.Tier.values())
        .map(t -> t.zh + "（" + t.headPct + "%頭）").toList();
    /** 全場強度：第一項是預設的「每個 AI 單獨設定」，其後是弱／中／強／惡夢（編號＝LobbyStatePacket.aiTier）。 */
    private static final List<String> TIERS_ALL = java.util.stream.Stream.concat(java.util.stream.Stream.of("每個 AI 單獨設定"), TIERS.stream()).toList();
    private static final List<String> TIERS_ONE = java.util.stream.Stream.concat(java.util.stream.Stream.of("跟隨全場"), TIERS.stream()).toList();
    /** 單獨設定模式下沒設的 AI 用「中」，第一項改叫「預設（中）」。 */
    private static final List<String> TIERS_ONE_DEFAULT = java.util.stream.Stream.concat(java.util.stream.Stream.of("預設（中）"), TIERS.stream()).toList();
    private static final List<String> TEAM_MODES = java.util.Arrays.stream(LobbyManager.TeamMode.values()).map(m -> m.displayName).toList();

    /** 一列下拉選單（使用者回饋：取代「點一下換下一個」）。value = 按鈕上顯示的字；點按鈕展開 options，選一個呼叫 pick。 */
    private int choice(int x, int y, int w, String label, String value, List<String> options, int current, boolean editable,
                       java.util.function.IntConsumer pick) {
        if (!editable || options.isEmpty()) return row(x, y, w, label, value, false, () -> {});
        int bx = x + LABEL_W, bw = w - LABEL_W;
        return row(x, y, w, label, value + " ▾", true, () -> Dropdown.open(bx, y + BTN_H, bw, options, current, pick));
    }

    /** 一列設定：左邊標籤，右邊是值（可以改時是按鈕，不能改時是文字）。回傳下一列的 y。 */
    private int row(int x, int y, int w, String label, String value, boolean editable, Runnable action) {
        if (editable) {
            settingRows.add(new SettingRow(x, y, label, null));
            setting(x + LABEL_W, y, w - LABEL_W, value, true, action);
        } else {
            settingRows.add(new SettingRow(x, y, label, value));
        }
        return y + PITCH;
    }

    /** 縮圈方案的估計時間（分鐘，以半徑 400 的地圖估算；數值由伺服器設定同步）。 */
    /** 預估時間：伺服器算好放在 customCircle[6]（計畫書 7 A6，含決賽圈）；舊伺服器沒有時才在客戶端估。 */
    private static String estimateText(CirclePreset p, @javax.annotation.Nullable com.provinggrounds.network.LobbyStatePacket lobby) {
        double sec = lobby != null && lobby.customCircle().length >= 7 && lobby.customCircle()[6] > 0
            ? lobby.customCircle()[6] : estimateMinutes(p) * 60;
        return sec < 600 ? String.format("%.1f 分", sec / 60.0) : Math.round(sec / 60.0) + " 分";
    }

    private static double estimateMinutes(CirclePreset p) {
        try { return p.estimateSeconds(400) / 60.0; } catch (IllegalStateException e) { return 0; }
    }

    private void setting(int x, int y, int w, String label, boolean active, Runnable action) {
        PGButton b = new PGButton(x, y, w, BTN_H, Component.literal(label), false, false, action);
        b.active = active;
        b.visible = leftVisible(y, BTN_H); // 左欄捲動：超出可視範圍的按鈕不畫、不能按
        addRenderableWidget(b);
    }

    /** 左欄這一段（y ～ y+h）是否完整落在可視範圍內。 */
    private boolean leftVisible(int y, int h) {
        return y >= leftTop && y + h <= leftBottom;
    }

    private int maxLeftScroll() {
        return Math.max(0, leftContentH - (leftBottom - leftTop));
    }

    /** 依隊伍排好名單：1..N 隊 → 孤狼 → 未分隊 → 觀戰。 */
    private void buildRows(@Nullable LobbyStatePacket lobby) {
        rows.clear();
        aiList.clear();
        if (lobby == null) return;
        for (int t = 1; t <= lobby.teamCount(); t++) addGroup(lobby, t);
        int gmo = lobby.gameModeOrdinal();
        boolean twoTeams = gmo == GameManager.GameMode.TDM.ordinal() || gmo == GameManager.GameMode.DOM.ordinal();
        boolean comp = gmo == GameManager.GameMode.BATTLE_ROYALE.ordinal()
            && lobby.variantOrdinal() == BattleRoyaleMode.Variant.COMPETITIVE.ordinal();
        if (!twoTeams && !comp && lobby.teamCount() < LobbyManager.MAX_TEAMS) rows.add(new Row(NEW_TEAM_ROW, "＋ 建立新隊伍", TEXT_DIM, null));
        if (!twoTeams) addGroup(lobby, 0); // 團隊死鬥、佔點沒有孤狼
        List<LobbyStatePacket.Entry> unassigned = lobby.players().stream().filter(e -> !e.spectator() && e.team() < 0).toList();
        if (!unassigned.isEmpty()) {
            rows.add(new Row(-1, Tr.t("lobby.unassigned"), TEXT_DIM, null));
            for (LobbyStatePacket.Entry e : unassigned) rows.add(new Row(-1, e.name(), TEXT, e));
        }
        if (gmo == GameManager.GameMode.BATTLE_ROYALE.ordinal() && lobby.aiEnabled()) addAiRows(lobby);
        else if (twoTeams && lobby.aiEnabled()) addArenaAiRows(lobby);
        aiScroll = Math.max(0, Math.min(aiScroll, aiList.size() - listH / ROW_H));
        List<LobbyStatePacket.Entry> specs = lobby.players().stream().filter(LobbyStatePacket.Entry::spectator).toList();
        rows.add(new Row(-2, Tr.t("lobby.spectators", specs.size()), TEXT_DIM, null));
        for (LobbyStatePacket.Entry e : specs) rows.add(new Row(-2, e.name(), TEXT_DIM, e));
        scroll = Math.max(0, Math.min(scroll, rows.size() - listH / ROW_H));
    }

    /** 右欄的 AI 分隊：依 AI 隊伍分組（孤狼放最後）。AI 列的 entry 只用 id／name。 */
    private void addAiRows(LobbyStatePacket lobby) {
        List<Integer> teams = lobby.ais().stream().map(LobbyStatePacket.AiEntry::team).distinct()
            .sorted((a, b) -> Integer.compare(a == 0 ? Integer.MAX_VALUE : a, b == 0 ? Integer.MAX_VALUE : b)).toList();
        aiList.add(new Row(AI_NEW_ROW, "AI 分隊（＋新隊）", ACCENT, null));
        for (int team : teams) {
            List<LobbyStatePacket.AiEntry> members = lobby.ais().stream().filter(a -> a.team() == team).toList();
            TeamManager.Team t = TeamManager.Team.of(team);
            Integer c = t.color.getColor();
            int color = 0xFF000000 | (c != null ? c : 0xFFFFFF);
            String title = team == 0 ? "AI 孤狼" : t.displayName;
            int code = team == 0 ? AI_SOLO_ROW : team;
            aiList.add(new Row(code, (team != 0 && team == selectedAiTeam ? "▶ " : "") + Tr.t("lobby.team_header", title, members.size()), color, null));
            for (LobbyStatePacket.AiEntry a : members) {
                aiList.add(new Row(code, a.name(), 0xFFFF5555,
                    new LobbyStatePacket.Entry(a.id(), a.name(), -3, true, false, false, false, 0, false)));
            }
        }
    }

    /** 團隊死鬥／佔點的 AI 欄：「自動分配」「紅隊」「藍隊」三組，AI 可以拖移或選取後點組別標題換陣營。 */
    private void addArenaAiRows(LobbyStatePacket lobby) {
        int[][] groups = { { AI_AUTO_ROW, 0 }, { AI_RED_ROW, 1 }, { AI_BLUE_ROW, 2 } };
        for (int[] g : groups) {
            int code = g[0], team = g[1];
            List<LobbyStatePacket.AiEntry> members = lobby.ais().stream().filter(a -> a.team() == team).toList();
            int color = TEXT_DIM;
            String title = "AI 自動分配";
            if (team != 0) {
                TeamManager.Team t = TeamManager.Team.of(team);
                Integer c = t.color.getColor();
                color = 0xFF000000 | (c != null ? c : 0xFFFFFF);
                title = "AI " + t.displayName;
            }
            aiList.add(new Row(code, Tr.t("lobby.team_header", title, members.size()), color, null));
            for (LobbyStatePacket.AiEntry a : members) {
                aiList.add(new Row(code, a.name(), 0xFFFF5555,
                    new LobbyStatePacket.Entry(a.id(), a.name(), -3, true, false, false, false, 0, false)));
            }
        }
    }

    private static boolean isArenaAiRow(int team) {
        return team == AI_AUTO_ROW || team == AI_RED_ROW || team == AI_BLUE_ROW;
    }

    private static boolean isAiRow(int team) {
        return team == AI_SOLO_ROW || team == AI_NEW_ROW || isArenaAiRow(team) || SquadValidator.isAiSquad(team);
    }

    /** 名單是否分成兩欄。 */
    private boolean twoColumns() { return !aiList.isEmpty(); }

    private int playerColumnWidth() { return twoColumns() ? (listW - 4) / 2 : listW; }

    private void addGroup(LobbyStatePacket lobby, int teamId) {
        TeamManager.Team t = TeamManager.Team.of(teamId);
        List<LobbyStatePacket.Entry> members = lobby.players().stream()
            .filter(e -> !e.spectator() && e.team() == teamId).toList();
        Integer c = t.color.getColor();
        int color = 0xFF000000 | (c != null ? c : 0xFFFFFF);
        rows.add(new Row(teamId, Tr.t("lobby.team_header", t.displayName, members.size()), color, null));
        for (LobbyStatePacket.Entry e : members) rows.add(new Row(teamId, e.name(), TEXT, e));
    }

    // ── 點擊名單 ────────────────────────────────────────────────────────────

    // 管理員拖移玩家：按下玩家名字時記下，滑鼠移動超過 3 像素才算拖移，放開時看落在哪一隊
    @Nullable private UUID dragId;
    @Nullable private String dragName;
    private double dragStartX, dragStartY;
    private boolean dragging;

    @Nullable
    private Row rowAt(double mx, double my) {
        if (mx < listX || mx >= listX + listW || my < listY || my >= listY + listH) return null;
        boolean right = twoColumns() && mx >= listX + playerColumnWidth() + 4;
        if (twoColumns() && !right && mx >= listX + playerColumnWidth()) return null;
        List<Row> list = right ? aiList : rows;
        int i = (right ? aiScroll : scroll) + (int) ((my - listY) / ROW_H);
        return i >= 0 && i < list.size() ? list.get(i) : null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (Dropdown.mouseClicked(mx, my, height)) return true; // 下拉選單展開中：先處理它
        boolean wasTyping = isTypingNumber();
        boolean handled = false;
        if (view == View.LOBBY && button == 0) {
            Row row = rowAt(mx, my);
            if (row != null) {
                MenuDataPacket menu = ClientMenuData.get();
                if (isAiRow(row.team())) {
                    // AI 欄：管理員點成員 = 選取或拖移；點隊伍標題 = 把選取的 AI 移過去，或選取該隊
                    if (menu == null || !menu.isOp()) {
                        PGButton.playDeny();
                    } else if (row.entry() != null) {
                        dragId = row.entry().id();
                        dragName = row.entry().name();
                        dragStartX = mx;
                        dragStartY = my;
                        dragging = false;
                    } else if (isAi(selected)) {
                        moveSelected(selected, row.team());
                    } else if (isArenaAiRow(row.team())) {
                        PGButton.playDeny(); // 團隊模式的 AI 欄：沒有選取 AI 時點組別標題沒有作用
                    } else {
                        PGButton.playClick(1.0f);
                        if (row.team() == AI_NEW_ROW) send(LobbyManager.Action.AI_NEW_TEAM, 1);
                        else selectedAiTeam = row.team() == selectedAiTeam ? 0 : row.team();
                        rebuildWidgets();
                    }
                } else if (row.entry() != null && menu != null && menu.isOp()) {
                    // 先不動作：放開時才決定是「點擊選取」還是「拖移換隊」
                    dragId = row.entry().id();
                    dragName = row.entry().name();
                    dragStartX = mx;
                    dragStartY = my;
                    dragging = false;
                } else {
                    onRowClicked(row);
                }
                handled = true;
            }
        }
        if (!handled) handled = super.mouseClicked(mx, my, button);
        if (wasTyping && !isTypingNumber()) commitNumericInputs();
        return handled;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragId != null && button == 0) {
            if (!dragging && Math.hypot(mx - dragStartX, my - dragStartY) > 3) dragging = true;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragId != null && button == 0) {
            UUID id = dragId;
            boolean wasDragging = dragging;
            dragId = null;
            dragging = false;
            if (wasDragging) {
                Row target = rowAt(mx, my);
                if (target != null) moveSelected(id, target.team());
                else PGButton.playDeny();
            } else {
                // 沒有拖移 = 點擊：選取／取消選取
                PGButton.playClick(1.0f);
                selected = id.equals(selected) ? null : id;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    /** 管理員把玩家移到某一隊：1.. 隊伍、0 孤狼、-1 未分隊、-2 觀戰。 */
    private void moveSelected(UUID id, int team) {
        boolean ai = isAi(id);
        // 人機隔離：AI 只能放 AI 欄，真人只能放玩家欄
        if (ai != isAiRow(team)) { PGButton.playDeny(); return; }
        if (ai) {
            int arg = team == AI_SOLO_ROW || team == AI_AUTO_ROW ? 0 : team == AI_RED_ROW ? 1 : team == AI_BLUE_ROW ? 2 : team == AI_NEW_ROW ? -1 : team;
            send(LobbyManager.Action.SET_AI_TEAM, arg, id);
            PGButton.playClick(1.0f);
            selected = null;
            rebuildWidgets();
            return;
        }
        if (team == NEW_TEAM_ROW) {
            ClientLobbyData.get();
            team = ClientLobbyData.get().teamCount() + 1;
        }
        LobbyStatePacket.Entry e = find(ClientLobbyData.get(), id);
        if (e == null) { PGButton.playDeny(); return; }
        if (team == -2) {
            if (e.spectator()) { PGButton.playDeny(); return; }
            send(LobbyManager.Action.SET_SPECTATOR, 1, id);
        } else {
            if (!e.spectator() && e.team() == team) { PGButton.playDeny(); return; } // 已經在這一隊
            send(LobbyManager.Action.SET_PLAYER_TEAM, team, id);
        }
        PGButton.playClick(1.0f);
        selected = null;
        rebuildWidgets();
    }

    private static boolean isAi(@Nullable UUID id) {
        LobbyStatePacket lobby = ClientLobbyData.get();
        return id != null && lobby != null && lobby.ais().stream().anyMatch(a -> a.id().equals(id));
    }

    private void onRowClicked(Row row) {
        MenuDataPacket menu = ClientMenuData.get();
        boolean op = menu != null && menu.isOp();
        if (row.entry() != null) {
            PGButton.playDeny(); // 一般玩家不能選取別人（管理員的點擊在 mouseReleased 處理）
            return;
        }
        // 點隊伍標題
        LobbyStatePacket lobby = ClientLobbyData.get();
        LobbyStatePacket.Entry sel = find(lobby, selected);
        LobbyStatePacket.Entry me = self(lobby);
        boolean free = lobby != null && LobbyManager.TeamMode.values()[lobby.teamModeOrdinal()] == LobbyManager.TeamMode.FREE;
        if (op && sel != null) {
            moveSelected(sel.id(), row.team()); // 管理員：先點玩家、再點隊伍標題（拖移的替代方式）
        } else if (row.team() == -2) {
            PGButton.playDeny();
        } else if (row.team() == NEW_TEAM_ROW) {
            if ((free || op) && me != null && !me.spectator() && lobby.inLobby()) {
                PGButton.playClick(1.0f);
                send(LobbyManager.Action.JOIN_TEAM, lobby.teamCount() + 1);
            } else {
                PGButton.playDeny();
            }
        } else if (row.team() >= 0) {
            if ((free || op) && me != null && !me.spectator() && lobby.inLobby()) {
                PGButton.playClick(1.0f);
                send(LobbyManager.Action.JOIN_TEAM, row.team());
            } else {
                PGButton.playDeny(); // 管理員分隊模式、觀戰中或遊戲進行中：不能自己換隊
            }
        } else {
            PGButton.playDeny(); // 「未分隊」標題不能點
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (Dropdown.isOpen()) return Dropdown.mouseScrolled(delta);
        if (view == View.LOBBY && mx >= left && mx < listX - 4 && my >= leftTop && my < leftBottom && maxLeftScroll() > 0) {
            // 左欄（設定）捲動：每格 20（一列）
            int next = Math.max(0, Math.min(maxLeftScroll(), leftScroll - (int) Math.signum(delta) * PITCH));
            if (next != leftScroll) { leftScroll = next; rebuildWidgets(); }
            return true;
        }
        if (view == View.LOBBY && mx >= listX && mx < listX + listW) {
            boolean right = twoColumns() && mx >= listX + playerColumnWidth() + 4;
            int max = Math.max(0, (right ? aiList : rows).size() - listH / ROW_H);
            int next = Math.max(0, Math.min(max, (right ? aiScroll : scroll) - (int) Math.signum(delta) * 2));
            if (right) aiScroll = next;
            else scroll = next;
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    // ── 小工具 ──────────────────────────────────────────────────────────────

    private static void send(LobbyManager.Action action, int arg) {
        PGNetwork.sendToServer(new LobbyActionPacket(action, arg));
    }

    private static void send(LobbyManager.Action action, int arg, UUID target) {
        PGNetwork.sendToServer(new LobbyActionPacket(action, arg, target));
    }

    @Nullable
    private static MenuDataPacket.MapEntry findMap(List<MenuDataPacket.MapEntry> maps, int id) {
        for (MenuDataPacket.MapEntry m : maps) if (m.id() == id) return m;
        return maps.isEmpty() ? null : maps.get(0);
    }

    @Nullable
    private static LobbyStatePacket.Entry find(@Nullable LobbyStatePacket lobby, @Nullable UUID id) {
        if (lobby == null || id == null) return null;
        for (LobbyStatePacket.Entry e : lobby.players()) if (e.id().equals(id)) return e;
        return null;
    }

    @Nullable
    private static LobbyStatePacket.Entry self(@Nullable LobbyStatePacket lobby) {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : find(lobby, mc.player.getUUID());
    }

    @Override
    public void removed() {
        commitNumericInputs();
        Dropdown.close();
        super.removed();
    }

    private void switchTo(View v) {
        Dropdown.close();
        view = v;
        rebuildWidgets();
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);

        // 標題列
        g.drawString(font, Tr.t("menu.header"), left + 12, top + 10, ACCENT, false);
        MenuDataPacket menu = ClientMenuData.get();
        String status = menu != null ? menu.status() : "…";
        g.drawString(font, status, left + panelW - font.width(status) - 12, top + 10, TEXT_DIM, false);
        // 右下角顯示模組版本（F1）
        String ver = "v" + com.provinggrounds.ProvingGroundsMod.version();
        g.drawString(font, ver, left + panelW - font.width(ver) - 6, top + panelH - 10, 0xFF6A7384, false);
        g.fill(left + 10, top + 24, left + panelW - 10, top + 25, BORDER);

        switch (view) {
            case HOME -> renderHomeFooter(g, menu);
            case MODES -> g.drawString(font, "開始遊戲", left + 14, top + 29, TEXT_DIM, false);
            case VENUES -> {
                g.drawString(font, "場地選擇", left + 14, top + 29, TEXT_DIM, false);
                renderVenueSettings(g);
            }
            default -> renderLobby(g, mouseX, mouseY);
        }
        super.render(g, mouseX, mouseY, partialTick);
        Dropdown.render(g, font, mouseX, mouseY, height); // 下拉選單畫在最上層
    }

    private void renderHomeFooter(GuiGraphics g, @Nullable MenuDataPacket data) {
        for (Object[] h : homeHeads) { // 分類小標題：金色字＋右邊一條線（與大廳左欄的分區標題同風格）
            int hx = (Integer) h[0], hy = (Integer) h[1], hw = (Integer) h[3];
            String name = (String) h[2];
            g.drawString(font, name, hx, hy, ACCENT, false);
            g.fill(hx + font.width(name) + 4, hy + 4, hx + hw, hy + 5, BORDER);
        }
        int footY = top + panelH - 30;
        g.fill(left + 10, footY, left + panelW - 10, footY + 1, BORDER);
        String stats = data == null ? Tr.t("stats.loading")
            : Tr.t("stats.summary", String.format("%.2f", data.kd()), data.level(), data.xp(), data.nextLevelXp());
        g.drawString(font, stats, left + 14, footY + 8, TEXT, false);
        if (data != null) {
            String sub = Tr.t("stats.detail", data.kills(), data.deaths(), data.assists(), data.wins());
            g.drawString(font, sub, left + 14, footY + 18, TEXT_DIM, false);
        }
    }

    /** 場地選擇頁右邊的「迷你死鬥設定」欄：標題與各列標籤（只有管理員有，沒有時 sections／settingRows 是空的）。 */
    private void renderVenueSettings(GuiGraphics g) {
        for (int i = 0; i < sections.size(); i++) {
            int[] sp = sections.get(i);
            if (!leftVisible(sp[1], 9)) continue;
            g.drawString(font, sectionNames.get(i), sp[0], sp[1], ACCENT, false);
            g.fill(sp[0] + font.width(sectionNames.get(i)) + 4, sp[1] + 4, sp[0] + leftW, sp[1] + 5, BORDER);
        }
        for (SettingRow r : settingRows) {
            if (!leftVisible(r.y(), BTN_H)) continue;
            if (r.label() != null) g.drawString(font, r.label(), r.x(), r.y() + 4, TEXT_DIM, false);
            if (r.value() != null) g.drawString(font, r.value(), r.label() != null ? r.x() + LABEL_W : r.x(), r.y() + 4, TEXT, false);
        }
    }

    private void renderLobby(GuiGraphics g, int mouseX, int mouseY) {
        LobbyStatePacket lobby = ClientLobbyData.get();
        MenuDataPacket menu = ClientMenuData.get();
        boolean op = menu != null && menu.isOp();
        LobbyStatePacket lobbyNow = ClientLobbyData.get();
        int gmo = lobbyNow != null ? lobbyNow.gameModeOrdinal() : GameManager.GameMode.BATTLE_ROYALE.ordinal();
        String modeKey = gmo == GameManager.GameMode.TDM.ordinal() ? "mode.tdm" : gmo == GameManager.GameMode.DOM.ordinal() ? "mode.dom"
            : gmo == GameManager.GameMode.GK.ordinal() ? "mode.gk" : "mode.br";
        g.drawString(font, Tr.t(modeKey), left + 14, top + 29, TEXT_DIM, false);
        g.fill(left + 10, top + panelH - 30, left + panelW - 10, top + panelH - 29, BORDER); // 底部按鈕上方的分隔線
        for (int i = 0; i < sections.size(); i++) {
            int[] sp = sections.get(i);
            if (!leftVisible(sp[1], 9)) continue;
            g.drawString(font, sectionNames.get(i), sp[0], sp[1], ACCENT, false);
            g.fill(sp[0] + font.width(sectionNames.get(i)) + 4, sp[1] + 4, sp[0] + leftW, sp[1] + 5, BORDER);
        }
        if (maxLeftScroll() > 0) {
            // 左欄捲軸（在左欄右邊緣）
            int trackH = leftBottom - leftTop, total = leftContentH;
            int barH = Math.max(10, trackH * trackH / Math.max(1, total));
            int barY = leftTop + (trackH - barH) * leftScroll / Math.max(1, maxLeftScroll());
            int bx = left + 12 + leftW + 4;
            g.fill(bx, leftTop, bx + 2, leftBottom, 0x40FFFFFF);
            g.fill(bx, barY, bx + 2, barY + barH, ACCENT);
        }
        for (SettingRow r : settingRows) {
            if (!leftVisible(r.y(), BTN_H)) continue;
            if (r.label() != null) g.drawString(font, r.label(), r.x(), r.y() + 4, TEXT_DIM, false);
            if (r.value() != null) {
                int vx = r.label() != null ? r.x() + LABEL_W : r.x();
                g.drawString(font, r.value(), vx, r.y() + 4, TEXT, false);
            }
        }

        // 名單
        g.fill(listX - 1, listY - 1, listX + listW + 1, listY + listH + 1, BORDER);
        g.fill(listX, listY, listX + listW, listY + listH, 0xC0101018);
        int visible = listH / ROW_H;
        int pw = playerColumnWidth();
        drawColumn(g, rows, scroll, listX, pw, visible, mouseX, mouseY, op);
        if (twoColumns()) {
            g.fill(listX + pw + 1, listY, listX + pw + 3, listY + listH, BORDER);
            drawColumn(g, aiList, aiScroll, listX + pw + 4, listW - pw - 4, visible, mouseX, mouseY, op);
        }

        // 拖移中：標出要放進的那一隊，名字跟著游標
        if (dragging && dragName != null) {
            Row target = rowAt(mouseX, mouseY);
            if (target != null) {
                boolean right = isAiRow(target.team());
                List<Row> list = right ? aiList : rows;
                int from = right ? aiScroll : scroll, x = right ? listX + pw + 4 : listX, w = right ? listW - pw - 4 : pw;
                boolean ok = isAi(dragId) == right; // 人機隔離：放錯欄顯示紅色
                for (int i = 0; i < visible && from + i < list.size(); i++) {
                    if (list.get(from + i).team() == target.team()) {
                        int ry = listY + i * ROW_H;
                        g.fill(x, ry, x + w, ry + ROW_H, ok ? 0x30E8D060 : 0x40FF4040);
                    }
                }
            }
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.fill(mouseX + 6, mouseY - 2, mouseX + 10 + font.width(dragName), mouseY + 10, 0xE0161C28);
            g.drawString(font, dragName, mouseX + 8, mouseY, ACCENT, false);
            g.pose().popPose();
        }

        // 名單下方提示（靠右，在名單正下方）
        String hint = lobbyHint(lobby, menu);
        if (hint != null) {
            // 名單正下方，最多兩行（太長自動換行）；底部按鈕在更下面，不會蓋住
            var lines = font.split(Component.literal(hint), listW);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                g.drawString(font, lines.get(i), listX, listY + listH + 4 + i * 10, WARN, false);
            }
        }
    }

    private void drawColumn(GuiGraphics g, List<Row> list, int from, int x, int w, int visible, int mouseX, int mouseY, boolean op) {
        for (int i = 0; i < visible && from + i < list.size(); i++) {
            Row row = list.get(from + i);
            int ry = listY + i * ROW_H;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + ROW_H;
            if (row.entry() == null) {
                if (hover && row.team() != -1) g.fill(x, ry, x + w, ry + ROW_H, 0x30FFFFFF);
                g.drawString(font, font.plainSubstrByWidth(row.label(), w - 8), x + 4, ry + 2, row.color(), false);
            } else {
                LobbyStatePacket.Entry e = row.entry();
                if (e.id().equals(selected)) g.fill(x, ry, x + w, ry + ROW_H, SELECT);
                else if (hover && op) g.fill(x, ry, x + w, ry + ROW_H, 0x20FFFFFF);
                if (!e.spectator()) g.drawString(font, e.ready() ? "✔" : "·", x + 12, ry + 2, e.ready() ? READY : TEXT_DIM, false);
                String name = e.name() + (e.op() ? Tr.t("lobby.admin_tag") : "") + (e.joinPending() ? Tr.t("lobby.pending_tag") : "");
                String tier = e.team() == -3 ? AiTierLabel.suffix(e.name()) : ""; // AI 列：先截名字，標籤不被截掉
                g.drawString(font, font.plainSubstrByWidth(name, w - 26 - font.width(tier)) + tier, x + 22, ry + 2, row.color(), false);
            }
        }
        if (list.size() > visible) {
            String more = (from + visible < list.size()) ? Tr.t("lobby.more") : "▲";
            g.drawString(font, more, x + w - font.width(more) - 3, listY + listH - 9, TEXT_DIM, false);
        }
    }

    @Nullable
    private String lobbyHint(@Nullable LobbyStatePacket lobby, @Nullable MenuDataPacket menu) {
        if (lobby == null || menu == null) return Tr.t("lobby.loading");
        if (lobby.draftPhase() == LobbyManager.DRAFT_CLASS)
            return lobby.countdownSeconds() >= 0 ? "全員已準備：" + lobby.countdownSeconds() + " 秒後開始（按 M 可繼續選槍）" : "全員已準備：正在選擇配槍中…";
        if (lobby.draftPhase() == LobbyManager.DRAFT_SPECIAL) return "全員已選完職業：正在選擇佔點特殊道具中…";
        if (lobby.countdownSeconds() >= 0) return Tr.t("lobby.countdown", lobby.countdownSeconds());
        if (!lobby.inLobby()) return Tr.t("lobby.in_game", menu.status());
        long total = lobby.players().stream().filter(e -> !e.spectator()).count();
        long ready = lobby.players().stream().filter(e -> !e.spectator() && e.ready()).count();
        String base = Tr.t("lobby.ready_count", ready, total);
        if (menu.isOp()) {
            return base + (selected != null ? Tr.t("lobby.hint_admin_selected") : Tr.t("lobby.hint_admin"));
        }
        LobbyManager.TeamMode mode = LobbyManager.TeamMode.values()[lobby.teamModeOrdinal()];
        return base + (mode == LobbyManager.TeamMode.FREE ? Tr.t("lobby.hint_free") : Tr.t("lobby.hint_assign"));
    }

    @Override
    public void tick() {
        // 正在數字輸入框打字時先不重建，避免中斷輸入
        if (isTypingNumber()) return;
        // 伺服器資料到了（或更新了）就重建按鈕，讓設定與按鈕狀態正確
        boolean confirming = System.currentTimeMillis() < endConfirmUntil;
        if (ClientMenuData.version() != seenMenu || ClientLobbyData.version() != seenLobby || confirming != wasConfirming
                || com.provinggrounds.client.ClientDomGear.version() != seenGear) {
            wasConfirming = confirming; // 確認時間過了，按鈕文字要變回「結束遊戲」
            rebuildWidgets();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && Dropdown.isOpen()) { Dropdown.close(); return true; }
        if (isTypingNumber()) {
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                commitNumericInputs();
                setFocused(null);
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                setFocused(null);
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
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
