package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 第 30 批：AI 使用地圖特色（敲鐘、關機關、滑索、熱點）的純規則。 */
class AiMapFeatureRulesTest {

    @Test
    void 狀況不好或附近沒敵人的跡象就不敲鐘() {
        assertTrue(AiBell.worth(1, true, true, false, true, 0));
        assertTrue(AiBell.worth(1, true, true, false, false, 2)); // 中後期不需要跡象
        assertFalse(AiBell.worth(1, true, true, false, false, 1));
        assertFalse(AiBell.worth(0.5, true, true, false, true, 3)); // 殘血
        assertFalse(AiBell.worth(1, false, true, false, true, 3)); // 沒槍
        assertFalse(AiBell.worth(1, true, false, false, true, 3)); // 沒甲
        assertFalse(AiBell.worth(1, true, true, true, true, 3)); // 隊友倒地
        for (int t = 1; t < 4; t++) assertTrue(AiBell.reach(t) > AiBell.reach(t - 1));
    }

    @Test
    void 關機關的時機() {
        assertFalse(AiGateKeeper.wants(0, 0.1, false, 5, 1)); // 弱的不會用
        assertTrue(AiGateKeeper.wants(1, 0.4, true, 1, 4));
        assertFalse(AiGateKeeper.wants(1, 1, true, 3, 1)); // 中的滿血不關
        assertTrue(AiGateKeeper.wants(2, 1, true, 3, 1));
        assertFalse(AiGateKeeper.wants(3, 1, true, 2, 2));
        assertFalse(AiGateKeeper.wants(3, 0.2, true, 0, 1)); // 沒有已知敵人
        assertTrue(AiGateKeeper.inTime(5, 20, false));
        assertFalse(AiGateKeeper.inTime(5, 20, true)); // 橋要先警告才收，來不及
    }

    @Test
    void 滑索要真的比較快才搭() {
        Vec3 roof = new Vec3(0, 100, 0), street = new Vec3(80, 70, 0);
        assertTrue(AiZipline.saving(roof, new Vec3(5, 100, 0), 82, street, new Vec3(90, 70, 0)) > AiZipline.GAIN_WEAK);
        assertTrue(AiZipline.saving(roof, new Vec3(5, 100, 0), 82, street, new Vec3(-40, 100, 0)) < 0); // 反方向
        assertTrue(AiZipline.saving(roof, new Vec3(20, 100, 0), 30, new Vec3(40, 100, 0), new Vec3(42, 100, 0)) < AiZipline.GAIN); // 很近
    }

    @Test
    void 熱點房區排名加半() {
        assertEquals(10, AiLanding.worth(10, false));
        assertEquals(15, AiLanding.worth(10, true));
        assertEquals(2, AiLanding.worth(1, true));
    }
}
