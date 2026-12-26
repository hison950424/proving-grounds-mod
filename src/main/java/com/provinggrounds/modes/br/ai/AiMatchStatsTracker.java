package com.provinggrounds.modes.br.ai;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiMatchStatsTracker.java
 * 目的: AI 實戰統計（伺服器端）。只收資料，不影響任何 AI 決策。仲裁器、救援、AI 主循環與大逃殺模式單向呼叫埋點；
 *   新的一局開始時自動歸零，對局結束保留到下一局（並自動匯出 JSON）。分析儀讀這裡的資料。
 */
public final class AiMatchStatsTracker {

    /** 統計用的狀態：四個戰鬥主狀態加上非戰鬥。 */
    enum Mode {
        RETREAT_HEAL("撤退打藥"), SEEK_COVER_ENGAGE("掩體對槍"), PUSH_FLANK("進攻"), SEARCH_ALERT("警戒架角"), EXPLORE("非戰鬥探索");
        final String label;
        Mode(String label) { this.label = label; }
    }

    /** 放棄救援的原因。 */
    enum GiveUp {
        NO_SMOKE("無煙且暴露"), FORBIDDEN("救援禁區鎖定中"), CLOSE_THREAT("近距威脅優先"), VICTIM_DEAD("倒地者已死亡");
        final String label;
        GiveUp(String label) { this.label = label; }
    }

    /** 切換超過這個頻率（次／分）就警告。 */
    private static final double SWITCH_WARN = 20;
    /** 同一件放棄事件幾 tick 內只算一次。 */
    private static final int REPEAT = 100;

    private static long gameId = Long.MIN_VALUE;
    private static boolean exported;
    private static final Map<Mode, Long> TICKS = new EnumMap<>(Mode.class);
    private static final Map<Mode, Integer> DEATH_BY_MODE = new EnumMap<>(Mode.class);
    private static final Map<GiveUp, Integer> GIVE_UPS = new EnumMap<>(GiveUp.class);
    private static final Map<UUID, Mode> LAST = new HashMap<>();
    /** 倒地當下的狀態（淘汰時歸因用）。 */
    private static final Map<UUID, Mode> DOWNED_IN = new HashMap<>();
    private static final Map<UUID, Boolean> DOWNED_OPEN = new HashMap<>();
    private static final Map<String, Long> SEEN = new HashMap<>();
    private static final Map<UUID, String> LAST_GIVE_UP = new HashMap<>(), LAST_COVER = new HashMap<>();
    private static int switches, kills, deaths, openDeaths, stuck, revives, interrupted;
    /** 計畫書 46：平靜移動的總 tick 與其中暴露（離掩體 6 格以上、露天）的 tick；移動中中彈次數與其中當下暴露的次數。 */
    private static long calmTicks, calmExposedTicks;
    private static int travelHits, travelHitsExposed;

    public static void calmTick(boolean exposed) { calmTicks++; if (exposed) calmExposedTicks++; }

    public static void travelHit(boolean exposed) { travelHits++; if (exposed) travelHitsExposed++; }

    private AiMatchStatsTracker() {}

    private static void ensure() {
        long now = BattleRoyaleMode.get().currentGameId();
        if (now != gameId) {
            gameId = now;
            clear();
        }
    }

    private static void clear() {
        TICKS.clear();
        calmTicks = 0; calmExposedTicks = 0; travelHits = 0; travelHitsExposed = 0;
        DEATH_BY_MODE.clear();
        GIVE_UPS.clear();
        LAST.clear();
        DOWNED_IN.clear();
        DOWNED_OPEN.clear();
        SEEN.clear();
        LAST_GIVE_UP.clear();
        LAST_COVER.clear();
        switches = kills = deaths = openDeaths = stuck = revives = interrupted = 0;
        exported = false;
    }

    // ── 埋點 ─────────────────────────────────────────────────────────────────

    /** 每 tick：這位站著的 AI 目前在哪個狀態。 */
    static void tick(UUID ai, Mode mode) {
        ensure();
        TICKS.merge(mode, 1L, Long::sum);
        LAST.put(ai, mode);
    }

    static void stateSwitch() {
        ensure();
        switches++;
    }

    static void stuck() {
        ensure();
        stuck++;
    }

    static void giveUp(UUID rescuer, UUID victim, GiveUp reason, long now) {
        ensure();
        LAST_GIVE_UP.put(rescuer, reason.label);
        Long last = SEEN.put(victim + ":" + reason, now);
        if (last == null || now - last > REPEAT) GIVE_UPS.merge(reason, 1, Integer::sum);
    }

