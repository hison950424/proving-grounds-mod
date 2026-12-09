package com.provinggrounds.client.anim;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 檔案: PoseContinuity.java
 * 目的: 程式化層（開鏡、握持鎖定、後座）在狀態切換瞬間會整個換一套算法（例如換彈開始 ads 歸零、
 *   換彈結束左手鎖回槍上）。狀態鍵一變，就從上一幀「實際畫出來」的槍身與雙手姿態平滑接到新姿態。
 */
public final class PoseContinuity {

    public static final float BLEND_SEC = 0.14f;
    /** 超過這麼久沒畫（收槍、換物品），舊姿態作廢。 */
    private static final long STALE_MS = 200L;
    private static final String[] BONES = {"weapon_anchor", "right_arm", "left_arm"};

    private final Map<String, BedrockKeyframeAnimator.BonePose> shown = new LinkedHashMap<>();
    private Map<String, BedrockKeyframeAnimator.BonePose> from;
    private Object stateKey;
    private float elapsed;
    private long lastMs;

    /** @param reset true＝本幀本來就該跳接（抬槍從畫面外起手、預覽），不混成。 */
    public Map<String, BedrockKeyframeAnimator.BonePose> apply(
            Map<String, BedrockKeyframeAnimator.BonePose> target, Object key, float dtSec, long nowMs, boolean reset) {
        if (reset || nowMs - lastMs > STALE_MS) {
            from = null;
        } else if (!Objects.equals(key, stateKey) && !shown.isEmpty()) {
            from = new LinkedHashMap<>(shown);
            elapsed = 0.0f;
        }
        stateKey = key;
        lastMs = nowMs;

        Map<String, BedrockKeyframeAnimator.BonePose> out = target;
        if (from != null) {
            elapsed += Math.max(0.0f, dtSec);
            if (elapsed >= BLEND_SEC) {
                from = null;
            } else {
                float w = com.provinggrounds.gun.WeaponHandling.heavyCurve(elapsed / BLEND_SEC);
                out = new LinkedHashMap<>(target);
                for (String bone : BONES) {
                    BedrockKeyframeAnimator.BonePose a = from.get(bone), b = target.get(bone);
                    if (a != null && b != null) out.put(bone, BedrockKeyframeAnimator.BonePose.lerp(a, b, w));
                }
            }
        }
        shown.clear();
        for (String bone : BONES) {
            BedrockKeyframeAnimator.BonePose pose = out.get(bone);
            if (pose != null) shown.put(bone, pose.copy());
        }
        return out;
    }
}
