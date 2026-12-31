package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.CirclePreset;

import com.provinggrounds.modes.br.ai.AiDifficultyResolver;
import com.provinggrounds.modes.br.ai.AiRoster;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.GameType;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: LobbyManager.java
 * 目的: 大廳流程（伺服器端，單例）。
 *   管理員（OP 等級 2）：選地圖、縮圈方案、一般／競技、分隊方式（玩家自選／管理員分配）、隊伍數量、
 *                       幫玩家換隊、自動分隊、全部移出隊伍、指定誰去觀戰、開始、強制開始（全體提示＋倒數）、
 *                       取消倒數、強制結束進行中的遊戲。
 *   玩家：自選隊伍（自選模式時）、準備／取消準備。
 *   觀戰者：打開選單按「加入遊戲」→ 大廳中立刻變冒險模式回大廳；遊戲中則等這局結束才回來。
 * 觀戰與「本局結束後加入」用玩家存檔標籤記錄（伺服器重開也保留）。
 * 任何變動都會在下一 tick 把 {@link LobbyStatePacket} 廣播給所有人，選單即時更新。
 * 執行者：伺服器（WorldEvents 每 tick 呼叫 tick()；客戶端操作經 LobbyActionPacket 呼叫 handle()）。
 */
public final class LobbyManager {

    /** 分隊方式。 */
    public enum TeamMode {
        FREE("玩家自選"), ASSIGN("管理員分配");
        public final String displayName;
        TeamMode(String displayName) { this.displayName = displayName; }
    }

    /** 客戶端可以要求的操作（arg、target 依操作而定）。 */
    public enum Action {
        SET_MAP, SET_PRESET, SET_VARIANT, SET_TEAM_MODE, SET_TEAM_COUNT, // 管理員：設定
        JOIN_TEAM,          // 自己換隊（arg = 隊伍編號，0 = 孤狼）
        SET_PLAYER_TEAM,    // 管理員：幫 target 換隊（arg = 隊伍編號）
        AUTO_BALANCE,       // 管理員：隨機平均分隊
        TOGGLE_READY,       // 準備／取消準備
        SET_SPECTATOR,      // 管理員：target 觀戰（arg 1）或取消觀戰（arg 0）
        JOIN_GAME,          // 觀戰者自己按「加入遊戲」
        START, FORCE_START, CANCEL_COUNTDOWN, // 管理員：開始
        END_GAME,           // 管理員：強制結束進行中的遊戲、全員回大廳
        CLEAR_TEAMS,        // 管理員：所有人移出隊伍（變成未分隊）
        SET_SPECIAL,        // 管理員：特殊物品模式開（arg 1）／關（arg 0）
        SET_TIME_OF_DAY,    // 管理員：大逃殺開局天色（arg 0 白天、1 晚霞、2 晚上；競技模式隨機不能選）
        SET_BLOCK_DAMAGE,   // 管理員：大逃殺炸毀方塊（arg 0 關、1 全部、2 只有槍械、3 只有投擲物）
        SET_CIRCLE_STAGES, SET_CIRCLE_INTERVAL, SET_CIRCLE_SPEED, SET_CIRCLE_WAIT, SET_CIRCLE_FINAL, // 管理員：自訂縮圈（計畫書 6 D2；速度 arg = 倍率 × 10）
        SET_MY_CLASS,       // 自己：開始前先選職業（arg = ArenaClass 的順序；團隊死鬥、佔點用）
        SET_WEAPON_MODE,    // 管理員：槍械模式（arg = WeaponMode 的順序）
        GOTO_VENUE,         // 自己：傳送到場地（arg = 場地選單的順序）
        SET_GAME_MODE,      // 管理員：選模式（arg = GameManager.GameMode 的順序）
        SET_TDM_KILLS, SET_TDM_MINUTES, SET_DOM_SCORE, SET_GK_MULTIPLIER, // 管理員：對戰設定（arg = 新的值）
        SET_CIRCLE_HOLD,    // 管理員：自訂縮圈的決賽圈停留秒數（計畫書 7 B）
        SET_ARENA_DOWNED,   // 管理員：團隊模式倒地開（arg 1）／關（arg 0）（計畫書 7 E）
        SET_FRIENDLY_FIRE,  // 管理員：所有模式的友軍誤傷開（arg 1）／關（arg 0）（只限槍械子彈；投擲物與爆炸物強制有友傷）
        CONFIRM_CLASS,      // 計畫書 10：強制選角階段確認職業（arg = ArenaClass 順序）
        CONFIRM_SPECIAL,    // 計畫書 10：佔點強制選特殊道具階段確認道具（arg = SpecialType 順序）
        SET_ARENA_MAP,      // 管理員：團隊模式場地（arg = arenaMapChoices 索引）
        SET_RANK_QUEUE,     // 管理員：競技大逃殺排位類型（arg = RankSystem.Queue 順序：0 單排、1 雙排、2 三排、3 四排）
        SET_AI_ENABLED,     // 管理員：AI 敵人開（arg 1）／關（arg 0）
        SET_AI_SQUAD,       // 管理員：一般模式 AI 每隊人數（arg = 1～4）
        ADD_AI,             // 管理員：一般模式加入 AI（arg = 人數）
        ADD_AI_TEAMS,       // 管理員：競技模式加入滿編 AI 隊（arg = 隊數）
        REMOVE_AI,          // 管理員：移除 target 這位 AI（競技模式整隊移除）
        CLEAR_AI,           // 管理員：移除全部 AI
        AI_NEW_TEAM,        // 管理員：建立新的 AI 隊（arg = 人數）
        AI_TEAM_ADD,        // 管理員：往 AI 隊加一位（arg = 隊伍編號）
        AI_TEAM_REMOVE,     // 管理員：解散 AI 隊（arg = 隊伍編號）
        SET_AI_TEAM,        // 管理員：移動 target AI（arg = AI 隊編號、0 孤狼、-1 新隊）
        SET_AI_TIER,        // 管理員：全場 AI 強度（arg：0 每個 AI 單獨設定、1 弱、2 中、3 強、4 惡夢）
        SET_AI_TIER_ONE,    // 管理員：單一 AI 強度（target = AI；arg -1 跟隨全場，其餘同上）
        SET_MINIDM_ARMOR,   // 管理員：迷你死鬥全員護甲等級（arg 0 無甲、1 白、2 藍、3 紫、4 紅）
        SET_TDM_ARMOR,      // 管理員：團隊死鬥全員護甲等級（arg 同上）
        SET_MINIDM_SPECIAL, // 管理員：迷你死鬥特殊道具掉落開（arg 1）／關（arg 0）；與 /pg minidm_special 同一個設定
        SET_MINIDM_AI       // 管理員：迷你死鬥 AI 人數（arg = 想要的總人數，0 全部移除）
    }