    static void coverDropped(UUID ai, String reason) {
        ensure();
        LAST_COVER.put(ai, reason);
    }

    static String lastGiveUp(UUID ai) { return LAST_GIVE_UP.getOrDefault(ai, "無"); }

    static String lastCoverReason(UUID ai) { return LAST_COVER.getOrDefault(ai, "無"); }

    /** 大逃殺：有人被擊倒。 */
    public static void onDowned(ServerPlayer victim) {
        if (!(victim instanceof AiPlayer ai)) return;
        ensure();
        Mode mode = LAST.getOrDefault(victim.getUUID(), Mode.EXPLORE);
        DOWNED_IN.put(victim.getUUID(), mode);
        DOWNED_OPEN.put(victim.getUUID(), mode == Mode.SEEK_COVER_ENGAGE && ai.coverSpot() == null);
    }

    /** 大逃殺：有人被扶起。 */
    public static void onRevived(ServerPlayer revived, ServerPlayer helper) {
        ensure();
        DOWNED_IN.remove(revived.getUUID());
        DOWNED_OPEN.remove(revived.getUUID());
        if (helper instanceof AiPlayer) revives++;
    }

    /** 大逃殺：讀條被打斷（只算正在扶人的 AI）。 */
    public static void onReviveInterrupted(ServerPlayer helper) {
        if (!(helper instanceof AiPlayer)) return;
        ensure();
        interrupted++;
    }

    /** 大逃殺：有人被淘汰。 */
    public static void onEliminated(ServerPlayer victim, @Nullable ServerPlayer killer) {
        ensure();
        if (killer instanceof AiPlayer && killer != victim) kills++;
        if (!(victim instanceof AiPlayer ai)) return;
        deaths++;
        UUID id = victim.getUUID();
        Mode mode = DOWNED_IN.containsKey(id) ? DOWNED_IN.remove(id) : LAST.getOrDefault(id, Mode.EXPLORE);
        DEATH_BY_MODE.merge(mode, 1, Integer::sum);
        Boolean open = DOWNED_OPEN.remove(id);
        if (open != null ? open : mode == Mode.SEEK_COVER_ENGAGE && ai.coverSpot() == null) openDeaths++;
    }

    /** 對局結束（含強制停止）：自動匯出一次。 */
    public static void onMatchEnd() {
        if (TICKS.isEmpty() || exported || !AiConfig.autoExportStats()) return;
        exported = export() != null;
    }

    // ── 讀取 ─────────────────────────────────────────────────────────────────

    private static long totalTicks() { return TICKS.values().stream().mapToLong(Long::longValue).sum(); }

    private static double switchesPerMinute() {
        long combat = totalTicks() - TICKS.getOrDefault(Mode.EXPLORE, 0L);
        return combat <= 0 ? 0 : switches / (combat / 1200.0);
    }

    /** 聊天欄用的統計總表。 */
    public static List<String> report() {
        List<String> out = new ArrayList<>();
        long total = totalTicks();
        if (total == 0) {
            out.add("目前沒有任何 AI 統計資料（開一場有 AI 的大逃殺後再看）。");
            return out;
        }
        out.add("§6── AI 實戰統計（本場／剛結束場次）──");
        StringBuilder time = new StringBuilder("狀態時間：");
        for (Mode m : Mode.values()) {
            long t = TICKS.getOrDefault(m, 0L);
            time.append(String.format("%s %.1f%%（%d tick）　", m.label, t * 100.0 / total, t));
        }
        out.add(time.toString());
        double rate = switchesPerMinute();
        out.add(String.format("狀態切換：%d 次，平均每位 AI 戰鬥中 %.1f 次/分%s", switches, rate, rate > SWITCH_WARN ? " §c⚠ 切換過頻警告" : ""));
        out.add(String.format("AI 擊殺 %d　死亡 %d　尋路卡住脫困 %d 次", kills, deaths, stuck));
        out.add(String.format("平靜移動：暴露 %.1f%%（%d／%d tick）　移動中中彈 %d 次，當下暴露 %d 次", calmTicks == 0 ? 0 : calmExposedTicks * 100.0 / calmTicks, calmExposedTicks, calmTicks, travelHits, travelHitsExposed));
        StringBuilder where = new StringBuilder("死亡時的狀態：");
        for (Mode m : Mode.values()) where.append(String.format("%s %d　", m.label, DEATH_BY_MODE.getOrDefault(m, 0)));
        where.append("（其中空地對槍 ").append(openDeaths).append("）");
        out.add(where.toString());
        out.add(String.format("救援：成功拉起 %d　讀條被打斷 %d", revives, interrupted));
        StringBuilder why = new StringBuilder("放棄救援：");
        for (GiveUp g : GiveUp.values()) why.append(String.format("%s %d　", g.label, GIVE_UPS.getOrDefault(g, 0)));
        out.add(why.toString());
        out.add("開關：" + toggleSummary());
        return out;
    }

