package com.provinggrounds.client.anim;

/**
 * 檔案: ViewmodelRecoilSpring.java
 * 目的: 全武器通用的第一人稱槍身後座（純數學，可單元測試；只動畫面，不動彈道與準心）。
 *   - 臨界阻尼彈簧（ζ＝1）：沒有隨機、沒有高頻顫抖、不回彈過頭。槍口上跳（pitch，度）與沿槍軸往後的
 *     抵肩位移（back，px）各一個彈簧。
 *   - 每發擊發給速度衝量：從靜止時峰值剛好是武器的 hip_kick_pitch_deg／kick_back_px（依口徑分級），
 *     峰值時間 1/ω；ω＝SETTLE_OMEGA_T／射速間隔，所以在一個射擊間隔內回到峰值的 4% 以下，形成「頂一下、回正」的節奏脈動。
 *   - 連射時上一發的殘餘速度與位移自然延續（不歸零重播），但每發都會在間隔內收斂，不會越疊越高。
 *   - 槍口上跳只往上（單向），開鏡時由呼叫端乘 RecoilClass 的保留比例；抵肩位移腰射與開鏡都完整保留。
 *   - 左右擺動（yaw，度，正＝槍口往右）：方向跟著腰射彈道飄移的目前方向（SprayPattern，決定性、無隨機），
 *     幅度隨後座蓄力（未蓄滿 10%）；開鏡時呼叫端歸零。旋轉一律繞後方支點（RecoilPivot），所以只有槍口前端在擺。
 */
public final class ViewmodelRecoilSpring {

    public static final ViewmodelRecoilSpring LOCAL = new ViewmodelRecoilSpring();

    /** ω·間隔：6 → 間隔結束時只剩峰值的 6·e^-5 ≈ 4%。 */
    public static final float SETTLE_OMEGA_T = 6.0f;
    /** ω 上下限（rad/s）：避免極高射速時太硬、極慢單發時拖太久。 */
    public static final float MIN_OMEGA = 28.0f, MAX_OMEGA = 90.0f;
    /** 疊加上限（避免極端射速下無限放大）。 */
    public static final float MAX_PITCH_DEG = 6.0f, MAX_BACK_PX = 2.4f, MAX_YAW_DEG = 3.0f;
    private static final float E = (float) Math.E;

    public record Offset(float pitchDeg, float backPx, float yawRightDeg) {
        public static final Offset ZERO = new Offset(0f, 0f, 0f);

        public Offset(float pitchDeg, float backPx) {
            this(pitchDeg, backPx, 0f);
        }

        public boolean isZero() {
            return Math.abs(pitchDeg) < 1e-4f && Math.abs(backPx) < 1e-4f && Math.abs(yawRightDeg) < 1e-4f;
        }
    }

    private float omega = 60.0f;
    private float pitch, pitchVel, back, backVel, yaw, yawVel;

    /** 射擊間隔對應的彈簧角頻率。 */
    public static float omegaFor(double fireIntervalMs) {
        float w = (float) (SETTLE_OMEGA_T / Math.max(0.001, fireIntervalMs / 1000.0));
        return Math.max(MIN_OMEGA, Math.min(MAX_OMEGA, w));
    }

    /**
     * 擊發一發：加速度衝量（從靜止時峰值＝kickPitchDeg／kickBackPx）。
     * @param fireIntervalMs 武器射速間隔，決定回正速度
     */
    public synchronized void onShot(float kickPitchDeg, float kickBackPx, double fireIntervalMs) {
        onShot(kickPitchDeg, kickBackPx, 0f, fireIntervalMs);
    }

    /** @param kickYawRightDeg 這發槍口左右擺的峰值（有號，正＝往右） */
    public synchronized void onShot(float kickPitchDeg, float kickBackPx, float kickYawRightDeg, double fireIntervalMs) {
        omega = omegaFor(fireIntervalMs);
        yawVel += kickYawRightDeg * E * omega;
        // 臨界阻尼脈衝響應 x(t)＝v·t·e^(-ωt)，峰值 v/(e·ω)
        pitchVel += Math.max(0f, kickPitchDeg) * E * omega;
        backVel += Math.max(0f, kickBackPx) * E * omega;
    }

    /** 每幀推進（dt 秒）並回傳目前偏移。 */
    public synchronized Offset update(float dtSec) {
        float dt = Math.max(0f, Math.min(0.1f, dtSec));
        if (dt > 0f) {
            // 臨界阻尼解析解（與幀率無關，不會因積分誤差削峰或發散）
            float decay = (float) Math.exp(-omega * dt);
            float bp = pitchVel + omega * pitch, bb = backVel + omega * back;
            pitch = (pitch + bp * dt) * decay;
            pitchVel = (pitchVel - omega * bp * dt) * decay;
            back = (back + bb * dt) * decay;
            backVel = (backVel - omega * bb * dt) * decay;
            float by = yawVel + omega * yaw;
            yaw = (yaw + by * dt) * decay;
            yawVel = (yawVel - omega * by * dt) * decay;
            if (Math.abs(yaw) > MAX_YAW_DEG) { yaw = Math.copySign(MAX_YAW_DEG, yaw); yawVel = 0f; }
            if (pitch > MAX_PITCH_DEG) { pitch = MAX_PITCH_DEG; pitchVel = Math.min(0f, pitchVel); }
            if (back > MAX_BACK_PX) { back = MAX_BACK_PX; backVel = Math.min(0f, backVel); }
        }
        if (Math.abs(pitch) < 1.0e-3f && Math.abs(pitchVel) < 1.0e-2f) pitch = pitchVel = 0f;
        if (Math.abs(back) < 1.0e-3f && Math.abs(backVel) < 1.0e-2f) back = backVel = 0f;
        if (Math.abs(yaw) < 1.0e-3f && Math.abs(yawVel) < 1.0e-2f) yaw = yawVel = 0f;
        return current();
    }

    public synchronized Offset current() {
        return new Offset(pitch, back, yaw);
    }

    public synchronized void reset() {
        pitch = pitchVel = back = backVel = yaw = yawVel = 0f;
    }
}
