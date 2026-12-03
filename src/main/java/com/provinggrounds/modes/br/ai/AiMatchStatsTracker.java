package com.provinggrounds.modes.br.ai;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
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
    // 計畫書 05：細分診斷
    /** 撤退補血的細分：跑向掩體途中死亡、空地讀條時死亡、成功補完次數。 */
    private static int diedRunning, diedHealingInOpen, healsCompleted;
    private static int shotsFired, shotsHit, headshots;
    private static final Map<String, Integer> GADGETS = new LinkedHashMap<>();
    private static final Map<String, Integer> OSCILLATIONS = new HashMap<>();
    private static final Map<String, Integer> STUCK_SPOTS = new HashMap<>();
    /** 每位 AI 最近一次狀態轉換（從哪來、到哪去、什麼時候）：偵測 2 秒內來回切換。 */
    private static final Map<UUID, long[]> LAST_CHANGE = new HashMap<>();
    /** 倒地／死亡當下的撤退補血階段（0 沒有、1 跑向掩體、2 有遮蔽讀條、3 空地讀條）。 */
    private static final Map<UUID, Integer> HEAL_PHASE = new HashMap<>();
    private static long startTick = -1, lastTick = -1;
    // ── 計畫書 AL-04：遙測 V2（只在記憶體累加，匯出時一次寫盤）──
    private static int diedByZone, diedCoverSplash, diedNoCover;
    private static int dcAiKill, dcPlayerKill, dcZone, dcFallSelf;
    private static final int PEEKS = AiCornerPeek.Variant.values().length;
    private static final int[] PK_TRIG = new int[PEEKS], PK_FIRE = new int[PEEKS], PK_KILL = new int[PEEKS], PK_DEATH = new int[PEEKS];
    private static int midairDives;
    private static final Map<UUID, long[]> LAST_PEEK = new HashMap<>(); // {身法, 觸發 tick, 是否已記開火, 露頭開火起算 tick}
    private static long reactTicks;
    private static int reactCount;
    private static final Map<UUID, String> REACT_SEEN = new HashMap<>();
    private static final int[] DIST_KILLS = new int[3], DIST_DEATHS = new int[3];
    private static long sectorTicks;
    private static int flankedNoAlert, armorBreaks, gearUnarmed, gearNoArmor, gearFull;
    /** 倒地當下是「有遮蔽讀條」階段的人（AL-04：掩體內被炸／穿射）。 */
    private static final java.util.Set<UUID> HEAL_COVERED = new java.util.HashSet<>();
    private static final Map<UUID, int[]> GEAR = new HashMap<>(); // {無主武器, 無甲, 全裝}
    private static final Map<UUID, net.minecraft.world.item.ItemStack[]> ARMOR = new HashMap<>();
    private static int botPeak;
    /** 來回切換的判定窗口（2 秒）。 */
    private static final int OSCILLATION_WINDOW = 40;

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
        DEATH_BY_MODE.clear();
        GIVE_UPS.clear();
        LAST.clear();
        DOWNED_IN.clear();
        DOWNED_OPEN.clear();
        SEEN.clear();
        LAST_GIVE_UP.clear();
        LAST_COVER.clear();
        switches = kills = deaths = openDeaths = stuck = revives = interrupted = 0;
        diedRunning = diedHealingInOpen = healsCompleted = 0;
        shotsFired = shotsHit = headshots = 0;
        GADGETS.clear();
        OSCILLATIONS.clear();
        STUCK_SPOTS.clear();
        LAST_CHANGE.clear();
        HEAL_PHASE.clear();
        startTick = lastTick = -1;
        diedByZone = diedCoverSplash = diedNoCover = 0;
        dcAiKill = dcPlayerKill = dcZone = dcFallSelf = 0;
        java.util.Arrays.fill(PK_TRIG, 0);
        java.util.Arrays.fill(PK_FIRE, 0);
        java.util.Arrays.fill(PK_KILL, 0);
        java.util.Arrays.fill(PK_DEATH, 0);
        midairDives = 0;
        LAST_PEEK.clear();
        reactTicks = 0;
        reactCount = 0;
        REACT_SEEN.clear();
        java.util.Arrays.fill(DIST_KILLS, 0);
        java.util.Arrays.fill(DIST_DEATHS, 0);
        sectorTicks = 0;
        flankedNoAlert = armorBreaks = gearUnarmed = gearNoArmor = gearFull = 0;
        GEAR.clear();
        HEAL_COVERED.clear();
        ARMOR.clear();
        botPeak = 0;
        exported = false;
    }

    // ── 埋點 ─────────────────────────────────────────────────────────────────

    /** 每 tick：這位站著的 AI 目前在哪個狀態。 */
    static void tick(UUID ai, Mode mode) { tick(ai, mode, 0, 0); }

    /** healPhase = 撤退補血階段（見 HEAL_PHASE）；now = 這 tick 的時間（偵測來回切換用）。 */
    static void tick(UUID ai, Mode mode, int healPhase, long now) {
        ensure();
        TICKS.merge(mode, 1L, Long::sum);
        Mode prev = LAST.put(ai, mode);
        if (healPhase > 0) HEAL_PHASE.put(ai, healPhase);
        else HEAL_PHASE.remove(ai);
        if (startTick < 0) startTick = now;
        lastTick = Math.max(lastTick, now);
        if (prev != null && prev != mode) {
            long[] last = LAST_CHANGE.get(ai); // {從, 到, tick}
            if (last != null && last[0] == mode.ordinal() && last[1] == prev.ordinal() && now - last[2] <= OSCILLATION_WINDOW) {
                // 2 秒內 A→B 又 B→A：記一次來回，名稱固定（依狀態順序排序）
                Mode a = prev.ordinal() < mode.ordinal() ? prev : mode, b = a == prev ? mode : prev;
                OSCILLATIONS.merge(a.name() + "<->" + b.name(), 1, Integer::sum);
            }
            LAST_CHANGE.put(ai, new long[] { prev.ordinal(), mode.ordinal(), now });
        }
    }

    /** AI 開了一槍。target＝當下鎖定的敵人（可能 null）：首發反應時間與轉角拉出「露頭開火」在這裡記。 */
    static void shotFired(UUID ai, @Nullable AiSenses.Contact target, long now) {
        ensure();
        shotsFired++;
        long[] pk = LAST_PEEK.get(ai);
        if (pk != null && pk[2] == 0 && now - pk[3] <= 60) {
            pk[2] = 1;
            PK_FIRE[(int) pk[0]]++;
        }
        if (target != null && target.visible) {
            String key = target.id + ":" + target.since;
            if (!key.equals(REACT_SEEN.put(ai, key))) {
                reactTicks += Math.max(0, now - target.since);
                reactCount++;
            }
        }
    }

    // ── 計畫書 AL-04 埋點 ──
    static void peekTriggered(UUID ai, AiCornerPeek.Variant v, long now) {
        ensure();
        PK_TRIG[v.ordinal()]++;
        LAST_PEEK.put(ai, new long[] { v.ordinal(), now, 0, now });
    }

    /** 計畫書 AN：跳趴拉出飛撲滯空中不能開火，「露頭開火」的 3 秒改從落地起算（滯空期間逐 tick 往後推）。 */
    public static void midairDiveAirborne(UUID ai, long now) {
        long[] pk = LAST_PEEK.get(ai);
        if (pk != null && pk[0] == AiCornerPeek.Variant.JUMP_PRONE_DIVE_PEEK.ordinal()) pk[3] = now;
    }

    /** AI 空中跳趴飛撲啟動（ProneManager）。 */
    public static void midairDive() {
        ensure();
        midairDives++;
    }

    static void sectorWatchTick() {
        ensure();
        sectorTicks++;
    }

    static void flankedWithoutAlert() {
        ensure();
        flankedNoAlert++;
    }

    /** 每 tick：記下裝備快照（陣亡分布用），並偵測快碎的防具突然消失（碎甲）。 */
    static void gearTick(AiPlayer ai) {
        ensure();
        UUID id = ai.getUUID();
        var armor = ai.getInventory().armor;
        net.minecraft.world.item.ItemStack[] prev = ARMOR.computeIfAbsent(id, k -> new net.minecraft.world.item.ItemStack[armor.size()]);
        int worn = 0;
        for (int i = 0; i < armor.size(); i++) {
            net.minecraft.world.item.ItemStack cur = armor.get(i), was = prev[i];
            if (!cur.isEmpty()) worn++;
            if (cur.isEmpty() && was != null && !was.isEmpty() && ai.isAlive() && was.isDamageableItem()
                && was.getDamageValue() >= was.getMaxDamage() * 0.8) armorBreaks++;
            prev[i] = cur.isEmpty() ? net.minecraft.world.item.ItemStack.EMPTY : cur.copy();
        }
        boolean armed = false;
        for (int slot = com.provinggrounds.modes.br.HotbarRules.LARGE_A; slot <= com.provinggrounds.modes.br.HotbarRules.LARGE_B; slot++) {
            if (AiItems.isGun(ai.getInventory().getItem(slot))) armed = true;
        }
        GEAR.put(id, new int[] { armed ? 0 : 1, worn == 0 ? 1 : 0, armed && worn == armor.size() ? 1 : 0 });
    }

    private static int bucket(double d) { return d <= 15 ? 0 : d <= 45 ? 1 : 2; }

    /** 傷害來源分類：毒圈。 */
    private static boolean byZone(ServerPlayer v) {
        var s = v.getLastDamageSource();
        return s != null && s.is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER);
    }

    /** AI 的子彈打中了人。 */
    public static void onShotHit(boolean headshot) {
        ensure();
        shotsHit++;
        if (headshot) headshots++;
    }

    /** AI 實際用掉一件道具（煙霧彈、手榴彈、閃光彈、醫療品、特殊道具…）。 */
    static void gadget(String kind) {
        ensure();
        GADGETS.merge(kind, 1, Integer::sum);
    }

    /** 成功打完一次補品。 */
    static void healCompleted(UUID ai) {
        ensure();
        healsCompleted++;
        gadget("medical");
    }

    static void stateSwitch() {
        ensure();
        switches++;
    }

    static void stuck() {
        ensure();
        stuck++;
    }

    /** 卡住脫困：順便記下卡在哪個方塊（往移動方向的前方、腳下、頭頂找第一個非空氣的方塊）。 */
    static void stuck(ServerLevel level, BlockPos feet, Vec3 dir) {
        stuck();
        try {
            Vec3 d = dir.multiply(1, 0, 0 + 1);
            BlockPos ahead = d.lengthSqr() < 0.01 ? feet : feet.offset((int) Math.round(d.normalize().x), 0, (int) Math.round(d.normalize().z));
            BlockPos[] around = { ahead, ahead.above(), feet.above(), feet, feet.below() };
            for (BlockPos p : around) {
                BlockState state = level.getBlockState(p);
                if (state.isAir()) continue;
                String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
                STUCK_SPOTS.merge(name + " @ (" + p.getX() + ", " + p.getY() + ", " + p.getZ() + ")", 1, Integer::sum);
                return;
            }
        } catch (RuntimeException ignored) {
            // 統計不影響行為
        }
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
        noteHealDeath(victim.getUUID(), mode);
        if (mode == Mode.RETREAT_HEAL) {
            var src = victim.getLastDamageSource();
            if (byZone(victim)) diedByZone++;
            else if (src != null && (src.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION) || src.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)
                || HEAL_COVERED.contains(victim.getUUID()))) diedCoverSplash++;
            else diedNoCover++;
        }
    }

    /** 倒地（或淘汰）當下若在撤退補血：分成「跑向掩體途中」與「空地讀條」兩種死法，每個人每次倒地只算一次。 */
    private static void noteHealDeath(UUID id, Mode mode) {
        if (mode != Mode.RETREAT_HEAL) {
            HEAL_PHASE.remove(id);
            return;
        }
        Integer phase = HEAL_PHASE.remove(id);
        if (phase != null && phase == 2) HEAL_COVERED.add(id);
        else HEAL_COVERED.remove(id);
        if (phase == null || phase == 0 || phase == 1) diedRunning++;
        else if (phase == 3) diedHealingInOpen++;
        // phase == 2：有遮蔽下被打死，不算進這兩類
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
        long now = victim.server.getTickCount();
        double dist = killer == null || killer == victim ? -1 : killer.distanceTo(victim);
        if (killer instanceof AiPlayer && killer != victim) {
            kills++;
            if (dist >= 0) DIST_KILLS[bucket(dist)]++;
            long[] pk = LAST_PEEK.get(killer.getUUID());
            if (pk != null && now - pk[1] <= 60) PK_KILL[(int) pk[0]]++;
        }
        if (!(victim instanceof AiPlayer ai)) return;
        deaths++;
        UUID id = victim.getUUID();
        if (killer instanceof AiPlayer && killer != victim) dcAiKill++;
        else if (killer != null && killer != victim) dcPlayerKill++;
        else if (byZone(victim)) dcZone++;
        else dcFallSelf++;
        if (dist >= 0) DIST_DEATHS[bucket(dist)]++;
        long[] vp = LAST_PEEK.get(id);
        if (vp != null && now - vp[1] <= 60) PK_DEATH[(int) vp[0]]++;
        int[] g = GEAR.remove(id);
        if (g != null) {
            gearUnarmed += g[0];
            gearNoArmor += g[1];
            gearFull += g[2];
        }
        ARMOR.remove(id);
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
        // ── 計畫書 05：新增的細分診斷（原有欄位完全不動）──
        JsonObject meta = new JsonObject();
        meta.addProperty("mode", "battle_royale");
        meta.addProperty("aiTier", AiDifficultyResolver.global().name());
        meta.addProperty("botCount", Math.max(botPeak, LAST.size()));
        meta.addProperty("durationSeconds", startTick < 0 ? 0 : Math.max(0, (lastTick - startTick) / 20));
        root.add("meta", meta);
        JsonObject heal = new JsonObject();
        heal.addProperty("diedWhileRunning", diedRunning);
        heal.addProperty("diedHealingInOpen", diedHealingInOpen);
        heal.addProperty("healsCompleted", healsCompleted);
        heal.addProperty("diedByZoneDamage", diedByZone);
        heal.addProperty("diedInCoverSplashOrWallbang", diedCoverSplash);
        heal.addProperty("diedNoCoverFound", diedNoCover);
        root.add("retreatHealBreakdown", heal);
        JsonObject causes = new JsonObject();
        causes.addProperty("aiKill", dcAiKill);
        causes.addProperty("playerKill", dcPlayerKill);
        causes.addProperty("zoneDamage", dcZone);
        causes.addProperty("fallOrSelfDamage", dcFallSelf);
        root.add("deathCauses", causes);
        JsonObject peeks = new JsonObject();
        for (AiCornerPeek.Variant v : AiCornerPeek.Variant.values()) {
            JsonObject one = new JsonObject();
            int i = v.ordinal();
            one.addProperty("triggers", PK_TRIG[i]);
            one.addProperty("spottedAndFired", PK_FIRE[i]);
            one.addProperty("killsWithin3s", PK_KILL[i]);
            one.addProperty("deathsWithin3s", PK_DEATH[i]);
            peeks.add(v.name(), one);
        }
        peeks.addProperty("midairDiveTriggers", midairDives);
        root.add("peekStats", peeks);
        JsonObject metrics = new JsonObject();
        metrics.addProperty("avgFirstShotReactionTicks", reactCount == 0 ? 0 : Math.round(reactTicks * 10.0 / reactCount) / 10.0);
        JsonObject ranges = new JsonObject();
        String[] names = { "close_0_15m", "mid_15_45m", "far_45m_plus" };
        for (int i = 0; i < 3; i++) {
            JsonObject one = new JsonObject();
            one.addProperty("kills", DIST_KILLS[i]);
            one.addProperty("deaths", DIST_DEATHS[i]);
            ranges.add(names[i], one);
        }
        metrics.add("engagementDistanceBreakdown", ranges);
        root.add("combatMetricsV2", metrics);
        JsonObject squad = new JsonObject();
        squad.addProperty("sectorWatchActiveTicks", sectorTicks);
        squad.addProperty("flankedWithoutAlertCount", flankedNoAlert);
        squad.addProperty("armorBreaksCount", armorBreaks);
        JsonObject tiers = new JsonObject();
        tiers.addProperty("unarmed", gearUnarmed);
        tiers.addProperty("noOrBrokenArmor", gearNoArmor);
        tiers.addProperty("fullGear", gearFull);
        squad.add("deathGearTierBreakdown", tiers);
        root.add("squadAndGearMetrics", squad);
        JsonObject gear = new JsonObject();
        gear.addProperty("shotsFired", shotsFired);
        gear.addProperty("shotsHit", shotsHit);
        gear.addProperty("headshots", headshots);
        JsonObject used = new JsonObject();
        GADGETS.forEach(used::addProperty);
        gear.add("gadgetsUsed", used);
        root.add("combatAndGadgets", gear);
        root.add("topStateOscillations", top(OSCILLATIONS, 3));
        root.add("stuckHotspots", top(STUCK_SPOTS, 3));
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

    /** 取次數最多的前 n 筆。 */
    private static JsonObject top(Map<String, Integer> counts, int n) {
        JsonObject out = new JsonObject();
        counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(n)
            .forEach(e -> out.addProperty(e.getKey(), e.getValue()));
        return out;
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
        return "微操覆蓋 " + onOff(AiConfig.microEnabled()) + "｜貼臉解鎖 " + onOff(AiConfig.cqcEnabled())
            + "｜安全救援 " + onOff(AiConfig.safeReviveEnabled());
    }

    private static String onOff(boolean on) { return on ? "開" : "關"; }

    /** 依序切換組合：全開 → 只關微操 → 只關貼臉解鎖 → 只關安全救援 → 全關 → 全開。 */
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
