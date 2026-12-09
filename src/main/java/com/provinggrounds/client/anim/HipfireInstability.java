package com.provinggrounds.client.anim;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * 檔案: HipfireInstability.java
 * 目的: 腰射連射「持槍不穩」的第一人稱視覺回饋（純數學，可單元測試；只動畫面，不動彈道與準心）。
 *   - 方向：本人送出的槍管方向（onShotSent）對上伺服器回傳的實際彈道（onShotTraced），
 *     兩者夾角拆成左右／上下偏移，槍口就朝子彈實際偏出去的方向偏轉，並依左右偏移帶一點滾轉。
 *   - 幅度：偏移角本身就隨後座累積（散射）變大；另外疊一層隨累積值放大的低頻手抖。
 *   - 回穩：停火後跟著 RecoilAccumulation 的冷卻同步縮小，累積歸零時完全靜止。
 * 輸出角度採右手持槍的姿勢座標：pitch 正＝槍口上抬、yaw 正＝槍口朝左、roll 正＝槍頂向左傾；左手持槍由呼叫端乘 side。
 */
public final class HipfireInstability {

    public static final HipfireInstability LOCAL = new HipfireInstability();

    /** 槍口跟隨實際偏移的比例（1＝槍口正好指向子彈偏出去的方向）與上限。 */
    public static final float DEVIATION_FOLLOW = 1.0f;
    public static final float MAX_DEVIATION_DEG = 6.0f;
    /** 每度左右偏移帶出的滾轉。 */
    public static final float ROLL_PER_YAW = 1.2f;
    /** 每發的瞬時過衝（相對偏移量）與衰減速率（每秒）。 */
    public static final float IMPULSE_GAIN = 0.6f;
    public static final float IMPULSE_DECAY = 16.0f;
    /** 累積值滿（1.0）時的手抖幅度。 */
    public static final float TREMOR_DEG = 0.9f;
    public static final float TREMOR_ROLL_DEG = 1.6f;
    /** 伺服器累積值還沒同步回來前，這段時間內偏移照算不縮。 */
    public static final long SYNC_GRACE_MS = 150L;
    /** 對應開火請求與彈道的時間窗、最大夾角。 */
    public static final long MATCH_WINDOW_MS = 1500L;
    public static final double MATCH_MAX_DEG = 20.0;
    /** 一發的最小累積參考值（約等於 Glock 每發增量），避免除以 0。 */
    public static final float MIN_REF_ACC = 0.18f;

    public record Offset(float pitchDeg, float yawDeg, float rollDeg) {
        public static final Offset ZERO = new Offset(0f, 0f, 0f);

        public boolean isZero() {
            return Math.abs(pitchDeg) < 1e-4f && Math.abs(yawDeg) < 1e-4f && Math.abs(rollDeg) < 1e-4f;
        }
    }

    private record Sent(long ms, Vec3 dir) {}

    private final ArrayDeque<Sent> pending = new ArrayDeque<>();
    /** 最近一發的偏移（度；右／上為正）。 */
    private float devRight, devUp;
    private long traceMs = Long.MIN_VALUE;
    private float refAcc;
    private float curPitch, curYaw, curRoll;

    /** 本人送出腰射開火請求時記下槍管方向（開鏡不記：開鏡沒有這層晃動）。 */
    public synchronized void onShotSent(long nowMs, Vec3 dir, boolean ads) {
        if (ads || dir == null || dir.lengthSqr() < 1.0e-8) return;
        prune(nowMs);
        while (pending.size() >= 16) pending.pollFirst();
        pending.addLast(new Sent(nowMs, dir.normalize()));
    }

    /**
     * 伺服器回傳本人這一發的實際彈道（第一顆彈丸的初速方向）。
     * @return 有對應到送出的請求並更新偏移時為 true
     */
    public synchronized boolean onShotTraced(long nowMs, Vec3 pelletDir, float accNow) {
        if (pelletDir == null || pelletDir.lengthSqr() < 1.0e-8) return false;
        prune(nowMs);
        Vec3 pellet = pelletDir.normalize();
        Sent best = null;
        double bestDot = Math.cos(Math.toRadians(MATCH_MAX_DEG));
        for (Sent s : pending) {
            double dot = s.dir().dot(pellet);
            if (dot >= bestDot) {
                bestDot = dot;
                best = s;
            }
        }
        if (best == null) return false;
        // 這一發和更早送出的請求都已處理完
        Iterator<Sent> it = pending.iterator();
        while (it.hasNext()) {
            Sent s = it.next();
            it.remove();
            if (s == best) break;
        }
        float[] dev = deviationDeg(best.dir(), pellet);
        devRight = clamp(dev[0], MAX_DEVIATION_DEG);
        devUp = clamp(dev[1], MAX_DEVIATION_DEG);
        traceMs = nowMs;
        refAcc = Math.max(MIN_REF_ACC, accNow);
        return true;
    }

