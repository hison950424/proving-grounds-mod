package com.provinggrounds.client.anim;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: RecoilContinuity.java
 * 目的: 後座疊加。新的一發從畫面上當下的後座偏移繼續往上加：舊偏移照阻尼曲線自己回正，
 *   再疊上新一發的 fire 軌道，不歸零重播。
 */
public final class RecoilContinuity {

    /** 與 generate_gun_models.py 的 fire 軌道一致：到峰值時間、回正時間（阻尼係數見 DampedEase）。 */
    public static final float ATTACK_SEC = 0.030f;
    public static final float RECOVER_SEC = 0.19f;

    /** 超過這麼久沒畫（切視角等），記住的偏移作廢。 */
    private static final long STALE_MS = 250L;

    public record Result(Map<String, BedrockKeyframeAnimator.BonePose> delta, float rollDeg) {}

    private long shotId;
    private long shownAtMs;
    private BedrockKeyframeAnimator.BonePose shown;
    private BedrockKeyframeAnimator.BonePose carried;
    private float shownRoll, carriedRoll;

    /** 指數阻尼回正：0 秒為 1 且速度為 0，RECOVER_SEC 時剛好歸零。 */
    public static float settle(float sec) {
        return DampedEase.settle(sec / RECOVER_SEC);
    }

    /** 換彈、切槍時丟掉殘留後座。 */
    public void reset() {
        shown = null;
        carried = null;
        shownRoll = 0.0f;
        carriedRoll = 0.0f;
    }

    /**
     * @param delta   本幀 fire 軌道的差值
     * @param shot    每一發不同的識別值（開火時間戳，毫秒）
     * @param sec     距離該發的秒數
     * @param rollDeg 該發的隨機橫滾
     * @return 疊加後的差值，以及交給 ProceduralBlendLayer 的橫滾
     */
    public Result apply(Map<String, BedrockKeyframeAnimator.BonePose> delta, long shot, float sec, float rollDeg) {
        long nowMs = shot + (long) (sec * 1000.0f);
        if (nowMs - shownAtMs > STALE_MS) reset();
        shownAtMs = nowMs;
        if (shot != shotId) {
            shotId = shot;
            carried = shown;
            carriedRoll = shownRoll;
        }
        BedrockKeyframeAnimator.BonePose own = delta.get("weapon_anchor");
        BedrockKeyframeAnimator.BonePose total = own != null ? own.copy() : new BedrockKeyframeAnimator.BonePose();
        // 橫滾以「實際角度」累計，避免兩發的隨機方向不同時跳一下
        float roll = rollDeg * envelope(total);
        float w = carried != null ? settle(sec) : 0.0f;
        Map<String, BedrockKeyframeAnimator.BonePose> out = delta;
        if (w > 0.0f) {
            total.position.add(carried.position.x * w, carried.position.y * w, carried.position.z * w);
            total.rotationDeg.add(carried.rotationDeg.x * w, carried.rotationDeg.y * w, carried.rotationDeg.z * w);
            roll += carriedRoll * w;
            out = new LinkedHashMap<>(delta);
            out.put("weapon_anchor", total);
        }
        shown = total.copy();
        shownRoll = roll;
        // ProceduralBlendLayer 會再乘一次俯仰包絡，這裡先除回去
        float env = envelope(total);
        return new Result(out, env > 1e-4f ? roll / env : 0.0f);
    }

    private static float envelope(BedrockKeyframeAnimator.BonePose kick) {
        return Math.max(0.0f, Math.min(1.0f, kick.rotationDeg.x / ProceduralBlendLayer.RECOIL_PITCH_DEG));
    }
}
