package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4 [P4-01] 原生擊殺旗幟彈入／停留／淡出時間軸與 8 秒連殺重置單元測試。
 */
final class KillBannerLogicTest {

    @Test
    void popInStayAndFadeTimingsMatchPhase4Spec() {
        // 0 ~ 150ms (3 ticks): 1.25x -> 1.00x 彈性過渡
        assertEquals(1.25f, KillBannerLogic.scaleAt(0), 1e-5f);
        float midScale = KillBannerLogic.scaleAt(75);
        assertTrue(midScale > 1.00f && midScale < 1.25f);
        assertEquals(1.00f, KillBannerLogic.scaleAt(150), 1e-5f);
        assertEquals(1.00f, KillBannerLogic.scaleAt(1500), 1e-5f);

        // 0 ~ 2150ms (3+40 ticks): 完全不透明；2150 ~ 2650ms (10 ticks): 平滑淡出至 0
        assertEquals(1.0f, KillBannerLogic.alphaAt(0), 1e-5f);
        assertEquals(1.0f, KillBannerLogic.alphaAt(2150), 1e-5f);
        assertEquals(0.5f, KillBannerLogic.alphaAt(2400), 1e-5f);
        assertEquals(0.0f, KillBannerLogic.alphaAt(2650), 1e-5f);
    }

    @Test
    void timedEightSecondStreakResetsAfterTimeoutAndCapsBadgeTiersAtFivePlus() {
        assertEquals(1, KillBannerLogic.nextTimedStreak(0L, 10_000L, 0));
        assertEquals(2, KillBannerLogic.nextTimedStreak(10_000L, 15_500L, 1));
        assertEquals(3, KillBannerLogic.nextTimedStreak(15_500L, 23_500L, 2)); // 剛好 8.0 秒內仍續算
        assertEquals(1, KillBannerLogic.nextTimedStreak(23_500L, 31_501L, 3)); // 超過 8.0 秒重置為 1 殺

        assertEquals(1, KillBannerLogic.badgeTier(1));
        assertEquals(2, KillBannerLogic.badgeTier(2));
        assertEquals(3, KillBannerLogic.badgeTier(3));
        assertEquals(4, KillBannerLogic.badgeTier(4));
        assertEquals(5, KillBannerLogic.badgeTier(5));
        assertEquals(5, KillBannerLogic.badgeTier(9));
    }
}
