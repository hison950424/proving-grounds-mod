package com.provinggrounds.modes.br;

import net.minecraft.ChatFormatting;

/**
 * 檔案: RankSystem.java
 * 目的: 競技排位的段位與積分（RP）計算規則（純函式，有單元測試）。
 *   - 大逃殺競技：四種獨立排位（單排／雙排／三排／四排）。
 *   - 團隊死鬥競技、佔點競技：各自一條排位（Track），兩隊對戰（勝／平／敗）。
 *   - 7 大段位：青銅(0)、白銀(500)、黃金(1000)、白金(1500)、鑽石(2000)、大師(2500)、戰神(3000+)，每段 500 分＝5 小階（RankLevel）；
 *     入場門票依序為 0 / 10 / 20 / 30 / 40 / 50 / 60，且降段有 1 場保護。
 *   大逃殺：
 *     - 自適應本場總隊數：>= 4 隊為 100% 正常積分；3 隊 75%；2 隊 50%；<= 1 隊不計分。
 *     - 名次分：第 1 名 +80、第 2 名 +45、前 50% +20、後半段 0。
 *     - 戰鬥分：擊殺 +12、助攻 +6（基礎上限 72），進前 50% ×1.25、吃雞 ×1.5。
 *   兩隊對戰（死鬥、佔點）：
 *     - 勝負分：勝 +60、平 +25、敗 0。
 *     - 戰鬥分：擊殺 +2、助攻 +1（上限 40），勝方 ×1.25（每場擊殺數遠多於大逃殺，所以係數小）。
 *     - 同樣扣段位門票、同樣有降段保護。
 *   中途退出（任何競技）：算敗場、沒有戰鬥分，另外再扣 {@link #ABANDON_PENALTY} 分。
 */
public final class RankSystem {

    public enum Queue {
        SOLO(1, "solo", "單排"),
        DUO(2, "duo", "雙排"),
        TRIO(3, "trio", "三排"),
        SQUAD(4, "squad", "四排");

        public final int teamSize;
        public final String key;
        public final String displayName;

        Queue(int teamSize, String key, String displayName) {
            this.teamSize = teamSize;
            this.key = key;
            this.displayName = displayName;
        }

        public static Queue byOrdinal(int ord) {
            Queue[] all = values();
            return (ord >= 0 && ord < all.length) ? all[ord] : SOLO;
        }
    }

    /** 兩隊對戰模式的排位（存檔鍵與大逃殺四種排位不會重複）。 */
    public enum Track {
        TDM("tdm", "團隊死鬥"),
        DOM("dom", "佔點");

        public final String key;
        public final String displayName;

        Track(String key, String displayName) {
            this.key = key;
            this.displayName = displayName;
        }
    }

    /** 兩隊對戰的結果。 */
    public enum Result { WIN, DRAW, LOSS }

    public enum Tier {
        BRONZE("青銅", 0, 0, ChatFormatting.GOLD),
        SILVER("白銀", 500, 10, ChatFormatting.GRAY),
        GOLD("黃金", 1000, 20, ChatFormatting.YELLOW),
        PLATINUM("白金", 1500, 30, ChatFormatting.AQUA),
        DIAMOND("鑽石", 2000, 40, ChatFormatting.BLUE),
        MASTER("大師", 2500, 50, ChatFormatting.LIGHT_PURPLE),
        LEGEND("戰神", 3000, 60, ChatFormatting.RED);

        public final String displayName;
        public final int minRp;
        public final int entryFee;
        public final ChatFormatting color;

        Tier(String displayName, int minRp, int entryFee, ChatFormatting color) {
            this.displayName = displayName;
            this.minRp = minRp;
            this.entryFee = entryFee;
            this.color = color;
        }

        public static Tier forRp(int rp) {
            Tier[] all = values();
            for (int i = all.length - 1; i >= 0; i--) {
                if (rp >= all[i].minRp) return all[i];
            }
            return BRONZE;
        }
    }

    /** queue 只有大逃殺有（兩隊對戰是 null）；label 是給玩家看的排位名稱。 */
    public record MatchDelta(
        Queue queue,
        String label,
        int beforeRp,
        int afterRp,
        int delta,
        int placementScore,
        int combatScore,
        int entryFee,
        double teamScale,
        Tier beforeTier,
        Tier afterTier,
        boolean shieldUsed,
        boolean nextShield,
        int abandonPenalty
    ) {}

    /** 中途退出另外扣的分數。 */
    public static final int ABANDON_PENALTY = 20;
    /** 兩隊對戰：勝／平分數、每擊殺／助攻分數、戰鬥分上限、勝方倍率。 */
    public static final int DUEL_WIN = 60, DUEL_DRAW = 25, DUEL_KILL = 2, DUEL_ASSIST = 1, DUEL_COMBAT_CAP = 40;
    public static final double DUEL_WIN_COMBAT_MULT = 1.25;

