package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiRoster.java
 * 目的: 大廳裡管理員「已加入」的 AI 敵人名單（伺服器端）。開局時 AiManager 依名單生成 AI。
 *       AI 只和 AI 編在同一隊（隊伍編號從 {@link TeamManager.Team#AI_BASE} 起，真人選不到），真人隊缺額不補 AI。
 * 執行者：伺服器（LobbyManager 呼叫）。
 */
public final class AiRoster {

    /** 一位已加入的 AI。team：0 = 孤狼（單人一隊），否則是 AI 專用隊伍編號。 */
    public record Entry(UUID id, String name, AiDifficulty difficulty, int team) {}

    /** AI 總數上限（每位 AI 都是一個完整的玩家，太多會拖慢伺服器）。 */
    public static final int MAX_AI = 40;

    private static final List<Entry> ENTRIES = new ArrayList<>();

    private AiRoster() {}

    public static List<Entry> entries() { return List.copyOf(ENTRIES); }

    public static int size() { return ENTRIES.size(); }

    public static void clear() { ENTRIES.clear(); }

    /** 名單是否符合競技規則：全部「強」、每隊剛好 teamSize 人（單排全部孤狼）。 */
    public static boolean matchesCompetitive(int teamSize) {
        Map<Integer, Integer> count = new HashMap<>();
        for (Entry e : ENTRIES) {
            if (e.difficulty() != AiDifficulty.STRONG) return false;
            if (teamSize <= 1) {
                if (e.team() != 0) return false;
            } else {
                if (e.team() == 0) return false;
                count.merge(e.team(), 1, Integer::sum);
            }
        }
        return count.values().stream().allMatch(n -> n == teamSize);
    }

    /** 這批 AI 有幾「隊」（孤狼每人算一隊）。 */
    public static int teamCount() {
        Set<Integer> teams = new HashSet<>();
        int solo = 0;
        for (Entry e : ENTRIES) {
            if (e.team() == 0) solo++;
            else teams.add(e.team());
        }
        return solo + teams.size();
    }

    /** 娛樂模式：加入一位指定難度的 AI，自動編進還沒滿的 AI 隊（squadSize = 1 時為孤狼）。名單已滿回傳 false。 */
    public static boolean addCasual(AiDifficulty difficulty, int squadSize) {
        if (ENTRIES.size() >= MAX_AI) return false;
        int team = squadSize <= 1 ? 0 : openTeam(squadSize);
        add(difficulty, team);
        return true;
    }

    /** 競技模式：加入 teams 個滿編的「強」AI 隊伍。回傳實際加入的隊數。 */
    public static int addCompetitiveTeams(int teams, int teamSize) {
        int added = 0;
        for (int t = 0; t < teams; t++) {
            if (ENTRIES.size() + teamSize > MAX_AI) break;
            int team = teamSize <= 1 ? 0 : newTeam();
            for (int i = 0; i < teamSize; i++) add(AiDifficulty.STRONG, team);
            added++;
        }
        return added;
    }

    /** 移除一位 AI；wholeTeam = true（競技模式）時整隊一起移除，避免出現缺人的隊伍。 */
    public static boolean remove(UUID id, boolean wholeTeam) {
        Entry target = null;
        for (Entry e : ENTRIES) if (e.id().equals(id)) { target = e; break; }
        if (target == null) return false;
        if (wholeTeam && target.team() != 0) {
            int team = target.team();
            ENTRIES.removeIf(e -> e.team() == team);
        } else {
            ENTRIES.remove(target);
        }
        return true;
    }

    /** 娛樂模式改了分隊人數：依新人數把現有 AI 重新編隊。 */
    public static void regroup(int squadSize) {
        List<Entry> old = new ArrayList<>(ENTRIES);
        ENTRIES.clear();
        for (Entry e : old) {
            int team = squadSize <= 1 ? 0 : openTeam(squadSize);
            ENTRIES.add(new Entry(e.id(), e.name(), e.difficulty(), team));
        }
    }

    private static void add(AiDifficulty difficulty, int team) {
        // 名字取最小的空編號；同名永遠同一個 UUID（玩家存檔不會越積越多）
        for (int n = 1; ; n++) {
            String prefix = String.format("AI%02d_", n);
            if (ENTRIES.stream().anyMatch(e -> e.name().startsWith(prefix))) continue;
            String name = prefix + difficulty.displayName;
            UUID id = UUID.nameUUIDFromBytes(("ProvingGroundsAI:" + name).getBytes(StandardCharsets.UTF_8));
            ENTRIES.add(new Entry(id, name, difficulty, team));
            return;
        }
    }

    /** 找一個人數還沒滿的 AI 隊；都滿了就開新隊。 */
    private static int openTeam(int squadSize) {
        Map<Integer, Integer> count = new HashMap<>();
        for (Entry e : ENTRIES) if (e.team() != 0) count.merge(e.team(), 1, Integer::sum);
        return count.entrySet().stream().filter(c -> c.getValue() < squadSize)
            .map(Map.Entry::getKey).sorted().findFirst().orElseGet(AiRoster::newTeam);
    }

    private static int newTeam() {
        for (int id = TeamManager.Team.AI_BASE; ; id++) {
            int t = id;
            if (ENTRIES.stream().noneMatch(e -> e.team() == t)) return id;
        }
    }
}
