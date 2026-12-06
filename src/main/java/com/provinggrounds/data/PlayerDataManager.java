package com.provinggrounds.data;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: PlayerDataManager.java
 * 目的: 跨局玩家資料（擊殺、死亡、助攻、勝場、累計 XP、等級）。
 *       以 Forge SavedData 存成 world/data/provinggrounds_players.dat，伺服器崩潰後可讀回。
 *       等級門檻：累計 XP 達 base 升 Lv2，之後每級多 step（Lv N 門檻 = base + step × (N−2)）。
 *       XP 只增不減。「積分」系統尚未定案，這裡不實作。
 *       另外依模式分開存統計（ModeStats，計畫書 B5），以模式 ID 為鍵，目前只有 BR（"br"）。
 *       舊存檔沒有分模式資料：第一次載入時把原本的總數字（擊殺、死亡、助攻、勝場）搬進 BR 的 ModeStats。
 */
public class PlayerDataManager {

    public static final String FILE = "provinggrounds_players";
    public static final String MODE_BR = "br";

    private static final PlayerDataManager INSTANCE = new PlayerDataManager();
    public static PlayerDataManager get() { return INSTANCE; }

    @Nullable
    private Storage storage;

    private PlayerDataManager() {}

    /** 伺服器啟動時呼叫，從 overworld 的 data storage 取得（或建立）存檔。 */
    public void attach(MinecraftServer server) {
        storage = server.overworld().getDataStorage().computeIfAbsent(Storage.TYPE);
        ProvingGroundsMod.LOGGER.info("Player data loaded: {} entries.", storage.stats.size());
    }

    public void detach() { storage = null; }

    public void loadPlayer(ServerPlayer player) {
        PlayerStats s = getStats(player.getUUID());
        s.lastName = player.getGameProfile().name();
        markDirty();
    }

    public void addKill(ServerPlayer player)   { getStats(player).kills++;   markDirty(); }
    public void addDeath(ServerPlayer player)  { getStats(player).deaths++;  markDirty(); }
    public void addAssist(ServerPlayer player) { getStats(player).assists++; markDirty(); }
    public void addWin(ServerPlayer player)    { getStats(player).wins++;    markDirty(); }

