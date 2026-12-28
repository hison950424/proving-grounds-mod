package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchResultTeamRowsTest {

    private static MatchResult.Row row(String name, String team, String key, int place, int kills, int dmg, int alive) {
        return new MatchResult.Row(UUID.randomUUID(), name, team, 0xFFFFFF, place, place == 1, false, kills, 0, dmg, alive, 0, 0, 0, key, false, 0, 0);
    }

    @Test
    void groupsByTeamKeyAndSumsStats() {
        List<MatchResult.Row> rows = List.of(
            row("a", "紅隊", "team:1", 2, 3, 100, 300),
            row("b", "紅隊", "team:1", 2, 1, 50, 200),
            row("c", "孤狼", "solo:c", 1, 5, 400, 600),
            row("d", "孤狼", "solo:d", 3, 0, 10, 100));
        List<MatchResult.TeamRow> teams = MatchResult.teamRows(rows);
        assertEquals(3, teams.size());
        assertEquals("solo:c", teams.get(0).teamKey()); // 第 1 名排最前
        MatchResult.TeamRow red = teams.get(1);
        assertEquals(4, red.kills());
        assertEquals(150, red.damage());
        assertEquals(300, red.aliveSeconds());
        assertEquals("a", red.members().get(0).name()); // 隊員依擊殺排序
    }
}