    private RankSystem() {}

    /** 依本場總隊數決定積分係數：4 隊以上 100%、3 隊 75%、2 隊 50%、1 隊以下不計分。 */
    public static double teamScale(int totalTeams) {
        if (totalTeams >= 4) return 1.0;
        if (totalTeams == 3) return 0.75;
        if (totalTeams == 2) return 0.50;
        return 0.0;
    }

    public static MatchDelta calculate(Queue queue, int currentRp, boolean demotionShield,
                                       int place, int totalTeams, int kills, int assists) {
        return calculate(queue, currentRp, demotionShield, place, totalTeams, kills, assists, false);
    }

    /** abandoned＝中途退出：名次視為最後一名、沒有戰鬥分，再扣退出懲罰。 */
    public static MatchDelta calculate(Queue queue, int currentRp, boolean demotionShield,
                                       int place, int totalTeams, int kills, int assists, boolean abandoned) {
        int safeRp = Math.max(0, currentRp);
        Tier before = Tier.forRp(safeRp);
        double scale = teamScale(totalTeams);
        if (scale <= 0.0) {
            return new MatchDelta(queue, queue.displayName, safeRp, safeRp, 0, 0, 0, 0, 0.0, before, before, false, demotionShield, 0);
        }
        if (abandoned) {
            place = Math.max(place, totalTeams);
            kills = 0;
            assists = 0;
        }

        boolean topHalf = place <= (totalTeams + 1) / 2;
        int rawPlace = place == 1 ? 80 : place == 2 ? 45 : topHalf ? 20 : 0;
        int baseCombat = Math.min(72, Math.max(0, kills) * 12 + Math.max(0, assists) * 6);
        double combatMult = place == 1 ? 1.5 : topHalf ? 1.25 : 1.0;
        int rawCombat = (int) Math.round(baseCombat * combatMult);

        int scaledPlace = abandoned ? 0 : (int) Math.round(rawPlace * scale);
        int scaledCombat = (int) Math.round(rawCombat * scale);
        int entryFee = (int) Math.round(before.entryFee * scale);
        return settle(queue, queue.displayName, safeRp, demotionShield, before, scale,
            scaledPlace, scaledCombat, entryFee, abandoned ? ABANDON_PENALTY : 0);
    }

    /**
     * 兩隊對戰（團隊死鬥、佔點）結算。result 是這位玩家自己隊伍的結果；abandoned＝中途退出，一律當敗場。
     */
    public static MatchDelta calculateDuel(Track track, int currentRp, boolean demotionShield,
                                           Result result, int kills, int assists, boolean abandoned) {
        int safeRp = Math.max(0, currentRp);
        Tier before = Tier.forRp(safeRp);
        Result r = abandoned ? Result.LOSS : result;
        int place = r == Result.WIN ? DUEL_WIN : r == Result.DRAW ? DUEL_DRAW : 0;
        int combat = 0;
        if (!abandoned) {
            int base = Math.min(DUEL_COMBAT_CAP, Math.max(0, kills) * DUEL_KILL + Math.max(0, assists) * DUEL_ASSIST);
            combat = r == Result.WIN ? (int) Math.round(base * DUEL_WIN_COMBAT_MULT) : base;
        }
        return settle(null, track.displayName + "競技", safeRp, demotionShield, before, 1.0,
            place, combat, before.entryFee, abandoned ? ABANDON_PENALTY : 0);
    }

    /** 共用：把分數加總、扣門票與退出懲罰、處理降段保護。 */
    private static MatchDelta settle(Queue queue, String label, int safeRp, boolean demotionShield, Tier before, double scale,
                                     int scaledPlace, int scaledCombat, int entryFee, int penalty) {
        int rawDelta = scaledPlace + scaledCombat - entryFee - penalty;
        int afterRp = Math.max(0, safeRp + rawDelta);
        boolean shieldUsed = false;
        boolean nextShield = demotionShield;

        if (before.minRp > 0 && afterRp < before.minRp) {
            if (demotionShield) {
                afterRp = before.minRp;
                shieldUsed = true;
                nextShield = false;
            } else {
                // 正式降段後，新段位重新獲得 1 場降段保護
                nextShield = true;
            }
        } else if (afterRp > before.minRp) {
            // 只要分數高於目前段位底線（含升段），降段保護就緒
            nextShield = true;
        }

        Tier after = Tier.forRp(afterRp);
        if (after.ordinal() > before.ordinal()) {
            nextShield = true;
        }
        int actualDelta = afterRp - safeRp;
        return new MatchDelta(queue, label, safeRp, afterRp, actualDelta, scaledPlace, scaledCombat, entryFee, scale,
            before, after, shieldUsed, nextShield, penalty);
    }
}
