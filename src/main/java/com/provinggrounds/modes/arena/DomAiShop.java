package com.provinggrounds.modes.arena;

import java.util.List;

/**
 * 檔案: DomAiShop.java
 * 目的: 佔點準備階段 AI 的購物規劃（純資料，可單測）。每次問一次「下一步買什麼」，買完再問，直到沒有事做就按準備。
 *       規則同真人：價格、攜帶上限（投擲物 2、補品 4 單位、電池依護甲）都走 {@link DomShop}。
 *       順序：先確保有 1 個小補品 → 護甲買得起的最高階（付完還留一個小補品錢，已有補品就不留）→ 修理損耗 →
 *       補品湊 2 單位 → 電池 2 個 → 投擲物 2 個 → 剩的錢補到補品 3 單位、電池 4 單位。
 * 執行者：伺服器（DomMode.aiPrepare）。
 */
public final class DomAiShop {

    private DomAiShop() {}

    public enum Kind { NONE, ARMOR, REPAIR, BUY }

    /** arg：ARMOR＝目標等級；BUY＝DomShop.Product 的順序；其他無意義。 */
    public record Action(Kind kind, int arg) {
        public static final Action NONE = new Action(Kind.NONE, 0);
    }

    /**
     * @param money    現有金錢
     * @param level    目前自己的護甲等級（0 無甲）
     * @param loss     護甲耐久上限損耗
     * @param throwU   身上投擲物單位數
     * @param healU    身上補品單位數
     * @param batU     身上電池單位數
     * @param throwPref 想買的投擲物（依喜好排序，最多取前兩種各一個）
     */
    public static Action next(int money, int level, double loss, int throwU, int healU, int batU, List<DomShop.Product> throwPref) {
        int cheapHeal = DomShop.Product.HEAL_SMALL.price;
        // 1. 至少一個補品
        if (healU < 1 && money >= cheapHeal && DomShop.fits(DomShop.Cat.HEAL, healU, 1, level)) return buy(DomShop.Product.HEAL_SMALL);
        // 2. 護甲：付得起的最高階（還沒有補品錢以外的保留金才有意義：已有補品就不留）
        int reserve = healU >= 2 ? 0 : cheapHeal;
        for (int target = 4; target > level || (target == level && target >= 1); target--) {
            int cost = DomShop.armorBuyCost(level, loss, target);
            if (cost > 0 && cost <= money - reserve) return new Action(Kind.ARMOR, target);
        }
        // 3. 修理（購買護甲時已一併修好；這裡是沒買新護甲但有損耗）
        if (level > 0) {
            int repair = DomShop.repairCost(loss);
            if (repair > 0 && repair <= money - reserve) return new Action(Kind.REPAIR, 0);
        }
        // 4. 補品湊 2 單位
        if (healU < 2 && canBuy(money, DomShop.Product.HEAL_SMALL, healU, level)) return buy(DomShop.Product.HEAL_SMALL);
        // 5. 電池 2 單位（沒護甲上限是 0，買不了）
        int batGoal = Math.min(DomShop.cap(DomShop.Cat.BATTERY, level), 2);
        if (batU < batGoal && canBuy(money, DomShop.Product.BATTERY_SMALL, batU, level)) return buy(DomShop.Product.BATTERY_SMALL);
        // 6. 投擲物
        if (throwU < DomShop.THROW_CAP) {
            for (DomShop.Product p : throwPref) {
                if (p.cat == DomShop.Cat.THROW && canBuy(money, p, throwU, level)) return buy(p);
            }
        }
        // 7. 剩的錢補到補品 3 單位、電池 4 單位
        if (healU < 3 && canBuy(money, DomShop.Product.HEAL_SMALL, healU, level)) return buy(DomShop.Product.HEAL_SMALL);
        int batMore = Math.min(DomShop.cap(DomShop.Cat.BATTERY, level), 4);
        if (batU < batMore && canBuy(money, DomShop.Product.BATTERY_SMALL, batU, level)) return buy(DomShop.Product.BATTERY_SMALL);
        return Action.NONE;
    }

    private static boolean canBuy(int money, DomShop.Product p, int heldUnits, int level) {
        return money >= p.price && DomShop.fits(p.cat, heldUnits, p.units, level);
    }

    private static Action buy(DomShop.Product p) { return new Action(Kind.BUY, p.ordinal()); }
}