    /**
     * 增加 XP。competitive=true 時乘上競技倍率並四捨五入（50→68、10→14、5→7）。
     * 升級時通知玩家。回傳實際增加的 XP。
     */
    public int addXp(ServerPlayer player, int baseXp, boolean competitive) {
        int gained = competitive
            ? (int) Math.round(baseXp * PGConfig.SERVER.xpCompetitiveMultiplier.get())
            : baseXp;
        PlayerStats s = getStats(player);
        int before = levelFor(s.xp);
        s.xp += gained;
        int after = levelFor(s.xp);
        markDirty();
        if (after > before) {
            player.sendSystemMessage(Component.literal("▲ 升級！等級 " + before + " → " + after)
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            com.provinggrounds.modes.br.StatsBoard.sendPersonal(player);
            com.provinggrounds.modes.br.StatsBoard.onStatsChanged();
        }
        return gained;
    }

    /** 一場結束後把本場統計累加進該模式的 ModeStats（離線玩家也算）。 */
    public void addMatch(UUID id, String name, String mode, boolean won, int kills, int deaths, int assists, float damage, int aliveTicks) {
        PlayerStats s = getStats(id);
        if (s.lastName.isEmpty()) s.lastName = name;
        ModeStats m = s.mode(mode);
        m.games++;
        if (won) m.wins++;
        m.kills += kills;
        m.deaths += deaths;
        m.assists += assists;
        m.damage += damage;
        m.bestKills = Math.max(m.bestKills, kills);
        m.aliveTicks += aliveTicks;
        markDirty();
    }

    /** 沒有「場次」概念的累計（迷你死鬥的擊殺／死亡／傷害、跑庫塔完成次數用 addRun）。 */
    public void addFreeStats(ServerPlayer player, String mode, int kills, int deaths, float damage) {
        PlayerStats s = getStats(player);
        s.lastName = player.getGameProfile().name();
        ModeStats m = s.mode(mode);
        m.kills += kills;
        m.deaths += deaths;
        m.damage += damage;
        markDirty();
    }

    /** 跑庫塔完成一次（記在場數）。 */
    public void addRun(ServerPlayer player) {
        PlayerStats s = getStats(player);
        s.lastName = player.getGameProfile().name();
        s.mode("parkour").games++;
        markDirty();
    }

    /** 競技大逃殺結算：依單／雙／三／四排獨立更新段位積分（RP）、最高分、場次與勝場。 */
    public com.provinggrounds.modes.br.RankSystem.MatchDelta applyRankedMatch(
            UUID id, String name, com.provinggrounds.modes.br.RankSystem.Queue queue,
            int place, int totalTeams, int kills, int assists) {
        PlayerStats s = getStats(id);
        if (s.lastName.isEmpty()) s.lastName = name;
        RankStats rs = s.rank(queue);
        var res = com.provinggrounds.modes.br.RankSystem.calculate(
            queue, rs.rp, rs.demotionShield, place, totalTeams, kills, assists);
        rs.rp = res.afterRp();
        rs.peakRp = Math.max(rs.peakRp, rs.rp);
        rs.demotionShield = res.nextShield();
        rs.games++;
        if (place == 1 && totalTeams > 1) rs.wins++;
        markDirty();
        return res;
    }

    /** 所有玩家的資料（排行榜用，唯讀）。 */
    public Map<UUID, PlayerStats> all() {
        return storage == null ? Map.of() : java.util.Collections.unmodifiableMap(storage.stats);
    }

    public PlayerStats getStats(ServerPlayer player) { return getStats(player.getUUID()); }

    public PlayerStats getStats(UUID id) {
        // AI 敵人不留永久紀錄（不進排行榜）：給一份用完就丟的暫存物件
        if (com.provinggrounds.modes.br.ai.AiIds.isAi(id)) return new PlayerStats();
        if (storage == null) {
            // 理論上不會發生（伺服器啟動後才有玩家）；退而求其次用暫存物件避免崩潰
            ProvingGroundsMod.LOGGER.warn("PlayerDataManager used before attach(); stats will not persist.");
            return new PlayerStats();
        }
        return storage.stats.computeIfAbsent(id, k -> new PlayerStats());
    }

    private void markDirty() { if (storage != null) storage.setDirty(); }

    // ── 等級計算 ─────────────────────────────────────────────────────────────

    /** 依累計 XP 計算等級。 */
    public static int levelFor(long xp) {
        long base = PGConfig.SERVER.levelBaseXp.get();
        long step = PGConfig.SERVER.levelStepXp.get();
        if (xp < base) return 1;
        return (int) (2 + (xp - base) / step);
    }

    /** 升到 level+1 所需的累計 XP。 */
    public static long xpForNextLevel(int level) {
        long base = PGConfig.SERVER.levelBaseXp.get();
        long step = PGConfig.SERVER.levelStepXp.get();
        return base + step * (level - 1L);
    }

    // ── 資料 ─────────────────────────────────────────────────────────────────

    public static class PlayerStats {
        public int kills = 0;
        public int deaths = 0;
        public int assists = 0;
        public int wins = 0;
        public long xp = 0;
        public String lastName = "";
        public final Map<String, ModeStats> modes = new HashMap<>();
        /** 競技四種排位（solo／duo／trio／squad）各自獨立的段位積分與統計。 */
        public final Map<String, RankStats> ranks = new HashMap<>();

        public ModeStats mode(String id) { return modes.computeIfAbsent(id, k -> new ModeStats()); }

        public RankStats rank(com.provinggrounds.modes.br.RankSystem.Queue q) {
            return ranks.computeIfAbsent(q.key, k -> new RankStats());
        }

        public int getLevel() { return levelFor(xp); }

        public double getKD() {
            return deaths == 0 ? kills : (double) kills / deaths;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("kills", kills);
            t.putInt("deaths", deaths);
            t.putInt("assists", assists);
            t.putInt("wins", wins);
            t.putLong("xp", xp);
            t.putString("name", lastName);
            CompoundTag m = new CompoundTag();
            modes.forEach((id, ms) -> m.put(id, ms.save()));
            t.put("modes", m);
            CompoundTag r = new CompoundTag();
            ranks.forEach((id, rs) -> r.put(id, rs.save()));
            t.put("ranks", r);
            return t;
        }

        public static PlayerStats load(CompoundTag t) {
            PlayerStats s = new PlayerStats();
            s.kills = t.getIntOr("kills", 0);
            s.deaths = t.getIntOr("deaths", 0);
            s.assists = t.getIntOr("assists", 0);
            s.wins = t.getIntOr("wins", 0);
            s.xp = t.getLongOr("xp", 0L);
            s.lastName = t.getStringOr("name", "");
            if (t.contains("modes")) {
                CompoundTag m = t.getCompoundOrEmpty("modes");
                for (String id : m.keySet()) s.modes.put(id, ModeStats.load(m.getCompoundOrEmpty(id)));
            } else {
                // 舊存檔遷移：原本的總數字視為大逃殺的數據（場數、傷害、存活時間舊版沒有記錄，從 0 開始）
                ModeStats br = s.mode(MODE_BR);
                br.kills = s.kills;
                br.deaths = s.deaths;
                br.assists = s.assists;
                br.wins = s.wins;
            }
            if (t.contains("ranks")) {
                CompoundTag r = t.getCompoundOrEmpty("ranks");
                for (String id : r.keySet()) s.ranks.put(id, RankStats.load(r.getCompoundOrEmpty(id)));
            }
            return s;
        }

        @Override
        public String toString() {
            return String.format("K=%d D=%d A=%d W=%d KD=%.2f XP=%d Lv=%d",
                kills, deaths, assists, wins, getKD(), xp, getLevel());
        }
    }

    /** 一個模式的累計統計（計畫書 B5）。 */
    public static class ModeStats {
        public int games, wins, kills, deaths, assists, bestKills;
        public double damage;
        public long aliveTicks;

        public double getKD() { return deaths == 0 ? kills : (double) kills / deaths; }

        public double winRate() { return games == 0 ? 0 : (double) wins / games; }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("games", games);
            t.putInt("wins", wins);
            t.putInt("kills", kills);
            t.putInt("deaths", deaths);
            t.putInt("assists", assists);
            t.putInt("best_kills", bestKills);
            t.putDouble("damage", damage);
            t.putLong("alive_ticks", aliveTicks);
            return t;
        }

        static ModeStats load(CompoundTag t) {
            ModeStats m = new ModeStats();
            m.games = t.getIntOr("games", 0);
            m.wins = t.getIntOr("wins", 0);
            m.kills = t.getIntOr("kills", 0);
            m.deaths = t.getIntOr("deaths", 0);
            m.assists = t.getIntOr("assists", 0);
            m.bestKills = t.getIntOr("best_kills", 0);
            m.damage = t.getDoubleOr("damage", 0.0);
            m.aliveTicks = t.getLongOr("alive_ticks", 0L);
            return m;
        }
    }

