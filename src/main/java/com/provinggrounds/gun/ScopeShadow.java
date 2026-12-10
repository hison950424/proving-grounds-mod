package com.provinggrounds.gun;

/**
 * 高倍鏡動態視差黑色殘影（Eye-Box Scope Shadow）的純邏輯（不碰 net.minecraft.client，方便單元測試）。
 * <p>
 * 模擬前物鏡與後目鏡光軸還沒對齊：剛開鏡到位、快速甩滑鼠、開鏡快速橫移時，鏡框內緣出現羽化的黑色月牙；
 * 動作停穩後在 {@link #SETTLE_MS} 毫秒內平滑消退，恢復完整清晰的圓形鏡內視野。
 * <ul>
 *   <li>方向：殘影出現在「動作的來向」那一側（向右甩、向右橫移 → 左緣變暗；往下看 → 上緣變暗），像目鏡慢半拍跟上。</li>
 *   <li>大小：{@link #offset()} 是鏡內清晰圓相對鏡框的位移（以鏡框半徑為 1），0＝沒有殘影、1＝最大月牙。</li>
 *   <li>強度：倍率越高越明顯（{@link #strengthFor}：2 倍約 0.53、8 倍 1.0）。</li>
 * </ul>
 * 跟隨用非對稱一階追隨：出現快（{@link #ATTACK_TAU_MS}）、消退 {@link #RELEASE_TAU_MS}（150 ms 後剩不到 5%）。
 * 2026-12 平滑化：每個渲染幀（不是 20Hz 遊戲刻）用插值後的視角與位置算角速度，先經 {@link #RATE_SMOOTH_TAU_MS} 的
 * 連續阻尼濾掉滑鼠事件不均與遊戲刻速度的階梯，再推動月牙，所以 60～144+ FPS 都是連續滑順、不會一格一格跳。
 * 畫面上的月牙位移最多 {@link #MAX_DISPLAY_OFFSET}（鏡框內緣半徑為 1，2026-12 收到 30%），只在鏡框內緣形成月牙。
 * 裁切圓由 {@link #clipCircle} 決定（嚴格內圓裁切）：貼圖本身在圓外 alpha＝0，圓心固定在鏡框中心、半徑內縮到鏡框內緣以內，
 * 槍身投影只在跟預期鏡框幾乎一致時才拿來微調，所以任何情況下殘影都不會飛出鏡框、蓋到外景或 UI。
 * 螢幕座標：x 向右、y 向下。
 */
public final class ScopeShadow {

    /** 停穩後殘影要在這段時間內消退（毫秒）。 */
    public static final float SETTLE_MS = 150.0f;
    /** 出現的時間常數（毫秒）。 */
    public static final float ATTACK_TAU_MS = 28.0f;
    /** 消退的時間常數（毫秒）：exp(-150/48) ≈ 4.4%。 */
    public static final float RELEASE_TAU_MS = 38.0f;
    /** 輸入角速度／移動速度的連續阻尼時間常數（毫秒）：濾掉逐幀滑鼠量化與 20Hz 速度階梯。 */
    public static final float RATE_SMOOTH_TAU_MS = 16.0f;
    /** 畫面上清晰圓最多偏移鏡框內緣半徑的這個比例（2026-12：0.55 → 0.30，只在鏡框內側邊緣形成月牙）。 */
    public static final float MAX_DISPLAY_OFFSET = 0.30f;
    /** 裁切圓半徑＝鏡框內緣 × 這個比例（貼圖圓遮罩半徑 0.985，再乘這個值，確保連羽化邊都在鏡框內緣以內）。 */
    public static final float CLIP_INSET = 0.98f;
    /** 槍身投影的鏡框中心最多離畫面中心這麼遠（畫面半高比例）才採用；超過就當投影異常、固定畫面中心。 */
    public static final float MAX_RIM_SWAY = 0.08f;
    /** 槍身投影的內緣半徑與預期值相差超過這個比例就不採用。 */
    public static final float MAX_RIM_RADIUS_ERROR = 0.12f;
    /** 視角角速度達到這個值（度／秒）時殘影最大。 */
    public static final float FULL_ANGULAR_DEG_PER_SEC = 140.0f;
    /** 低於這個角速度（度／秒）視為穩住（忽略微小手抖與後座下壓）。 */
    public static final float ANGULAR_DEADZONE_DEG_PER_SEC = 12.0f;
    /** 橫移速度達到這個值（格／秒）時殘影最大（開鏡走路約 1.3 格／秒）。 */
    public static final float FULL_STRAFE_BLOCKS_PER_SEC = 2.6f;
    /** 低於這個移動速度（格／秒）不產生殘影。 */
    public static final float STRAFE_DEADZONE = 0.25f;
    /** 剛開鏡到位的初始殘影大小（月牙出現在下緣，鏡子從下方舉上來）。 */
    public static final float ADS_ENTRY_KICK = 0.8f;
    /** 單幀最多前進的時間（秒），掉幀時不會一次跳太多。 */
    private static final float MAX_DT = 0.05f;

    private float x;
    private float y;
    private float yawRate;
    private float pitchRate;
    private float strafe;
    private float lift;

    /** 歸零（收鏡、換槍、沒裝高倍鏡）。 */
    public void reset() {
        x = 0.0f;
        y = 0.0f;
        yawRate = 0.0f;
        pitchRate = 0.0f;
        strafe = 0.0f;
        lift = 0.0f;
    }

