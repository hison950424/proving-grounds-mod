package com.provinggrounds.client;

import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockGeoRenderer;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.FirstPersonArmIk;
import com.provinggrounds.gun.AdsOpticTier;
import com.provinggrounds.ui.HudAnchors;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 第一人稱渲染與視野公平性：
 *   1. 雙節手臂截面縮 22%（0.72→0.56）、肩窩錨點往外往後推到鏡頭平面附近，腰射時大臂幾乎完全在畫面外；
 *   2. 動態視差殘影（Scope Shadow）整套移除（2D 螢幕貼圖對不齊 3D 鏡框）；
 *   3. 垂直 FOV 統一 70.5°（16:9 水平約 103°）、周邊模糊以畫面高度為基準的置中正圓、右下面板相對四邊錨定不壓快捷欄。
 */
class V104ArmScaleFovScopeTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final float TAN_HALF_VFOV = (float) Math.tan(Math.toRadians(35.0));   // 手持物 FOV 固定 70°

    private static BedrockGeoModel geo(String file) {
        BedrockGeoModel g = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/" + file);
        assertNotNull(g, file);
        return g;
    }

    @Test
    void armCrossSectionShrunkAboutTwentyPercent() {
        assertTrue(FirstPersonArmIk.CROSS_SECTION_SCALE <= 0.72f * 0.80f + 1e-4f
            && FirstPersonArmIk.CROSS_SECTION_SCALE >= 0.72f * 0.75f - 1e-4f, "截面要比舊版 0.72 小 20～25%");
        for (String file : List.of("fp_rig.geo.json", "glock_17.geo.json", "m416.geo.json")) {
            BedrockGeoModel g = geo(file);
            for (String bone : List.of("right_hand", "right_forearm", "right_upper_arm", "left_hand", "left_forearm", "left_upper_arm")) {
                var cube = g.getBone(bone).cubes().get(0);
                assertEquals(FirstPersonArmIk.CROSS_SECTION_SCALE, cube.crossSectionScale(), 1e-4f, file + " " + bone);
                var wide = BedrockGeoModel.adaptArmCubeForSkin(cube, false);
                assertEquals(4f * FirstPersonArmIk.CROSS_SECTION_SCALE, wide.size().y, 1e-4f, file + " " + bone);
            }
        }
    }

    @Test
    void shoulderAnchorsSitOutsideAndBehindSoTheUpperArmLeavesTheScreen() {
        float aspect = 16f / 9f;
        for (String weapon : List.of("glock_17", "m416")) {
            BedrockGeoModel g = geo(weapon + ".geo.json");
            BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(
                "assets/provinggrounds/animations/" + weapon + ".animation.json");
            var idle = anim.evaluateClip("idle", 0f);
            for (String arm : List.of("right_arm", "left_arm")) {
                String at = weapon + " " + arm;
                float side = arm.startsWith("right") ? 1f : -1f;
                Vector3f anchor = g.getBone("root").locators().get(BedrockGeoRenderer.shoulderLocator(arm));
                assertTrue(anchor.x * side > 5f, at + " 肩窩要更往外 x=" + anchor.x);
                assertTrue(anchor.z > -0.5f, at + " 肩窩要退到鏡頭平面附近或後方 z=" + anchor.z);
                var sol = BedrockGeoRenderer.armIkSolve(g, arm, idle).solution();
                // 大臂（手肘→肩膀）沿線取樣：腰射時看得到的部分不超過 2 成（舊版 M416 左手大臂貼鏡頭佔滿左下角）
                int visible = 0, n = 40;
                for (int i = 0; i <= n; i++) {
                    Vector3f p = new Vector3f(sol.elbow()).lerp(sol.shoulder(), i / (float) n);
                    if (onScreen(p, aspect)) visible++;
                }
                assertTrue(visible <= (n + 1) / 5, at + " 腰射時大臂在畫面內太多：" + visible + "/" + (n + 1));
            }
        }
    }

    private static boolean onScreen(Vector3f p, float aspect) {
        if (p.z > -0.8f) return false;   // 近裁切面（0.05 格）之後
        float tx = p.x / -p.z, ty = p.y / -p.z;
        return Math.abs(ty) < TAN_HALF_VFOV && Math.abs(tx) < TAN_HALF_VFOV * aspect;
    }

    @Test
    void scopeShadowIsGone() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.provinggrounds.gun.ScopeShadow"));
        assertFalse(Files.exists(RES.resolve("assets/provinggrounds/textures/gui/scope_shadow.png")));
        assertFalse(Files.exists(Path.of("scripts/generate_scope_shadow.py")));
    }

    @Test
    void hudSourceNoLongerDrawsTheShadow() throws Exception {
        String hud = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunHudAndAds.java"));
        assertFalse(hud.contains("renderScopeShadow") || hud.contains("SCOPE_SHADOW"), "HUD 不再畫視差殘影");
    }

    @Test
    void verticalFovIsLockedTo705() {
        assertEquals(70.5f, CompetitiveFov.VERTICAL_FOV_DEG, 1e-6f);
        assertEquals(103.0, CompetitiveFov.horizontalFovDeg(70.5, 16.0 / 9.0), 0.1, "16:9 等效水平 103°");
        // 滑桿 30／70／110 都得到同一個基礎 FOV，其餘倍率（衝刺、水下）照乘
        for (float option : new float[]{30f, 70f, 90f, 110f}) {
            assertEquals(70.5f, CompetitiveFov.lockBase(option, option), 1e-4f, "滑桿 " + option);
            assertEquals(70.5f * 1.15f, CompetitiveFov.lockBase(option * 1.15f, option), 1e-3f, "滑桿 " + option + "＋衝刺");
        }
        assertEquals(70.5f, CompetitiveFov.lockBase(Float.NaN, 70f), 1e-6f);
        assertEquals(70.5f, CompetitiveFov.lockBase(80f, 0f), 1e-6f);
    }

    @Test
    void peripheralBlurIsACenteredCircleSizedByScreenHeight() throws Exception {
        String fsh = Files.readString(RES.resolve("assets/provinggrounds/shaders/post/ads_peripheral_blur.fsh"));
        assertTrue(fsh.contains("float screenH = OutSize.y;"), "清晰區半徑以畫面高度為基準");
        assertFalse(fsh.contains("min(OutSize.x, OutSize.y)"));
        assertTrue(fsh.contains("(texCoord - 0.5) * OutSize"), "以畫面正中心、像素距離算（寬螢幕不拉扁）");
        for (int i = 1; i <= AdsOpticTier.BLUR_LEVELS; i++) {
            JsonObject post = JsonParser.parseString(Files.readString(
                RES.resolve("assets/provinggrounds/post_effect/ads_blur_" + i + ".json"))).getAsJsonObject();
            for (var pass : post.getAsJsonArray("passes")) {
                var shape = pass.getAsJsonObject().getAsJsonObject("uniforms").getAsJsonArray("AdsBlurConfig").get(1).getAsJsonObject();
                assertEquals(AdsOpticTier.WINDOW_RADIUS_FRAC, shape.getAsJsonArray("value").get(1).getAsFloat(), 1e-4f);
            }
        }
        // 清晰區（畫面高 0.36）包住開鏡薄框外緣（半高 0.70＝畫面高 0.35）
        assertTrue(AdsOpticTier.WINDOW_RADIUS_FRAC > AdsOpticTier.MAX_RIM_OUTER_FRAC * 0.5f);
    }

    @Test
    void weaponPanelIsAnchoredToScreenEdgesAndAvoidsTheHotbar() {
        int[][] screens = {{480, 270}, {432, 270}, {630, 270}, {640, 360}, {854, 480}, {320, 240}, {270, 480}, {1280, 540}};
        for (int[] s : screens) {
            int sw = s[0], sh = s[1];
            for (int boxH : new int[]{36, 48}) {
                int[] p = HudAnchors.weaponPanel(sw, sh, 148, boxH);
                String at = sw + "x" + sh + " h" + boxH;
                int m = HudAnchors.margin(sw, sh);
                assertTrue(p[0] >= m && p[1] >= m, at + " 跑出左上");
                assertTrue(p[0] + 148 <= sw - m || p[0] == m, at + " 跑出右邊");
                assertTrue(p[1] + boxH <= sh - m, at + " 跑出下緣");
                if (sw - 148 - m >= m) assertEquals(sw - 148 - m, p[0], at + " 貼右邊距");
                // 不跟快捷欄（置中 182 寬、底部 HOTBAR_ZONE_H 高）重疊
                boolean overlapX = p[0] < sw / 2 + HudAnchors.HOTBAR_HALF_W && p[0] + 148 > sw / 2 - HudAnchors.HOTBAR_HALF_W;
                boolean overlapY = p[1] + boxH > sh - HudAnchors.HOTBAR_ZONE_H;
                assertFalse(overlapX && overlapY && sh - HudAnchors.HOTBAR_ZONE_H - boxH - m >= m, at + " 壓到快捷欄");
            }
        }
        // 寬螢幕（21:9）邊距跟著畫面大小走
        assertTrue(HudAnchors.margin(1280, 540) > HudAnchors.margin(320, 240));
    }
}
