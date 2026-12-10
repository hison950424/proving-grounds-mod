package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.HolsterTransition;
import com.provinggrounds.gun.WeaponHandling;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 全武器通用收槍過渡（Holster Transition）狀態機。
 * 第二版：收槍總時長＝各自掏槍時間（raise 軌道×重量），動作＝微幅上提蓄力 → 弧線下壓內傾沉出下緣。
 */
class V101HolsterTransitionTest {

    private static final Map<String, Float> WEIGHT = Map.of("glock_17", 1.0f, "m416", 1.35f);

    private static BedrockKeyframeAnimator anim(String weapon) {
        return BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/" + weapon + ".animation.json");
    }

    private static float equipMs(String weapon) {
        return HolsterTransition.equipMs(anim(weapon).getClip(WeaponHandling.DRAW_CLIP).animationLength(), WEIGHT.get(weapon));
    }

    @Test
    void holsterLengthEqualsEachWeaponsEquipDuration() {
        // 與 ClientGunAnim 播抬槍的實際長度一致：raise 軌道長度 ÷（dt／重量）＝長度×重量
        for (String weapon : List.of("glock_17", "m416")) {
            float clip = anim(weapon).getClip(WeaponHandling.DRAW_CLIP).animationLength();
            float playedMs = 0f;
            float t = 0f;
            while (t < clip) {
                t += WeaponHandling.drawAdvanceSec(false, true, 0.001f, WEIGHT.get(weapon));
                playedMs += 1f;
            }
            assertEquals(playedMs, equipMs(weapon), 2.0f, weapon + " 收槍＝實際掏槍時間");
        }
        assertEquals(360f, equipMs("glock_17"), 0.5f, "Glock 收槍 0.36 秒（7.2 tick）");
        assertEquals(540f, equipMs("m416"), 0.5f, "M416 收槍 0.40×1.35＝0.54 秒（10.8 tick）");
        assertTrue(equipMs("m416") > equipMs("glock_17"), "步槍收槍比手槍沉");
        assertEquals(HolsterTransition.FALLBACK_PISTOL_MS, equipMs("glock_17"), 0.5f);
        assertEquals(HolsterTransition.FALLBACK_RIFLE_MS, equipMs("m416"), 0.5f);
        assertTrue(HolsterTransition.ITEM_RISE_TICKS >= 2f && HolsterTransition.ITEM_RISE_TICKS <= 3f);
    }

    @Test
    void stateMachineRunsTheFullEquipLengthAndFinishesOnce() {
        for (String weapon : List.of("glock_17", "m416")) {
            float ms = equipMs(weapon);
            HolsterTransition h = new HolsterTransition();
            assertFalse(h.request(0, 0, weapon.equals("glock_17"), ms, 1000L), "選同一格不收槍");
            assertTrue(h.request(0, 4, weapon.equals("glock_17"), ms, 1000L));
            long len = (long) ms;
            float prev = -1f;
            for (long t = 1000L; t <= 1000L + len; t += 5L) {
                float p = h.progress(t);
                assertTrue(p >= prev - 1e-6f, "進度單調增加");
                assertTrue(h.active(), "收槍全程鎖定開火／開鏡／換彈");
                prev = p;
            }
            assertEquals(0f, h.progress(1000L), 1e-6f);
            assertFalse(h.holsterDone(1000L + len - 10L), weapon + " 播滿掏槍時間前不切格");
            assertTrue(h.holsterDone(1000L + len + 1L));
            assertEquals(1f, h.progress(1000L + len + 1L), 1e-6f);
            assertEquals(4, h.targetSlot());
        }
    }

    @Test
    void repeatedScrollOnlyHolstersOnceWithTheLongerLength() {
        float ms = equipMs("m416");
        HolsterTransition h = new HolsterTransition();
        h.request(1, 2, false, ms, 0L);
        h.request(1, 3, false, ms, 90L);
        h.request(1, 6, false, ms * 3f, 300L); // 收槍中再要求不會重設長度
        assertEquals(ms, h.fullMs(), 1e-3f);
        long len = (long) ms;
        assertFalse(h.holsterDone(len - 1L), "連續切格不重播收槍");
        assertTrue(h.holsterDone(len + 1L), "收槍長度從第一下算");
        assertEquals(6, h.targetSlot());
        assertEquals(1, h.fromSlot());
    }

