package com.provinggrounds.modes.arena;

/**
 * 檔案: DomShop.java
 * 目的: 佔點商店的規則（純資料與計算，不碰 Minecraft，伺服器、客戶端、測試共用）。
 *   - 商品：五種投擲物 300、小電池 200、大電池 400、小補品 150、大補品 300；護甲 白 300／藍 800／紫 1500／紅 2500。
 *   - 持有上限（購買與撿取都算）：投擲物 2；補品 4 單位（大＝2 單位、小＝1 單位）；電池單位依護甲等級（無甲 0、白 4、藍 6、紫 8、紅 10）。
 *   - 護甲耐久上限：每次死亡扣 15，最多扣到一半；修理每 15 點 200。
 */
public final class DomShop {

    private DomShop() {}

    /** 商品分類（持有上限以分類計算）。 */
    public enum Cat { THROW, BATTERY, HEAL }

    /** 商品；units 是占上限的單位數（大電池、大補品 = 2）。順序會寫進封包，只能往後加。 */
    public enum Product {
        FRAG("provinggrounds:frag_grenade", "破片手榴彈", 300, Cat.THROW, 1),
        IMPACT("provinggrounds:impact_grenade", "瞬爆手榴彈", 300, Cat.THROW, 1),
        SMOKE("provinggrounds:smoke_grenade", "煙霧彈", 300, Cat.THROW, 1),
        FLASH("provinggrounds:flash_grenade", "閃光彈", 300, Cat.THROW, 1),
        INCENDIARY("provinggrounds:incendiary_grenade", "燃燒彈", 300, Cat.THROW, 1),
        BATTERY_SMALL("provinggrounds:armor_battery", "小型護甲電池", 200, Cat.BATTERY, 1),
        BATTERY_LARGE("provinggrounds:armor_battery_large", "大型護甲電池", 400, Cat.BATTERY, 2),
        HEAL_SMALL("provinggrounds:medical_bandage", "繃帶（小補品）", 150, Cat.HEAL, 1),
        HEAL_LARGE("provinggrounds:medical_syringe", "治療針（大補品）", 300, Cat.HEAL, 2);

        public final String itemId, label;
        public final int price, units;
        public final Cat cat;

        Product(String itemId, String label, int price, Cat cat, int units) {
            this.itemId = itemId;
            this.label = label;
            this.price = price;
            this.cat = cat;
            this.units = units;
        }

        public static Product byIndex(int i) {
            Product[] all = values();
            return i < 0 || i >= all.length ? null : all[i];
        }
    }

    public static final int THROW_CAP = 2, HEAL_CAP = 4;
    private static final int[] BATTERY_CAP = { 0, 4, 6, 8, 10 };
    private static final int[] ARMOR_PRICE = { 0, 300, 800, 1500, 2500 };
    public static final String[] ARMOR_NAMES = { "無甲", "白甲（30）", "藍甲（45）", "紫甲（60）", "紅甲（75）" };
    /** 各階護甲的胸甲護盾（與 EvoShieldSystem.Tier 一致；耐久上限損耗用）。 */
    private static final double[] ARMOR_MAX = { 0, 30, 45, 60, 75 };

    /** 每次死亡扣的耐久上限、修理單位與單價。 */
    public static final double LOSS_PER_DEATH = 15;
    public static final double REPAIR_BLOCK = 15;
    public static final int REPAIR_PRICE = 200;

    /** 準備階段剩餘幾秒以內不能按準備、取消準備。 */
    public static final int READY_LOCK_SECONDS = 3;
    /** 全員準備後倒數幾秒開打；準備鈕冷卻 tick。 */
    public static final int READY_COUNTDOWN_TICKS = 3 * 20, READY_COOLDOWN_TICKS = 10;

    private static int clampLevel(int level) { return Math.max(0, Math.min(4, level)); }

    public static int armorPrice(int level) { return ARMOR_PRICE[clampLevel(level)]; }

    public static double armorMax(int level) { return ARMOR_MAX[clampLevel(level)]; }

    /** 這個分類在這個護甲等級下的持有上限（單位）。 */
    public static int cap(Cat c, int armorLevel) {
        return switch (c) {
            case THROW -> THROW_CAP;
            case HEAL -> HEAL_CAP;
            case BATTERY -> BATTERY_CAP[clampLevel(armorLevel)];
        };
    }

    /** 再多拿 units 單位會不會超過上限。 */
    public static boolean fits(Cat c, int heldUnits, int addUnits, int armorLevel) {
        return heldUnits + addUnits <= cap(c, armorLevel);
    }

    /** 耐久上限最多能被扣掉多少（該階護甲的一半）。 */
    public static double lossLimit(int armorLevel) { return armorMax(armorLevel) / 2.0; }

    /** 死亡後的耐久上限損耗（每次 15，不超過一半；沒有護甲不扣）。 */
    public static double lossAfterDeath(double loss, int armorLevel) {
        if (armorLevel <= 0) return 0;
        return Math.min(lossLimit(armorLevel), Math.max(0, loss) + LOSS_PER_DEATH);
    }

    /** 修理費：每 15 點 200（不足 15 點也算一個單位）。 */
    public static int repairCost(double loss) {
        if (loss <= 1e-6) return 0;
        return (int) Math.ceil(loss / REPAIR_BLOCK - 1e-9) * REPAIR_PRICE;
    }

    /**
     * 買護甲要付的錢：升級付差價並一併修好；同階有損耗時重買＝付原價（含修理）；降階或同階全新不能買（回傳 -1）。
     */
    public static int armorBuyCost(int current, double loss, int target) {
        current = clampLevel(current);
        target = clampLevel(target);
        if (target <= 0 || target < current) return -1;
        if (target == current) return loss > 1e-6 ? armorPrice(target) : -1;
        return armorPrice(target) - armorPrice(current);
    }

    /**
     * 超過電池上限時要收回的電池：先收大的（每個 2 單位），再收小的；
     * 剩 1 單位的超額而只剩大電池時再多收一個大的。回傳 { 小, 大 }。
     */
    public static int[] batteryRemoval(int small, int large, int cap) {
        int excess = small + 2 * large - cap;
        if (excess <= 0) return new int[] { 0, 0 };
        int removeLarge = Math.min(large, excess / 2);
        excess -= 2 * removeLarge;
        int removeSmall = Math.min(small, excess);
        excess -= removeSmall;
        if (excess > 0 && large - removeLarge > 0) removeLarge++;
        return new int[] { removeSmall, removeLarge };
    }
}
