package com.provinggrounds.modes.br.ai;

/**
 * 檔案: AiTuning.java
 * 目的: 大逃殺 AI 敵人的感知與反應數值。沒有難度分級，所有 AI 都用最強的戰術。
 */
final class AiTuning {

    /** 有效視距（格）。 */
    static final double VIEW_RANGE = 104;
    /** 水平視野全角（度）。 */
    static final double FOV = 180;
    /** 看到敵人後多少 tick 才開槍。 */
    static final int REACTION_TICKS = 4;
    /** 敵人脫離視線後還清楚記得多少 tick（5 秒）。 */
    static final int MEMORY_TICKS = 100;
    /** 受擊時判斷來源方向的誤差（度）。 */
    static final float HURT_DIR_ERROR = 10f;
    /** 選目標：剛（2 秒內）打中我的人、且看得到時的加分（分數越低越優先）。 */
    static final double HIT_ME_SCORE = 40;

    private AiTuning() {}
}
