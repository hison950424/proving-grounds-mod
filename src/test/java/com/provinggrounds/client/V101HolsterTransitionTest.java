package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.HolsterTransition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2026-12 全武器通用收槍過渡（Holster Transition）狀態機。 */
class V101HolsterTransitionTest {

    @Test
    void holsterLengthsMatchTheSpec() {
        float rifleTicks = HolsterTransition.holsterMs(false) / 50f, pistolTicks = HolsterTransition.holsterMs(true) / 50f;
        assertTrue(rifleTicks >= 4f && rifleTicks <= 5f, "步槍收槍 4～5 tick：" + rifleTicks);
        assertTrue(pistolTicks >= 3f && pistolTicks <= 4f, "手槍收槍 3～4 tick：" + pistolTicks);
        assertTrue(HolsterTransition.ITEM_RISE_TICKS >= 2f && HolsterTransition.ITEM_RISE_TICKS <= 3f);
    }

    @Test
    void sinksWithABurstCurveAndFinishesOnce() {
        HolsterTransition h = new HolsterTransition();
        assertFalse(h.request(0, 0, false, 1000L), "選同一格不收槍");
        assertTrue(h.request(0, 4, false, 1000L));
        long len = (long) HolsterTransition.holsterMs(false);
        float prev = -1f;
        for (long t = 1000L; t <= 1000L + len; t += 5L) {
            float w = h.weight(t);
            assertTrue(w >= prev - 1e-6f, "下沉量單調增加");
            prev = w;
        }
        assertEquals(0f, h.weight(1000L), 1e-6f);
        assertTrue(h.weight(1000L + len / 4) > 0.5f, "爆發：前 1/4 時間就沉過一半");
        assertFalse(h.holsterDone(1000L + len - 10L));
        assertTrue(h.holsterDone(1000L + len));
        assertEquals(1f, h.weight(1000L + len), 1e-6f);
        assertEquals(4, h.targetSlot());
    }

    @Test
    void repeatedScrollOnlyUpdatesTheFinalTarget() {
        HolsterTransition h = new HolsterTransition();
        h.request(1, 2, true, 0L);
        h.request(1, 3, true, 40L);
        h.request(1, 6, true, 90L);
        long len = (long) HolsterTransition.holsterMs(true);
        assertFalse(h.holsterDone(len - 1L), "連續切格不重播收槍");
        assertTrue(h.holsterDone(len), "收槍長度從第一下算");
        assertEquals(6, h.targetSlot());
        assertEquals(1, h.fromSlot());
    }

    @Test
    void switchingBackToTheGunReturnsSmoothlyWithoutSwitching() {
        HolsterTransition h = new HolsterTransition();
        h.request(2, 5, false, 0L);
        float mid = h.weight(100L);
        h.request(2, 2, false, 100L);
        assertEquals(HolsterTransition.Phase.RETURNING, h.phase());
        assertEquals(mid, h.weight(100L), 1e-5f, "收回從目前下沉量接續，不跳");
        float prev = mid;
        for (long t = 100L; t <= 400L; t += 4L) {
            float w = h.weight(t);
            assertTrue(w <= prev + 1e-6f, "收回單調");
            prev = w;
        }
        assertTrue(h.returnDone(400L));
        assertFalse(h.holsterDone(400L), "切回原槍不換格");
        assertEquals(0f, h.weight(400L), 1e-6f);
        // 收回途中又切走：從目前下沉量接著收
        HolsterTransition g = new HolsterTransition();
        g.request(0, 3, true, 0L);
        g.request(0, 0, true, 80L);
        float w = g.weight(100L);
        g.request(0, 7, true, 100L);
        assertEquals(HolsterTransition.Phase.HOLSTERING, g.phase());
        assertEquals(w, g.weight(100L), 1e-5f);
        assertEquals(7, g.targetSlot());
    }

    @Test
    void holsterPosesSinkOutOfTheBottomOfTheScreen() {
        float tanHalf = (float) Math.tan(Math.toRadians(35.0));
        for (String weapon : List.of("glock_17", "m416")) {
            boolean pistol = weapon.equals("glock_17");
            float[] o = HolsterTransition.holsterPose(pistol, 1f);
            var anchor = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/" + weapon + ".animation.json")
                .evaluateClip("idle", 0f).get("weapon_anchor").position;
            float y = anchor.y + o[1], z = anchor.z + o[2];
            assertTrue(y / -z < -tanHalf * 1.5f, weapon + " 收完槍身錨點要在畫面下緣外：" + (y / -z));
            assertTrue(o[3] < -30f, weapon + " 槍口下壓");
            assertTrue(o[5] > 0f, weapon + " 微幅內傾");
        }
        float[] rifle = HolsterTransition.holsterPose(false, 1f), pistol = HolsterTransition.holsterPose(true, 1f);
        assertTrue(rifle[0] > 1.5f, "步槍沉入右下方");
        assertTrue(pistol[3] < rifle[3], "手槍手腕下壓更深");
        assertEquals(0f, HolsterTransition.holsterPose(false, 0f)[1], 1e-6f);
    }
}
