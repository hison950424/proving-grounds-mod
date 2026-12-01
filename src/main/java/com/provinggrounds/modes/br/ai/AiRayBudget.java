package com.provinggrounds.modes.br.ai;

/**
 * 檔案: AiRayBudget.java
 * 目的: 每位 AI 每 tick 的射線預算（[battle_royale.ai] cover_ray_budget_per_tick，預設 12 條）。
 *   掩體搜尋、倒地完整遮蔽尋點、打法高點掃描在花完之後把剩下的候選點順延到下一 tick。
 *   一個候選點一旦開始檢查就檢查完，所以最多只會超出最後那一點需要的幾條。
 */
final class AiRayBudget {

    private long tick = -1;
    private int used;

    private void roll(long now) {
        if (now != tick) {
            tick = now;
            used = 0;
        }
    }

    /** 這 tick 還能不能開始檢查下一個候選點。 */
    boolean available(long now) {
        roll(now);
        return used < AiConfig.rayBudget();
    }

    void spend(long now, int rays) {
        roll(now);
        used += rays;
    }
}
