package com.provinggrounds.block;

import java.util.function.IntPredicate;

/**
 * 檔案: RopeLadderDamage.java
 * 目的: 戰術拋繩梯受擊規則（純函式，可單元測試）。整條繩梯共用頂端鉤爪的耐久，打中任何一節都扣在鉤爪上。
 */
public final class RopeLadderDamage {

    /** 整條繩梯共用的血量（存在頂端鉤爪的方塊狀態，區塊卸載、存檔都會保留）。 */
    public static final int MAX_HP = 50;

    /** 把「顯示傷害」（浮點）換成扣的血量：四捨五入，最少 1 點。 */
    public static int toHpDamage(float shownDamage) {
        if (Float.isNaN(shownDamage)) return 1;
        return Math.max(1, Math.round(shownDamage));
    }

    private RopeLadderDamage() {}

    /** 受擊後的耐久；0 代表打斷。 */
    public static int remainingHp(int hp, int damage) {
        return Math.max(0, hp - Math.max(1, damage));
    }

    /**
     * 從被打中的那一節往上找鉤爪，回傳往上幾格；找不到回傳 -1。
     * 參數是「往上 n 格是不是繩梯／是不是鉤爪」；中途不是繩梯就停（不跨到另一條）。
     */
    public static int anchorOffset(IntPredicate isLadderAbove, IntPredicate isAnchorAbove, int maxDrop) {
        for (int dy = 0; dy <= maxDrop; dy++) {
            if (!isLadderAbove.test(dy)) return -1;
            if (isAnchorAbove.test(dy)) return dy;
        }
        return -1;
    }
}
