package com.provinggrounds.client.anim;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Random;

/**
 * 檔案: HipfireInstability.java
 * 目的: 腰射後座「失控衝擊感」的第一人稱視覺回饋（純數學，可單元測試；只動畫面，不動彈道與準心）。
 *   - 物理模型：槍身的 Pitch／Yaw／Roll 與向後位移各是一個「欠阻尼彈簧」（質量 1、剛度 ω0²、阻尼 2ζω0）。
 *     沒開火時完全靜止，不再有緩慢的姿勢偏移或持續手抖。
 *   - 擊發瞬間：每一發直接給角速度／速度脈衝（向後、槍口上跳、隨機側向扭轉），約 30～40ms 到達峰值，
 *     像火藥反作用力把槍口震歪。脈衝依當下後座累積值放大。
 *   - 彈道同步：伺服器回傳本人這發的實際彈道後，再補一記朝「子彈實際偏出去方向」的脈衝，
 *     讓槍口被震偏的方向與這發的散布一致。
 *   - 連射：脈衝直接加在目前速度上，前一發還沒回正的殘餘角速度與下一發疊加，
 *     加上欠阻尼回彈（手腕被頂開再拉回、略為過頭）形成高頻震顫；停火後由阻尼自然收斂回正。
 * 輸出角度採右手持槍的姿勢座標：pitch 正＝槍口上抬、yaw 正＝槍口朝左、roll 正＝槍頂向左傾；
 * backPx 正＝槍往鏡頭方向（向後）位移。左手持槍由呼叫端乘 side。
 */
public final class HipfireInstability {

    public static final HipfireInstability LOCAL = new HipfireInstability();

    /** 彈簧自然角頻率（rad/s，約 6 Hz）與阻尼比（< 1＝欠阻尼，會回彈過頭一點）。 */
    public static final float OMEGA = 38.0f;
    public static final float ZETA = 0.36f;
    /** 每發的基本峰值（度／px）：槍口上跳、向後頂、隨機側向偏航與滾轉的最大值。 */
    public static final float KICK_PITCH_DEG = 1.8f;
    public static final float KICK_BACK_PX = 0.55f;
    public static final float KICK_YAW_RANDOM_DEG = 0.9f;
    public static final float KICK_ROLL_RANDOM_DEG = 2.4f;
    /** 後座累積值滿（1.0）時脈衝放大的倍率（冷槍 1 倍 → 滿累積 1＋此值）。 */
    public static final float HEAT_GAIN = 0.9f;
    /** 實際彈道偏移轉成脈衝峰值的比例、每度左右偏移帶出的滾轉、單發偏移上限。 */
    public static final float DEVIATION_FOLLOW = 1.0f;
    public static final float ROLL_PER_YAW = 1.2f;
    public static final float MAX_DEVIATION_DEG = 6.0f;
    /** 疊加後的角度／位移上限，避免連射時無限放大。 */
    public static final float MAX_ANGLE_DEG = 9.0f;
    public static final float MAX_BACK_PX = 1.6f;
    /** 對應開火請求與彈道的時間窗、最大夾角。 */
    public static final long MATCH_WINDOW_MS = 1500L;
    public static final double MATCH_MAX_DEG = 20.0;
    /** 物理積分的子步長（秒）。 */
    private static final float SUB_STEP = 0.004f;

    /** 從靜止給 1 單位初速後的峰值高度與到達時間（欠阻尼彈簧解析解）。 */
    static final float PEAK_PER_VELOCITY;
    public static final float PEAK_TIME_SEC;

    static {
        double sigma = ZETA * OMEGA;
        double wd = OMEGA * Math.sqrt(1.0 - ZETA * ZETA);
        double tPeak = Math.atan2(wd, sigma) / wd;
        PEAK_TIME_SEC = (float) tPeak;
        PEAK_PER_VELOCITY = (float) (Math.exp(-sigma * tPeak) * Math.sin(wd * tPeak) / wd);
    }

    public record Offset(float pitchDeg, float yawDeg, float rollDeg, float backPx) {
        public static final Offset ZERO = new Offset(0f, 0f, 0f, 0f);

        public Offset(float pitchDeg, float yawDeg, float rollDeg) {
            this(pitchDeg, yawDeg, rollDeg, 0f);
        }

        public boolean isZero() {
            return Math.abs(pitchDeg) < 1e-4f && Math.abs(yawDeg) < 1e-4f
                && Math.abs(rollDeg) < 1e-4f && Math.abs(backPx) < 1e-4f;
        }
    }

    private record Sent(long ms, Vec3 dir) {}

    /** 一個軸的彈簧狀態。 */
    private static final class Spring {
        float x, v;

        void kick(float peak) {
            v += peak / PEAK_PER_VELOCITY;
        }

