package com.provinggrounds.achieve;

import com.provinggrounds.data.PlayerDataManager;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: AchievementsTest.java　目的: 成就清單與進度規則（第 35 批）。 */
class AchievementsTest {

    @Test
    void catalogIsWellFormed() {
        for (AchMode m : AchMode.values()) {
            assertFalse(AchCatalog.of(m).isEmpty());
            Set<String> names = new HashSet<>(); // 同一分頁裡名稱不重複
            for (AchCatalog.Series s : AchCatalog.of(m)) {
                int last = 0;
                for (AchCatalog.Tier t : s.tiers()) {
                    assertTrue(t.goal() > last, t.id());
                    last = t.goal();
                    assertTrue(names.add(t.name()), m.key + " 名稱重複：" + t.name());
                    assertFalse(s.describe(t).contains("{"), t.id());
                    assertTrue(t.id().length() <= 64);
                    assertSame(t, AchCatalog.tier(t.id()).tier());
                }
            }
        }
    }

    @Test
    void tenTierNamesGoalsAndXp() {
        AchCatalog.Series s = AchCatalog.series(AchMode.BR, AchCatalog.KILLS);
        assertEquals(10, s.tiers().size());
        assertEquals("百人斬 I", s.tiers().get(0).name());
        assertEquals("千人屠 III", s.tiers().get(5).name());
        assertEquals("戰場死神 I", s.tiers().get(6).name());
        assertEquals(30000, s.tiers().get(9).goal());
        assertEquals(List.of(100, 100, 100, 100, 300, 200, 200, 200, 200, 1000), s.tiers().stream().map(AchCatalog.Tier::xp).toList());
        assertEquals(50, AchCatalog.series(AchMode.TDM, AchCatalog.KILL_ASSISTS).tiers().get(0).goal());
        assertEquals("永世帝王", AchCatalog.series(AchMode.BR, AchCatalog.WINS).tiers().get(9).name());
    }

    @Test
    void unobtainableOnesAreLeftOut() {
        assertNull(AchCatalog.series(AchMode.GK, AchCatalog.KILL_ASSISTS));
        assertNull(AchCatalog.series(AchMode.MINI, AchCatalog.KNOCK_ASSISTS));
        assertNull(AchCatalog.series(AchMode.MINI, AchCatalog.SCARED));
        assertNull(AchCatalog.series(AchMode.TDM, AchCatalog.LONGSHOT));
        assertNull(AchMode.GK.ranked());
    }

    @Test
    void unlocksOnceAndKeepsAfterReset() {
        AchProgress p = new AchProgress();
        AchCatalog.Series s = AchCatalog.series(AchMode.BR, AchCatalog.WIN_STREAK);
        for (int i = 0; i < 4; i++) assertTrue(p.add(s, 1).isEmpty());
        assertEquals("勢如破竹", p.add(s, 1).get(0).name());
        p.set(s, 0); // 連勝中斷
        assertEquals(0, p.value(s));
        assertTrue(p.unlocked(s.tiers().get(0)));
        assertTrue(p.set(s, 5).isEmpty()); // 不會重複解鎖、重複給經驗
        assertEquals(2, p.set(s, 20).size()); // 一次跨兩階
    }

    @Test
    void bestOnlyGoesUp() {
        AchProgress p = new AchProgress();
        AchCatalog.Series s = AchCatalog.series(AchMode.BR, AchCatalog.LONGSHOT);
        assertEquals(1, p.best(s, 180).size());
        assertTrue(p.best(s, 90).isEmpty());
        assertEquals(180, p.value(s));
    }

    @Test
    void savedWithPlayerStatsAndOldSavesStartFromZero() {
        PlayerDataManager.PlayerStats st = new PlayerDataManager.PlayerStats();
        AchCatalog.Series s = AchCatalog.series(AchMode.GK, AchCatalog.KNIFE);
        st.ach.add(s, 30);
        PlayerDataManager.PlayerStats back = PlayerDataManager.PlayerStats.load(st.save());
        assertEquals(30, back.ach.value(s));
        assertEquals(2, back.ach.unlockedCount());
        assertEquals(0, PlayerDataManager.PlayerStats.load(new CompoundTag()).ach.unlockedCount());
    }
}
