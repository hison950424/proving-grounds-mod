package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.gun.WeaponHandling;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 切槍首幀原子級重置（手槍切步槍第 1 幀閃現）：
 *   切格只在 tick 開頭／RenderFrameEvent.Pre 發生（早於渲染），同一瞬間原版可見物品與 equipProgress／prev 鎖 0、
 *   新槍立刻開始抬槍並清掉上一把的殘留變換；抬槍第一幀軌道時間固定 0（正下方起手點）。
 */
class V102DrawFrameZeroResetTest {

    private static String src(String rel) throws Exception {
        return Files.readString(Path.of("src/main/java/com/provinggrounds/" + rel), StandardCharsets.UTF_8);
    }

    @Test
    void firstDrawFrameStaysExactlyAtTheLowStartPoint() {
        float tanHalf = (float) Math.tan(Math.toRadians(35.0));
        for (String weapon : List.of("glock_17", "m416")) {
            float w = weapon.equals("m416") ? 1.35f : 1.0f;
            // 不論該幀 dt 多大（掉幀也一樣），抬槍第一幀都不推進
            for (float dt : new float[] {1 / 240f, 1 / 60f, 0.05f}) {
                assertEquals(0f, WeaponHandling.drawAdvanceSec(true, true, dt, w), 0f);
            }
            assertEquals(1 / 60f / w, WeaponHandling.drawAdvanceSec(false, true, 1 / 60f, w), 1e-7f, "之後照重量放慢");
            assertEquals(1 / 60f, WeaponHandling.drawAdvanceSec(false, false, 1 / 60f, w), 1e-7f);
            var a = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/" + weapon + ".animation.json");
            a.transitionTo(WeaponHandling.DRAW_CLIP, 0.0f, true);
            var frame0 = a.advance(WeaponHandling.drawAdvanceSec(true, true, 0.05f, w)).get("weapon_anchor");
            var start = a.evaluateClip(WeaponHandling.DRAW_CLIP, 0f).get("weapon_anchor");
            assertEquals(start.position.y, frame0.position.y, 1e-5f, weapon + " 第一幀就是起手點");
            assertEquals(start.rotationDeg.x, frame0.rotationDeg.x, 1e-5f);
            var rest = a.evaluateClip("idle", 0f).get("weapon_anchor");
            assertTrue(start.position.y < rest.position.y - 10f, weapon + " 起手點在持槍位正下方");
            assertTrue(start.position.y / -start.position.z < -tanHalf, weapon + " 起手點在畫面下緣外");
            // 舊做法（第一幀就推進 dt）在掉幀時已被爆發曲線甩上來一截＝閃現
            var oldFrame0 = a.evaluateClip(WeaponHandling.DRAW_CLIP, 0.05f / w).get("weapon_anchor");
            assertTrue(oldFrame0.position.y - start.position.y > 1.0f, weapon + " 確認舊做法會跳：" + (oldFrame0.position.y - start.position.y));
        }
    }

    @Test
    void slotSwitchHappensBeforeRenderAndResetsEverything() throws Exception {
        String hs = src("client/HolsterSwitch.java");
        assertTrue(hs.contains("RenderFrameEvent.Pre"), "收槍切格在每幀渲染前推進");
        assertTrue(hs.contains("pg$setMainHandHeight(0.0f)") && hs.contains("pg$setOMainHandHeight(0.0f)"),
            "equipProgress 與 prevEquipProgress 同步鎖 0");
        assertTrue(hs.contains("pg$setMainHandItem(next)"), "原版可見物品同一瞬間換成新物品");
        assertTrue(hs.contains("beginDrawAtomic"), "新槍同一瞬間開始抬槍");

        String gun = src("ui/ClientGunAnim.java");
        String tick = gun.substring(gun.indexOf("public static void tick(LocalPlayer player)"),
            gun.indexOf("private static long maneuverStartMs"));
        assertFalse(tick.contains("HolsterSwitch.update("), "渲染途中（RenderHandEvent）不可切格");
        String begin = gun.substring(gun.indexOf("private static void beginDraw("), gun.indexOf("public static float cantedFactor()"));
        for (String reset : List.of("ViewmodelRecoilSpring.LOCAL.reset()", "AdsLockPunch.LOCAL.reset()",
                "SprayView.LOCAL.reset()", "lastReloadProgress = 0.0f", "lastCycleProgress = 0.0f")) {
            assertTrue(begin.contains(reset), "抬槍時清掉上一把殘留：" + reset);
        }
        assertTrue(gun.contains("lastShotAt < drawStartMs"), "抬槍前的開火後座不套到新槍");
        assertTrue(gun.contains("drawAdvanceSec(drawJustStarted"), "抬槍第一幀軌道時間固定 0");

        String mixins = Files.readString(Path.of("src/main/resources/provinggrounds.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(mixins.contains("\"FirstPersonHandsAccessor\""), "原版第一人稱高度存取器已註冊");
    }
}
