package com.provinggrounds.modes.br.ai;

import org.junit.jupiter.api.Test;

import static com.provinggrounds.modes.br.ai.AiZipline.Act;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 滑索騎乘中的決定規則（純函式）。 */
class AiZiplineRulesTest {

    @Test
    void enemyAndLowGroundDismounts() {
        assertEquals(Act.DISMOUNT, AiZipline.decide(true, true, false, true, false, 0.5));
        assertEquals(Act.DISMOUNT, AiZipline.decide(true, true, true, true, false, 0.1));
    }

    @Test
    void neverDismountsHighAboveGround() {
        assertEquals(Act.NONE, AiZipline.decide(true, false, false, true, false, 0.5));
    }

    @Test
    void unsafeLandingEarlyReversesOnce() {
        assertEquals(Act.REVERSE, AiZipline.decide(false, false, true, true, false, 0.2));
        assertEquals(Act.NONE, AiZipline.decide(false, false, true, true, true, 0.2));   // 已掉頭過
        assertEquals(Act.NONE, AiZipline.decide(false, false, true, true, false, 0.7));  // 騎太遠
        assertEquals(Act.NONE, AiZipline.decide(false, false, true, false, false, 0.2)); // 回去也不安全
        assertEquals(Act.NONE, AiZipline.decide(false, false, true, true, false, -1));   // 沒在騎
    }

    @Test
    void calmRideContinues() {
        assertEquals(Act.NONE, AiZipline.decide(false, true, false, true, false, 0.5));
    }
}
