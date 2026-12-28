package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CompetitiveRulesTest {

    @Test
    void equalTeamsPass() {
        assertNull(CompetitiveRules.teamBalanceError(3, 3, 0));
        assertNull(CompetitiveRules.teamBalanceError(1, 1, 0));
    }

    @Test
    void freePlayersCanFillGap() {
        assertNull(CompetitiveRules.teamBalanceError(3, 1, 2)); // 補 2 人剛好 3:3
        assertNull(CompetitiveRules.teamBalanceError(0, 0, 4));
    }

    @Test
    void unequalOrOddFails() {
        assertNotNull(CompetitiveRules.teamBalanceError(3, 1, 0));
        assertNotNull(CompetitiveRules.teamBalanceError(2, 2, 1)); // 總數單數
        assertNotNull(CompetitiveRules.teamBalanceError(4, 1, 1)); // 差距 3 補不平
    }

    @Test
    void tooFewFails() {
        assertNotNull(CompetitiveRules.teamBalanceError(1, 0, 0));
        assertNotNull(CompetitiveRules.teamBalanceError(0, 0, 0));
    }
}
