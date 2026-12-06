package com.provinggrounds.core;

import com.provinggrounds.block.TacticalGlassVariant;
import net.minecraft.resources.ResourceLocation;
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

        // 非整格玻璃片與非玻璃方塊應安全回傳 null
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("connectedglass", "borderless_glass_pane")));
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "glass_pane")));
        assertNull(PgGlassHelper.mapBlockIdToVariant(new ResourceLocation("minecraft", "stone")));
    }
}
