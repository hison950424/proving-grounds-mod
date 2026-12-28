package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 計劃書 16 第二期：欄位排序與 MVP 分數拆解。 */
class MatchResultSortTest {

    private static MatchResult.Row row(String name, int place, int kills, int dmg) {
        return new MatchResult.Row(UUID.randomUUID(), name, "t", 0xFFFFFF, place, place == 1, false, kills, 0, dmg, 60, 0, 0, 0, name, false, 0, 0);
    }

    private static MatchResult result() {
        return new MatchResult("x", List.of(), 100, new MatchResult.Weights(10, 5, 100, 5, 5, 20),
            List.of(row("a", 1, 2, 300), row("b", 2, 5, 100), row("c", 3, 0, 900)));
    }

    @Test
    void sortsByColumn() {
        MatchResult r = result();
        assertEquals("b", r.sortedRows(1, true).get(0).name());   // 擊殺由大到小
        assertEquals("c", r.sortedRows(2, true).get(0).name());   // 傷害由大到小
        assertEquals("a", r.sortedRows(0, false).get(0).name());  // 名次由小到大
        assertEquals("c", r.sortedRows(0, true).get(0).name());   // 名次反向
        assertEquals("c", r.sortedRows(2, false).get(2).name());  // 傷害由小到大，最大排最後
    }

    @Test
    void breakdownAddsUpToScore() {
        MatchResult r = result();
        MatchResult.Row a = r.rows().get(0);
        assertTrue(r.scoreBreakdown(a).contains("獲勝 20.0"));
        assertEquals(2 * 10 + 300 / 100f + 20, r.score(a), 1e-4);
    }
}
