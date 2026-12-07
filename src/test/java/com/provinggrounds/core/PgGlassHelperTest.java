package com.provinggrounds.core;

import com.provinggrounds.block.TacticalGlassVariant;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 AZ Stage 1：原生戰術連接玻璃變體註冊完整性與 /pg migrate_glass 映射規則驗證。 */
final class PgGlassHelperTest {

    @Test
    void tacticalGlassVariantsCoverClearTintedAndAllSixteenDyeColorsUniquely() {
        assertEquals(18, TacticalGlassVariant.values().length);
        Set<String> ids = new HashSet<>();
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            assertTrue(ids.add(v.id), "重複方塊 ID: " + v.id);
            assertTrue(v.id.startsWith("tactical_") && v.id.endsWith("_glass"));
        }
    }

    @Test
    void vanillaGlassMapsWithoutAmbiguity() {
        // 原版整格玻璃映射
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("glass")));
        assertEquals(TacticalGlassVariant.TINTED,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("tinted_glass")));
        assertEquals(TacticalGlassVariant.RED,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("red_stained_glass")));
        assertEquals(TacticalGlassVariant.LIGHT_GRAY,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("light_gray_stained_glass")));
        assertEquals(TacticalGlassVariant.GRAY,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("gray_stained_glass")));
        assertEquals(TacticalGlassVariant.LIGHT_BLUE,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("light_blue_stained_glass")));
        assertEquals(TacticalGlassVariant.BLUE,
            PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("blue_stained_glass")));

        // 非整格玻璃片與非玻璃方塊應於 mapBlockIdToVariant 回傳 null，並於 mapPaneBlockIdToVariant 正確映射
        assertNull(PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("glass_pane")));
        assertNull(PgGlassHelper.mapBlockIdToVariant(Identifier.withDefaultNamespace("stone")));

        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapPaneBlockIdToVariant(Identifier.withDefaultNamespace("glass_pane")));
        assertEquals(TacticalGlassVariant.RED,
            PgGlassHelper.mapPaneBlockIdToVariant(Identifier.withDefaultNamespace("red_stained_glass_pane")));
        assertEquals(TacticalGlassVariant.LIGHT_BLUE,
            PgGlassHelper.mapPaneBlockIdToVariant(Identifier.withDefaultNamespace("light_blue_stained_glass_pane")));
        assertNull(PgGlassHelper.mapPaneBlockIdToVariant(Identifier.withDefaultNamespace("iron_bars")));
    }

    @Test
    void meleeReachRespectsExactTwoPointTwoFiveBlockSurfaceDistance() {
        // 目標方塊在 (10, 64, 10) -> AABB [10..11, 64..65, 10..11]
        assertTrue(PgGlassHelper.isWithinBlockReach(10.5, 64.5, 7.75, 10, 64, 10, 2.25));
        assertFalse(PgGlassHelper.isWithinBlockReach(10.5, 64.5, 7.74, 10, 64, 10, 2.25));
        // 斜對角至最近角點 (10, 64, 10)：distance = sqrt(1.5^2 + 1.5^2 + 0) ≈ 2.121 <= 2.25
        assertTrue(PgGlassHelper.isWithinBlockReach(8.5, 62.5, 10.5, 10, 64, 10, 2.25));
        // 身處方塊內部時距離為 0
        assertTrue(PgGlassHelper.isWithinBlockReach(10.3, 64.7, 10.2, 10, 64, 10, 2.25));
        assertFalse(PgGlassHelper.isWithinBlockReach(10.5, 64.5, 10.5, 10, 64, 10, -0.1));
    }
}
