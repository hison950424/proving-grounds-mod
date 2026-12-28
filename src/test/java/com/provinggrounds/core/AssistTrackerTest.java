package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AssistTrackerTest {

    private final UUID v = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    @Test
    void onlyHitsWithinTenSecondsCount() {
        AssistTracker t = new AssistTracker();
        t.hit(v, a, 0);
        t.hit(v, b, 100);
        t.hit(v, c, 300);
        assertEquals(Set.of(b), t.death(v, c, 300)); // a 是 15 秒前；c 拿到擊殺
        assertEquals(Set.of(), t.death(v, c, 300));  // 同一次死亡不會再發一次
    }

    @Test
    void knockAssistBecomesKillAssistAfterLongBleed() {
        AssistTracker t = new AssistTracker();
        t.hit(v, a, 0);
        t.hit(v, b, 50);
        assertEquals(Set.of(a), t.knock(v, b, 50));
        assertEquals(Set.of(a), t.death(v, b, 5000)); // 流血很久才死，擊殺算 b、助攻算 a
    }

    @Test
    void finisherGetsAssistWhenKillGoesToDowner() {
        AssistTracker t = new AssistTracker();
        t.hit(v, b, 0);
        t.knock(v, b, 0);
        t.hit(v, c, 400);
        assertEquals(Set.of(c), t.death(v, b, 400));
    }

    @Test
    void reviveEndsTheKnockButKeepsRecentHits() {
        AssistTracker t = new AssistTracker();
        t.hit(v, a, 0);
        t.hit(v, b, 0);
        t.knock(v, b, 0);
        t.revived(v);
        t.hit(v, c, 1000);
        assertEquals(Set.of(), t.death(v, c, 1000));
        t.hit(v, a, 0);
        t.knock(v, b, 0);
        t.revived(v);
        assertEquals(Set.of(a), t.death(v, c, 150));
    }

    @Test
    void noKillerStillGivesAssist() {
        AssistTracker t = new AssistTracker();
        t.hit(v, a, 0);
        t.hit(v, v, 0);
        assertEquals(Set.of(a), t.death(v, null, 100));
    }
}
