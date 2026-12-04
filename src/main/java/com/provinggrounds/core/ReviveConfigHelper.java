package com.provinggrounds.core;

/**
 * 檔案: ReviveConfigHelper.java
 * 目的: 隊友扶起所需時間的唯一來源（計畫書 V-04）：大逃殺 160 tick（8 秒），其他有倒地的模式
 *       （團隊死鬥、槍王之王、佔點、迷你死鬥）= 大逃殺的 2/3 = 107 tick（5.35 秒）。玩家與 AI 共用。
 *       不讀設定檔：舊設定檔裡的秒數不會讓新規則失效。
 */
public final class ReviveConfigHelper {

    public static final int BR_TICKS = 160;
    public static final int OTHER_TICKS = (int) Math.round(BR_TICKS * 2.0 / 3.0); // 107

    private ReviveConfigHelper() {}

    public static int getReviveDurationTicks(GameManager.GameMode mode) {
        return mode == GameManager.GameMode.BATTLE_ROYALE ? BR_TICKS : OTHER_TICKS;
    }
}
