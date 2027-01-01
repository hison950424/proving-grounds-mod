package com.provinggrounds.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 霓虹深城棋盤街廓：32 棟樓、4 座廣場、佔地盒互不重疊、街道寬度與地圖範圍都合規（多個種子）。 */
class NeonGridTest {

    @Test
    void gridFitsForManySeeds() {
        BRMapPresets.Preset base = BRMapPresets.byKeyOrSize("neon");
        for (long s = 1; s <= 20; s++) {
            BRMapPresets.Preset p = base.withSeed(s * 7919L);
            NeonGrid.Layout l = NeonGrid.layout(p);
            assertEquals(32, l.towers().size(), "樓數 seed=" + s);
            assertEquals(4, l.plazas().size(), "廣場數 seed=" + s);
            assertTrue(l.fits(), "超出地圖範圍 seed=" + s + " r=" + NeonGrid.maxCornerRadius(l));
            for (int i = 0; i < l.towers().size(); i++) {
                for (int j = i + 1; j < l.towers().size(); j++) {
                    NeonGrid.Tower a = l.towers().get(i), b = l.towers().get(j);
                    boolean apart = a.maxX() + NeonGrid.GAP_STREET - 1 <= b.minX() || b.maxX() + NeonGrid.GAP_STREET - 1 <= a.minX()
                        || a.maxZ() + NeonGrid.GAP_STREET - 1 <= b.minZ() || b.maxZ() + NeonGrid.GAP_STREET - 1 <= a.minZ();
                    assertTrue(apart, "街道寬度不足 seed=" + s);
                }
            }
        }
    }
}
