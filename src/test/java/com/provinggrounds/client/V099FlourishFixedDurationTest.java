package com.provinggrounds.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.gun.ReloadTimeline;
import com.provinggrounds.gun.WeaponHandling;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 切槍與換彈演出升級（甩匣、側翻插匣、手掌重拍、手腕上甩、抵肩起手）。
 * 競技公平鐵律：所有演出只重新分配關鍵幀時間曲線，每把槍的切槍／換彈總時長（秒與 tick）與升級前 100% 相同。
 * 新增造型動畫時也要通過這裡的時長鎖定。
 */
class V099FlourishFixedDurationTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";
    private static final String M416 = "assets/provinggrounds/animations/m416.animation.json";
    private static final Path WEAPONS = Path.of("src/main/resources/data/provinggrounds/weapons");

    /** 升級前的軌道長度（秒），鎖死不准變。 */
    private static final Map<String, Map<String, Float>> CLIP_SEC = Map.of(
        GLOCK, Map.of("raise", 0.36f, "equip", 0.82f, "holster_fast", 0.15f,
            "reload_tactical", 1.30f, "reload_empty", 1.90f, "unload", 1.40f, "unload_mag", 0.90f),
        M416, Map.of("raise", 0.40f, "equip", 0.90f, "holster_fast", 0.15f,
            "reload_tactical", 2.20f, "reload_empty", 2.80f, "unload", 1.40f, "unload_mag", 0.90f));

    /** 升級前伺服器端的 tick 數：戰術換彈、空倉換彈、draw_ticks。 */
    private static final Map<String, int[]> TICKS = Map.of(
        "glock_17", new int[]{26, 38, 8},
        "m416", new int[]{44, 56, 12});

    private static BedrockKeyframeAnimator.BonePose gun(BedrockKeyframeAnimator a, String clip, float t) {
        return a.evaluateClip(clip, t).get("weapon_anchor");
    }

    private static JsonObject weapon(String id) throws IOException {
        return JsonParser.parseString(Files.readString(WEAPONS.resolve(id + ".json"))).getAsJsonObject();
    }

    @Test
    void everyDrawAndReloadClipKeepsItsExactOriginalLength() {
        CLIP_SEC.forEach((path, clips) -> {
            BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(path);
            clips.forEach((clip, sec) ->
                assertEquals(sec, a.getClip(clip).animationLength(), 1e-4f, path + " " + clip + " 總時長被改動"));
        });
        assertEquals(0.36f, WeaponHandling.RAISE_CLIP_SEC, 0f);
        assertEquals(0.82f, WeaponHandling.EQUIP_CLIP_SEC, 0f);
        assertEquals(0.15f, WeaponHandling.HOLSTER_CLIP_SEC, 0f);
        assertEquals(1.30f, ReloadTimeline.TACTICAL_LENGTH_SEC, 0f);
        assertEquals(1.90f, ReloadTimeline.EMPTY_LENGTH_SEC, 0f);
        assertEquals(8, WeaponHandling.raiseLockTicks(1.0f), "Glock 切槍鎖定 tick");
        assertEquals(10, WeaponHandling.raiseLockTicks(1.35f), "M416 切槍鎖定 tick");
    }

    @Test
    void serverTicksStayIdenticalAndMatchTheReloadClips() throws IOException {
        for (var e : TICKS.entrySet()) {
            JsonObject w = weapon(e.getKey());
            int[] ticks = e.getValue();
            assertEquals(ticks[0], w.get("tactical_reload_ticks").getAsInt(), e.getKey() + " 戰術換彈 tick");
            assertEquals(ticks[1], w.get("empty_reload_ticks").getAsInt(), e.getKey() + " 空倉換彈 tick");
            assertEquals(ticks[2], w.getAsJsonObject("animation_profile").get("draw_ticks").getAsInt(), e.getKey() + " draw_ticks");
            String path = e.getKey().equals("m416") ? M416 : GLOCK;
            BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(path);
            assertEquals(ticks[0] / 20f, a.getClip("reload_tactical").animationLength(), 1e-4f, path + " 戰術換彈＝伺服器 tick");
            assertEquals(ticks[1] / 20f, a.getClip("reload_empty").animationLength(), 1e-4f, path + " 空倉換彈＝伺服器 tick");
        }
    }

    @Test
    void reloadsFlickTheMagazineOutToTheRight() {
        for (String path : new String[]{GLOCK, M416}) {
            BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(path);
            for (String clip : new String[]{"reload_tactical", "reload_empty"}) {
                // Glock 有餘彈換彈改「L 型雙彈匣交接」：舊彈匣被左手接住、不甩匣（見 V105）
                if (path.equals(GLOCK) && clip.equals("reload_tactical")) continue;
                float release = a.getClip(clip).animationLength() * ReloadTimeline.MAG_RELEASE;
                var before = gun(a, clip, release);
                var flick = gun(a, clip, release + 0.022f);
                assertTrue(flick.position.x - before.position.x > 0.6f, path + " " + clip + " 槍身往右甩 "
                    + (flick.position.x - before.position.x));
                assertTrue(flick.rotationDeg.z - before.rotationDeg.z > 6f, path + " " + clip + " 甩匣橫滾慣性");
            }
        }
    }

    @Test
    void glockRaisesTheMuzzleUpLeftToShowTheGripBottomForInsertion() {
        BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        var rest = gun(a, "idle", 0f);
        var insert = gun(a, "reload_tactical", 0.50f);
        assertTrue(insert.rotationDeg.x - rest.rotationDeg.x > 20f, "槍口上揚 " + (insert.rotationDeg.x - rest.rotationDeg.x));
        assertTrue(insert.rotationDeg.y - rest.rotationDeg.y > 55f, "槍口朝左");
    }

    @Test
    void slapReleasesHitDownAndSidewaysThenSettle() {
        BedrockKeyframeAnimator m = BedrockKeyframeAnimator.loadFromResources(M416);
        float slam = m.getClip("reload_empty").animationLength() * 0.858f;
        var b0 = gun(m, "reload_empty", slam);
        var b1 = gun(m, "reload_empty", slam + 0.012f);
        assertTrue(b1.position.y - b0.position.y < -0.4f, "M416 重拍向下衝擊");
        assertTrue(b1.position.x - b0.position.x > 0.5f, "M416 重拍橫向衝擊");
        var after = gun(m, "reload_empty", slam + 0.40f);
        var settled = gun(m, "reload_empty", slam + 0.30f);
        assertTrue(Math.abs(after.position.y - settled.position.y) < 0.6f, "M416 過衝後沉穩");

        BedrockKeyframeAnimator g = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        var h0 = gun(g, "reload_empty", 1.46f);
        var h1 = gun(g, "reload_empty", 1.472f);
        assertTrue(h1.position.y - h0.position.y < -0.3f, "Glock 手掌重拍滑套往下一震");
        var c0 = gun(g, "reload_empty", 1.65f);
        var c1 = gun(g, "reload_empty", 1.66f);
        assertTrue(c1.position.y - c0.position.y < -0.3f && c1.position.x - c0.position.x > 0.3f,
            "Glock 滑套撞回：橫向＋向下衝擊");
    }

    @Test
    void glockDrawWristFlicksUprightPastLevelThenSinks() {
        BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        var rest = gun(a, "idle", 0f);
        var cocked = gun(a, "raise", 0.10f);
        var peak = gun(a, "raise", 0.21f);
        assertTrue(rest.rotationDeg.z - cocked.rotationDeg.z > 30f, "上甩前手腕壓著槍身側倒");
        assertTrue(peak.rotationDeg.z > rest.rotationDeg.z + 3f, "轉正時甩過頭");
        assertTrue(peak.rotationDeg.x > rest.rotationDeg.x + 3f, "過衝越過水平基準線");
        // 沉穩下沉：過衝頂點之後不再往上
        float prev = peak.position.y;
        for (int i = 1; i <= 15; i++) {
            float y = gun(a, "raise", 0.21f + 0.15f * i / 15f).position.y;
            assertTrue(y <= prev + 1e-3f, "下沉鎖定不反彈 @" + i);
            prev = y;
        }
    }

    @Test
    void m416DrawArcsUpFromLowRightAndSlapsTheShoulder() {
        BedrockKeyframeAnimator a = BedrockKeyframeAnimator.loadFromResources(M416);
        var rest = gun(a, "idle", 0f);
        var arc = gun(a, "raise", 0.13f);
        assertTrue(arc.position.x > rest.position.x + 2f && arc.position.y < rest.position.y - 3f, "從右下方拉起");
        var slap0 = gun(a, "raise", 0.23f);
        var slap1 = gun(a, "raise", 0.242f);
        assertTrue(slap1.position.z - slap0.position.z > 0.4f, "槍托撞進肩窩往後頂");
        assertTrue(slap1.rotationDeg.x < slap0.rotationDeg.x - 1f, "撞肩槍口微點頭");
        assertEquals(rest.position.y, gun(a, "raise", 0.40f).position.y, 0.01f, "鎖定回持槍點");
    }
}
