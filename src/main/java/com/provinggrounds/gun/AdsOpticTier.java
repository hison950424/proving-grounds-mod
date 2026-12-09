package com.provinggrounds.gun;

/**
 * 開鏡分級視覺的純邏輯（不碰 net.minecraft.client，方便單元測試）。
 * <ul>
 *   <li>1 倍紅點／全息／機械瞄具（FOV 倍率 &gt; 0.75）：只平滑縮放整個畫面，不加任何周邊效果。</li>
 *   <li>高倍鏡（2 倍以上，FOV 倍率 &lt;= 0.75；2x＝0.68、4x、8x）：縮放＋開鏡到位後鏡框圓環以外徑向模糊＋微幅暗角。</li>
 * </ul>
 * 模糊用後處理 {@code provinggrounds:ads_blur_1..3}（三段強度，開鏡最後 15% 進度逐段淡入），
 * 清晰區半徑為畫面短邊的 0.40（2026-12 自然眼距：倍鏡視窗與整圈鏡框外緣都在清晰區內）；
 * HUD 不再疊加圓環或十字分劃，準心只在瞄具模型本體上（去除雙準心重疊）。
 */
public final class AdsOpticTier {

    /** FOV 倍率小於等於此值視為 2 倍以上高倍鏡（2x 鏡為 0.68；紅點 0.9、手槍機瞄 0.88、狙擊機瞄 0.80）。 */
    public static final double HIGH_POWER_FOV_THRESHOLD = 0.75;
    /** FOV 倍率小於等於此值為 4 倍以上（模型本體帶十字分劃；HUD 不另畫）。 */
    public static final double RETICLE_FOV_THRESHOLD = 0.48;
    /** 開鏡進度超過此值才開始淡入周邊模糊（＝開鏡幾乎到位）。 */
    public static final float BLUR_START_PROGRESS = 0.85f;
    /** 後處理段數（對應 ads_blur_1..N.json）。 */
    public static final int BLUR_LEVELS = 3;
    /** 周邊模糊清晰區半徑／畫面短邊（與 post_effect/ads_blur_*.json 的 ShapeParams.y 一致）。 */
    public static final float WINDOW_RADIUS_FRAC = 0.40f;

    private AdsOpticTier() {}

    public static boolean isHighPower(double adsFovMultiplier) {
        return adsFovMultiplier <= HIGH_POWER_FOV_THRESHOLD;
    }

    public static boolean hasScopeReticle(double adsFovMultiplier) {
        return adsFovMultiplier <= RETICLE_FOV_THRESHOLD;
    }

    /**
     * 目前該套用的周邊模糊段數：0＝不套用（1 倍瞄具、設定關閉、還沒開鏡到位），1..{@link #BLUR_LEVELS} 越大越強。
     */
    public static int peripheralBlurLevel(double adsFovMultiplier, float adsProgress, boolean blurEnabled) {
        if (!blurEnabled || !isHighPower(adsFovMultiplier) || adsProgress <= BLUR_START_PROGRESS) return 0;
        float t = Math.min(1.0f, (adsProgress - BLUR_START_PROGRESS) / (1.0f - BLUR_START_PROGRESS));
        return Math.max(1, Math.min(BLUR_LEVELS, (int) Math.ceil(t * BLUR_LEVELS - 1.0e-4)));
    }

    /** 段數對應的後處理資源路徑（命名空間 provinggrounds），0 段回傳 null。 */
    public static String postEffectPath(int level) {
        if (level <= 0) return null;
        return "ads_blur_" + Math.min(BLUR_LEVELS, level);
    }
}