    /** 單一排位（單／雙／三／四排）的段位積分與場次紀錄。 */
    public static class RankStats {
        public int rp = 0;
        public int peakRp = 0;
        public int games = 0;
        public int wins = 0;
        public boolean demotionShield = true;

        public com.provinggrounds.modes.br.RankSystem.Tier tier() {
            return com.provinggrounds.modes.br.RankSystem.Tier.forRp(rp);
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("rp", rp);
            t.putInt("peak_rp", peakRp);
            t.putInt("games", games);
            t.putInt("wins", wins);
            t.putBoolean("shield", demotionShield);
            return t;
        }

        static RankStats load(CompoundTag t) {
            RankStats r = new RankStats();
            r.rp = Math.max(0, t.getIntOr("rp", 0));
            r.peakRp = Math.max(r.rp, t.getIntOr("peak_rp", 0));
            r.games = Math.max(0, t.getIntOr("games", 0));
            r.wins = Math.max(0, t.getIntOr("wins", 0));
            r.demotionShield = !t.contains("shield") || t.getBooleanOr("shield", true);
            return r;
        }
    }

    private static class Storage extends SavedData {
        private static final net.minecraft.world.level.saveddata.SavedDataType<Storage> TYPE = new net.minecraft.world.level.saveddata.SavedDataType<>(
            net.minecraft.resources.Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, FILE),
            Storage::new,
            CompoundTag.CODEC.xmap(Storage::load, st -> st.save(new CompoundTag()))
        );
        final Map<UUID, PlayerStats> stats = new HashMap<>();

        public CompoundTag save(CompoundTag tag) {
            CompoundTag players = new CompoundTag();
            stats.forEach((id, s) -> players.put(id.toString(), s.save()));
            tag.put("players", players);
            return tag;
        }

        static Storage load(CompoundTag tag) {
            Storage st = new Storage();
            CompoundTag players = tag.getCompoundOrEmpty("players");
            for (String key : players.keySet()) {
                try {
                    st.stats.put(UUID.fromString(key), PlayerStats.load(players.getCompoundOrEmpty(key)));
                } catch (IllegalArgumentException e) {
                    ProvingGroundsMod.LOGGER.warn("Skipping invalid UUID in player data: {}", key);
                }
            }
            return st;
        }
    }
}
