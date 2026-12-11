package com.provinggrounds.gun;

/**
 * 開鏡分級視覺的純邏輯（不碰 net.minecraft.client，方便單元測試）。
 * <ul>
 *   <li>1 倍紅點／全息／機械瞄具（FOV 倍率 &gt; 0.75）：只平滑縮放整個畫面，不加任何周邊效果。</li>
 *   <li>高倍鏡（2x＝0.552、4x＝0.284、6x＝0.191、8x＝0.143，真實放大倍率）：4 倍以上開鏡到位後鏡框外徑向模糊＋微幅暗角。</li>
 * </ul>
 * 模糊用後處理 {@code provinggrounds:ads_blur_1..3}（三段強度，開鏡最後 15% 進度逐段淡入），
 * 清晰區半徑為畫面高度的 0.36，剛好在開鏡薄鏡框外緣（半高 0.70＝畫面高 0.35）外側，所以「框內清晰、框外模糊」；
 * HUD 不再疊加圓環或十字分劃，準心只在瞄具模型本體上（去除雙準心重疊）。
 * <p>
 * 2026-12 薄鏡框：高倍鏡開鏡進度 ≥ {@link #BEZEL_SWAP_PROGRESS} 時第一人稱改畫 {@code pg_mounted_<槍>_<鏡>_ads}
 * （產生器 long_gun_optic_rims：目鏡端 16 邊形薄框＋自發光分劃＋完整外部造型；只削掉伸進框內視錐的內部鏡筒管壁），
 * 框內緣／外緣半徑＝畫面半高 {@link #RIM_INNER_FRAC}／{@link #RIM_OUTER_FRAC}（與武器 JSON sockets.optic_rim 一致）。
 */
public final class AdsOpticTier {

    /** FOV 倍率小於等於此值視為 2 倍以上高倍鏡（2x 鏡為 0.552；紅點 0.9、手槍機瞄 0.88、狙擊機瞄 0.80）。 */
    public static final double HIGH_POWER_FOV_THRESHOLD = 0.75;
    /** FOV 倍率小於等於此值為 4 倍以上（模型本體帶十字分劃；HUD 不另畫）。 */
    public static final double RETICLE_FOV_THRESHOLD = 0.48;
    /** FOV 倍率小於等於此值（4 倍以上）才加鏡外周邊模糊；2 倍鏡周邊保持 100% 清晰。 */
    public static final double BLUR_FOV_THRESHOLD = 0.48;
    /** 開鏡進度超過此值才開始淡入周邊模糊（＝開鏡幾乎到位）。 */
    public static final float BLUR_START_PROGRESS = 0.85f;
    /** 後處理段數（對應 ads_blur_1..N.json）。 */
    public static final int BLUR_LEVELS = 3;
    /** 周邊模糊清晰區半徑／畫面高度（與 post_effect/ads_blur_*.json 的 ShapeParams.y 一致；shader 以畫面高為基準、置中正圓）。 */
    public static final float WINDOW_RADIUS_FRAC = 0.36f;
    /** 各倍鏡開鏡薄鏡框外緣半徑／畫面半高＝鏡框直徑／畫面高（＝產生器 ADS_RIM_OUTER_TARGETS）。 */
    private static final java.util.Map<String, Float> RIM_OUTER_FRACS = java.util.Map.of(
        "scope_2x", 0.43f, "scope_4x", 0.55f, "scope_6x", 0.56f, "scope_8x", 0.56f);
    /** 最大的薄框外緣比例（模糊清晰區要包住它）。 */
    public static final float MAX_RIM_OUTER_FRAC = 0.56f;
    /** 外緣／內緣（＝產生器 ADS_RIM_RATIO）。 */
    public static final float RIM_RATIO = 1.08f;
    /**
     * 開鏡到位時眼睛到薄框的距離（公尺）＝產生器 LG_EYE_RELIEF_M＝武器 JSON sockets.optic_rim 第 3 個值。
     * 客戶端用它把薄框中心（光軸上、在瞄具後端）經目前槍身矩陣投影到畫面，視差殘影的圓形裁切跟著槍身晃動對齊。
     */
    private static final java.util.Map<String, Float> RIM_RELIEF_M = java.util.Map.of(
        "scope_2x", 0.28f, "scope_4x", 0.28f, "scope_6x", 0.28f, "scope_8x", 0.28f);
    /** 開鏡進度到這裡才把整支倍鏡換成薄框變體（槍還在移向眼前時就換，鏡身縮窄不顯眼）。 */
    public static final float BEZEL_SWAP_PROGRESS = 0.82f;
    /** 有開鏡薄框變體的瞄具（長槍高倍鏡；手槍 RMR、1 倍紅點與全息沒有）。 */
    private static final java.util.Set<String> RIM_OPTICS = java.util.Set.of("scope_2x", "scope_4x", "scope_6x", "scope_8x");

