package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.SmokeTweaks;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.special.entity.DecoyEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AiFrameCache.java
 * 目的: 每個伺服器 tick 只做一次的快取：全場的煙幕彈實體清單、各小隊的 AI 成員清單。
 *   AiManager 在 tick 開頭呼叫 {@link #refresh}；同一 tick 內的查詢（視線、救援、隊友清單）只讀快取，不重複掃描。
 */
final class AiFrameCache {

    private static long smokeTick = -1;
    @Nullable private static ServerLevel smokeLevel;
    private static final List<Entity> SMOKES = new ArrayList<>();

    private static final List<DecoyEntity> DECOYS = new ArrayList<>();

    private static long teamTick = -1;
    private static final Map<String, List<AiPlayer>> TEAMS = new HashMap<>();

    private AiFrameCache() {}

    /** tick 開頭：兩份快取一起重建。 */
    static void refresh(ServerLevel level) {
        smokeTick = -1;
        teamTick = -1;
        smokes(level);
        teams(level.getServer().getTickCount());
    }

    /** AI 生成或移除時丟掉快取。 */
    static void invalidate() {
        smokeTick = -1;
        teamTick = -1;
        smokeLevel = null;
        SMOKES.clear();
        DECOYS.clear();
        TEAMS.clear();
    }

    /** 這個世界目前的殘影分身（不含掉線分身），跟煙幕清單同一趟掃出來。 */
    static List<DecoyEntity> decoys(ServerLevel level) {
        smokes(level);
        return DECOYS;
    }

    /** 這個世界目前的煙幕彈實體（含還沒冒煙的；目前煙幕主要由 SpecialWorld 區域管理）。 */
    static List<Entity> smokes(ServerLevel level) {
        long now = level.getServer().getTickCount();
        if (now != smokeTick || level != smokeLevel) {
            smokeTick = now;
            smokeLevel = level;
            SMOKES.clear();
            DECOYS.clear();
            for (Entity e : level.getAllEntities()) {
                if (e == null) continue;
                if (com.provinggrounds.item.PgThrowableEntity.isSmokeProjectile(e)) SMOKES.add(e);
                else if (e instanceof DecoyEntity d && !d.isBody()) DECOYS.add(d);
            }
        }
        return SMOKES;
    }

    /** 這個隊伍識別字串的全部 AI（固定順序；存活與否由呼叫端過濾）。 */
    static List<AiPlayer> team(String key, long now) {
        return teams(now).getOrDefault(key, List.of());
    }

    private static Map<String, List<AiPlayer>> teams(long now) {
        if (now != teamTick) {
            teamTick = now;
            TEAMS.clear();
            TeamManager manager = TeamManager.get();
            for (AiPlayer ai : AiManager.all()) {
                TEAMS.computeIfAbsent(manager.teamKey(ai.getUUID()), k -> new ArrayList<>()).add(ai);
            }
            for (List<AiPlayer> list : TEAMS.values()) list.sort(Comparator.comparing(AiPlayer::getUUID));
        }
        return TEAMS;
    }
}
