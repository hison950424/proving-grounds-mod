package com.provinggrounds.ui;

import net.minecraft.world.inventory.Slot;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V067CreativeInventoryTest.java  目的: 創造模式拖曳批次刪除手勢、特殊物品欄點擊修正的前提。 */
class V067CreativeInventoryTest {

    private static final String SCREEN = "net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen";

    @Test
    void sweptSlotsAreDeletedOnlyAfterEnteringList() {
        CreativeDragDelete g = new CreativeDragDelete();
        g.press(0, true, false);
        g.over(1, true);
        g.over(2, false); // 空格不記
        g.over(3, true);
        g.over(1, true);  // 同一格只記一次
        assertTrue(g.isMarked(1));
        assertEquals(List.of(1, 3), g.enterList());
        assertTrue(g.active(), "還按著：可以回快捷欄繼續掃");
        g.over(4, true);
        assertEquals(List.of(4), g.enterList());
    }

    @Test
    void releaseOutsideListKeepsItems() {
        CreativeDragDelete g = new CreativeDragDelete();
        g.press(0, true, false);
        g.over(1, true);
        g.release();
        assertFalse(g.active());
        assertEquals(List.of(), g.enterList());
    }

    @Test
    void gestureNeedsEmptyCursorHotbarStartAndNoShift() {
        CreativeDragDelete g = new CreativeDragDelete();
        g.press(0, false, false); // 游標拿著東西
        assertFalse(g.active());
        g.press(0, true, true);   // Shift 交給 ShiftDragMove
        assertFalse(g.active());
        g.press(-1, true, false); // 不是從快捷欄開始
        assertFalse(g.active());
        g.over(1, true);
        assertEquals(List.of(), g.enterList());
    }

    @Test
    void itemListAreaExcludesHotbarAndScrollbar() {
        assertTrue(CreativeDragDelete.insideItemList(9, 18));
        assertTrue(CreativeDragDelete.insideItemList(169, 106));
        assertFalse(CreativeDragDelete.insideItemList(9, 112), "快捷欄列");
        assertFalse(CreativeDragDelete.insideItemList(180, 50), "捲軸");
        assertFalse(CreativeDragDelete.insideItemList(50, 8), "搜尋框");
    }

    /**
     * mixins.json 是 required=false、注入失敗不會報錯，所以在這裡守住：目標方法與包裝格欄位還在。
     * 單元測試以專用伺服器啟動，客戶端 mixin 不會套用，「真的注入成功」只能實機確認。
     */
    @Test
    void vanillaCreativeMenuStillHasWhatTheFixHooks() throws Exception {
        ClassLoader cl = getClass().getClassLoader();
        Class<?> menu = Class.forName(SCREEN + "$ItemPickerMenu", false, cl);
        assertNotNull(menu.getDeclaredMethod("canDragTo", Slot.class));
        Class<?> wrapper = Class.forName(SCREEN + "$SlotWrapper", false, cl);
        assertEquals(Slot.class, wrapper.getDeclaredField("target").getType());
        assertNotNull(wrapper.getDeclaredConstructor(Slot.class, int.class, int.class, int.class));
    }

    @Test
    void mixinIsRegisteredClientOnly() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("provinggrounds.mixins.json")) {
            assertNotNull(in);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(json.indexOf("\"CreativePickerMenuMixin\"") > json.indexOf("\"client\""));
        }
    }
}
