package com.provinggrounds.core;

import com.provinggrounds.block.TacticalGlassVariant;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 戰術連接玻璃變體註冊完整性與 /pg migrate_glass 映射規則驗證。 */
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
    void externalConnectedGlassAndVanillaGlassMapWithoutAmbiguity() {
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "clear_glass")));
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass")));
        assertEquals(TacticalGlassVariant.TINTED,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "tinted_borderless_glass")));

        // 複合色名不得誤判成單詞色（light_gray != gray、light_blue != blue）
        assertEquals(TacticalGlassVariant.LIGHT_GRAY,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass_light_gray")));
        assertEquals(TacticalGlassVariant.GRAY,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass_gray")));
        assertEquals(TacticalGlassVariant.LIGHT_BLUE,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "clear_glass_light_blue")));
        assertEquals(TacticalGlassVariant.BLUE,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "clear_glass_blue")));
        assertEquals(TacticalGlassVariant.CYAN,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "scratched_glass_cyan")));

        // 原版整格玻璃映射
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "glass")));
        assertEquals(TacticalGlassVariant.TINTED,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "tinted_glass")));
        assertEquals(TacticalGlassVariant.RED,
            PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "red_stained_glass")));

        // 玻璃片
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass_pane")));
        assertEquals(TacticalGlassVariant.LIGHT_BLUE,
            PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("connectedglass", "clear_glass_light_blue_pane")));
        assertEquals(TacticalGlassVariant.CLEAR,
            PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("minecraft", "glass_pane")));
        assertEquals(TacticalGlassVariant.LIGHT_GRAY,
            PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("minecraft", "light_gray_stained_glass_pane")));
        assertNull(PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("minecraft", "iron_bars")));
        assertNull(PgGlassHelper.mapPaneBlockIdToVariant(new ResourceLocation("minecraft", "glass")));

        // 非整格玻璃片與非玻璃方塊應安全回傳 null
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass_pane")));
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "glass_pane")));
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "stone")));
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
