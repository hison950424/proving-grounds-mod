package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V056GunAudioTest.java  目的: 換彈音軌事件時間對齊動畫時間點、槍聲變體與單一聲道。 */
class V056GunAudioTest {

    private static final Path ASSETS = Path.of("src/main/resources/assets/provinggrounds");

    private static JsonObject json(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    @Test
    void foleyCuesLineUpWithTheReloadTimeline() throws IOException {
        JsonObject cues = json(Path.of("assets_src/audio_cues.json"));
        JsonObject tactical = cues.getAsJsonObject("reload_tactical");
        JsonObject empty = cues.getAsJsonObject("reload_empty");
        JsonObject rack = cues.getAsJsonObject("equip");
        float tl = ReloadTimeline.TACTICAL_LENGTH_SEC;
        float el = ReloadTimeline.EMPTY_LENGTH_SEC;
        assertEquals(ReloadTimeline.MAG_RELEASE * tl, tactical.get("mag_release").getAsFloat(), 0.03f);
        assertEquals(ReloadTimeline.MAG_RELEASE * el, empty.get("mag_release").getAsFloat(), 0.03f);
        assertEquals(ReloadTimeline.MAG_INSERT_TACTICAL * tl, tactical.get("mag_insert").getAsFloat(), 0.02f);
        assertEquals(ReloadTimeline.MAG_INSERT_EMPTY * el, empty.get("mag_insert").getAsFloat(), 0.02f);
        assertEquals(ReloadTimeline.MAG_SLAP * tl, tactical.get("mag_slap").getAsFloat(), 0.03f);
        assertEquals(ReloadTimeline.MAG_SLAP * el, empty.get("mag_slap").getAsFloat(), 0.03f);
        assertEquals(ReloadTimeline.SLIDE_PULL * el, empty.get("slide_pull").getAsFloat(), 0.02f);
        assertEquals(ReloadTimeline.SLIDE_SLAM * el, empty.get("slide_slam").getAsFloat(), 0.03f);
        assertEquals(ReloadTimeline.EQUIP_SLIDE_PULL_SEC, rack.get("slide_pull").getAsFloat(), 0.02f);
        assertEquals(ReloadTimeline.EQUIP_SLIDE_SLAM_SEC, rack.get("slide_slam").getAsFloat(), 0.03f);
    }

    @Test
    void glockShotIsMonoAndMechanicalSoundsAreNotDoubled() throws IOException {
        var sounds = json(ASSETS.resolve("sounds.json")).getAsJsonObject("weapon.glock19_fire").getAsJsonArray("sounds");
        // 試聽期間只播新樣本；整套變體做好後改回 3
        assertEquals(1, sounds.size());
        for (var el : sounds) {
            String name = el.getAsJsonObject().get("name").getAsString().substring("provinggrounds:".length());
            byte[] ogg = Files.readAllBytes(ASSETS.resolve("sounds/" + name + ".ogg"));
            assertTrue(ogg.length > 4096, name);
            assertEquals("OggS", new String(ogg, 0, 4, StandardCharsets.US_ASCII));
            int vorbis = new String(ogg, StandardCharsets.ISO_8859_1).indexOf("vorbis");
            assertEquals(1, ogg[vorbis + 10], "3D 定位音效必須是單聲道: " + name);
        }
        String anim = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertFalse(anim.contains("WEAPON_PRESS_CHECK.get(), 0.45f"), "滑套聲已在換彈音軌內");
        String reload = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/PgReloadManager.java"));
        assertFalse(reload.contains("empty ? 0.98f : 1.05f"), "換彈完成不再疊第二聲");
    }
}
