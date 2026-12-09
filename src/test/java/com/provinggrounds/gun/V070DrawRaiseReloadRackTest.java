package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V070DrawRaiseReloadRackTest.java  目的: 切槍只抬槍；只有空倉換彈收尾才上膛，且動畫與音軌時間點一致。 */
class V070DrawRaiseReloadRackTest {

    private static final BedrockKeyframeAnimator ANIM =
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");

    private static String source(String relative) throws IOException {
        return Files.readString(Path.of("src/main/java/com/provinggrounds/" + relative)).replace("\r\n", "\n");
    }

    private static float slideAt(String clip, float t) {
        var slide = ANIM.evaluateClip(clip, t).get("slide");
        return slide == null ? 0.0f : slide.position.z;
    }

    // ── 切槍 ──

    @Test
    void drawClipNeverMovesTheSlide() {
        assertEquals("raise", WeaponHandling.DRAW_CLIP);
        float length = ANIM.getClip(WeaponHandling.DRAW_CLIP).animationLength();
        assertEquals(WeaponHandling.RAISE_CLIP_SEC, length, 1.0e-3f);
        for (int i = 0; i <= 40; i++) {
            assertEquals(0.0f, slideAt(WeaponHandling.DRAW_CLIP, length * i / 40.0f), 1.0e-3f);
        }
    }

    @Test
    void clientDrawPlaysOnlyTheRaiseAndTheLightGripSound() throws IOException {
        String client = source("ui/ClientGunAnim.java");
        assertTrue(client.contains("transitionTo(WeaponHandling.DRAW_CLIP"));
        assertTrue(client.contains("WEAPON_ADS_IN.get(), 0.28f"), "握把就位聲");
        assertFalse(client.contains("PgSounds.WEAPON_EQUIP"), "上膛音效已移除");
        assertFalse(client.contains("\"equip\""), "客戶端不再播 equip 軌道");
    }

    @Test
    void serverDrawLockUsesTheRaiseLength() throws IOException {
        String server = source("gun/PgReloadManager.java");
        assertTrue(server.contains("int ticks = WeaponHandling.raiseLockTicks(weight);"));
        assertFalse(server.contains("equipLockTicks"));
        assertFalse(server.contains("PgSounds.WEAPON_EQUIP"));
    }

    /** 掏出帶彈未上膛的槍直接補上膛：上膛音只留給拉栓武器。 */
    @Test
    void unchamberedGunIsChamberedSilently() throws IOException {
        String server = source("gun/PgReloadManager.java");
        int chamber = server.indexOf("GunDataHelper.setChambered(held, true);\n                }\n                if (!GunDataHelper.needsBoltCycle(held)) return;");
        int sound = server.indexOf("PgSounds.WEAPON_RELOAD_COMPLETE");
        assertTrue(chamber > 0 && sound > chamber, "沒欠拉栓就在發聲前返回");
        assertFalse(server.contains("chamberCycleTicks"));
    }

    // ── 換彈 ──

    @Test
    void onlyAZeroRoundReloadIsTheEmptyReload() {
        for (int ammo = 1; ammo < 17; ammo++) {
            assertFalse(PgReloadManager.decideReload(ammo, 17, 60, 26, 38).emptyReload(), "剩 " + ammo + " 發");
        }
        var empty = PgReloadManager.decideReload(0, 17, 60, 26, 38);
        assertTrue(empty.emptyReload());
        assertEquals(38, empty.totalTicks());
    }

    @Test
    void ammoIsLoadedOnlyWhenTheReloadFinishes() throws IOException {
        String server = source("gun/PgReloadManager.java");
        assertFalse(server.contains("magInsertRem"), "不再中途塞彈，打斷就不會留下未上膛的槍");
        assertEquals(server.indexOf("setAmmoPreserveChamber"), server.lastIndexOf("setAmmoPreserveChamber"));
    }

    @Test
    void tacticalReloadNeverMovesTheSlideAndEndsAtHold() {
        float length = ANIM.getClip("reload_tactical").animationLength();
        for (int i = 0; i <= 130; i++) {
            assertEquals(0.0f, slideAt("reload_tactical", length * i / 130.0f), 1.0e-3f);
        }
        var end = ANIM.evaluateClip("reload_tactical", length).get("weapon_anchor");
        var idle = ANIM.evaluateClip("idle", 0.0f).get("weapon_anchor");
        assertEquals(0.0f, end.position.distance(idle.position), 0.05f);
        assertEquals(0.0f, end.rotationDeg.distance(idle.rotationDeg), 0.5f);
    }

    @Test
    void emptyReloadRacksExactlyOnTheSoundtrackCues() throws IOException {
        JsonObject cues = JsonParser.parseString(Files.readString(Path.of("assets_src/audio_cues.json")))
            .getAsJsonObject().getAsJsonObject("reload_empty");
        float pull = cues.get("slide_pull").getAsFloat();
        float slam = cues.get("slide_slam").getAsFloat();
        float locked = slideAt("reload_empty", 0.0f);
        assertTrue(locked > 1.5f, "起始滑套鎖在後方");
        assertEquals(locked, slideAt("reload_empty", pull), 0.02f, "拉動聲之前滑套不動");
        assertTrue(slideAt("reload_empty", pull + 0.09f) > locked + 0.5f, "拉動聲響起後往後拉到底");
        assertTrue(slideAt("reload_empty", slam - 0.05f) > locked, "撞回聲之前還沒復位");
        assertEquals(0.0f, slideAt("reload_empty", slam + 0.01f), 0.02f, "撞回聲時滑套已復位");
        // 伺服器換彈時間與軌道長度一致，音軌從同一時刻起播
        String weapon = Files.readString(Path.of("src/main/resources/data/provinggrounds/weapons/glock_17.json"));
        JsonObject def = JsonParser.parseString(weapon).getAsJsonObject();
        assertEquals(ANIM.getClip("reload_empty").animationLength(), def.get("empty_reload_ticks").getAsInt() / 20.0f, 0.01f);
        assertEquals(ANIM.getClip("reload_tactical").animationLength(), def.get("tactical_reload_ticks").getAsInt() / 20.0f, 0.01f);
    }
}
