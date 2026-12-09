package com.provinggrounds.client.anim;

import com.provinggrounds.gun.SprayPattern;

import javax.annotation.Nullable;

/**
 * 檔案: SprayView.java
 * 目的: 客戶端預測腰射彈道飄移（gun/SprayPattern），並算出第一人稱槍身要跟隨的角度。
 *   - 擊發瞬間用與伺服器相同的狀態機預測這一發的偏移（不等伺服器回應，槍身立刻動）。
 *   - 停火靜止後（QUIET_MS）改採伺服器同步回來的權威狀態，修正連線抖動造成的小誤差。
 *   - 槍身只跟隨實際彈道偏移的 40%（SprayPattern.VISUAL_SCALE），側傾＝槍身偏角 × 0.35；
 *     角度變化受全局重量限速（WeightSlew 槍身角速度上限）約束。
 * 純邏輯（不碰 net.minecraft.client），可單元測試。
 */
public final class SprayView {

    public static final SprayView LOCAL = new SprayView();
    /** 最後一發後多久沒再開火就改用伺服器狀態。 */
    static final long QUIET_MS = 450L;

    /** 槍身要疊加的角度（度）：pitch 正＝槍口上抬、yaw 正＝槍口朝右、roll 正＝槍頂朝右傾。 */
    public record Pose(float pitchDeg, float yawDeg, float rollDeg) {
        public static final Pose ZERO = new Pose(0f, 0f, 0f);
    }

    @Nullable private SprayPattern.State predicted;
    /** predicted.lastShotTick 對應的本機時間（毫秒）。 */
    private long anchorMs;
    private long lastLocalShotMs = Long.MIN_VALUE / 4;
    @Nullable private String key;
    private float shownPitch, shownYaw;

    /**
     * 本人送出腰射開火請求（有子彈）：預測這一發的偏移並推進狀態。
     * @param server 物品上伺服器同步的狀態（可為 null）
     */
    public synchronized SprayPattern.Shot onShotSent(String weaponKey, @Nullable SprayPattern.State server, long gameTick,
                                                     long nowMs, SprayPattern.Profile profile, double intervalMs) {
        reconcile(weaponKey, server, gameTick, nowMs);
        SprayPattern.Shot shot = SprayPattern.fire(predicted, gameTick, profile, intervalMs);
        predicted = shot.next();
        anchorMs = nowMs;
        lastLocalShotMs = nowMs;
        return shot;
    }

    /**
     * 每幀：目前彈道偏移（100%）推到此刻，乘 40% 與腰射權重後經限速輸出。
     * @param hipMix 腰射權重（開鏡、換彈為 0：開鏡子彈不走飄移）
     */
    public synchronized Pose update(String weaponKey, @Nullable SprayPattern.State server, long gameTick, long nowMs,
                                    float dtSec, SprayPattern.Profile profile, double intervalMs, float hipMix) {
        reconcile(weaponKey, server, gameTick, nowMs);
        float tp = 0f, ty = 0f;
        if (predicted != null && predicted.lastShotTick() != Long.MIN_VALUE) {
            SprayPattern.State now = SprayPattern.settle(predicted, Math.max(0L, nowMs - anchorMs), profile, intervalMs);
            float mix = Math.max(0f, Math.min(1f, hipMix)) * SprayPattern.VISUAL_SCALE;
            tp = now.pitch() * mix;
            ty = now.yaw() * mix;
        }
        float maxStep = WeightSlew.GUN_MAX_DEG_PER_SEC * Math.max(0f, Math.min(0.1f, dtSec));
        shownPitch += clamp(tp - shownPitch, maxStep);
        shownYaw += clamp(ty - shownYaw, maxStep);
        return new Pose(shownPitch, shownYaw, shownYaw * SprayPattern.ROLL_PER_YAW);
    }

    /** 目前畫面上的槍身角度（不推進）。 */
    public synchronized Pose shown() {
        return new Pose(shownPitch, shownYaw, shownYaw * SprayPattern.ROLL_PER_YAW);
    }

    public synchronized void reset() {
        predicted = null;
        key = null;
        shownPitch = shownYaw = 0f;
        lastLocalShotMs = Long.MIN_VALUE / 4;
    }

    private void reconcile(String weaponKey, @Nullable SprayPattern.State server, long gameTick, long nowMs) {
        boolean switched = !weaponKey.equals(key);
        key = weaponKey;
        boolean quiet = nowMs - lastLocalShotMs > QUIET_MS;
        if (!switched && !quiet) return;
        if (server == null) {
            if (switched) predicted = null;
            return;
        }
        if (switched || !server.equals(predicted)) {
            predicted = server;
            long ticksAgo = server.lastShotTick() == Long.MIN_VALUE ? 0L : Math.max(0L, gameTick - server.lastShotTick());
            anchorMs = nowMs - ticksAgo * SprayPattern.MS_PER_TICK;
        }
    }

    private static float clamp(float v, float max) {
        return Math.max(-max, Math.min(max, v));
    }
}