    /** 剛開鏡到位：鏡子從下方舉到眼前，下緣先出現月牙再消退。 */
    public void kickAdsEntry() {
        x = 0.0f;
        y = Math.max(y, ADS_ENTRY_KICK);
    }

    /**
     * 每個渲染幀呼叫一次。
     *
     * @param dtSec           距上一幀秒數
     * @param yawRateDeg      視角水平角速度（度／秒，向右轉為正）
     * @param pitchRateDeg    視角垂直角速度（度／秒，往下看為正）
     * @param strafeRight     朝視角右方的移動速度（格／秒）
     * @param moveUp          垂直移動速度（格／秒，往上為正）
     */
    public void update(float dtSec, float yawRateDeg, float pitchRateDeg, float strafeRight, float moveUp) {
        float dt = Math.max(0.0f, Math.min(MAX_DT, dtSec));
        float ks = 1.0f - (float) Math.exp(-(dt * 1000.0f) / RATE_SMOOTH_TAU_MS);
        yawRate += (yawRateDeg - yawRate) * ks;
        pitchRate += (pitchRateDeg - pitchRate) * ks;
        strafe += (strafeRight - strafe) * ks;
        lift += (moveUp - lift) * ks;
        float tx = -(dead(yawRate, ANGULAR_DEADZONE_DEG_PER_SEC) / FULL_ANGULAR_DEG_PER_SEC)
            - (dead(strafe, STRAFE_DEADZONE) / FULL_STRAFE_BLOCKS_PER_SEC);
        float ty = -(dead(pitchRate, ANGULAR_DEADZONE_DEG_PER_SEC) / FULL_ANGULAR_DEG_PER_SEC)
            + (dead(lift, STRAFE_DEADZONE) / FULL_STRAFE_BLOCKS_PER_SEC);
        float tl = (float) Math.hypot(tx, ty);
        if (tl > 1.0f) {
            tx /= tl;
            ty /= tl;
            tl = 1.0f;
        }
        float cur = (float) Math.hypot(x, y);
        float tau = tl > cur ? ATTACK_TAU_MS : RELEASE_TAU_MS;
        float k = 1.0f - (float) Math.exp(-(dt * 1000.0f) / tau);
        x += (tx - x) * k;
        y += (ty - y) * k;
        if (Math.abs(x) < 1.0e-4f) x = 0.0f;
        if (Math.abs(y) < 1.0e-4f) y = 0.0f;
    }

    /** 月牙大小 0..1（清晰圓相對鏡框的位移，以鏡框半徑為 1）。 */
    public float offset() {
        return Math.min(1.0f, (float) Math.hypot(x, y));
    }

    /** 畫面上實際的清晰圓位移（已乘強度並限制在 {@link #MAX_DISPLAY_OFFSET} 以內）。 */
    public float displayOffset(float strength) {
        return Math.min(MAX_DISPLAY_OFFSET, offset() * Math.max(0.0f, strength) * MAX_DISPLAY_OFFSET);
    }

    /**
     * 嚴格內圓裁切：回傳 {中心 x, 中心 y, 半徑}（畫面半高比例，x 向右、y 向下，以畫面中心為原點）。
     * expectedInner＝依開鏡進度換算的鏡框內緣半徑；proj*＝本幀槍身投影（hasProj＝false 或不可信時不用）。
     * 結果保證：中心離畫面中心 ≤ {@link #MAX_RIM_SWAY}，半徑 ≤ expectedInner × {@link #CLIP_INSET}。
     */
    public static float[] clipCircle(float expectedInner, boolean hasProj, float projX, float projY, float projInner) {
        float r = Math.max(0.0f, expectedInner) * CLIP_INSET;
        if (!hasProj || !Float.isFinite(projX) || !Float.isFinite(projY) || !Float.isFinite(projInner) || expectedInner <= 1.0e-4f) {
            return new float[] {0.0f, 0.0f, r};
        }
        float d = (float) Math.hypot(projX, projY);
        if (d > MAX_RIM_SWAY || Math.abs(projInner / expectedInner - 1.0f) > MAX_RIM_RADIUS_ERROR) {
            return new float[] {0.0f, 0.0f, r};
        }
        return new float[] {projX, projY, Math.min(projInner, expectedInner) * CLIP_INSET};
    }

    /** 月牙所在那一側的螢幕角度（弧度，x 向右、y 向下；0＝右緣）。 */
    public float angleRad() {
        return (float) Math.atan2(y, x);
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    /** 依瞄具 FOV 倍率決定強度：2 倍（0.68）約 0.53、4 倍 0.81、6 倍 0.91、8 倍（0.24）1.0；1 倍瞄具 0。 */
    public static float strengthFor(double adsFovMultiplier) {
        if (!AdsOpticTier.isHighPower(adsFovMultiplier)) return 0.0f;
        double t = (AdsOpticTier.HIGH_POWER_FOV_THRESHOLD - adsFovMultiplier) / (AdsOpticTier.HIGH_POWER_FOV_THRESHOLD - 0.24);
        t = Math.max(0.0, Math.min(1.0, t));
        return (float) (0.45 + 0.55 * t);
    }

    private static float dead(float v, float zone) {
        float a = Math.abs(v);
        if (a <= zone) return 0.0f;
        return Math.copySign(a - zone, v);
    }
}
