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
    public record Entry(UUID id, String name, int team) {}

    /** AI 總數上限（每位 AI 都是一個完整的玩家，太多會拖慢伺服器）；單一隊伍人數不另外設限。 */
    public static int maxAi() {
        try {
            return com.provinggrounds.config.PGConfig.SERVER.brSquadMaxAi.get();
        } catch (IllegalStateException e) {
            return 40;
        }
    }

    /** 建一支新的 AI 隊並放 count 位。回傳實際加入的人數。 */
    public static int newSquad(int count) {
        if (count <= 0 || ENTRIES.size() >= maxAi()) return 0;
        int team = newTeam(), added = 0;
        while (added < count && ENTRIES.size() < maxAi()) {
            add(team);
            added++;
        }
        return added;
    }

    /** 往現有的 AI 隊加一位。 */
    public static boolean addToTeam(int team) {
        if (ENTRIES.size() >= maxAi() || ENTRIES.stream().noneMatch(e -> e.team() == team)) return false;
        add(team);
        return true;
    }

    /** 解散一支 AI 隊（成員一起移除）。 */
    public static boolean removeTeam(int team) {
        return team != 0 && ENTRIES.removeIf(e -> dropIfIn(e, team));
    }

    /** 屬於這一隊就清掉單體強度並回傳 true（給 removeIf 用；同名 AI 的 UUID 固定，不清會被下一位沿用）。 */
    private static boolean dropIfIn(Entry e, int team) {
        if (e.team() != team) return false;
        AiDifficultyResolver.clearOverride(e.id());
        return true;
    }

    /** 移動一位 AI：team = AI 隊編號、0 = 孤狼、-1 = 新開一隊。 */
    public static boolean move(UUID id, int team) {
        for (int i = 0; i < ENTRIES.size(); i++) {
            Entry e = ENTRIES.get(i);
            if (!e.id().equals(id)) continue;
            int to = team < 0 ? newTeam() : team;
            if (to == e.team() || (to != 0 && team >= 0 && ENTRIES.stream().noneMatch(o -> o.team() == to))) return false;
            ENTRIES.set(i, new Entry(e.id(), e.name(), to));
            return true;
        }
        return false;
    }

    /**
     * 團隊死鬥／佔點：指定一位 AI 的陣營。team＝0 開局與真人一起自動平均分、1 紅隊、2 藍隊
     * （這兩種模式沒有 AI 小隊，Entry.team 改當陣營用；離開團隊模式時由 {@link #clearTeams} 還原）。
     */
    public static boolean setArenaTeam(UUID id, int team) {
        if (team < 0 || team > 2) return false;
        for (int i = 0; i < ENTRIES.size(); i++) {
            Entry e = ENTRIES.get(i);
            if (!e.id().equals(id)) continue;
            if (e.team() == team) return false;
            ENTRIES.set(i, new Entry(e.id(), e.name(), team));
            return true;
        }
        return false;
    }

    /** 全部 AI 改回孤狼／自動分配（從大逃殺切到團隊模式時，原本的 AI 小隊編號在團隊模式沒有意義）。 */
    public static void clearTeams() {
        ENTRIES.replaceAll(e -> e.team() == 0 ? e : new Entry(e.id(), e.name(), 0));
    }

    /** 團隊模式裡指定到紅隊（1）或藍隊（2）的 AI 人數。 */
    public static int countArenaTeam(int team) {
        return (int) ENTRIES.stream().filter(e -> e.team() == team).count();
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();

    private AiRoster() {}

    public static List<Entry> entries() { return List.copyOf(ENTRIES); }

    public static int size() { return ENTRIES.size(); }

    public static void clear() {
        ENTRIES.clear();
        AiDifficultyResolver.clearOverrides();
    }

    /** 名單是否符合競技規則：每隊剛好 teamSize 人（單排全部孤狼）。 */
    public static boolean matchesCompetitive(int teamSize) {
        Map<Integer, Integer> count = new HashMap<>();
        for (Entry e : ENTRIES) {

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

    /** 一般模式：加入 count 位 AI，自動編進還沒滿的 AI 隊（squadSize = 1 時為孤狼）。回傳實際加入的人數。 */
    public static int addCasual(int count, int squadSize) {
        int added = 0;
        while (added < count && ENTRIES.size() < maxAi()) {
            add(squadSize <= 1 ? 0 : openTeam(squadSize));
            added++;
        }
        return added;
    }

    /** 競技模式：加入 teams 個滿編的 AI 隊伍。回傳實際加入的隊數。 */
    public static int addCompetitiveTeams(int teams, int teamSize) {
        int added = 0;
        for (int t = 0; t < teams; t++) {
            if (ENTRIES.size() + teamSize > maxAi()) break;
            int team = teamSize <= 1 ? 0 : newTeam();
            for (int i = 0; i < teamSize; i++) add(team);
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
            ENTRIES.removeIf(e -> dropIfIn(e, team));
        } else {
            ENTRIES.remove(target);
            AiDifficultyResolver.clearOverride(target.id());
        }
        return true;
    }

    /** 一般模式改了分隊人數：依新人數把現有 AI 重新編隊。 */
    public static void regroup(int squadSize) {
        List<Entry> old = new ArrayList<>(ENTRIES);
        ENTRIES.clear();
        for (Entry e : old) {
            int team = squadSize <= 1 ? 0 : openTeam(squadSize);
            ENTRIES.add(new Entry(e.id(), e.name(), team));
        }
    }

    private static void add(int team) {
        // 名字取最小的空編號；同名永遠同一個 UUID（玩家存檔不會越積越多）
        for (int n = 1; ; n++) {
            String name = String.format("AI%02d", n);
            if (ENTRIES.stream().anyMatch(e -> e.name().equals(name))) continue;
            UUID id = UUID.nameUUIDFromBytes(("ProvingGroundsAI:" + name).getBytes(StandardCharsets.UTF_8));
            ENTRIES.add(new Entry(id, name, team));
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