    private AdsOpticTier() {}

    /** 薄框外緣半徑／畫面半高；沒有薄框變體回傳 NaN。 */
    public static float rimOuterFrac(String scopeId) {
        Float v = scopeId != null ? RIM_OUTER_FRACS.get(scopeId) : null;
        return v != null ? v : Float.NaN;
    }

    /** 基礎垂直 FOV（＝client/CompetitiveFov.VERTICAL_FOV_DEG）。 */
    private static final double BASE_FOV_DEG = 70.5;

    /** 真實光學放大倍率：tan(基礎 FOV/2) ÷ tan(開鏡 FOV/2)。 */
    public static double magnification(double adsFovMultiplier) {
        return Math.tan(Math.toRadians(BASE_FOV_DEG * 0.5)) / Math.tan(Math.toRadians(BASE_FOV_DEG * adsFovMultiplier * 0.5));
    }

    /**
     * 讓滑鼠轉向量乘上 turnScale 的靈敏度值。原版轉向量＝8·(s·0.6+0.2)³，所以換算要開立方根；
     * 結果可能小於 0（原版公式照樣成立）。
     */
    public static double scaledSensitivity(double sensitivity, double turnScale) {
        return ((sensitivity * 0.6 + 0.2) * Math.cbrt(turnScale) - 0.2) / 0.6;
    }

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
        if (!blurEnabled || adsFovMultiplier > BLUR_FOV_THRESHOLD || adsProgress <= BLUR_START_PROGRESS) return 0;
        float t = Math.min(1.0f, (adsProgress - BLUR_START_PROGRESS) / (1.0f - BLUR_START_PROGRESS));
        return Math.max(1, Math.min(BLUR_LEVELS, (int) Math.ceil(t * BLUR_LEVELS - 1.0e-4)));
    }

    /** 這個瞄具裝在這把槍上有沒有開鏡薄框變體（手槍外框 Glock 沒有長槍掛載模型）。 */
    public static boolean hasAdsRim(String weaponId, String scopeId) {
        return weaponId != null && scopeId != null && !"glock_17".equals(weaponId) && RIM_OPTICS.contains(scopeId);
    }

    /** 開鏡進度是否已到薄框變體（只對 {@link #hasAdsRim} 的瞄具有意義）。 */
    public static boolean rimActive(float adsProgress) {
        return adsProgress >= BEZEL_SWAP_PROGRESS;
    }

    /** 眼睛到薄框的距離（公尺）；沒有薄框變體回傳 NaN。 */
    public static float rimReliefM(String scopeId) {
        Float v = scopeId != null ? RIM_RELIEF_M.get(scopeId) : null;
        return v != null ? v : Float.NaN;
    }

    /** 薄框變體的掛載模型名稱（{@code pg_mounted_<槍>_<鏡>_ads}）。 */
    public static String rimModel(String mountedModel) {
        return mountedModel + "_ads";
    }

    /** 段數對應的後處理資源路徑（命名空間 provinggrounds），0 段回傳 null。 */
    public static String postEffectPath(int level) {
        if (level <= 0) return null;
        return "ads_blur_" + Math.min(BLUR_LEVELS, level);
    }
}