    /** 寫出 JSON；成功回傳檔案路徑。 */
    @Nullable
    public static String export() {
        JsonObject root = new JsonObject();
        root.addProperty("time", LocalDateTime.now().toString());
        root.addProperty("gameId", gameId);
        long total = totalTicks();
        JsonObject time = new JsonObject();
        for (Mode m : Mode.values()) {
            JsonObject one = new JsonObject();
            long t = TICKS.getOrDefault(m, 0L);
            one.addProperty("ticks", t);
            one.addProperty("percent", total == 0 ? 0 : Math.round(t * 1000.0 / total) / 10.0);
            one.addProperty("deaths", DEATH_BY_MODE.getOrDefault(m, 0));
            time.add(m.name(), one);
        }
        root.add("states", time);
        root.addProperty("stateSwitches", switches);
        root.addProperty("switchesPerMinute", Math.round(switchesPerMinute() * 10) / 10.0);
        root.addProperty("switchWarning", switchesPerMinute() > SWITCH_WARN);
        root.addProperty("kills", kills);
        root.addProperty("deaths", deaths);
        root.addProperty("openGroundCombatDeaths", openDeaths);
        root.addProperty("stuckEscapes", stuck);
        root.addProperty("calmMoveTicks", calmTicks);
        root.addProperty("calmMoveExposedTicks", calmExposedTicks);
        root.addProperty("travelHits", travelHits);
        root.addProperty("travelHitsExposed", travelHitsExposed);
        root.addProperty("revivesSucceeded", revives);
        root.addProperty("revivesInterrupted", interrupted);
        JsonObject why = new JsonObject();
        for (GiveUp g : GiveUp.values()) why.addProperty(g.name(), GIVE_UPS.getOrDefault(g, 0));
        root.add("reviveGiveUps", why);
        Map<String, Boolean> toggles = new LinkedHashMap<>();
        toggles.put("enableMicroOverlays", AiConfig.microEnabled());
        toggles.put("enableCqcLockBreak", AiConfig.cqcEnabled());
        toggles.put("enableSafeRevive", AiConfig.safeReviveEnabled());
        JsonObject sw = new JsonObject();
        toggles.forEach(sw::addProperty);
        root.add("toggles", sw);
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve("logs").resolve("provinggrounds").resolve("ai_stats");
            Files.createDirectories(dir);
            Path file = dir.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")) + ".json");
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
            return file.toAbsolutePath().toString();
        } catch (IOException | RuntimeException e) {
            ProvingGroundsMod.LOGGER.warn("AI stats export failed: {}", e.toString());
            return null;
        }
    }

    /** 匯出成功才清空計數器；回傳檔案路徑。 */
    @Nullable
    public static String exportAndReset() {
        ensure();
        String path = export();
        if (path != null) clear();
        return path;
    }

    // ── 熱開關 ───────────────────────────────────────────────────────────────

    public static String toggleSummary() {
        return "微操覆蓋 " + onOff(AiConfig.microEnabled()) + "｜貼臉應變 " + onOff(AiConfig.cqcEnabled())
            + "｜扶人前清點 " + onOff(AiConfig.safeReviveEnabled());
    }

    private static String onOff(boolean on) { return on ? "開" : "關"; }

    /** 依序切換組合：全開 → 只關微操 → 只關貼臉應變 → 只關扶人前清點 → 全關 → 全開。 */
    public static String cycleToggles() {
        boolean[][] presets = { { true, true, true }, { false, true, true }, { true, false, true }, { true, true, false },
            { false, false, false } };
        int current = -1;
        for (int i = 0; i < presets.length; i++) {
            if (presets[i][0] == AiConfig.microEnabled() && presets[i][1] == AiConfig.cqcEnabled()
                && presets[i][2] == AiConfig.safeReviveEnabled()) current = i;
        }
        boolean[] next = presets[(current + 1) % presets.length];
        AiConfig.setToggles(next[0], next[1], next[2]);
        return toggleSummary();
    }
}
