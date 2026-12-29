package com.provinggrounds.modes.br;

import java.util.Locale;

/**
 * 檔案: RankLevel.java
 * 目的: 段位的「小階」（第 31 批，純顯示規則，不影響 RP 與升降段）：每個段位都切成一樣多的小階（{@link #STEPS}），戰神只有 1 階。
 *   每段 500 分，所以每小階剛好 100 分，讀條在每個段位走得一樣快（使用者定案）；畫面上是 0～99。
 *   勳章貼圖 textures/gui/rank/<key>.png（tools/make_rank_badges.py 產生）；改小階數只要改 STEPS 與腳本的 STEPS 再重跑。
 *   index：0＝青銅 1，最後一個＝戰神；step 從 1 起算。
 */
public record RankLevel(RankSystem.Tier tier, int step, int index) {

    /** 每個段位（戰神除外）幾小階；必須能整除每個段位的分數範圍（有單測）。 */
    public static final int STEPS = 5;
    /** 讀條一格的分數。 */
    public static final int FULL = 100;
    public static final int COUNT = countAll();

    public static int steps(RankSystem.Tier tier) { return tier == RankSystem.Tier.LEGEND ? 1 : STEPS; }

    /** 這個段位每一小階有多少 RP（戰神沒有上限，讀條每 100 分重跑一圈）。 */
    public static int size(RankSystem.Tier tier) {
        if (tier == RankSystem.Tier.LEGEND) return FULL;
        return (RankSystem.Tier.values()[tier.ordinal() + 1].minRp - tier.minRp) / STEPS;
    }

    public int size() { return size(tier); }

    private static int countAll() {
        int n = 0;
        for (RankSystem.Tier t : RankSystem.Tier.values()) n += steps(t);
        return n;
    }

    public static RankLevel forRp(int rp) {
        int safe = Math.max(0, rp);
        RankSystem.Tier tier = RankSystem.Tier.forRp(safe);
        int step = Math.min(steps(tier), (safe - tier.minRp) / size(tier) + 1);
        int index = step - 1;
        for (RankSystem.Tier t : RankSystem.Tier.values()) if (t.ordinal() < tier.ordinal()) index += steps(t);
        return new RankLevel(tier, step, index);
    }

    /** 這一小階的最低 RP。 */
    public int minRp() { return tier.minRp + (step - 1) * size(); }

    /** 戰神：沒有上限，直接顯示累積分。 */
    public boolean endless() { return tier == RankSystem.Tier.LEGEND; }

    /** 給玩家看的名稱，例如「黃金 3」、「戰神」。 */
    public String displayName() { return endless() ? tier.displayName : tier.displayName + " " + step; }

    /** 貼圖檔名，例如 gold_3。 */
    public String key() { return tier.name().toLowerCase(Locale.ROOT) + "_" + step; }

    public static String nameOf(int rp) { return forRp(rp).displayName(); }
}
