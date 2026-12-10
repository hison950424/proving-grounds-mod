package com.provinggrounds.client.anim;

import com.provinggrounds.gun.WeaponHandling;

/**
 * 檔案: HolsterTransition.java
 * 目的: 全武器通用「收槍過渡（Holster Transition）」狀態機（純邏輯，時間由呼叫端傳入毫秒，可單元測試）。
 * <ul>
 *   <li>持槍切到其他快捷欄槽位：先保留原槍、播完收槍，收完才真正切到目標槽位；期間原槍不能開火、開鏡、換彈。</li>
 *   <li>收槍總時長＝該武器自己的掏槍時間（equipDuration＝raise 軌道長度×重量倍率，與 ClientGunAnim 播放抬槍的速度一致；
 *       Glock 0.36 秒、M416 0.40×1.35＝0.54 秒），切槍空窗＝收槍＋掏槍，看得到完整懲罰。</li>
 *   <li>動作分兩段（{@link #holsterPose}）：前 {@link #ANTICIPATION} 微幅上提蓄力（槍口略揚、往肩膀收），
 *       然後爆發釋放，沿弧線下壓並內傾沉出畫面下緣（槍口先點下、槍身隨後下沉＝弧線軌跡）。</li>
 *   <li>收槍中再切別格：只更新「最終目標槽位」，收槍動作不重播。</li>
 *   <li>收槍中切回原槍：從目前進度平滑收回（{@link #RETURN_SEC_FULL}×進度），不重播切槍。</li>
 * </ul>
 */
public final class HolsterTransition {

    /** 沒有武器資料時的保底掏槍時間（手槍 raise 0.36 秒×1.0；步槍 0.40 秒×1.35）。 */
    public static final float FALLBACK_PISTOL_MS = 360.0f;
    public static final float FALLBACK_RIFLE_MS = 540.0f;
    /** 完全沉下後切回原槍的收回時間（秒），實際時間乘目前進度。 */
    public static final float RETURN_SEC_FULL = 0.16f;
    /** 切到一般物品／方塊／空手後的自然抬起長度（tick，原版 FirstPersonHandsAndItems 每 tick +0.4）。 */
    public static final float ITEM_RISE_TICKS = 2.5f;
    /** 蓄力段佔收槍總時長的比例。 */
    public static final float ANTICIPATION = 0.22f;
    /** 蓄力釋放後上提量歸零所需的進度。 */
    static final float LIFT_RELEASE = 0.30f;

    public enum Phase { IDLE, HOLSTERING, RETURNING }

    private Phase phase = Phase.IDLE;
    private int fromSlot = -1;
    private int targetSlot = -1;
    private boolean pistol;
    /** 這把槍完整收槍的長度（毫秒＝掏槍時間）。 */
    private float fullMs = FALLBACK_RIFLE_MS;
    /** 這一段的起點時間、起點進度、這一段的總長（毫秒）。 */
    private long segStartMs;
    private float segFrom;
    private float segMs;

    /**
     * 該武器的掏槍時間（毫秒）：raise 軌道長度 ×（夾在 0.6～2.0 的）重量倍率，
     * 與 ClientGunAnim 以 dt/重量 推進抬槍軌道的實際播放時間相同。
     */
    public static float equipMs(float raiseClipSec, float weight) {
        float clip = Float.isFinite(raiseClipSec) && raiseClipSec > 0.0f ? raiseClipSec : WeaponHandling.RAISE_CLIP_SEC;
        return clip * WeaponHandling.clampWeight(weight) * 1000.0f;
    }

    /** 沒有武器資料時的保底收槍長度。 */
    public static float holsterMs(boolean pistol) {
        return pistol ? FALLBACK_PISTOL_MS : FALLBACK_RIFLE_MS;
    }

    public Phase phase() {
        return phase;
    }

    /** 收槍中或收回中（原槍仍在手上、輸入鎖定）。 */
    public boolean active() {
        return phase != Phase.IDLE;
    }

    public int fromSlot() {
        return fromSlot;
    }

    public int targetSlot() {
        return targetSlot;
    }

    public boolean pistol() {
        return pistol;
    }

    /** 這一次收槍的完整長度（毫秒）。 */
    public float fullMs() {
        return fullMs;
    }

    public void reset() {
        phase = Phase.IDLE;
        fromSlot = -1;
        targetSlot = -1;
        segFrom = 0.0f;
        segMs = 0.0f;
        segStartMs = 0L;
    }

    /** 用保底長度（沒有武器資料時）。 */
    public boolean request(int currentSlot, int slot, boolean isPistol, long nowMs) {
        return request(currentSlot, slot, isPistol, holsterMs(isPistol), nowMs);
    }