    /** 團隊模式可選場地（id, 名稱），第一個固定是設定檔的經典場地，其餘依 id 排序；客戶端以相同順序顯示。 */
    public static List<String[]> arenaMapChoices(MinecraftServer server) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[] { com.provinggrounds.modes.arena.ArenaMapRegistry.DEFAULT_ID, "經典場地（設定檔）" });
        com.provinggrounds.modes.arena.ArenaMapRegistry.get(server).customMaps().stream()
            .sorted(java.util.Comparator.comparing(com.provinggrounds.modes.arena.ArenaMapRegistry.ArenaMapDef::id))
            .forEach(d -> out.add(new String[] { d.id().toLowerCase(java.util.Locale.ROOT), d.name() }));
        return out;
    }

    /** 大廳強制選擇階段：0 = 一般大廳、1 = 強制選職業、2 = 佔點強制選特殊道具。 */
    public static final int DRAFT_NONE = 0, DRAFT_CLASS = 1, DRAFT_SPECIAL = 2;

    public static final String SPECTATOR_TAG = "pg_spectator";
    public static final String JOIN_AFTER_TAG = "pg_join_after";
    public static final int MAX_TEAMS = 64;

    private static final LobbyManager INSTANCE = new LobbyManager();
    public static LobbyManager get() { return INSTANCE; }

    private int mapId = -1; // -1 = 還沒選（用第一張地圖）
    private CirclePreset preset = CirclePreset.STANDARD;
    private BattleRoyaleMode.Variant variant = BattleRoyaleMode.Variant.NORMAL;
    private com.provinggrounds.modes.br.RankSystem.Queue rankQueue = com.provinggrounds.modes.br.RankSystem.Queue.SOLO;
    private TeamMode teamMode = TeamMode.FREE;
    private int teamCount = 4;
    private boolean aiEnabled = false;
    private int aiSquadSize = 4;

    /** AI 敵人總開關。 */
    public boolean aiEnabled() { return aiEnabled; }
    private WeaponMode weaponMode = WeaponMode.ALL;
    private GameManager.GameMode gameMode = GameManager.GameMode.BATTLE_ROYALE;
    private int tdmKills = -1, tdmMinutes = -1, domScore = -1, gkMultiplier = -1; // -1 = 用伺服器設定的預設值

    /** 目前大廳是否處於競技模式（大逃殺、團隊死鬥、佔點；槍王之王沒有競技）。 */
    public boolean isCompetitiveLobby() {
        return variant == BattleRoyaleMode.Variant.COMPETITIVE && (gameMode == GameManager.GameMode.BATTLE_ROYALE || twoTeams());
    }

    /** 目前大廳是否處於競技大逃殺（排位類型、固定縮圈、隨機地圖與時間等只屬於大逃殺的規則）。 */
    public boolean isCompetitiveBrLobby() {
        return gameMode == GameManager.GameMode.BATTLE_ROYALE && variant == BattleRoyaleMode.Variant.COMPETITIVE;
    }

    /** 這個團隊模式現在是不是競技（團隊死鬥、佔點）。 */
    public boolean arenaCompetitive(GameManager.GameMode mode) {
        return variant == BattleRoyaleMode.Variant.COMPETITIVE && (mode == GameManager.GameMode.TDM || mode == GameManager.GameMode.DOM);
    }

    /** 目前競技排位類型（單／雙／三／四排）。 */
    public com.provinggrounds.modes.br.RankSystem.Queue rankQueue() { return rankQueue; }

    /** 大廳選的模式。 */
    public GameManager.GameMode gameMode() { return gameMode; }

    /** 團隊死鬥／佔點／槍王之王的設定（沒調過就用伺服器設定的預設值）。 */
    /** 團隊模式倒地開關（計畫書 7 E；null = 用設定檔的預設值）。 */
    @Nullable private Boolean arenaDowned;
    /** 所有模式的友軍誤傷開關（計畫書 9；null = 用設定檔的預設值）。只影響槍械子彈，投擲物與爆炸物永遠有友傷。 */
    @Nullable private Boolean friendlyFire;

    public boolean friendlyFire() {
        if (BattleRoyaleMode.get().isCompetitiveActive() || (GameManager.get().isInLobby() && isCompetitiveBrLobby())) {
            return true; // 大逃殺競技固定開啟友軍誤傷（團隊死鬥、佔點競技照大廳設定）
        }
        if (friendlyFire != null) return friendlyFire;
        try { return PGConfig.SERVER.friendlyFireDefault.get(); } catch (IllegalStateException e) { return false; }
    }

    public com.provinggrounds.modes.arena.ArenaManager.Settings arenaSettings() {
        var c = PGConfig.SERVER.arena;
        return new com.provinggrounds.modes.arena.ArenaManager.Settings(
            tdmKills > 0 ? tdmKills : c.tdmKills.get(), tdmMinutes > 0 ? tdmMinutes : c.tdmMinutes.get(),
            domScore > 0 ? domScore : c.domScore.get(), gkMultiplier > 0 ? gkMultiplier : c.gkMultiplier.get(),
            (arenaDowned != null ? arenaDowned : c.downedDefault.get()) || isCompetitiveLobby(), c.tdmArmor.get()); // 競技固定開倒地
    }

    /** 槍械模式（這一場只出某一類的槍）。 */
    public WeaponMode weaponMode() { return weaponMode; }

    /** 自訂縮圈：把值夾在設定允許的範圍內再存檔。 */
    private static void setCustom(net.minecraftforge.common.ForgeConfigSpec.IntValue v, int value, int min, int max) {
        v.set(Math.max(min, Math.min(max, value)));
        v.save();
    }

    /**
     * 自訂縮圈目前的值：階段數、間隔、速度 × 10、開場等待、最後一圈 %、決賽圈停留秒數（計畫書 7 B）、
     * 以及「目前選的方案」在目前地圖上的預估總秒數（計畫書 7 A6：由伺服器用最新設定算，客戶端的設定副本只在登入時同步，會過期）。
     */
    private static int[] customCircle(CirclePreset preset, double mapRadius) {
        try {
            PGConfig c = PGConfig.SERVER;
            return new int[] { c.brCustomStages.get(), c.brCustomInterval.get(), (int) Math.round(c.brCustomSpeed.get() * 10),
                c.brCustomFirstWait.get(), c.brCustomFinal.get(), CirclePreset.CUSTOM.finalHoldSeconds(),
                (int) Math.round(preset.estimateSeconds(mapRadius)) };
        } catch (IllegalStateException e) {
            return new int[] { 4, 90, 6, 60, 0, 45, 0 };
        }
    }

    /** 地圖半徑（預估縮圈時間用；沒有地圖時 400）。 */
    private static double mapRadius(net.minecraft.server.MinecraftServer server, int map) {
        MapRegistry.BRMap m = MapRegistry.get(server).getMap(map);
        return m == null ? 400 : m.radius;
    }

    /** 玩家在大廳預選的職業（沒選過 = 自由人）。 */
    private final java.util.Map<UUID, com.provinggrounds.modes.arena.ArenaClass> classChoice = new java.util.HashMap<>();

    public com.provinggrounds.modes.arena.ArenaClass chosenClass(UUID id) {
        return classChoice.getOrDefault(id, com.provinggrounds.modes.arena.ArenaClass.FREELANCER);
    }

    public void rememberClass(UUID id, com.provinggrounds.modes.arena.ArenaClass cls) {
        classChoice.put(id, cls);
    }

    /** 團隊死鬥、佔點：固定紅藍兩隊，沒有孤狼（計畫書 6 A1）。 */
    public boolean twoTeams() {
        return gameMode == GameManager.GameMode.TDM || gameMode == GameManager.GameMode.DOM;
    }
    private final Set<UUID> ready = new HashSet<>();
    private int draftPhase = DRAFT_NONE;
    private final Set<UUID> draftDone = new HashSet<>();
    private int countdownTicks = -1; // 強制開始倒數，-1 = 沒在倒數
    private boolean forcedCountdown; // 這次開始流程是否由管理員「強制所有人準備」觸發（倒數副標題用）
    private boolean dirty = true;

    private LobbyManager() {}

    // ── 查詢 ────────────────────────────────────────────────────────────────

    public static boolean isSpectator(ServerPlayer p) {
        return p.getPersistentData().getBoolean(SPECTATOR_TAG);
    }

    public static boolean isJoinPending(ServerPlayer p) {
        return p.getPersistentData().getBoolean(JOIN_AFTER_TAG);
    }

    /** 這局要參賽的人：在線、不是觀戰者。 */
    public static List<ServerPlayer> participants(MinecraftServer server) {
        List<ServerPlayer> list = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!isSpectator(p) && !com.provinggrounds.modes.br.ai.AiVenue.isMember(p.getUUID())) list.add(p); // 迷你死鬥 AI 不是參賽者
        }
        return list;
    }

    /** 有變動：下一 tick 廣播給所有人。 */
    public void broadcast() { dirty = true; }

    // ── 每 tick ─────────────────────────────────────────────────────────────

    private boolean wasAllReady;

    /** 所有參賽者都按了準備（至少 1 人）。 */
    private boolean allReady(MinecraftServer server) {
        List<ServerPlayer> ps = participants(server);
        if (ps.isEmpty()) return false;
        for (ServerPlayer p : ps) if (!ready.contains(p.getUUID())) return false;
        return true;
    }

    /** 所有參賽者都完成了目前的強制選擇階段（選職業／選特殊道具）。 */
    private boolean allDraftDone(MinecraftServer server) {
        List<ServerPlayer> ps = participants(server);
        if (ps.isEmpty()) return false;
        for (ServerPlayer p : ps) if (!draftDone.contains(p.getUUID())) return false;
        return true;
    }

    /** 推進強制選角／選道具階段：全部選完後進下一階段或進入 10 秒大廳倒數。 */
    private void checkDraftAdvance(MinecraftServer server) {
        if (draftPhase == DRAFT_CLASS) return; // 配槍階段不再等全員確認：倒數與選槍同時進行，開局時用各人存好的配法
        if (draftPhase == DRAFT_NONE || !allDraftDone(server)) return;
        draftPhase = DRAFT_NONE;
        draftDone.clear();
        countdownTicks = ALL_READY_SECONDS * 20;
        broadcastChat(server, Component.literal("[PG] 全員已確認完成，" + ALL_READY_SECONDS + " 秒後開始遊戲！").withStyle(ChatFormatting.GREEN));
        dirty = true;
    }

    /** 管理員強制開始的「純 AI 對局」倒數：沒有真人參賽，不能因為「沒有人準備」被取消。 */
    private boolean aiOnlyCountdown(MinecraftServer server) {
        return forcedCountdown && countdownTicks >= 0 && participants(server).isEmpty();
    }

    /** 全員準備後倒數幾秒開始（所有模式；計畫書 6 A20）。 */
    public static final int ALL_READY_SECONDS = 10;

    public void tick(MinecraftServer server) {
        // 大廳裡所有參賽者都準備好：
        //   - 大逃殺：直接開局進入 10 秒登機倒數
        //   - 團隊死鬥／佔點（計畫書 10）：先強制進入「選職業」畫面，全員選完後（佔點且開特殊道具再選特殊道具），才進入大廳倒數 10 秒
        //   - 槍王之王：直接進入大廳倒數 10 秒
        if (GameManager.get().isInLobby()) {
            boolean all = allReady(server);
            if (all && !wasAllReady && countdownTicks < 0 && draftPhase == DRAFT_NONE) {
                if (gameMode == GameManager.GameMode.BATTLE_ROYALE) {
                    broadcastChat(server, Component.literal("[PG] 全員已準備，" + ALL_READY_SECONDS + " 秒後登機！").withStyle(ChatFormatting.GREEN));
                    String error = doStart(server);
                    if (error != null) broadcastChat(server, Component.literal("[PG] 無法開始：" + error).withStyle(ChatFormatting.RED));
                } else if (gameMode == GameManager.GameMode.TDM || gameMode == GameManager.GameMode.DOM) {
                    String balance = isCompetitiveLobby() ? arenaBalanceError(server) : null;
                    if (balance != null) { // 競技：兩隊人數不同不能開始；大家要重新按準備
                        broadcastChat(server, Component.literal("[PG] 無法開始：" + balance).withStyle(ChatFormatting.RED));
                        ready.clear();
                    } else {
                        // 一邊選槍一邊倒數：配槍畫面跳出的同時倒數就開始，不等全員確認；開局用各人當下存好的配法
                        draftPhase = DRAFT_CLASS;
                        draftDone.clear();
                        countdownTicks = ALL_READY_SECONDS * 20;
                        broadcastChat(server, Component.literal("[PG] 全員已準備，" + ALL_READY_SECONDS + " 秒後開始遊戲！倒數期間可以繼續選槍。").withStyle(ChatFormatting.AQUA));
                    }
                } else {
                    countdownTicks = ALL_READY_SECONDS * 20;
                    broadcastChat(server, Component.literal("[PG] 全員已準備，" + ALL_READY_SECONDS + " 秒後開始遊戲！").withStyle(ChatFormatting.GREEN));
                }
                dirty = true;
            } else if (!all && (countdownTicks >= 0 || draftPhase != DRAFT_NONE) && !aiOnlyCountdown(server)) {
                countdownTicks = -1;
                forcedCountdown = false;
                draftPhase = DRAFT_NONE;
                draftDone.clear();
                broadcastChat(server, Component.literal("[PG] 有人取消準備，開始流程已停止。").withStyle(ChatFormatting.YELLOW));
                clearTitles(server);
                dirty = true;
            } else if (draftPhase != DRAFT_NONE) {
                checkDraftAdvance(server);
            }
            wasAllReady = all;
        } else {
            wasAllReady = false;
            draftPhase = DRAFT_NONE;
            draftDone.clear();
        }
        if (countdownTicks >= 0) {

            if (!GameManager.get().isInLobby()) {
                countdownTicks = -1;
                dirty = true;
            } else {
                if (countdownTicks % 20 == 0 && countdownTicks > 0) announceCountdown(server, countdownTicks / 20);
                if (countdownTicks == 0) {
                    countdownTicks = -1;
                    String error = doStart(server);
                    if (error != null) broadcastChat(server, Component.literal("[PG] 無法開始：" + error).withStyle(ChatFormatting.RED));
                }
                if (countdownTicks > 0) countdownTicks--;
                if (countdownTicks % 20 == 0) dirty = true; // 每秒更新選單上的倒數
            }
        }
        if (dirty) {
            dirty = false;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) PGNetwork.sendTo(p, buildPacket(server));
        }
    }

    private static void clearTitles(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.empty()));
        }
    }

    // ── 玩家進出、回大廳 ────────────────────────────────────────────────────

    public void onLogin(ServerPlayer p) {
        if (GameManager.get().isInLobby()) {
            if (isJoinPending(p) || isSpectator(p)) leaveSpectate(p); // 觀戰只在對局進行中；大廳時一律正常模式
            sendLobbyMapImage(p);
        }
        dirty = true;
    }

    public void onLogout(ServerPlayer p) {
        ready.remove(p.getUUID());
        draftDone.remove(p.getUUID());
        dirty = true;
    }

    /** 一局結束回到大廳（GameManager.reset 呼叫）：處理「本局結束後加入」的觀戰者。 */
    public void onReturnToLobby(@Nullable MinecraftServer server) {
        ready.clear();
        draftPhase = DRAFT_NONE;
        draftDone.clear();
        countdownTicks = -1;
        dirty = true;
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isJoinPending(p) || isSpectator(p)) leaveSpectate(p); // 一局結束：觀戰者也傳回大廳、恢復正常模式
        }
        broadcastLobbyMapImage(server);
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    private static boolean minidmSpecialOn() {
        try { return PGConfig.SERVER.venueSpecialDrops.get(); } catch (IllegalStateException e) { return false; }
    }

    public void handle(ServerPlayer sender, Action action, int arg, @Nullable UUID targetId) {
        MinecraftServer server = sender.server;
        boolean op = sender.hasPermissions(2);
        boolean lobby = GameManager.get().isInLobby();
        ServerPlayer target = targetId != null ? server.getPlayerList().getPlayer(targetId) : null;

        if (action == Action.SET_MINIDM_SPECIAL) { // 只有管理員；任何時候都能切（不看大廳狀態）
            if (!op) { deny(sender, "只有管理員能切換迷你死鬥特殊道具。"); return; }
            PGConfig.SERVER.venueSpecialDrops.set(arg != 0);
            PGConfig.SERVER.venueSpecialDrops.save();
            broadcast();
            return;
        }
        if (action == Action.SET_MINIDM_ARMOR) { // 同上：任何時候都能改，場內的人要死亡重生或重新進場才換成新等級
            if (!op) { deny(sender, "只有管理員能設定迷你死鬥護甲。"); return; }
            if (arg < 0 || arg > 4) return;
            PGConfig.SERVER.venueArmor.set(arg);
            PGConfig.SERVER.venueArmor.save();
            broadcast();
            return;
        }
        if (action == Action.SET_MINIDM_AI) { // 同上：管理員任何時候都能調（新增只限沒有對局時，由 AiVenue 檢查）
            if (!op) { deny(sender, "只有管理員能設定迷你死鬥 AI。"); return; }
            String err = com.provinggrounds.modes.br.ai.AiVenue.setCount(server, arg);
            if (err != null) deny(sender, err);
            broadcast();
            return;
        }
        if (action == Action.GOTO_VENUE) { // 場地選擇：對局中沒參賽的人也可以用
            com.provinggrounds.venue.VenueManager.goTo(sender, arg);
            return;
        }
        if (action == Action.JOIN_GAME) {
            joinGame(sender, lobby);
            return;
        }
        if (action == Action.END_GAME) {
            if (!op) { deny(sender, "只有管理員可以這麼做。"); return; }
            endGame(sender);
            return;
        }
        // 登機倒數期間按「取消準備」：退出這一局（人數不足時整局取消，回到大廳）
        if (action == Action.TOGGLE_READY && !lobby && BattleRoyaleMode.get().getPhase() == BattleRoyaleMode.Phase.PREPARING) {
            BattleRoyaleMode.get().withdraw(sender);
            dirty = true;
            return;
        }
        if (!lobby) {
            deny(sender, "遊戲進行中，大廳設定暫時不能改。");
            return;
        }

        switch (action) {
            case JOIN_TEAM -> {
                if (isSpectator(sender)) { deny(sender, "觀戰中不能選隊，請先按「加入遊戲」。"); return; }
                if (teamMode == TeamMode.ASSIGN && !op) { deny(sender, "目前由管理員分隊。"); return; }
                if (isCompetitiveBrLobby() && rankQueue == com.provinggrounds.modes.br.RankSystem.Queue.SOLO) {
                    deny(sender, "競技單排模式不可組隊。");
                    return;
                }
                if (isCompetitiveBrLobby() && arg == 0) {
                    deny(sender, "競技" + rankQueue.displayName + "模式不可當孤狼，請加入隊伍（每隊需滿 " + rankQueue.teamSize + " 人）。");
                    return;
                }
                if (!SquadValidator.allowed(arg, false)) { deny(sender, "真人不能加入 AI 隊伍。"); return; }
                if (arg == teamCount + 1 && canCreateTeam()) teamCount = arg; // 建立新隊伍
                if (arg < 0 || arg > teamCount) return;
                if (arg == 0 && twoTeams()) { deny(sender, "團隊死鬥、佔點沒有孤狼，請選紅隊或藍隊。"); return; }
                TeamManager.get().assignTeam(sender, TeamManager.Team.of(arg));
            }
            case TOGGLE_READY -> {
                if (isSpectator(sender)) return;
                if (!ready.remove(sender.getUUID())) ready.add(sender.getUUID());
            }
            case SET_MY_CLASS -> {
                com.provinggrounds.modes.arena.ArenaClass[] all = com.provinggrounds.modes.arena.ArenaClass.values();
                if (arg < 0 || arg >= all.length) return;
                classChoice.put(sender.getUUID(), all[arg]);
            }
            case CONFIRM_CLASS -> {
                if (isSpectator(sender)) return;
                com.provinggrounds.modes.arena.ArenaClass[] all = com.provinggrounds.modes.arena.ArenaClass.values();
                if (arg < 0 || arg >= all.length) return;
                classChoice.put(sender.getUUID(), all[arg]);
                if (draftPhase == DRAFT_CLASS) {
                    draftDone.add(sender.getUUID());
                    checkDraftAdvance(server);
                }
            }
            case CONFIRM_SPECIAL -> {
                if (isSpectator(sender)) return;
                com.provinggrounds.special.DomGear.setChoice(sender, arg);
                if (draftPhase == DRAFT_SPECIAL) {
                    draftDone.add(sender.getUUID());
                    checkDraftAdvance(server);
                }
            }
            default -> {
                if (!op) { deny(sender, "只有管理員可以這麼做。"); return; }
                if (!handleAdmin(sender, server, action, arg, target, targetId)) return;
            }
        }
        dirty = true;
    }

    /** 管理員操作。回傳 false 表示沒有變動（已提示原因）。 */
    private boolean handleAdmin(ServerPlayer sender, MinecraftServer server, Action action, int arg, @Nullable ServerPlayer target,
                                @Nullable UUID targetId) {
        switch (action) {
            case SET_MAP -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技大逃殺的地圖每場隨機，不能自選。"); return false; }
                if (MapRegistry.get(server).getMap(arg) == null) return false;
                mapId = arg;
                broadcastLobbyMapImage(server);
            }
            case SET_PRESET -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式固定為慢速縮圈。"); return false; }
                CirclePreset[] all = CirclePreset.values();
                if (arg < 0 || arg >= all.length) return false;
                preset = all[arg];
            }
            case SET_VARIANT -> {
                BattleRoyaleMode.Variant[] all = BattleRoyaleMode.Variant.values();
                if (arg < 0 || arg >= all.length) return false;
                if (variant != all[arg]) clearAiForRuleChange(server);
                variant = all[arg];
                if (isCompetitiveBrLobby()) {
                    applyBrCompetitiveDefaults(server);
                } else if (isCompetitiveLobby()) {
                    broadcastChat(server, Component.literal("[PG] 已切換為競技模式（兩隊人數必須相同、關閉特殊道具、開啟倒地、等待重生只能看隊友、AI 惡夢、結算更新排位）。")
                        .withStyle(ChatFormatting.GOLD));
                }
                broadcastLobbyMapImage(server); // 競技大逃殺地圖隨機：預覽圖清掉／換回
            }
            case SET_AI_ENABLED -> {
                aiEnabled = arg != 0;
                if (!aiEnabled) AiRoster.clear();
                broadcastChat(server, Component.literal(aiEnabled ? "[PG] 管理員開啟了 AI 敵人。" : "[PG] 管理員關閉了 AI 敵人（名單已清空）。")
                    .withStyle(ChatFormatting.AQUA));
            }
            case SET_AI_SQUAD -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式的 AI 隊伍人數跟著排位類型。"); return false; }
                aiSquadSize = Math.max(1, Math.min(AiRoster.maxAi(), arg));
                AiRoster.regroup(aiSquadSize);
            }
            case ADD_AI -> {
                if (!aiEnabled) { deny(sender, "請先開啟「AI 敵人」。"); return false; }
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式請用「確認加入 AI 隊伍」。"); return false; }
                if (AiRoster.addCasual(Math.max(1, Math.min(AiRoster.maxAi(), arg)), gameMode == GameManager.GameMode.BATTLE_ROYALE ? aiSquadSize : 1) == 0) { // 團隊模式 AI 不分小隊，開局時跟真人一起平均分紅藍
                    deny(sender, "AI 最多 " + AiRoster.maxAi() + " 位。");
                    return false;
                }
            }
            case ADD_AI_TEAMS -> {
                if (!aiEnabled) { deny(sender, "請先開啟「AI 敵人」。"); return false; }
                if (!isCompetitiveBrLobby()) { deny(sender, "只有競技大逃殺用隊伍數加入 AI。"); return false; }
                int want = Math.max(1, Math.min(AiRoster.maxAi(), arg));
                int added = AiRoster.addCompetitiveTeams(want, rankQueue.teamSize);
                if (added == 0) { deny(sender, "AI 最多 " + AiRoster.maxAi() + " 位，放不下一整隊了。"); return false; }
                broadcastChat(server, Component.literal("[PG] 已加入 " + added + " 隊 AI（每隊 " + rankQueue.teamSize + " 人）。")
                    .withStyle(ChatFormatting.AQUA));
            }
            case REMOVE_AI -> {
                if (targetId == null || !AiRoster.remove(targetId, isCompetitiveBrLobby())) return false;
            }
            case CLEAR_AI -> AiRoster.clear();
            case SET_AI_TIER -> {
                if (isCompetitiveLobby()) { deny(sender, "競技模式的 AI 固定為惡夢難度。"); return false; }
                // arg：0＝每個 AI 單獨設定（預設），1～4＝全場統一 弱／中／強／惡夢
                AiDifficultyResolver.Tier tier = arg <= 0 ? AiDifficultyResolver.global() : AiDifficultyResolver.Tier.byOrdinal(arg - 1);
                AiDifficultyResolver.setGlobal(tier);
                AiDifficultyResolver.setPerAi(arg <= 0);
                com.provinggrounds.data.AiTierStore.save(server, arg <= 0, tier); // 重啟後保留
            }
            case SET_AI_TIER_ONE -> {
                if (isCompetitiveLobby()) { deny(sender, "競技模式的 AI 固定為惡夢難度。"); return false; }
                if (targetId == null || AiRoster.entries().stream().noneMatch(e -> e.id().equals(targetId))) return false;
                AiDifficultyResolver.setOverride(targetId, arg < 0 ? null : AiDifficultyResolver.Tier.byOrdinal(arg));
            }
            case AI_NEW_TEAM, AI_TEAM_ADD, AI_TEAM_REMOVE, SET_AI_TEAM -> {
                if (!aiEnabled) { deny(sender, "請先開啟「AI 敵人」。"); return false; }
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式的 AI 隊伍固定滿編，請用「確認加入 AI 隊伍」。"); return false; }
                if (twoTeams()) { // 團隊死鬥、佔點：AI 沒有小隊，只能指定陣營（0 自動平均、1 紅、2 藍）
                    if (action != Action.SET_AI_TEAM || targetId == null || !AiRoster.setArenaTeam(targetId, arg)) {
                        deny(sender, "團隊模式的 AI 只能指定紅隊、藍隊或自動分配。");
                        return false;
                    }
                    return true;
                }
                if (action == Action.SET_AI_TEAM && arg > 0 && !SquadValidator.allowed(arg, true)) {
                    deny(sender, "AI 不能放進玩家隊伍。");
                    return false;
                }
                boolean changed = switch (action) {
                    case AI_NEW_TEAM -> AiRoster.newSquad(Math.max(1, arg)) > 0;
                    case AI_TEAM_ADD -> AiRoster.addToTeam(arg);
                    case AI_TEAM_REMOVE -> AiRoster.removeTeam(arg);
                    default -> targetId != null && AiRoster.move(targetId, arg);
                };
                if (!changed) { deny(sender, "AI 名單沒有變動（可能已達上限 " + AiRoster.maxAi() + " 位）。"); return false; }
            }
            case SET_RANK_QUEUE -> {
                if (rankQueue != com.provinggrounds.modes.br.RankSystem.Queue.byOrdinal(arg) && isCompetitiveBrLobby()) clearAiForRuleChange(server);
                rankQueue = com.provinggrounds.modes.br.RankSystem.Queue.byOrdinal(arg);
                if (isCompetitiveBrLobby()) {
                    if (rankQueue == com.provinggrounds.modes.br.RankSystem.Queue.SOLO) {
                        teamCount = 0;
                        TeamManager.get().clearAssignments();
                    } else if (teamCount < 2) {
                        teamCount = 4;
                    }
                    broadcastChat(server, Component.literal("[PG] 競技排位模式切換為「" + rankQueue.displayName + "」（每隊需滿 " + rankQueue.teamSize + " 人）。")
                        .withStyle(ChatFormatting.AQUA));
                }
            }
            case SET_SPECIAL -> {
                if (isCompetitiveLobby()) { deny(sender, "競技模式固定關閉特殊道具。"); return false; }
                com.provinggrounds.special.SpecialConfig.setEnabled(arg != 0);
            }
            case SET_CIRCLE_STAGES -> setCustom(PGConfig.SERVER.brCustomStages, arg, 2, 8);
            case SET_CIRCLE_INTERVAL -> setCustom(PGConfig.SERVER.brCustomInterval, arg, 15, 600);
            case SET_CIRCLE_WAIT -> setCustom(PGConfig.SERVER.brCustomFirstWait, arg, 0, 600);
            case SET_CIRCLE_FINAL -> setCustom(PGConfig.SERVER.brCustomFinal, arg, 0, 50);
            case SET_CIRCLE_HOLD -> setCustom(PGConfig.SERVER.brCustomFinalHold, arg, 0, 600);
            case SET_CIRCLE_SPEED -> {
                double v = Math.max(0.1, Math.min(2.0, arg / 10.0));
                PGConfig.SERVER.brCustomSpeed.set(v);
                PGConfig.SERVER.brCustomSpeed.save();
            }
            case SET_TIME_OF_DAY -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式的時間每場隨機，不能自選。"); return false; }
                if (arg < 0 || arg > 2) return false;
                PGConfig.SERVER.brTimeOfDay.set(arg);
                PGConfig.SERVER.brTimeOfDay.save();
            }
            case SET_BLOCK_DAMAGE -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式固定為全部爆炸破壞方塊。"); return false; }
                if (arg < 0 || arg > 3) return false;
                com.provinggrounds.config.PGConfig.SERVER.brExplosionBlockDamage.set(arg);
                com.provinggrounds.config.PGConfig.SERVER.brExplosionBlockDamage.save();
            }
            case SET_WEAPON_MODE -> weaponMode = WeaponMode.byOrdinal(arg);
            case SET_GAME_MODE -> {
                GameManager.GameMode[] modes = GameManager.GameMode.values();
                if (arg <= 0 || arg >= modes.length) return false; // 0 = NONE
                boolean wasBr = gameMode == GameManager.GameMode.BATTLE_ROYALE;
                gameMode = modes[arg];
                // AI 的 team 欄位在大逃殺是小隊編號、在團隊模式是陣營（0 自動、1 紅、2 藍），跨過這條界線要還原
                if (wasBr && gameMode != GameManager.GameMode.BATTLE_ROYALE) AiRoster.clearTeams();
                else if (!wasBr && gameMode == GameManager.GameMode.BATTLE_ROYALE) AiRoster.regroup(aiSquadSize);
                if (isCompetitiveBrLobby()) {
                    if (!wasBr) clearAiForRuleChange(server); // 競技大逃殺的 AI 必須整隊滿編，從團隊模式帶過來的名單不合規則
                    applyBrCompetitiveDefaults(server);
                }
                if (twoTeams()) {
                    teamCount = 2; // 紅藍兩隊；孤狼、第 3 隊以後的人改回未分隊
                    for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                        TeamManager.get().getTeam(p).ifPresent(t -> { if (t.id == 0 || t.id > 2) TeamManager.get().unassign(p); });
                    }
                }
                if (gameMode == GameManager.GameMode.BATTLE_ROYALE) {
                    broadcastLobbyMapImage(server);
                }
            }
            case SET_TDM_KILLS -> tdmKills = Math.max(10, Math.min(10_000, arg));
            case SET_TDM_MINUTES -> tdmMinutes = Math.max(1, Math.min(120, arg));
            case SET_DOM_SCORE -> domScore = Math.max(100, Math.min(100_000, arg));
            case SET_GK_MULTIPLIER -> gkMultiplier = Math.max(1, Math.min(20, arg));
            case SET_ARENA_DOWNED -> {
                if (isCompetitiveLobby()) { deny(sender, "競技模式固定開啟倒地。"); return false; }
                arenaDowned = arg != 0;
            }
            case SET_TDM_ARMOR -> {
                if (arg < 0 || arg > 4) return false;
                PGConfig.SERVER.arena.tdmArmor.set(arg);
                PGConfig.SERVER.arena.tdmArmor.save();
            }
            case SET_FRIENDLY_FIRE -> {
                if (isCompetitiveBrLobby()) { deny(sender, "競技模式固定開啟友軍誤傷。"); return false; }
                friendlyFire = arg != 0;
            }
            case SET_ARENA_MAP -> {
                List<String[]> choices = arenaMapChoices(server);
                if (arg < 0 || arg >= choices.size()) return false;
                if (!com.provinggrounds.modes.arena.ArenaMapRegistry.get(server).setActive(choices.get(arg)[0])) return false;
                broadcastChat(server, Component.literal("[PG] 團隊模式場地已切換為「" + choices.get(arg)[1] + "」。").withStyle(ChatFormatting.AQUA));
            }
            case SET_TEAM_MODE -> {
                TeamMode[] all = TeamMode.values();
                if (arg < 0 || arg >= all.length) return false;
                teamMode = all[arg];
            }
            case SET_TEAM_COUNT -> {
                teamCount = Math.max(0, Math.min(MAX_TEAMS, arg)); // 0 = 全員孤狼（計畫書 5 的 F）
                // 編號超過隊伍數的人改回未分隊
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    TeamManager.get().getTeam(p).ifPresent(t -> { if (t.id > teamCount) TeamManager.get().unassign(p); });
                }
            }
            case SET_PLAYER_TEAM -> {
                // arg：1.. 隊伍、0 孤狼、-1 未分隊。觀戰者被拖到隊伍裡 → 先結束觀戰再分隊
                if (!SquadValidator.allowed(arg, false)) { deny(sender, "真人不能放進 AI 隊伍。"); return false; }
                if (target != null && arg == teamCount + 1 && canCreateTeam()) teamCount = arg;
                if (target == null || arg < -1 || arg > teamCount) return false;
                if (arg == 0 && twoTeams()) return false; // 團隊死鬥、佔點沒有孤狼
                if (isSpectator(target)) leaveSpectate(target);
                if (arg == -1) TeamManager.get().unassign(target);
                else TeamManager.get().assignTeam(target, TeamManager.Team.of(arg));
            }
            case CLEAR_TEAMS -> {
                TeamManager.get().clearAssignments();
                broadcastChat(server, Component.literal("[PG] 管理員已把所有人移出隊伍。").withStyle(ChatFormatting.YELLOW));
            }
            case AUTO_BALANCE -> {
                if (teamCount == 0) TeamManager.get().clearAssignments(); // 隊伍數 0：全員孤狼
                else TeamManager.get().balance(participants(server), teamCount);
                broadcastChat(server, Component.literal(teamCount == 0 ? "[PG] 隊伍數 0：全員孤狼。" : "[PG] 管理員已自動分成 " + teamCount + " 隊。").withStyle(ChatFormatting.YELLOW));
            }
            case SET_SPECTATOR -> {
                if (target == null) return false;
                if (arg != 0) {
                    target.getPersistentData().putBoolean(SPECTATOR_TAG, true);
                    target.getPersistentData().remove(JOIN_AFTER_TAG);
                    ready.remove(target.getUUID());
                    if (!GameManager.get().isInLobby()) target.setGameMode(GameType.SPECTATOR); // 只有對局進行中才是旁觀模式
                    target.sendSystemMessage(Component.literal("[PG] 管理員把你設為觀戰。" + (GameManager.get().isInLobby()
                        ? "下一局開始時你會進入觀戰模式，這局結束後會自動回到大廳。"
                        : "打開選單（M）按「加入遊戲」可以回到大廳；這局結束後也會自動回到大廳。")).withStyle(ChatFormatting.GRAY));
                } else {
                    leaveSpectate(target);
                }
            }
            case START -> {
                // 計畫書 7 A2：移除「開始」按鈕。開始只有兩種方式：全員準備自動開始、管理員「強制所有人準備」
                deny(sender, "請讓所有人按「準備」，或按「強制所有人準備」。");
                return false;
            }
            case FORCE_START -> {
                // 計畫書 6 A20：強制開始改成「強制所有人準備」，接著走正常準備後流程（團隊模式先選角再倒數）
                if (countdownTicks >= 0 || draftPhase != DRAFT_NONE) return false;
                if (participants(server).isEmpty()) { // 沒有真人參賽：只有一般大逃殺且 AI 名單非空才能純 AI 開局
                    if (gameMode != GameManager.GameMode.BATTLE_ROYALE || isCompetitiveLobby() || !aiEnabled || AiRoster.size() == 0) {
                        deny(sender, "沒有真人參賽：只有一般大逃殺且 AI 名單不為空時才能開純 AI 對局。");
                        return false;
                    }
                    countdownTicks = ALL_READY_SECONDS * 20;
                    forcedCountdown = true;
                    broadcastChat(server, Component.literal("[PG] 管理員強制開始純 AI 對局，" + ALL_READY_SECONDS + " 秒後登機。").withStyle(ChatFormatting.GOLD));
                    dirty = true;
                    return true;
                }
                for (ServerPlayer p : participants(server)) ready.add(p.getUUID());
                forcedCountdown = true;
                broadcastChat(server, Component.literal("[PG] 管理員讓所有人進入準備狀態。").withStyle(ChatFormatting.GOLD));
            }
            case CANCEL_COUNTDOWN -> {
                if (countdownTicks < 0 && draftPhase == DRAFT_NONE) return false;
                countdownTicks = -1;
                forcedCountdown = false;
                draftPhase = DRAFT_NONE;
                draftDone.clear();
                ready.clear();
                broadcastChat(server, Component.literal("[PG] 管理員取消了開始流程。").withStyle(ChatFormatting.YELLOW));
                clearTitles(server);
            }
            default -> { return false; }
        }
        return true;
    }

    /** 目前能不能再多開一支玩家隊伍（一般大逃殺、槍王之王；團隊死鬥／佔點固定兩隊）。 */
    private boolean canCreateTeam() {
        return !isCompetitiveLobby() && !twoTeams() && teamCount < MAX_TEAMS;
    }

    /** 大逃殺切到競技：固定慢速縮圈，單排不能組隊，其餘排位至少兩隊。 */
    private void applyBrCompetitiveDefaults(MinecraftServer server) {
        preset = CirclePreset.SLOW;
        if (rankQueue == com.provinggrounds.modes.br.RankSystem.Queue.SOLO) {
            teamCount = 0;
            TeamManager.get().clearAssignments();
        } else if (teamCount < 2) {
            teamCount = 4;
        }
        broadcastChat(server, Component.literal("[PG] 已切換為競技模式（固定慢速縮圈、友軍誤傷開、全爆炸破壞、隨機地圖與時間、關閉特殊道具、AI 惡夢）。")
            .withStyle(ChatFormatting.GOLD));
    }

    /** 團隊死鬥／佔點競技的人數檢查（大廳用）：真人已選紅藍隊的各算各的，未分隊的真人與 AI 開局時補到人少的那隊。 */
    @Nullable
    private String arenaBalanceError(MinecraftServer server) {
        int red = 0, blue = 0, free = 0;
        for (ServerPlayer p : participants(server)) {
            int t = TeamManager.get().getTeam(p).map(x -> x.id).orElse(-1);
            if (t == 1) red++; else if (t == 2) blue++; else free++;
        }
        if (aiEnabled) { // AI：管理員指定了紅隊（1）、藍隊（2）的算進去，其餘（0）與真人未分隊者一起由開局平均分配
            red += AiRoster.countArenaTeam(1);
            blue += AiRoster.countArenaTeam(2);
            free += AiRoster.countArenaTeam(0);
        }
        return com.provinggrounds.core.CompetitiveRules.teamBalanceError(red, blue, free);
    }

    /** 一般／競技或排位類型改變：AI 編隊規則不同，清掉名單重新加。 */
    private void clearAiForRuleChange(MinecraftServer server) {
        if (AiRoster.size() == 0) return;
        AiRoster.clear();
        broadcastChat(server, Component.literal("[PG] 模式改變，AI 名單已清空，請重新加入。").withStyle(ChatFormatting.YELLOW));
    }

    /** 還沒準備的參賽者名字（開始的管理員自己不算）。 */
    private List<String> notReady(MinecraftServer server, ServerPlayer starter) {
        List<String> names = new ArrayList<>();
        for (ServerPlayer p : participants(server)) {
            if (p != starter && !ready.contains(p.getUUID())) names.add(p.getGameProfile().getName());
        }
        return names;
    }

    /** 真正開始遊戲。成功回傳 null。 */
    @Nullable
    private String doStart(MinecraftServer server) {
        if (gameMode != GameManager.GameMode.BATTLE_ROYALE) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (isSpectator(p)) p.setGameMode(GameType.SPECTATOR);
            }
            // 團隊死鬥、佔點：名單裡的 AI 先生成（進玩家清單），participants 才會包含它們；開局失敗就收回
            boolean competitiveArena = arenaCompetitive(gameMode);
            if (competitiveArena) { // 開局前再檢查一次人數（倒數期間有人進出）
                String balance = arenaBalanceError(server);
                if (balance != null) return balance;
            }
            boolean withAi = aiEnabled && AiRoster.size() > 0
                && (gameMode == GameManager.GameMode.TDM || gameMode == GameManager.GameMode.DOM);
            if (withAi) com.provinggrounds.modes.br.ai.AiManager.spawnArena(server, AiRoster.entries());
            String error = com.provinggrounds.modes.arena.ArenaManager.start(server, gameMode, participants(server), arenaSettings(), competitiveArena);
            if (error != null && withAi) com.provinggrounds.modes.br.ai.AiManager.despawnAll(server);
            if (error == null) {
                ready.clear();
                countdownTicks = -1;
                dirty = true;
                ProvingGroundsMod.LOGGER.info("Lobby started {}", gameMode);
            }
            return error;
        }
        MapRegistry reg = MapRegistry.get(server);
        MapRegistry.BRMap m = reg.getMap(mapId);
        if (m == null) {
            Iterator<MapRegistry.BRMap> it = reg.all().iterator();
            if (!it.hasNext()) return "還沒有登記任何地圖（/pg map set）。";
            m = it.next();
        }
        if (isCompetitiveBrLobby()) { // 競技大逃殺：地圖每場隨機
            List<MapRegistry.BRMap> all = new ArrayList<>(reg.all());
            if (!all.isEmpty()) m = all.get(server.overworld().random.nextInt(all.size()));
        }
        // 觀戰者先切成觀察者模式，BR 開局時就不會把他們算進參賽者
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isSpectator(p)) p.setGameMode(GameType.SPECTATOR);
        }
        String error = BattleRoyaleMode.get().start(server, m.id,
            variant == BattleRoyaleMode.Variant.COMPETITIVE ? CirclePreset.SLOW : preset, variant, rankQueue);
        if (error == null) {
            ready.clear();
            countdownTicks = -1;
            dirty = true;
            ProvingGroundsMod.LOGGER.info("Lobby started BR on map {}", m.id);
        }
        return error;
    }

    /** 管理員強制結束遊戲：停止 BR（清掉箱子與空投）、還原所有參賽者、回大廳。 */
    private void endGame(ServerPlayer sender) {
        if (GameManager.get().isInLobby()) { deny(sender, "目前沒有進行中的遊戲。"); return; }
        MinecraftServer server = sender.server;
        broadcastChat(server, Component.literal("[PG] 管理員 " + sender.getGameProfile().getName() + " 強制結束了遊戲，全員回到大廳。")
            .withStyle(ChatFormatting.GOLD));
        BattleRoyaleMode.get().forceStop(true);
        GameManager.get().reset();
        ProvingGroundsMod.LOGGER.info("Game force-ended from menu by {}", sender.getGameProfile().getName());
        dirty = true;
    }

    private void joinGame(ServerPlayer p, boolean lobby) {
        if (!isSpectator(p)) return;
        if (lobby) {
            leaveSpectate(p);
        } else {
            p.getPersistentData().putBoolean(JOIN_AFTER_TAG, true);
            p.sendSystemMessage(Component.literal("[PG] 這局結束後你會回到大廳（冒險模式）。").withStyle(ChatFormatting.GREEN));
        }
        dirty = true;
    }

    /** 結束觀戰：冒險模式、傳回大廳（世界出生點）。 */
    private void leaveSpectate(ServerPlayer p) {
        p.getPersistentData().remove(SPECTATOR_TAG);
        p.getPersistentData().remove(JOIN_AFTER_TAG);
        p.setGameMode(GameType.ADVENTURE);
        ServerLevel overworld = p.server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        p.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, p.getYRot(), p.getXRot());
        p.sendSystemMessage(Component.literal("[PG] 已加入大廳。").withStyle(ChatFormatting.GREEN));
        dirty = true;
    }

    // ── 提示 ────────────────────────────────────────────────────────────────

    private void announceCountdown(MinecraftServer server, int seconds) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(0, 25, 5));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(String.valueOf(seconds)).withStyle(ChatFormatting.GOLD)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(forcedCountdown ? "管理員強制開始，即將開始遊戲" : "全員已準備，即將開始遊戲").withStyle(ChatFormatting.WHITE)));
            p.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.MASTER, 1f, seconds <= 3 ? 1.6f : 1.0f);
        }
    }

    private static void deny(ServerPlayer p, String msg) {
        p.sendSystemMessage(Component.literal("[PG] " + msg).withStyle(ChatFormatting.RED));
    }

    private static void broadcastChat(MinecraftServer server, Component msg) {
        server.getPlayerList().broadcastSystemMessage(msg, false);
    }

    private static void notifyOps(MinecraftServer server, String msg) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) deny(p, msg);
        }
        ProvingGroundsMod.LOGGER.warn(msg);
    }

    // ── 大廳預覽地圖與同步封包 ──────────────────────────────────────────────

    private int resolveMapId(MinecraftServer server) {
        int map = mapId;
        if (MapRegistry.get(server).getMap(map) == null) {
            Iterator<MapRegistry.BRMap> it = MapRegistry.get(server).all().iterator();
            map = it.hasNext() ? it.next().id : -1;
        }
        return map;
    }

    /** 大廳目前為大逃殺模式時，將選定地圖的俯視圖送給指定玩家預覽（沒有圖則清空客戶端舊圖）。 */
    public void sendLobbyMapImage(ServerPlayer p) {
        if (!GameManager.get().isInLobby() || gameMode != GameManager.GameMode.BATTLE_ROYALE) return;
        if (isCompetitiveBrLobby()) { // 競技大逃殺地圖隨機：不預覽，清掉客戶端舊圖
            PGNetwork.sendTo(p, new com.provinggrounds.network.MapImagePacket(-1, 0, 0, 0, 0, 1, 0, 1, new byte[0]));
            return;
        }
        int id = resolveMapId(p.server);
        if (id < 0) return;
        com.provinggrounds.data.MapImageStore.MapImage img = com.provinggrounds.data.MapImageStore.get(p.server, id);
        if (img != null) com.provinggrounds.network.MapImagePacket.sendTo(p, img);
        else PGNetwork.sendTo(p, new com.provinggrounds.network.MapImagePacket(id, 0, 0, 0, 0, 1, 0, 1, new byte[0]));
        MapRegistry.BRMap map = MapRegistry.get(p.server).getMap(id);
        if (map != null) com.provinggrounds.network.MapLabelsPacket.sendTo(p, map);
    }

    /** 大廳切換地圖或切回大逃殺模式時，同步推播目前大逃殺俯視圖給全部玩家。 */
    public void broadcastLobbyMapImage(MinecraftServer server) {
        if (!GameManager.get().isInLobby() || gameMode != GameManager.GameMode.BATTLE_ROYALE) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            sendLobbyMapImage(p);
        }
    }

    public LobbyStatePacket buildPacket(MinecraftServer server) {
        List<LobbyStatePacket.Entry> players = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (com.provinggrounds.modes.br.ai.AiVenue.isMember(p.getUUID())) continue; // 迷你死鬥 AI 不列在大廳玩家清單
            TeamManager.Team t = TeamManager.get().getTeam(p).orElse(null);
            players.add(new LobbyStatePacket.Entry(p.getUUID(), p.getGameProfile().getName(),
                t == null ? -1 : t.id, ready.contains(p.getUUID()), isSpectator(p), isJoinPending(p), p.hasPermissions(2),
                chosenClass(p.getUUID()).ordinal(), draftDone.contains(p.getUUID())));
        }
        List<LobbyStatePacket.AiEntry> ais = new ArrayList<>();
        for (AiRoster.Entry a : AiRoster.entries()) {
            AiDifficultyResolver.Tier own = AiDifficultyResolver.override(a.id());
            ais.add(new LobbyStatePacket.AiEntry(a.id(), a.name(), a.team(), own == null ? -1 : own.ordinal()));
        }
        int map = resolveMapId(server);
        boolean comp = isCompetitiveBrLobby();
        CirclePreset shownPreset = comp ? CirclePreset.SLOW : preset;
        boolean shownSpecial = com.provinggrounds.special.SpecialConfig.enabledSafe()
            || (com.provinggrounds.modes.arena.ArenaManager.current() instanceof com.provinggrounds.modes.arena.GkMode gk && !gk.isEnding()); // 槍王之王有特殊道具階段，整場都畫特殊道具欄； // 競技對局進行中會是 false；大廳畫面的「競技鎖定」由客戶端依玩法判斷
        int shownBoom = comp ? com.provinggrounds.core.BlockProtection.BOOM_ALL : com.provinggrounds.core.BlockProtection.explosionMode();
        return new LobbyStatePacket(GameManager.get().isInLobby(), map, shownPreset.ordinal(), variant.ordinal(),
            teamMode.ordinal(), teamCount, countdownTicks < 0 ? -1 : (countdownTicks + 19) / 20, draftPhase,
            shownSpecial, friendlyFire(), shownBoom, weaponMode.ordinal(),
            gameMode.ordinal(), arenaSettings(), customCircle(shownPreset, mapRadius(server, map)),
            com.provinggrounds.modes.arena.ArenaMapRegistry.get(server).activeId(), rankQueue.ordinal(),
            aiEnabled, aiSquadSize, ais, players, isCompetitiveLobby() ? AiDifficultyResolver.Tier.NIGHTMARE.ordinal() + 1 : AiDifficultyResolver.lobbyCode(), comp ? 3 : PGConfig.SERVER.brTimeOfDay.get(), minidmSpecialOn(),
            com.provinggrounds.venue.VenueCombat.armorLevel(), com.provinggrounds.modes.br.ai.AiVenue.count());
    }
}
