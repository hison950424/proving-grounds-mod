package com.provinggrounds.core;

import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;

import javax.annotation.Nullable;

/**
 * 檔案: CompetitiveRules.java
 * 目的: 「競技模式」的共用規則入口（大逃殺、團隊死鬥、佔點三個模式都有競技）。
 *   - active()：現在有沒有一場競技對局正在進行（大大逃殺或團隊模式）；特殊道具、AI 強度等一律問這裡。
 *   - teamBalanceError：團隊死鬥／佔點競技開局前的兩隊人數檢查（純函式，可單測）。
 *   之後的「競技經驗值兩倍」「競技成就」要判斷這局是不是競技，也問 active()（或各模式的 isCompetitiveActive）。
 * 執行者：伺服器（也在客戶端單人測試時的整合伺服器上）。
 */
public final class CompetitiveRules {

    private CompetitiveRules() {}

    /** 目前正在進行的是競技對局（大逃殺競技，或團隊死鬥／佔點競技）。 */
    public static boolean active() {
        return BattleRoyaleMode.get().isCompetitiveActive() || ArenaManager.isCompetitiveActive();
    }

    /** 啟動時把檢查接給 AI 強度解析（它不能直接依賴遊戲模式類別，單元測試才載得起來）。 */
    public static void install() {
        com.provinggrounds.modes.br.ai.AiDifficultyResolver.setCompetitiveCheck(CompetitiveRules::active);
    }

    /**
     * 兩隊人數檢查。red／blue＝已經選好隊的人數，free＝還沒分隊的人數（真人未分隊＋AI；開局時會平均補到人少的那隊）。
     * 規則：總人數至少 2 人、必須是偶數，而且已選隊的人數差不能超過未分隊的人數（否則補不平）。
     * 回傳 null＝可以開始；否則回傳要顯示給管理員的原因。
     */
    @Nullable
    public static String teamBalanceError(int red, int blue, int free) {
        int total = red + blue + free;
        if (total < 2) return "競技模式至少要 2 人（可以開啟 AI 補人數）。";
        if (total % 2 != 0) {
            return "競技模式兩隊人數必須相同：目前共 " + total + " 人（紅 " + red + "、藍 " + blue + "、未分隊／AI " + free + "），請增減 1 位（可用 AI 補）。";
        }
        int gap = Math.abs(red - blue);
        if (gap > free) {
            String more = red > blue ? "紅" : "藍";
            return "競技模式兩隊人數必須相同：" + more + "隊比另一隊多 " + gap + " 人，請調整隊伍或加入 AI（AI 會補到人少的那隊）。";
        }
        return null;
    }
}
