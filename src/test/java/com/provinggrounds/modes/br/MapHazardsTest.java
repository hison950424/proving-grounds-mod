package com.provinggrounds.modes.br;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** 地圖危害對照：只有指定名稱的地圖有機制，經典等其他地圖沒有；沒開局時查詢一律為假。 */
class MapHazardsTest {

    @Test
    void kindByMapName() {
        assertEquals(MapHazards.Kind.TOXIC_WATER, MapHazards.kindOf("焦土廢城"));
        assertEquals(MapHazards.Kind.ACID_RAIN, MapHazards.kindOf(" 腐蝕之地 "));
        assertEquals(MapHazards.Kind.QUICKSAND, MapHazards.kindOf("赤砂帝國"));
        assertEquals(MapHazards.Kind.BLIZZARD, MapHazards.kindOf("極光要塞"));
        assertEquals(MapHazards.Kind.BELL, MapHazards.kindOf("緋櫻古城"));
        assertEquals(MapHazards.Kind.CASTLE, MapHazards.kindOf("山吹城"));
        assertEquals(MapHazards.Kind.CARGO, MapHazards.kindOf("鐵灣港城"));
        assertEquals(MapHazards.Kind.BALLOON, MapHazards.kindOf("萬象大陸"));
        for (String other : new String[] { "經典", "經典地圖", "霓虹深城", "", null }) {
            assertEquals(MapHazards.Kind.NONE, MapHazards.kindOf(other), String.valueOf(other));
        }
    }

    @Test
    void idleWhenNoMatch() {
        assertEquals(0, MapHazards.period());
        assertFalse(MapHazards.toxicWaterOn());
        assertFalse(MapHazards.quicksandOn());
        assertFalse(MapHazards.acidRaining());
        assertFalse(MapHazards.blizzardRaging());
        assertFalse(MapHazards.harmfulWeather());
    }
}
