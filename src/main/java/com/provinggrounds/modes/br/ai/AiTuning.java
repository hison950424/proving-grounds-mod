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

    /** 子彈掠過的方向誤差（±度）：弱 45、中 35、強 20、惡夢 12。 */
    static double whizError(AiDifficultyResolver.Tier t) {
        return switch (t) { case WEAK -> 45; case MEDIUM -> 35; case STRONG -> 20; case NIGHTMARE -> 12; };
    }

    /** 被命中的方向誤差（±度）：弱 30、中 20、強 10、惡夢 4。 */
    static double hitError(AiDifficultyResolver.Tier t) {
        return switch (t) { case WEAK -> 30; case MEDIUM -> 20; case STRONG -> 10; case NIGHTMARE -> 4; };
    }

    /** 消音遠射看不到來源時的方向誤差（±度）：弱 90、中 60、強 40、惡夢 25。 */
    static double silencedError(AiDifficultyResolver.Tier t) {
        return switch (t) { case WEAK -> 90; case MEDIUM -> 60; case STRONG -> 40; case NIGHTMARE -> 25; };
    }

    /** 3 秒內同方向再被打：每次誤差乘 0.7，下限為原值一半。 */
    static double narrowed(double base, int repeats) {
        return Math.max(base * 0.5, base * Math.pow(0.7, Math.max(0, repeats)));
    }

    /** 把水平方向 dir 隨機偏轉 ±errorDeg 度後回傳單位向量；dir 太短回傳 null。 */
    static net.minecraft.world.phys.Vec3 jitter(net.minecraft.world.phys.Vec3 dir, double errorDeg, net.minecraft.util.RandomSource rnd) {
        net.minecraft.world.phys.Vec3 d = new net.minecraft.world.phys.Vec3(dir.x, 0, dir.z);
        if (d.lengthSqr() < 1.0e-4) return null;
        double err = (rnd.nextDouble() * 2 - 1) * errorDeg * net.minecraft.util.Mth.DEG_TO_RAD;
        return d.normalize().yRot((float) err);
    }
    /** 選目標：剛（2 秒內）打中我的人、且看得到時的加分（分數越低越優先）。 */
    static final double HIT_ME_SCORE = 40;

    /** 開槍前準心與目標方向的容許夾角（度）；6 格內放寬。 */
    static final float FIRE_CONE = 8f, FIRE_CONE_CLOSE = 20f, FIRE_CONE_CLOSE_RANGE = 6f;

    /** 目前視線與目標方向的夾角是否夠小可以開槍（轉身還沒到位就不開）。 */
    static boolean aimedEnough(float yawDiff, float pitchDiff, double dist) {
        float cone = dist <= FIRE_CONE_CLOSE_RANGE ? FIRE_CONE_CLOSE : FIRE_CONE;
        return Math.hypot(yawDiff, pitchDiff) <= cone;
    }

    private AiTuning() {}
}
