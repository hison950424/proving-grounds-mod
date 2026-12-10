package com.provinggrounds.client.anim;

/**
 * 檔案: HolsterTransition.java
 * 目的: 全武器通用「收槍過渡（Holster Transition）」狀態機（純邏輯，時間由呼叫端傳入毫秒，可單元測試）。
 * <ul>
 *   <li>持槍切到其他快捷欄槽位：先保留原槍、播完收槍（步槍 {@link #RIFLE_TICKS}、手槍 {@link #PISTOL_TICKS} tick），
 *       收完才真正切到目標槽位；期間原槍不能開火、開鏡、換彈。</li>
 *   <li>收槍中再切別格：只更新「最終目標槽位」，收槍動作不重播。</li>
 *   <li>收槍中切回原槍：從目前下沉量平滑收回（{@link #RETURN_SEC_FULL}×下沉量），不重播切槍。</li>
 *   <li>下沉量曲線用共用張力曲線的爆發段 {@link DampedEase#snap}（起步全速、到底速度歸零）。</li>
 * </ul>
 */
public final class HolsterTransition {

    /** 步槍類收槍長度（tick）：槍口下壓微內傾沉入右下。 */
    public static final float RIFLE_TICKS = 4.5f;
    /** 手槍類收槍長度（tick）：手腕下壓收出畫面下方。 */
    public static final float PISTOL_TICKS = 3.5f;
    /** 完全沉下後切回原槍的收回時間（秒），實際時間乘目前下沉量。 */
    public static final float RETURN_SEC_FULL = 0.16f;
    /** 切到一般物品／方塊／空手後的自然抬起長度（tick，原版 FirstPersonHandsAndItems 每 tick +0.4）。 */
    public static final float ITEM_RISE_TICKS = 2.5f;

    public enum Phase { IDLE, HOLSTERING, RETURNING }

    private Phase phase = Phase.IDLE;
    private int fromSlot = -1;
    private int targetSlot = -1;
    private boolean pistol;
    /** 這一段的起點時間、起點下沉量、這一段的總長（毫秒）。 */
    private long segStartMs;
    private float segFromWeight;
    private float segMs;

    public static float holsterMs(boolean pistol) {
        return (pistol ? PISTOL_TICKS : RIFLE_TICKS) * 50.0f;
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

    public void reset() {
        phase = Phase.IDLE;
        fromSlot = -1;
        targetSlot = -1;
        segFromWeight = 0.0f;
        segMs = 0.0f;
        segStartMs = 0L;
    }

    /**
     * 要切到 slot（快捷欄輸入）。回傳 false＝沒有開始收槍（目標就是目前槽位）。
     * 閒置時 from＝目前選取的槍；收槍中只更新最終目標；目標等於原槍就平滑收回。
     */
    public boolean request(int currentSlot, int slot, boolean isPistol, long nowMs) {
        if (phase == Phase.IDLE) {
            if (slot == currentSlot || slot < 0) return false;
            fromSlot = currentSlot;
            pistol = isPistol;
            targetSlot = slot;
            startSegment(Phase.HOLSTERING, 0.0f, holsterMs(isPistol), nowMs);
            return true;
        }
        float w = weight(nowMs);
        targetSlot = slot;
        if (slot == fromSlot) {
            if (phase != Phase.RETURNING) startSegment(Phase.RETURNING, w, Math.max(16.0f, RETURN_SEC_FULL * 1000.0f * w), nowMs);
        } else if (phase == Phase.RETURNING) {
            // 收回途中又切走：從目前下沉量接著往下收，剩餘長度按比例
            startSegment(Phase.HOLSTERING, w, holsterMs(pistol) * (1.0f - w), nowMs);
        }
        return true;
    }

    private void startSegment(Phase p, float fromW, float ms, long nowMs) {
        phase = p;
        segFromWeight = Math.max(0.0f, Math.min(1.0f, fromW));
        segMs = Math.max(1.0f, ms);
        segStartMs = nowMs;
    }

    private float u(long nowMs) {
        return Math.max(0.0f, Math.min(1.0f, (nowMs - segStartMs) / segMs));
    }

    /** 目前下沉量 0（腰射原位）～1（完全沉出畫面下緣）。 */
    public float weight(long nowMs) {
        return switch (phase) {
            case IDLE -> 0.0f;
            case HOLSTERING -> segFromWeight + (1.0f - segFromWeight) * DampedEase.snap(u(nowMs));
            case RETURNING -> segFromWeight * (1.0f - DampedEase.snap(u(nowMs)));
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

    /** 收槍姿勢偏移（右手座標系、px／度），乘下沉量後疊到整把槍＋雙手：{dx, dy, dz, pitch, yaw, roll}。 */
    public static float[] holsterPose(boolean isPistol, float weight) {
        float w = Math.max(0.0f, Math.min(1.0f, weight));
        float[] full = isPistol ? PISTOL_HOLSTER : RIFLE_HOLSTER;
        float[] out = new float[6];
        for (int i = 0; i < 6; i++) out[i] = full[i] * w;
        return out;
    }

    /** 步槍：槍口迅速下壓（俯 34°）、微幅內傾（橫滾 +9°、槍口略朝內），沉入畫面右下方。 */
    static final float[] RIFLE_HOLSTER = {2.8f, -15.5f, 1.5f, -34.0f, 6.0f, 9.0f};
    /** 手槍：手腕俐落下壓（俯 50°），整隻手收出畫面下方。 */
    static final float[] PISTOL_HOLSTER = {0.6f, -15.0f, 0.8f, -50.0f, 2.0f, 4.0f};
}
