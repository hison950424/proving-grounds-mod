package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.ai.DownedAlertInfo.Plan;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 小隊共享敵情、倒地通報分流、危險區域半徑與警戒扇區。 */
class SquadTacticsTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void downedAlertPicksPlanByDistanceAndWeapon() {
        assertEquals(Plan.FAR, DownedAlertInfo.classify(true, 60, "rifle"));
        assertEquals(Plan.FAR, DownedAlertInfo.classify(true, 30, "sniper"));
        assertEquals(Plan.NEAR, DownedAlertInfo.classify(true, 20, "sniper"));
        assertEquals(Plan.NEAR, DownedAlertInfo.classify(true, 40, "smg"));
        assertEquals(Plan.MID, DownedAlertInfo.classify(true, 35, "rifle"));
        assertEquals(Plan.MID, DownedAlertInfo.classify(false, 80, ""), "不知道是誰打的");
    }

    @Test
    void soundsMergeAndFadeWithTime() {
        SquadIntel intel = new SquadIntel();
        intel.sound(new Vec3(0, 64, 0), 12, 100);
        intel.sound(new Vec3(5, 64, 0), 12, 110); // 同一處再開一槍：更新同一筆
        assertEquals(1, intel.active(110, 0.25).size());
        assertEquals(5, intel.active(110, 0.25).get(0).lastKnownPos.x);
        intel.sound(new Vec3(80, 64, 0), 12, 110);
        assertEquals(2, intel.active(110, 0.25).size());
        assertEquals(80, intel.best(new Vec3(75, 64, 0), 24, 110).lastKnownPos.x);
        assertNull(intel.best(new Vec3(300, 64, 0), 24, 110));

        var entry = intel.active(110, 0).get(0);
        assertTrue(entry.confidence(210) < entry.confidence(110));
        assertTrue(entry.radius(210) > entry.radius(110), "越久越不確定人在哪");
        assertTrue(intel.active(110 + 14 * 20, 0.25).isEmpty(), "約 14 秒後不再擋救援");
        assertTrue(intel.active(110 + 360, 0).isEmpty(), "18 秒後整筆忘掉");
    }

    @Test
    void dangerZonesKeepTheirOwnRadius() {
        TeamDangerZoneMap map = new TeamDangerZoneMap();
        map.add(new Vec3(0, 64, 0), 100, 12, 200);
        assertTrue(map.inside(11, 0, 150));
        assertFalse(map.inside(13, 0, 150));
        assertFalse(map.inside(0, 0, 301), "10 秒後解除");
        map.add(new Vec3(200, 64, 0), 100);
        assertTrue(map.inside(227, 0, 150), "一般交戰熱區 28 格");
        map.add(new Vec3(200, 64, 0), 120, 12, 200);
        assertTrue(map.inside(227, 0, 400), "小區域不能縮小或提早結束原本的熱區");
    }

    @Test
    void watchSectorsCoverAllSides() {
        for (int n = 2; n <= 4; n++) {
            for (int i = 0; i < n; i++) assertEquals(30f + i * 360f / n, TeamBlackboard.sectorOf(30f, i, n), 1e-3);
        }
    }
}
