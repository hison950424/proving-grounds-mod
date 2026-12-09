package com.provinggrounds.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: CreativeDragDelete.java
 * 目的: 創造模式清單分頁的「按住左鍵掃過快捷欄 → 移入物品清單區 → 批次刪除」手勢判定（純邏輯，可單元測試）。
 *   - 只有「游標是空的、不按 Shift、在快捷欄格子上按下左鍵」才開始；按下那一格由原版拿到游標上。
 *   - 掃過其他有東西的快捷欄格子只做記號，不立刻刪；移進物品清單區才一起刪。
 *   - 沒移進清單區就放開：記號全部取消，那些格子的物品不動。
 */
public final class CreativeDragDelete {

    /** 清單分頁的物品格範圍（相對畫面左上角）：9 欄 × 5 列，每格 18，第一格在 (9, 18)。 */
    private static final int LIST_LEFT = 8, LIST_TOP = 17, LIST_RIGHT = LIST_LEFT + 9 * 18, LIST_BOTTOM = LIST_TOP + 5 * 18;

    private final Set<Integer> marked = new LinkedHashSet<>();
    private boolean active;

    public static boolean insideItemList(double relX, double relY) {
        return relX >= LIST_LEFT && relX < LIST_RIGHT && relY >= LIST_TOP && relY < LIST_BOTTOM;
    }

    /** 左鍵按下。hotbarSlot 是 0～8；不在快捷欄格子上傳 -1。 */
    public void press(int hotbarSlot, boolean cursorEmpty, boolean shift) {
        release();
        active = hotbarSlot >= 0 && cursorEmpty && !shift;
    }

    /** 拖曳中經過快捷欄格子。 */
    public void over(int hotbarSlot, boolean hasItem) {
        if (active && hotbarSlot >= 0 && hasItem) marked.add(hotbarSlot);
    }

    /** 拖曳中進入物品清單區：回傳要清空的快捷欄格子（游標上的物品由呼叫端一併清掉）。手勢繼續有效。 */
    public List<Integer> enterList() {
        List<Integer> out = new ArrayList<>(marked);
        marked.clear();
        return out;
    }

    public void release() {
        active = false;
        marked.clear();
    }

    public boolean active() {
        return active;
    }

    public boolean isMarked(int hotbarSlot) {
        return marked.contains(hotbarSlot);
    }
}
