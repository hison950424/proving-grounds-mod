package com.provinggrounds.gun;

/**
 * 檔案: AdsRecoil.java
 * 目的: 腰射與開鏡共用的唯一一套視角後座（客戶端用，純數學可單元測試；類名沿用舊稱）。後座直接累加到玩家視角，
 *   彈道核心永遠是視角中心，壓槍手感兩邊完全一致；差別只在伺服器的隨機散射（腰射大、開鏡零）。
 *   - 垂直：每發把視角往上抬 pitchPerShot（平滑追上，約 0.1 秒內到位），沒有上限（只受視角 ±90° 物理極限）。
 *   - 水平：{@link SprayPattern} 的「飄到定點→鉗制停留→不定時換向」狀態機，最大偏角與飄移速度為 JSON 值的 60%；
 *     只在連射中（距上一發不超過射速間隔＋1 刻）推進，停火即停住。
 *   - 停火：完全不回正，視角留在最後的後座／壓槍位置；玩家自己往下壓的角度直接保留（只送出增量）。
 *   - 停火超過射速間隔＋回正時間（recoveryMs）後，下一串重新抽方向，水平從目前視角重新起算。
 *   - 後座蓄力（{@link SprayPattern#charge}／{@link SprayPattern#cool}）：未蓄滿前水平只有 10% 微幅抖動，
 *     蓄滿後恢復全量，停火冷卻到門檻以下才重新收斂。
 * 角度慣例：pitchUp 正＝視角往上（Minecraft xRot 要減），yawRight 正＝往右（yRot 要加）。
 */
public final class AdsRecoil {

    /** 開鏡水平飄移幅度與速度相對腰射的比例。 */
    public static final float YAW_SCALE = 0.60f;
    /** 垂直後座追上目標的速率（每秒）。 */
    public static final float RISE_RATE = 26.0f;
    private static final float EPS = 1.0e-4f;

    /** 一幀要加到視角上的增量（度）。 */
    public record Delta(float pitchUpDeg, float yawRightDeg) {
        public static final Delta ZERO = new Delta(0f, 0f);
    }

    private final int seed;
    private float pendingPitch;
    private SprayPattern.State yawState;
    private float appliedYaw;
    private long lastShotMs = Long.MIN_VALUE;
    private long yawClockMs = Long.MIN_VALUE;
    private double intervalMs = 100.0;
    private SprayPattern.Profile profile;

    public AdsRecoil(int seed) {
        this.seed = seed;
    }

    /** 腰射參數換算成開鏡水平飄移參數（幅度與速度 × 60%，停留時間與回正時間不變）。 */
    public static SprayPattern.Profile adsProfile(SprayPattern.Profile hip, float postureScale) {
        float s = YAW_SCALE * Math.max(0f, postureScale);
        return new SprayPattern.Profile(hip.maxVerticalPitch(), hip.pitchPerShot(), hip.maxHorizontalYaw() * s,
            hip.swayMinMs(), hip.swayMaxMs(), Math.max(0.1f, hip.horizontalDriftSpeed() * s), hip.recoveryMs(),
            hip.buildupShots());
    }

    /**
     * 開鏡擊發一發（有子彈）。
     * @param pitchKickDeg 這一發的垂直上揚（度，已含姿勢與配件倍率）
     * @param hipProfile   武器的腰射飄移參數（會換算成開鏡 60%）
     * @param postureScale 姿勢倍率（蹲、趴較穩）
     */
    public void onShot(long nowMs, float pitchKickDeg, SprayPattern.Profile hipProfile, float postureScale, double fireIntervalMs) {
        intervalMs = Math.max(1.0, fireIntervalMs);
        profile = adsProfile(hipProfile, postureScale);
        boolean newBurst = yawState == null || lastShotMs == Long.MIN_VALUE
            || nowMs - lastShotMs > intervalMs + SprayPattern.MS_PER_TICK + profile.recoveryMs();
        if (newBurst) {
            SprayPattern.State base = yawState != null ? yawState : SprayPattern.State.fresh(seed);
            yawState = SprayPattern.burstReset(base, profile);
            appliedYaw = 0f;
            yawClockMs = nowMs;
        } else {
            advanceYawTo(nowMs);
            double idle = nowMs - lastShotMs - intervalMs - SprayPattern.MS_PER_TICK;
            yawState = SprayPattern.cool(yawState, idle, profile);
        }
        yawState = SprayPattern.charge(yawState, profile);
        pendingPitch += Math.max(0f, pitchKickDeg);
        lastShotMs = nowMs;
    }

    /** 每個畫面幀呼叫：回傳這一幀要加到視角上的增量。 */
    public Delta frame(long nowMs, float dtSec) {
        float up = 0f;
        if (pendingPitch > EPS) {
            up = pendingPitch * Math.min(1.0f, Math.max(0f, dtSec) * RISE_RATE);
            if (pendingPitch - up < 0.002f) up = pendingPitch;
            pendingPitch -= up;
        } else {
            pendingPitch = 0f;
        }
        float right = advanceYawTo(nowMs);
        if (Math.abs(up) < EPS && Math.abs(right) < EPS) return Delta.ZERO;
        return new Delta(up, right);
    }

    /** 水平飄移推進到 nowMs（只在連射窗口內），回傳新增的偏角。 */
    private float advanceYawTo(long nowMs) {
        if (yawState == null || profile == null || lastShotMs == Long.MIN_VALUE) return 0f;
        long windowEnd = lastShotMs + (long) Math.ceil(intervalMs) + SprayPattern.MS_PER_TICK;
        long until = Math.min(nowMs, windowEnd);
        if (until <= yawClockMs) return 0f;
        yawState = SprayPattern.advanceYaw(yawState, until - yawClockMs, profile);
        yawClockMs = until;
        float d = yawState.yaw() - appliedYaw;
        appliedYaw = yawState.yaw();
        return d;
    }

    /** 槍身左右擺方向（-1～1）：目前飄移方向 × 蓄力幅度。 */
    public float yawKickDirection() {
        return yawState != null ? yawState.target() * SprayPattern.yawScale(yawState) : 0f;
    }

    /** 還沒套用到視角的垂直後座（度）。 */
    public float pendingPitch() {
        return pendingPitch;
    }

    /** 這一串目前的水平偏角（相對這一串開始時的視角）。 */
    public float burstYaw() {
        return appliedYaw;
    }

    /** 目前後座蓄力值（0～1）。 */
    public float buildup() {
        return yawState != null ? yawState.buildup() : 0f;
    }

    /** 目前是否已蓄滿（水平恢復 100%）。 */
    public boolean charged() {
        return yawState != null && yawState.charged();
    }

    /** 收槍、切槍、離開世界：丟掉還沒套用的後座（已套用的視角不動）。 */
    public void reset() {
        pendingPitch = 0f;
        yawState = null;
        appliedYaw = 0f;
        lastShotMs = Long.MIN_VALUE;
        yawClockMs = Long.MIN_VALUE;
        profile = null;
    }
}
