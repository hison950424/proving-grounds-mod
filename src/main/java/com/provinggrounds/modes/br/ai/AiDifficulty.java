package com.provinggrounds.modes.br.ai;

/**
 * 檔案: AiDifficulty.java
 * 目的: 大逃殺 AI 敵人的三種難度與各項能力數值（感知、瞄準、反應）。
 */
public enum AiDifficulty {
    //     名稱  顏色       視距 視野角 反應  記憶  瞄準誤差 受擊方向誤差
    WEAK  ("弱", 0x55FF55,  56, 100, 18,  60, 5.0f, 35f),
    MEDIUM("中", 0xFFFF55,  80, 120, 11,  80, 2.8f, 20f),
    STRONG("強", 0xFF5555, 104, 140,  6, 100, 1.4f, 10f);

    public final String displayName;
    public final int color;
    /** 有效視距（格）。 */
    public final double viewRange;
    /** 視野錐全角（度）。 */
    public final double fov;
    /** 看到敵人後多少 tick 才開始反應。 */
    public final int reactionTicks;
    /** 敵人脫離視線後還清楚記得多少 tick（3～5 秒）。 */
    public final int memoryTicks;
    /** 瞄準隨機誤差（度，標準差）。 */
    public final float aimError;
    /** 受擊時判斷來源方向的誤差（度）。 */
    public final float hurtDirError;

    AiDifficulty(String displayName, int color, double viewRange, double fov, int reactionTicks, int memoryTicks,
                 float aimError, float hurtDirError) {
        this.displayName = displayName;
        this.color = color;
        this.viewRange = viewRange;
        this.fov = fov;
        this.reactionTicks = reactionTicks;
        this.memoryTicks = memoryTicks;
        this.aimError = aimError;
        this.hurtDirError = hurtDirError;
    }

    public static AiDifficulty byOrdinal(int i) {
        AiDifficulty[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, i))];
    }
}
