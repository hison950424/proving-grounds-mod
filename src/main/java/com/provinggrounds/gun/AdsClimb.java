package com.provinggrounds.gun;

/**
 * 檔案: AdsClimb.java
 * 目的: 開鏡後座（客戶端）。每發把視角往上抬（槍與準心一起），累積到上限就不再抬；
 *   停火後平滑回正。玩家自己往下壓掉的角度會從待回正量扣除，回正時不會把準心拉到原點以下。
 *   Minecraft 的 xRot 正值是往下看。
 */
public final class AdsClimb {

    /** 上抬追上目標的速率（每秒）。 */
    public static final float RISE_RATE = 26.0f;
    /** 回正速率（每秒）。 */
    public static final float RECOVER_RATE = 7.5f;
    /** 最後一發後多久開始回正（要長於手槍射速間隔 0.133 秒）。 */
    public static final float RECOVER_DELAY_SEC = 0.20f;

    private static final float EPS = 1.0e-3f;

    private float pending;
    private float climbed;
    private float expectedXRot = Float.NaN;

    /** 目前尚未回正的上抬角度（含還沒套用的部分）。 */
    public float totalDeg() {
        return climbed + pending;
    }

    public void kick(float stepDeg, float capDeg) {
        pending += Math.max(0.0f, Math.min(stepDeg, capDeg - totalDeg()));
    }

    /** 每個畫面幀呼叫一次，傳入目前 xRot，回傳套用後座後的 xRot。 */
    public float frame(float xRot, float dtSec, float sinceShotSec) {
        if (!Float.isNaN(expectedXRot)) {
            float pulledDown = xRot - expectedXRot;
            if (pulledDown > 0.0f) climbed = Math.max(0.0f, climbed - pulledDown);
        }
        float out = xRot;
        if (pending > EPS) {
            float d = pending * Math.min(1.0f, dtSec * RISE_RATE);
            pending -= d;
            climbed += d;
            out -= d;
        } else if (sinceShotSec > RECOVER_DELAY_SEC && climbed > EPS) {
            float r = climbed * Math.min(1.0f, dtSec * RECOVER_RATE);
            climbed -= r;
            out += r;
        }
        out = Math.max(-90.0f, Math.min(90.0f, out));
        if (pending <= EPS && climbed <= EPS) {
            reset();
        } else {
            expectedXRot = out;
        }
        return out;
    }

    public void reset() {
        pending = 0.0f;
        climbed = 0.0f;
        expectedXRot = Float.NaN;
    }
}
