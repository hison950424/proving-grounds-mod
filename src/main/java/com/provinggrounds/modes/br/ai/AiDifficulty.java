package com.provinggrounds.modes.br.ai;

/**
 * 檔案: AiDifficulty.java
 * 目的: 大逃殺 AI 敵人的三種難度。三種難度的槍法與感知能力完全相同（瞄準零誤差、同樣的視距與反應），
 *       差別只在戰術行為：弱 = 正面硬剛；中 = 掩體探頭、投擲物、小隊情報與救援；強 = 再加上包抄、封退路、煙霧救援與分物資。
 */
public enum AiDifficulty {
    WEAK  ("弱", 0x55FF55),
    MEDIUM("中", 0xFFFF55),
    STRONG("強", 0xFF5555);

    public final String displayName;
    public final int color;
    /** 有效視距（格）。 */
    public static final double VIEW_RANGE = 104;
    /** 視野錐全角（度）。 */
    public static final double FOV = 140;
    /** 看到敵人後多少 tick 才開槍。 */
    public static final int REACTION_TICKS = 4;
    /** 敵人脫離視線後還清楚記得多少 tick（5 秒）。 */
    public static final int MEMORY_TICKS = 100;
    /** 受擊時判斷來源方向的誤差（度）。 */
    public static final float HURT_DIR_ERROR = 10f;

    AiDifficulty(String displayName, int color) {
        this.displayName = displayName;
        this.color = color;
    }

    public static AiDifficulty byOrdinal(int i) {
        AiDifficulty[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, i))];
    }
}