    /** 實際彈道相對送出方向的偏移角（度）：[0]＝往右，[1]＝往上。 */
    public static float[] deviationDeg(Vec3 sent, Vec3 pellet) {
        Vec3 f = sent.normalize();
        Vec3 right = f.cross(new Vec3(0.0, 1.0, 0.0));
        right = right.lengthSqr() < 1.0e-8 ? new Vec3(1.0, 0.0, 0.0) : right.normalize();
        Vec3 up = right.cross(f).normalize();
        Vec3 p = pellet.normalize();
        return new float[] {
            (float) Math.toDegrees(Math.asin(clampUnit(p.dot(right)))),
            (float) Math.toDegrees(Math.asin(clampUnit(p.dot(up))))
        };
    }

    /**
     * 每幀更新並回傳要疊到槍身（雙手跟隨）的角度。
     * @param accNow 目前（含冷卻）的後座累積值 0～1
     * @param hipMix 腰射權重：開鏡、換彈時為 0（狀態照常回穩，只是不顯示）
     */
    public synchronized Offset update(float dtSec, long nowMs, float accNow, float hipMix) {
        float dt = Math.max(0f, Math.min(0.1f, dtSec));
        float acc = Math.max(0f, Math.min(1f, accNow));
        refAcc = Math.max(refAcc, acc);

        float hold = 0f;
        float impulse = 0f;
        if (traceMs != Long.MIN_VALUE) {
            long since = Math.max(0L, nowMs - traceMs);
            hold = since < SYNC_GRACE_MS ? 1f : (refAcc > 1.0e-4f ? Math.min(1f, acc / refAcc) : 0f);
            impulse = IMPULSE_GAIN * (float) Math.exp(-IMPULSE_DECAY * since / 1000.0);
            if (hold <= 0f && impulse < 1.0e-3f) traceMs = Long.MIN_VALUE;
        }
        float follow = DEVIATION_FOLLOW * hold + impulse;
        float t = nowMs / 1000.0f;
        float tremor = TREMOR_DEG * acc;
        float tremorPitch = (float) (Math.sin(t * 10.7 + 0.7) + 0.5 * Math.sin(t * 17.9 + 2.1)) / 1.5f * tremor;
        float tremorYaw = (float) (Math.sin(t * 9.1) + 0.6 * Math.sin(t * 14.3 + 1.3)) / 1.6f * tremor;
        float tremorRoll = (float) (Math.sin(t * 7.3 + 0.4) + 0.5 * Math.sin(t * 12.1 + 2.7)) / 1.5f * TREMOR_ROLL_DEG * acc;

        float targetPitch = devUp * follow + tremorPitch;
        float targetYaw = -devRight * follow + tremorYaw;          // 子彈往右偏 → 槍口朝右（yaw 負）
        float targetRoll = -devRight * ROLL_PER_YAW * follow + tremorRoll; // 往右偏 → 槍頂向右傾

        curPitch = approach(curPitch, targetPitch, dt);
        curYaw = approach(curYaw, targetYaw, dt);
        curRoll = approach(curRoll, targetRoll, dt);

        float mix = Math.max(0f, Math.min(1f, hipMix));
        if (mix <= 0f) return Offset.ZERO;
        return new Offset(curPitch * mix, curYaw * mix, curRoll * mix);
    }

    public synchronized void reset() {
        pending.clear();
        devRight = devUp = 0f;
        traceMs = Long.MIN_VALUE;
        refAcc = 0f;
        curPitch = curYaw = curRoll = 0f;
    }

    /** 偏出去時快（瞬時抖動），回正時慢（平滑回穩）。 */
    private static float approach(float cur, float target, float dt) {
        float rate = Math.abs(target) > Math.abs(cur) ? 30f : 9f;
        return cur + (target - cur) * (1f - (float) Math.exp(-rate * dt));
    }

    private void prune(long nowMs) {
        while (!pending.isEmpty() && nowMs - pending.peekFirst().ms() > MATCH_WINDOW_MS) pending.pollFirst();
    }

    private static float clamp(float v, float max) {
        return Math.max(-max, Math.min(max, v));
    }

    private static double clampUnit(double v) {
        return Math.max(-1.0, Math.min(1.0, v));
    }
}