    /**
     * 要切到 slot（快捷欄輸入）。回傳 false＝沒有開始收槍（目標就是目前槽位）。
     * 閒置時 from＝目前選取的槍、收槍長度＝equipHolsterMs；收槍中只更新最終目標；目標等於原槍就平滑收回。
     */
    public boolean request(int currentSlot, int slot, boolean isPistol, float equipHolsterMs, long nowMs) {
        if (phase == Phase.IDLE) {
            if (slot == currentSlot || slot < 0) return false;
            fromSlot = currentSlot;
            pistol = isPistol;
            targetSlot = slot;
            fullMs = Math.max(50.0f, Float.isFinite(equipHolsterMs) ? equipHolsterMs : holsterMs(isPistol));
            startSegment(Phase.HOLSTERING, 0.0f, fullMs, nowMs);
            return true;
        }
        float p = progress(nowMs);
        targetSlot = slot;
        if (slot == fromSlot) {
            if (phase != Phase.RETURNING) startSegment(Phase.RETURNING, p, Math.max(16.0f, RETURN_SEC_FULL * 1000.0f * p), nowMs);
        } else if (phase == Phase.RETURNING) {
            // 收回途中又切走：從目前進度接著收，速度與完整收槍相同
            startSegment(Phase.HOLSTERING, p, fullMs * (1.0f - p), nowMs);
        }
        return true;
    }

    private void startSegment(Phase p, float from, float ms, long nowMs) {
        phase = p;
        segFrom = Math.max(0.0f, Math.min(1.0f, from));
        segMs = Math.max(1.0f, ms);
        segStartMs = nowMs;
    }

    private float u(long nowMs) {
        return Math.max(0.0f, Math.min(1.0f, (nowMs - segStartMs) / segMs));
    }

    /** 收槍進度 0（腰射原位）～1（完全沉出畫面下緣）；收槍時隨時間線性前進，動作曲線在 {@link #holsterPose}。 */
    public float progress(long nowMs) {
        return switch (phase) {
            case IDLE -> 0.0f;
            case HOLSTERING -> segFrom + (1.0f - segFrom) * u(nowMs);
            case RETURNING -> segFrom * (1.0f - DampedEase.snap(u(nowMs)));
        };
    }

    /** 收槍播完、該切到目標槽位了。 */
    public boolean holsterDone(long nowMs) {
        return phase == Phase.HOLSTERING && u(nowMs) >= 1.0f;
    }

    /** 切回原槍的收回播完（不切槽）。 */
    public boolean returnDone(long nowMs) {
        return phase == Phase.RETURNING && u(nowMs) >= 1.0f;
    }

    /** 蓄力上提量 0～1：前段 Ease-Out 提到頂，釋放後快速歸零（釋放瞬間的速度突變就是爆發感）。 */
    static float lift(float p) {
        if (p <= 0.0f) return 0.0f;
        if (p < ANTICIPATION) {
            float s = p / ANTICIPATION;
            return 1.0f - (1.0f - s) * (1.0f - s);
        }
        float r = (p - ANTICIPATION) / LIFT_RELEASE;
        return r >= 1.0f ? 0.0f : (1.0f - r) * (1.0f - r);
    }

    /** 下沉量 0～1：蓄力段不沉，釋放後 Ease-In-Out 三次方（中段速度約平均的 3 倍＝高張力下壓）。 */
    static float sink(float p) {
        if (p <= ANTICIPATION) return 0.0f;
        float x = Math.min(1.0f, (p - ANTICIPATION) / (1.0f - ANTICIPATION));
        return x < 0.5f ? 4.0f * x * x * x : 1.0f - (float) Math.pow(-2.0f * x + 2.0f, 3.0) / 2.0f;
    }

    /**
     * 收槍姿勢偏移（右手座標系、px／度），疊到整把槍＋雙手：{dx, dy, dz, pitch, yaw, roll}。
     * 蓄力上提 ＋ 弧線下沉：槍口下壓（pitch）領先、槍身下沉（dy）落後，兩者不同步＝沿弧線收出下緣。
     */
    public static float[] holsterPose(boolean isPistol, float progress) {
        float p = Math.max(0.0f, Math.min(1.0f, progress));
        float l = lift(p), s = sink(p);
        float lead = (float) Math.pow(s, 0.75), lag = (float) Math.pow(s, 1.30);
        float[] full = isPistol ? PISTOL_HOLSTER : RIFLE_HOLSTER;
        float[] ant = isPistol ? PISTOL_ANTICIPATION : RIFLE_ANTICIPATION;
        float[] curve = {s, lag, s, lead, s, s};
        float[] out = new float[6];
        for (int i = 0; i < 6; i++) out[i] = full[i] * curve[i] + ant[i] * l;
        return out;
    }

    /** 步槍：槍口迅速下壓（俯 34°）、微幅內傾（橫滾 +9°、槍口略朝內），沉入畫面右下方。 */
    static final float[] RIFLE_HOLSTER = {2.8f, -15.5f, 1.5f, -34.0f, 6.0f, 9.0f};
    /** 手槍：手腕俐落下壓（俯 50°），整隻手收出畫面下方。 */
    static final float[] PISTOL_HOLSTER = {0.6f, -15.0f, 0.8f, -50.0f, 2.0f, 4.0f};
    /** 步槍蓄力：槍身微微上提、槍口略揚、反向微傾（之後內傾更有力）。 */
    static final float[] RIFLE_ANTICIPATION = {-0.15f, 0.55f, 0.0f, 4.5f, -0.6f, -2.5f};
    /** 手槍蓄力：手腕上翹、略往上提。 */
    static final float[] PISTOL_ANTICIPATION = {0.0f, 0.60f, 0.0f, 7.0f, 0.0f, -2.0f};
}
