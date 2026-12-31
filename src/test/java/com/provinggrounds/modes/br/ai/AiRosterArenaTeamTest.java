package com.provinggrounds.modes.br.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 團隊死鬥／佔點的 AI 陣營指定（0 自動、1 紅、2 藍）與跨模式還原。 */
class AiRosterArenaTeamTest {

    @AfterEach
    void cleanup() { AiRoster.clear(); }

    @Test
    void assignRedBlueAndAuto() {
        AiRoster.clear();
        AiRoster.addCasual(3, 1);
        UUID a = AiRoster.entries().get(0).id(), b = AiRoster.entries().get(1).id();
        assertTrue(AiRoster.setArenaTeam(a, 1));
        assertTrue(AiRoster.setArenaTeam(b, 2));
        assertFalse(AiRoster.setArenaTeam(a, 1), "已在該陣營不算變動");
        assertFalse(AiRoster.setArenaTeam(a, 3), "只有 0、1、2");
        assertFalse(AiRoster.setArenaTeam(UUID.randomUUID(), 1), "名單沒有這位");
        assertEquals(1, AiRoster.countArenaTeam(1));
        assertEquals(1, AiRoster.countArenaTeam(2));
        assertEquals(1, AiRoster.countArenaTeam(0));
        assertTrue(AiRoster.setArenaTeam(a, 0));
        assertEquals(2, AiRoster.countArenaTeam(0));
    }

    @Test
    void clearTeamsResetsEveryone() {
        AiRoster.clear();
        AiRoster.addCasual(2, 1);
        AiRoster.setArenaTeam(AiRoster.entries().get(0).id(), 2);
        AiRoster.clearTeams();
        assertEquals(2, AiRoster.countArenaTeam(0));
    }
}
