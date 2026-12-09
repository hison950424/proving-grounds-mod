package com.provinggrounds.gun;

/**
 * 開鏡分級視覺的純邏輯（不碰 net.minecraft.client，方便單元測試）。
 * <ul>
 *   <li>1 倍紅點／全息／機械瞄具（FOV 倍率 &gt; 0.75）：只平滑縮放整個畫面，不加任何周邊效果。</li>
 *   <li>高倍鏡（2 倍以上，FOV 倍率 &lt;= 0.75；2x＝0.68、4x、8x）：縮放＋開鏡到位後鏡框圓環以外徑向模糊＋微幅暗角。</li>
 * </ul>
 * 模糊用後處理 {@code provinggrounds:ads_blur_1..3}（三段強度，開鏡最後 15% 進度逐段淡入），
 * 鏡框視窗半徑與 HUD 高倍鏡準線同為畫面短邊的 1/3。
 */
public final class AdsOpticTier {

    /** FOV 倍率小於等於此值視為 2 倍以上高倍鏡（2x 鏡為 0.68；紅點 0.9、手槍機瞄 0.88、狙擊機瞄 0.80）。 */
    public static final double HIGH_POWER_FOV_THRESHOLD = 0.75;
    /** FOV 倍率小於等於此值另外畫十字分劃（4 倍以上）。 */
    public static final double RETICLE_FOV_THRESHOLD = 0.48;
    /** 開鏡進度超過此值才開始淡入周邊模糊（＝開鏡幾乎到位）。 */
    public static final float BLUR_START_PROGRESS = 0.85f;
    /** 後處理段數（對應 ads_blur_1..N.json）。 */
    public static final int BLUR_LEVELS = 3;
    /** 鏡框視窗半徑／畫面短邊（shader 與 HUD 圓環共用）。 */
    public static final float WINDOW_RADIUS_FRAC = 1.0f / 3.0f;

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
