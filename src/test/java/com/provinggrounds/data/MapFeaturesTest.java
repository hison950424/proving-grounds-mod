package com.provinggrounds.data;

import com.provinggrounds.modes.br.MapHazards;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 大地圖側欄「本地圖特色」文字（第 25 批）：數字讀自傳入的設定值，各種機制與沒機制的地圖都有合理內容。 */
class MapFeaturesTest {

    private static MapFeatures.Facts facts(String name, MapHazards.Kind kind, boolean on, boolean wasteland, int hot) {
        return new MapFeatures.Facts(name, 450, 230, kind, on,
            2.0,
            1.0, 180, 120, 240, 30, 8,
            2,
            1.5, 1, 200, 100, 300, 40, 6,
            3, 8,
            30, 60, 0.5,
            31, 151, 32, 46, 3, true,
            6, 11, 121, 12, 61.0, 91,
            0.65, wasteland, 0.75,
            60, 30, 10,
            hot, 72, 1.35, 3.0, 1.0);
    }

    private static String all(List<MapFeatures.Item> items) {
        StringBuilder sb = new StringBuilder();
        for (MapFeatures.Item i : items) sb.append(i.title()).append('｜').append(i.text()).append('\n');
        return sb.toString();
    }

    @Test
    void noHazardMapStillHasContent() {
        List<MapFeatures.Item> items = MapFeatures.describe(facts("經典", MapHazards.Kind.NONE, true, false, 0));
        assertEquals(4, items.size());
        String s = all(items);
        assertTrue(s.contains("沒有特殊的地圖環境機制"));
        assertTrue(s.contains("標準"));
        assertTrue(s.contains("65%"));
        assertTrue(s.contains("沒有物資熱點"));
        assertTrue(s.contains("Y=230"));
    }

    @Test
    void acidRainUsesConfiguredNumbers() {
        String s = all(MapFeatures.describe(facts("腐蝕之地", MapHazards.Kind.ACID_RAIN, true, false, 0)));
        assertTrue(s.contains("180～240"), s);   // 第一場：設定 180 + 隨機 0～60
        assertTrue(s.contains("120～240"), s);
        assertTrue(s.contains("30 秒"), s);
        assertTrue(s.contains("8 秒先預警"), s);
        assertTrue(s.contains("每秒受到 1 點"), s);
    }

    @Test
    void castleListsMechanismNumbers() {
        String s = all(MapFeatures.describe(facts("山吹城", MapHazards.Kind.CASTLE, true, false, 2)));
        assertTrue(s.contains("機關城") && s.contains("30 秒後自動打開") && s.contains("冷卻 60") && s.contains("50%"), s);
    }

    @Test
    void harborAndBalloonListNumbers() {
        String s = all(MapFeatures.describe(facts("鐵灣港城", MapHazards.Kind.CARGO, true, false, 0)));
        for (String t : new String[] { "貨輪靠港", "約 31 秒", "航行 32 秒", "3 個高階", "停 46 秒", "隔 151 秒" }) assertTrue(s.contains(t), t + "\n" + s);
        s = all(MapFeatures.describe(facts("萬象大陸", MapHazards.Kind.BALLOON, true, false, 0)));
        for (String t : new String[] { "6 座偵查氣球站", "上升 11 秒", "12 秒內", "半徑 121 格", "61 點耐久", "冷卻 91 秒" }) assertTrue(s.contains(t), t + "\n" + s);
    }

    @Test
    void blizzardShowsOptionalSlowOnlyWhenSet() {
        String s = all(MapFeatures.describe(facts("極光要塞", MapHazards.Kind.BLIZZARD, true, false, 0)));
        assertTrue(s.contains("1.5 點凍傷"), s);
        assertTrue(s.contains("降低約 15%"), s);
    }

    @Test
    void quicksandAndToxicWater() {
        assertTrue(all(MapFeatures.describe(facts("赤砂帝國", MapHazards.Kind.QUICKSAND, true, false, 0))).contains("降低約 30%"));
        assertTrue(all(MapFeatures.describe(facts("焦土廢城", MapHazards.Kind.TOXIC_WATER, true, true, 0))).contains("每秒受到 2 點"));
    }

