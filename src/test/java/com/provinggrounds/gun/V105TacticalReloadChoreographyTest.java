package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.ui.ClientGunAnim;
import org.junit.jupiter.api.Test;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 有餘彈戰術換彈分流（2026-12）：
 * Glock「L 型雙彈匣並排交接」：第二支彈匣骨骼 magazine_spare 只在 reload_tactical 出現；按卡榫後舊彈匣只掉出一點、被左手接住
 * （不掉到地上），新舊彈匣並排在掌心、手腕轉 90° 後交換，新彈匣照原節奏插入鎖定，舊彈匣跟左手下沉出畫面後收起來。
 * M416「側甩拋匣＋掌心重拍彈匣底」：推到剩 0.38 px 停住，左手放開往下蓄力後由下往上一掌拍到底（入座鎖定聲）。
 * 兩把槍有餘彈都不拉滑套／不拍槍機；總長不變。
 */
class V105TacticalReloadChoreographyTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";
    private static final String M416 = "assets/provinggrounds/animations/m416.animation.json";
    private static final String SPARE = ClientGunAnim.SPARE_MAGAZINE_BONE;

    private static Map<String, BedrockKeyframeAnimator.BonePose> at(BedrockKeyframeAnimator a, String clip, float t) {
        return a.evaluateClip(clip, t);
    }

    @Test
    void glockGeoHasAnIdenticalSpareMagazineBone() throws IOException {
        String geo = Files.readString(Path.of("src/main/resources/assets/provinggrounds/geo/glock_17.geo.json"));
        assertTrue(geo.contains("\"name\": \"" + SPARE + "\"") || geo.contains("\"name\":\"" + SPARE + "\""), "geo 要有備用彈匣骨骼");
    }

    @Test
    void spareMagazineOnlyLivesInTheGlockTacticalReload() {
        BedrockKeyframeAnimator g = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        for (String clip : new String[]{"idle", "reload_empty", "equip"}) {
            assertTrue(ClientGunAnim.spareMagazineHidden(at(g, clip, 0.3f)), clip + " 不畫備用彈匣");
        }
        assertTrue(ClientGunAnim.spareMagazineHidden(at(g, "reload_tactical", 0.05f)), "左手還沒拿新匣前不畫");
        assertFalse(ClientGunAnim.spareMagazineHidden(at(g, "reload_tactical", 0.44f)), "L 型並排時畫出來");
        assertFalse(ClientGunAnim.spareMagazineHidden(at(g, "reload_tactical", 0.80f)), "插匣時左手握著舊彈匣");
        assertTrue(ClientGunAnim.spareMagazineHidden(at(g, "reload_tactical", 1.10f)), "沉出畫面後收起來");
        assertTrue(ClientGunAnim.spareMagazineHidden(null));
    }

    @Test
    void glockOldMagIsHeldNotDroppedAndTheNewMagSitsBesideIt() {
        BedrockKeyframeAnimator g = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        assertTrue(ClientGunAnim.tacticalReloadRetainsMagazine("glock_17", false), "舊彈匣被左手接住");
        assertFalse(ClientGunAnim.tacticalReloadRetainsMagazine("glock_17", true), "空倉照舊掉匣");
        assertFalse(ClientGunAnim.tacticalReloadRetainsMagazine("m416", false), "M416 側甩拋匣照舊掉");
        // 按卡榫後舊彈匣只鬆脫一點點（被摩擦卡住），L 型並排時新彈匣在旁邊並轉 90° 橫躺
        float unseat = at(g, "reload_tactical", 0.40f).get("magazine").position.length();
        assertTrue(unseat > 0.8f && unseat < 1.6f, "舊彈匣只掉出一點: " + unseat);
        var spare = at(g, "reload_tactical", 0.44f).get(SPARE);
        assertEquals(-90.0f, spare.rotationDeg.x, 0.5f, "新彈匣 L 型橫躺");
        // 手腕轉完那一刻兩支交換：之後 magazine 是新彈匣、轉正在井口下方
        var fresh = at(g, "reload_tactical", 0.59f).get("magazine");
        assertEquals(0.0f, fresh.rotationDeg.x, 0.5f, "新彈匣轉正");
        assertEquals(0.0f, at(g, "reload_tactical", 0.832f).get("magazine").position.length(), 1e-3f, "0.832 拍到底");
        var old = at(g, "reload_tactical", 0.80f).get(SPARE);
        assertEquals(90.0f, Math.abs(old.rotationDeg.x), 0.5f, "左手裡的舊彈匣橫躺");
    }

    @Test
    void tacticalReloadsNeverTouchSlideOrBoltAndKeepTheirLength() {
        BedrockKeyframeAnimator g = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        BedrockKeyframeAnimator m = BedrockKeyframeAnimator.loadFromResources(M416);
        assertEquals(1.30f, g.getClip("reload_tactical").animationLength(), 1e-3f);
        assertEquals(1.90f, g.getClip("reload_empty").animationLength(), 1e-3f);
        assertEquals(2.20f, m.getClip("reload_tactical").animationLength(), 1e-3f);
        assertEquals(2.80f, m.getClip("reload_empty").animationLength(), 1e-3f);
        for (float t = 0f; t <= 1.30f; t += 0.01f) {
            var slide = at(g, "reload_tactical", t).get("slide");
            assertTrue(slide == null || slide.position.length() < 1e-3f, "Glock 有餘彈不拉滑套 @" + t);
        }
    }

    @Test
    void m416PalmSlapsTheMagBaseUpwardToSeat() {
        BedrockKeyframeAnimator m = BedrockKeyframeAnimator.loadFromResources(M416);
        float seated = 2.20f * 0.64f;
        // 推到剩 0.38 px 停住等拍
        float before = at(m, "reload_tactical", seated - 0.015f).get("magazine").position.length();
        assertTrue(before > 0.3f, "拍之前彈匣還差一點: " + before);
        assertEquals(0.0f, at(m, "reload_tactical", seated).get("magazine").position.length(), 0.02f, "一掌拍到底");
        // 掌心由下往上加速（換到槍身局部：沿彈匣插入方向）
        Vector3f wind = at(m, "reload_tactical", seated - 0.055f).get("left_arm").position;
        Vector3f hit = at(m, "reload_tactical", seated).get("left_arm").position;
        assertTrue(hit.y - wind.y > 0.8f, "掌心往上重拍: " + (hit.y - wind.y));
        // 拍完直接回護木，不拍槍機（空倉才有）
        float back = 2.20f * 0.84f;
        Vector3f home = at(m, "reload_tactical", 2.20f).get("left_arm").position;
        assertTrue(at(m, "reload_tactical", back).get("left_arm").position.distance(home) < 1.5f, "回到護木");
    }
}