        void step(float dt, float max) {
            float a = -OMEGA * OMEGA * x - 2.0f * ZETA * OMEGA * v;
            v += a * dt;
            x += v * dt;
            if (x > max) { x = max; if (v > 0f) v = 0f; }
            if (x < -max) { x = -max; if (v < 0f) v = 0f; }
        }

        void clear() {
            x = v = 0f;
        }
    }

    private final ArrayDeque<Sent> pending = new ArrayDeque<>();
    private final Spring pitch = new Spring(), yaw = new Spring(), roll = new Spring(), back = new Spring();
    private final Random random;
    private float lastAcc;

    public HipfireInstability() {
        this(new Random());
    }

    /** 測試用：固定亂數種子。 */
    public HipfireInstability(Random random) {
        this.random = random;
    }

    /** 本人送出腰射開火請求：立刻施加擊發脈衝（開鏡不施加：開鏡沒有這層晃動）。 */
    public synchronized void onShotSent(long nowMs, Vec3 dir, boolean ads) {
        if (ads) return;
        float heat = 1.0f + HEAT_GAIN * lastAcc;
        float side = random.nextBoolean() ? 1f : -1f;
        pitch.kick(KICK_PITCH_DEG * heat * (0.85f + 0.3f * random.nextFloat()));
        back.kick(KICK_BACK_PX * heat);
        yaw.kick(KICK_YAW_RANDOM_DEG * heat * (random.nextFloat() * 2f - 1f));
        roll.kick(KICK_ROLL_RANDOM_DEG * heat * side * (0.5f + 0.5f * random.nextFloat()));
        if (dir == null || dir.lengthSqr() < 1.0e-8) return;
        prune(nowMs);
        while (pending.size() >= 16) pending.pollFirst();
        pending.addLast(new Sent(nowMs, dir.normalize()));
    }

    /**
     * 伺服器回傳本人這一發的實際彈道（第一顆彈丸的初速方向）：補一記朝實際偏移方向的脈衝。
     * @return 有對應到送出的請求並施加脈衝時為 true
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
        lastAcc = clamp01(accNow);
        float[] dev = deviationDeg(best.dir(), pellet);
        float devRight = clamp(dev[0], MAX_DEVIATION_DEG);
        float devUp = clamp(dev[1], MAX_DEVIATION_DEG);
        pitch.kick(devUp * DEVIATION_FOLLOW);
        yaw.kick(-devRight * DEVIATION_FOLLOW);                    // 子彈往右偏 → 槍口朝右（yaw 負）
        roll.kick(-devRight * ROLL_PER_YAW * DEVIATION_FOLLOW);    // 往右偏 → 槍頂向右傾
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
     * 每幀推進彈簧並回傳要疊到槍身（雙手跟隨）的角度與向後位移。
     * @param accNow 目前（含冷卻）的後座累積值 0～1，用來放大下一發的脈衝
     * @param hipMix 腰射權重：開鏡、換彈時為 0（物理照常收斂，只是不顯示）
     */
    public synchronized Offset update(float dtSec, long nowMs, float accNow, float hipMix) {
        lastAcc = clamp01(accNow);
        float dt = Math.max(0f, Math.min(0.1f, dtSec));
        while (dt > 1.0e-6f) {
            float h = Math.min(SUB_STEP, dt);
            pitch.step(h, MAX_ANGLE_DEG);
            yaw.step(h, MAX_ANGLE_DEG);
            roll.step(h, MAX_ANGLE_DEG);
            back.step(h, MAX_BACK_PX);
            dt -= h;
        }
        settleIfQuiet(pitch);
        settleIfQuiet(yaw);
        settleIfQuiet(roll);
        settleIfQuiet(back);
        float mix = clamp01(hipMix);
        if (mix <= 0f) return Offset.ZERO;
        return new Offset(pitch.x * mix, yaw.x * mix, roll.x * mix, back.x * mix);
    }

    public synchronized void reset() {
        pending.clear();
        pitch.clear();
        yaw.clear();
        roll.clear();
        back.clear();
        lastAcc = 0f;
    }

    /** 收斂到肉眼看不出時直接歸零，停火後完全靜止。 */
    private static void settleIfQuiet(Spring s) {
        if (Math.abs(s.x) < 2.0e-3f && Math.abs(s.v) < 2.0e-2f) s.clear();
    }

    private void prune(long nowMs) {
        while (!pending.isEmpty() && nowMs - pending.peekFirst().ms() > MATCH_WINDOW_MS) pending.pollFirst();
    }

    private static float clamp(float v, float max) {
        return Math.max(-max, Math.min(max, v));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static double clampUnit(double v) {
        return Math.max(-1.0, Math.min(1.0, v));
    }
}