    @Test
    void bellExplainsOneShotAndGlobalReveal() {
        String s = all(MapFeatures.describe(facts("緋櫻古城", MapHazards.Kind.BELL, true, false, 0)));
        assertTrue(s.contains("3 座鐘樓"), s);
        assertTrue(s.contains("損壞"), s);
        assertTrue(s.contains("8 秒"), s);
        assertTrue(s.contains("已敲響"), s);
    }

    @Test
    void hazardsOffIsStated() {
        String s = all(MapFeatures.describe(facts("緋櫻古城", MapHazards.Kind.BELL, false, false, 0)));
        assertTrue(s.contains("已關閉"), s);
    }

    @Test
    void wastelandIsLowerAndHotspotsRaiseRates() {
        MapFeatures.Facts f = facts("焦土廢城", MapHazards.Kind.TOXIC_WATER, true, true, 3);
        assertEquals(0.4875, MapFeatures.coldChance(f), 1e-9);
        assertEquals(Math.min(1.0, 0.4875 * 1.35), MapFeatures.hotChance(f), 1e-9);
        assertEquals(0.10, MapFeatures.highShare(f, false), 1e-9);   // 60/30/10
        assertEquals(30.0 / 120.0, MapFeatures.highShare(f, true), 1e-9);
        String s = all(MapFeatures.describe(f));
        assertTrue(s.contains("偏低"), s);
        assertTrue(s.contains("共 3 處"), s);
        assertTrue(s.contains("提高到約 25%"), s);
    }

    /** 第 34 批：加密過的地圖說明點位倍數，出箱率與其他區域相同；焦土廢城仍乘稀缺倍率。 */
    @Test
    void denseHotspotsStateRatioAndSameChance() {
        MapFeatures.Facts o = facts("萬象大陸", MapHazards.Kind.BALLOON, true, false, 3);
        assertFalse(all(MapFeatures.describe(o)).contains("加密"));
        String s = all(MapFeatures.describe(dense(false)));
        assertTrue(s.contains("加密到約 2 倍，每個點約 65% 會出箱（與其他區域相同）"), s);
        assertTrue(s.contains("提高到約 25%"), s);
        s = all(MapFeatures.describe(dense(true)));
        assertTrue(s.contains("加密到約 2 倍，每個點約 49% 會出箱（與其他區域相同）"), s);
    }

    private static MapFeatures.Facts dense(boolean wasteland) {
        return new MapFeatures.Facts("焦土廢城", 450, 230, MapHazards.Kind.NONE, true, 2.0, 1.0, 180, 120, 240, 30, 8, 2, 1.5, 1, 200, 100, 300, 40, 6,
            3, 8, 30, 60, 0.5, 31, 151, 32, 46, 3, true, 6, 11, 121, 12, 61.0, 91, 0.65, wasteland, 0.75, 60, 30, 10, 3, 72, 1.0, 3.0, 2.0);
    }

    @Test
    void landmarksOnlyForSpecificMaps() {
        var neon = MapFeatures.landmarks("霓虹深城", 6.0, 7.0);
        assertEquals(2, neon.size());
        assertTrue(neon.get(0).title().contains("滑索"));
        assertTrue(neon.get(1).text().contains("6 格／秒") && neon.get(1).text().contains("停 7 秒"));
        assertEquals(1, MapFeatures.landmarks("焦土廢城", 6.0, 7.0).size());
        assertTrue(MapFeatures.landmarks("經典", 6.0, 7.0).isEmpty());
        assertTrue(MapFeatures.landmarks(null, 6.0, 7.0).isEmpty());
    }

    @Test
    void numberFormatting() {
        assertEquals("65%", MapFeatures.pct(0.65));
        assertEquals("2.5%", MapFeatures.pct(0.025));
        assertEquals("2", MapFeatures.num(2.0));
        assertEquals("1.5", MapFeatures.num(1.5));
    }
}
