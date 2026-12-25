package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 槍線記憶與威脅分類的純規則。 */
class ThreatLanesTest {

    @Test
    void 槍線上限依強度() {
        assertEquals(1, ThreatLanes.cap(0));
        assertEquals(2, ThreatLanes.cap(1));
        assertEquals(3, ThreatLanes.cap(2));
        assertEquals(3, ThreatLanes.cap(3));
    }

    @Test
    void 分類依強度() {
        // 弱不分類
        assertEquals(ThreatLanes.Kind.GUN, ThreatLanes.classify(0, true, false, "sniper", 80));
        // 中只認爆炸與狙擊
        assertEquals(ThreatLanes.Kind.EXPLOSION, ThreatLanes.classify(1, true, false, null, 5));
        assertEquals(ThreatLanes.Kind.SNIPER, ThreatLanes.classify(1, false, false, "sniper", 80));
        assertEquals(ThreatLanes.Kind.GUN, ThreatLanes.classify(1, false, false, "shotgun", 4));
        // 強、惡夢全認
        assertEquals(ThreatLanes.Kind.CLOSE, ThreatLanes.classify(2, false, false, "shotgun", 4));
        assertEquals(ThreatLanes.Kind.CLOSE, ThreatLanes.classify(3, false, true, null, 2));
        assertEquals(ThreatLanes.Kind.GUN, ThreatLanes.classify(2, false, false, "shotgun", 20));
        assertEquals(ThreatLanes.Kind.SNIPER, ThreatLanes.classify(2, false, false, "dmr", 60));
        assertEquals(ThreatLanes.Kind.GUN, ThreatLanes.classify(2, false, false, "dmr", 20));
    }

    @Test
    void 只有更高優先序能打斷() {
        assertTrue(ThreatLanes.canReplace(null, ThreatLanes.Kind.GUN));
        assertTrue(ThreatLanes.canReplace(ThreatLanes.Kind.GUN, ThreatLanes.Kind.SNIPER));
        assertFalse(ThreatLanes.canReplace(ThreatLanes.Kind.SNIPER, ThreatLanes.Kind.GUN));
        assertFalse(ThreatLanes.canReplace(ThreatLanes.Kind.SNIPER, ThreatLanes.Kind.SNIPER));
    }

    @Test
    void 超過上限先丟優先序最低的() {
        ThreatLanes l = new ThreatLanes();
        l.note(new Vec3(1, 0, 0), ThreatLanes.Kind.SNIPER, 1, 0, 1); // 中：上限 2
        l.note(new Vec3(0, 0, 1), ThreatLanes.Kind.GUN, 1, 10, 1);
        l.note(new Vec3(-1, 0, 0), ThreatLanes.Kind.GUN, 1, 20, 1); // 第 3 條：丟最舊的一般槍，狙擊線保留
        assertEquals(2, l.count(20));
        assertEquals(ThreatLanes.Kind.SNIPER, l.active(20).get(0).kind);
    }

    @Test
    void 同方向合併_不同方向分開_超過上限丟最舊() {
        ThreatLanes l = new ThreatLanes();
        l.note(new Vec3(1, 0, 0), ThreatLanes.Kind.GUN, 5, 0, 2);
        l.note(new Vec3(1, 0, 0.1), ThreatLanes.Kind.SNIPER, 3, 10, 2); // 夾角小：同一條，類型升級
        assertEquals(1, l.count(10));
        assertEquals(ThreatLanes.Kind.SNIPER, l.active(10).get(0).kind);
        l.note(new Vec3(0, 0, 1), ThreatLanes.Kind.GUN, 1, 20, 2);
        l.note(new Vec3(-1, 0, 0), ThreatLanes.Kind.GUN, 1, 30, 2);
        assertEquals(3, l.count(30));
        l.note(new Vec3(0, 0, -1), ThreatLanes.Kind.GUN, 1, 40, 2); // 第 4 條：最舊的被丟
        assertEquals(3, l.count(40));
        assertEquals(0, l.count(40 + ThreatLanes.EXPIRE + 1));
    }

    @Test
    void 弱只記一條() {
        ThreatLanes l = new ThreatLanes();
        l.note(new Vec3(1, 0, 0), ThreatLanes.Kind.GUN, 1, 0, 0);
        l.note(new Vec3(0, 0, 1), ThreatLanes.Kind.GUN, 1, 5, 0);
        assertEquals(1, l.count(5));
    }
}