    @Test
    void switchingBackToTheGunReturnsSmoothlyWithoutSwitching() {
        float ms = equipMs("m416");
        HolsterTransition h = new HolsterTransition();
        h.request(2, 5, false, ms, 0L);
        float mid = h.progress(300L);
        h.request(2, 2, false, ms, 300L);
        assertEquals(HolsterTransition.Phase.RETURNING, h.phase());
        assertEquals(mid, h.progress(300L), 1e-5f, "收回從目前進度接續，不跳");
        float prev = mid;
        for (long t = 300L; t <= 700L; t += 4L) {
            float p = h.progress(t);
            assertTrue(p <= prev + 1e-6f, "收回單調");
            assertTrue(h.active(), "收回中仍鎖定");
            prev = p;
        }
        assertTrue(h.returnDone(700L));
        assertFalse(h.holsterDone(700L), "切回原槍不換格");
        assertEquals(0f, h.progress(700L), 1e-6f);
        // 收回途中又切走：從目前進度接著收，速度與完整收槍相同
        HolsterTransition g = new HolsterTransition();
        g.request(0, 3, true, 360f, 0L);
        g.request(0, 0, true, 360f, 200L);
        float p = g.progress(230L);
        g.request(0, 7, true, 360f, 230L);
        assertEquals(HolsterTransition.Phase.HOLSTERING, g.phase());
        assertEquals(p, g.progress(230L), 1e-5f);
        assertEquals(p + 100f / 360f, g.progress(330L), 1e-3f);
        assertEquals(7, g.targetSlot());
        // 收回途中的姿勢連續（不跳）
        float[] before = HolsterTransition.holsterPose(true, g.progress(229L));
        float[] after = HolsterTransition.holsterPose(true, g.progress(231L));
        for (int i = 0; i < 6; i++) assertEquals(before[i], after[i], 1.5f);
    }

    @Test
    void anticipationLiftsThenArcsDownAndOutOfTheBottomEdge() {
        float tanHalf = (float) Math.tan(Math.toRadians(35.0));
        for (String weapon : List.of("glock_17", "m416")) {
            boolean pistol = weapon.equals("glock_17");
            var anchor = anim(weapon).evaluateClip("idle", 0f).get("weapon_anchor").position;
            // 1) 蓄力：前 22% 槍身微微上提、槍口上揚
            float[] wind = HolsterTransition.holsterPose(pistol, HolsterTransition.ANTICIPATION);
            assertTrue(wind[1] > 0.3f && wind[1] < 1.0f, weapon + " 微幅上提：" + wind[1]);
            assertTrue(wind[3] > 3f && wind[3] < 10f, weapon + " 槍口略揚蓄力：" + wind[3]);
            // 2) 弧線：釋放後槍口下壓領先、槍身下沉落後
            float[] full = HolsterTransition.holsterPose(pistol, 1f);
            float[] mid = HolsterTransition.holsterPose(pistol, 0.55f);
            float pitchFrac = mid[3] / full[3], dropFrac = mid[1] / full[1];
            assertTrue(pitchFrac > dropFrac + 0.05f, weapon + " 槍口先點下、槍身後沉＝弧線：" + pitchFrac + " vs " + dropFrac);
            assertTrue(mid[5] > 0f, weapon + " 下壓中內傾");
            // 3) 過程看得到：進度一半時槍身錨點仍在畫面內
            float[] half = HolsterTransition.holsterPose(pistol, 0.5f);
            assertTrue((anchor.y + half[1]) / -(anchor.z + half[2]) > -tanHalf, weapon + " 收槍一半還看得到");
            // 4) 收完：在畫面下緣外
            float y = anchor.y + full[1], z = anchor.z + full[2];
            assertTrue(y / -z < -tanHalf * 1.5f, weapon + " 收完槍身錨點要在畫面下緣外：" + (y / -z));
            assertTrue(full[3] < -30f, weapon + " 槍口下壓");
            assertTrue(full[5] > 0f, weapon + " 微幅內傾");
            // 5) 起點完全不動、姿勢連續（除了蓄力釋放那一下的速度突變，位置本身不跳）
            float[] zero = HolsterTransition.holsterPose(pistol, 0f);
            for (float v : zero) assertEquals(0f, v, 1e-6f);
            float[] prev = zero;
            for (int i = 1; i <= 200; i++) {
                float[] cur = HolsterTransition.holsterPose(pistol, i / 200f);
                for (int k = 0; k < 6; k++) assertTrue(Math.abs(cur[k] - prev[k]) < 1.6f, weapon + " 第 " + i + " 步分量 " + k + " 跳動");
                prev = cur;
            }
        }
        float[] rifle = HolsterTransition.holsterPose(false, 1f), pistol = HolsterTransition.holsterPose(true, 1f);
        assertTrue(rifle[0] > 1.5f, "步槍沉入右下方");
        assertTrue(pistol[3] < rifle[3], "手槍手腕下壓更深");
    }
}
