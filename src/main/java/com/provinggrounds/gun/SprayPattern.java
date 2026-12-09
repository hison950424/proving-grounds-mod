package com.provinggrounds.gun;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: SprayPattern.java
 * 目的: 《特戰英豪》式腰射彈道：垂直上揚封頂＋左右不定時飄移到定點（純數學，雙端共用、可單元測試）。
 *   - 垂直：每發 +pitchPerShot，到 maxVerticalPitch 封頂維持。
 *   - 水平：朝目前目標定點（±maxHorizontalYaw）以 horizontalDriftSpeed 等速橫移；抵達後鉗制停留，
 *     停留時間由 swaySwitchWindow 區間內的決定性亂數決定，時間到才換向飄往另一側。
 *   - 停火：超過射擊間隔後依 recoveryTime 平滑（smoothstep）阻尼回正；完全回正後下一串重新抽方向。
 *   - 同步：亂數只由狀態內的 seed 與換向次數決定，時間只用遊戲刻；連射中（間隔 ≤ 射速間隔＋1 刻）
 *     一律以標稱射速間隔推進，所以伺服器（權威）與客戶端（預測）在相同輸入下算出完全相同的偏移。
 *   - 每發子彈用「擊發前」的狀態，所以首發永遠不偏。
 *   - 後座蓄力 recoilBuildup（0～1）：每發 +1/buildupShots；未蓄滿前水平定點幅度只有 {@link #PRE_CHARGE_YAW_SCALE}（10%）
 *     的微幅抖動，以垂直壓槍為主；蓄滿（charged）立即恢復 100% 不定時換向＋定點鉗制。停火後依 recoveryTime 線性冷卻，
 *     蓄力值低於 {@link #RELEASE_THRESHOLD} 才解除 charged、重新收斂（遲滯，避免短暫停頓就來回跳）。
 * 角度慣例：pitch 正＝往上，yaw 正＝往右（相對視角）。
 */
public final class SprayPattern {

    public static final long MS_PER_TICK = 50L;
    /** 第一人稱槍身只跟隨實際彈道偏移的比例（彈道 100%）。 */
    public static final float VISUAL_SCALE = 0.40f;
    /** 槍身側傾＝槍身水平偏角 × 此值。 */
    public static final float ROLL_PER_YAW = 0.35f;
    private static final int DEFAULT_SEED = 0x5EED_1234;
    /** 蓄力未滿時水平飄移幅度（相對 maxHorizontalYaw）。 */
    public static final float PRE_CHARGE_YAW_SCALE = 0.10f;
    /** 停火冷卻到蓄力值低於此門檻才解除「已蓄滿」狀態。 */
    public static final float RELEASE_THRESHOLD = 0.5f;

    private SprayPattern() {}

    /** 武器參數（weapon JSON ballistics_profile.spray）。 */
    public record Profile(float maxVerticalPitch, float pitchPerShot, float maxHorizontalYaw,
                          int swayMinMs, int swayMaxMs, float horizontalDriftSpeed, int recoveryMs, int buildupShots) {

        public static Profile defaultsFor(WeaponCategory category) {
            return switch (category) {
                case PISTOL -> new Profile(3.2f, 0.95f, 1.6f, 200, 380, 14.0f, 220, 3);
                case AR -> new Profile(6.5f, 1.15f, 3.8f, 240, 460, 18.0f, 340, 5);
                case SMG -> new Profile(4.5f, 0.70f, 2.6f, 200, 400, 16.0f, 280, 6);
                case DMR -> new Profile(5.0f, 1.60f, 1.8f, 260, 480, 12.0f, 380, 3);
                case SR -> new Profile(3.0f, 3.00f, 0.8f, 300, 500, 8.0f, 450, 1);
                case SG -> new Profile(4.0f, 2.00f, 1.5f, 250, 450, 10.0f, 400, 2);
            };
        }

        /** 夾到合理範圍（JSON 讀入用）。 */
        public Profile sanitized() {
            int lo = Math.max(10, Math.min(5000, swayMinMs));
            int hi = Math.max(lo, Math.min(5000, swayMaxMs));
            return new Profile(clamp(maxVerticalPitch, 0f, 30f), clamp(pitchPerShot, 0f, 15f),
                clamp(maxHorizontalYaw, 0f, 20f), lo, hi, clamp(horizontalDriftSpeed, 0.1f, 360f),
                Math.max(10, Math.min(5000, recoveryMs)), Math.max(1, Math.min(64, buildupShots)));
        }
    }

    /**
     * 每把槍的彈道狀態（資料元件 spray_state）。
     * @param target   目前飄往的定點方向 +1／-1
     * @param holdMs   抵達定點後還要停留多久（毫秒）；飄移途中不倒數
     * @param lastShotTick 最後一發的遊戲刻；Long.MIN_VALUE＝沒射過
     * @param switches 已抽過幾次亂數（換向次數），與 seed 一起決定下一個停留時間與方向
     * @param buildup  後座蓄力值 0～1（每發 +1/buildupShots，停火冷卻）
     * @param charged  已蓄滿：水平恢復 100% 幅度，冷卻到 RELEASE_THRESHOLD 以下才解除
     */
    public record State(float pitch, float yaw, int target, int holdMs, long lastShotTick, int seed, int switches,
                        float buildup, boolean charged) {
        public static State fresh(int seed) {
            return new State(0f, 0f, 0, 0, Long.MIN_VALUE, seed, 0, 0f, false);
        }

        State withYaw(float yaw, int target, int holdMs, int switches) {
            return new State(pitch, yaw, target, holdMs, lastShotTick, seed, switches, buildup, charged);
        }

        State withBuildup(float buildup, boolean charged) {
            return new State(pitch, yaw, target, holdMs, lastShotTick, seed, switches, buildup, charged);
        }
    }

    /** 目前水平飄移幅度倍率：未蓄滿 10%、蓄滿 100%。 */
    public static float yawScale(State s) {
        return s.charged() ? 1.0f : PRE_CHARGE_YAW_SCALE;
    }

    /** 擊發後蓄力 +1/buildupShots，到 1.0 即標記已蓄滿。 */
    public static State charge(State s, Profile p) {
        float b = s.buildup() + 1.0f / Math.max(1, p.buildupShots()) + 1.0e-5f;
        if (b > 1.0f - 1.0e-4f) b = 1.0f;
        return s.withBuildup(b, s.charged() || b >= 1.0f);
    }

    /** 停火冷卻 idleMs：蓄力以 recoveryTime 線性降到 0，低於門檻解除已蓄滿。 */
    public static State cool(State s, double idleMs, Profile p) {
        if (idleMs <= 0.0 || s.buildup() <= 0f) return s;
        float b = (float) Math.max(0.0, s.buildup() - idleMs / Math.max(1.0, p.recoveryMs()));
        return s.withBuildup(b, s.charged() && b >= RELEASE_THRESHOLD);
    }

    /** 一發的結果：這發子彈的偏移（度）與擊發後的新狀態。 */
    public record Shot(float pitch, float yaw, State next) {}

    /** 擊發：以擊發前（推進到這一刻）的狀態決定偏移，之後垂直累加。 */
    public static Shot fire(@Nullable State state, long gameTick, Profile p, double fireIntervalMs) {
        State s = state != null ? state : State.fresh(DEFAULT_SEED);
        if (s.lastShotTick() == Long.MIN_VALUE || gameTick < s.lastShotTick()) {
            s = burstReset(s, p);
        } else {
            long gapMs = (gameTick - s.lastShotTick()) * MS_PER_TICK;
            double interval = Math.max(1.0, fireIntervalMs);
            double effective = gapMs <= interval + MS_PER_TICK ? interval : gapMs; // 連射：一律用標稱間隔
            s = settle(s, effective, p, interval);
        }
        float nextPitch = Math.min(p.maxVerticalPitch(), s.pitch() + p.pitchPerShot());
        State next = charge(new State(nextPitch, s.yaw(), s.target(), s.holdMs(), gameTick, s.seed(), s.switches(),
            s.buildup(), s.charged()), p);
        return new Shot(s.pitch(), s.yaw(), next);
    }

    /**
     * 從最後一發起經過 elapsedMs 後的狀態：前 intervalMs 內水平照常飄移，之後依 recoveryTime 回正，
     * 完全回正就重設成新一串（重新抽方向）。客戶端畫面也用它算目前槍身該在的位置。
     */
    public static State settle(State s, double elapsedMs, Profile p, double intervalMs) {
        if (s.target() == 0) s = burstReset(s, p);
        double drift = Math.max(0.0, Math.min(elapsedMs, intervalMs));
        s = advanceYaw(s, drift, p);
        double idle = elapsedMs - intervalMs;
        if (idle <= 0.0) return s;
        double k = idle / Math.max(1.0, p.recoveryMs());
        if (k >= 1.0) return burstReset(s, p);
        float f = (float) (1.0 - k * k * (3.0 - 2.0 * k));
        State cooled = cool(s, idle, p);
        return new State(s.pitch() * f, s.yaw() * f, s.target(), s.holdMs(), s.lastShotTick(), s.seed(), s.switches(),
            cooled.buildup(), cooled.charged());
    }

    /** 水平定點飄移狀態機推進 dtMs。 */
    static State advanceYaw(State s, double dtMs, Profile p) {
        float yaw = s.yaw();
        int target = s.target();
        int hold = s.holdMs();
        int switches = s.switches();
        double rem = dtMs;
        float speed = Math.max(0.1f, p.horizontalDriftSpeed()) / 1000.0f; // 度／毫秒
        float amp = p.maxHorizontalYaw() * yawScale(s); // 蓄力未滿只有 10% 微幅抖動
        for (int guard = 0; rem > 1.0e-9 && guard < 64; guard++) {
            float goal = target * amp;
            if (yaw != goal) {
                double need = Math.abs(goal - yaw) / speed;
                if (need >= rem) {
                    yaw += (float) (Math.signum(goal - yaw) * speed * rem);
                    rem = 0.0;
                } else {
                    yaw = goal; // 抵達定點：鉗制
                    rem -= need;
                }
            } else if (hold >= rem) {
                hold -= (int) Math.ceil(rem);
                rem = 0.0;
            } else {
                rem -= hold;
                target = -target; // 換向
                switches++;
                hold = holdWindow(s.seed(), switches, p);
            }
        }
        return s.withYaw(yaw, target, Math.max(0, hold), switches);
    }

    /** 新一串：歸零並以決定性亂數抽起始方向與第一次停留時間。 */
    static State burstReset(State s, Profile p) {
        int switches = s.switches() + 1;
        int dir = (mix(s.seed(), switches) & 1L) == 0L ? 1 : -1;
        return new State(0f, 0f, dir, holdWindow(s.seed(), switches, p), s.lastShotTick(), s.seed(), switches, 0f, false);
    }

    static int holdWindow(int seed, int n, Profile p) {
        int span = Math.max(0, p.swayMaxMs() - p.swayMinMs());
        long r = (mix(seed, n * 31 + 7) >>> 1) % (span + 1L);
        return p.swayMinMs() + (int) r;
    }

    /** splitmix64：純整數、雙端一致。 */
    static long mix(int seed, int n) {
        long z = ((long) seed << 32) ^ (n & 0xFFFFFFFFL);
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * 把世界向量在視角座標系裡轉：先往上 pitchUpDeg、再往右 yawRightDeg。
     * 等同第一人稱 PoseStack 的 rotateY(-yaw)·rotateX(pitch)（相機空間 +X 右、+Y 上、-Z 前）。
     */
    public static Vec3 rotateInView(Vec3 v, float viewYawDeg, float viewPitchDeg, float pitchUpDeg, float yawRightDeg) {
        if (Math.abs(pitchUpDeg) < 1.0e-6f && Math.abs(yawRightDeg) < 1.0e-6f) return v;
        Vec3 forward = Vec3.directionFromRotation(viewPitchDeg, viewYawDeg);
        double yaw = Math.toRadians(viewYawDeg);
        Vec3 right = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
        Vec3 up = right.cross(forward);
        double x = v.dot(right), y = v.dot(up), z = -v.dot(forward);
        // rotateX(pitch)
        double a = Math.toRadians(pitchUpDeg);
        double y1 = y * Math.cos(a) - z * Math.sin(a);
        double z1 = y * Math.sin(a) + z * Math.cos(a);
        // rotateY(-yawRight)
        double b = Math.toRadians(-yawRightDeg);
        double x2 = x * Math.cos(b) + z1 * Math.sin(b);
        double z2 = -x * Math.sin(b) + z1 * Math.cos(b);
        return right.scale(x2).add(up.scale(y1)).add(forward.scale(-z2));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
