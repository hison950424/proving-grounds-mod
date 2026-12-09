package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** M416 專屬音效：三層開火聲、SOCOM556 消音版、換彈四段（量測值由 scripts/m416_acoustics.py 寫出）。 */
class V089M416AudioTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path SOUNDS = RES.resolve("assets/provinggrounds/sounds");
    private static final Path JAVA = Path.of("src/main/java/com/provinggrounds");
    private static final String[] EVENTS = {"m416_fire", "m416_fire_suppressed", "m416_reload_tactical", "m416_reload_empty"};

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static JsonObject metrics(String name) throws IOException {
        return json(Path.of("assets_src/m416_audio_metrics.json")).getAsJsonObject(name);
    }

    private static boolean imported(JsonObject m) {
        return m.has("source") && "imported".equals(m.get("source").getAsString());
    }

    private static float f(JsonObject m, String key) {
        return m.get(key).getAsFloat();
    }

    @Test
    void eventsAreRegisteredAndPointAtRealFiles() throws IOException {
        JsonObject sounds = json(RES.resolve("assets/provinggrounds/sounds.json"));
        String registry = Files.readString(JAVA.resolve("registry/PgSounds.java"));
        for (String name : EVENTS) {
            JsonObject entry = sounds.getAsJsonObject("weapon." + name);
            assertNotNull(entry, "sounds.json 缺少 weapon." + name);
            String file = entry.getAsJsonArray("sounds").get(0).getAsJsonObject().get("name").getAsString();
            assertEquals("provinggrounds:weapon/" + name, file);
            assertTrue(Files.size(SOUNDS.resolve("weapon/" + name + ".ogg")) > 2000, name + ".ogg 不存在或是空檔");
            assertTrue(registry.contains("reg(\"weapon." + name + "\")"), "PgSounds 要註冊 " + name);
        }
    }

    @Test
    void m416UsesItsOwnFireAndReloadSoundsAndSwitchesOnSuppressor() throws IOException {
        String fire = Files.readString(JAVA.resolve("gun/PgWeaponFireService.java"));
        assertTrue(fire.contains("suppressed ? PgSounds.WEAPON_M416_FIRE_SUPPRESSED.get() : PgSounds.WEAPON_M416_FIRE.get()"),
                "M416 依是否裝消音器切換專屬槍聲");
        assertTrue(fire.indexOf("\"m416\".equals(def.id())") < fire.indexOf("PgSounds.WEAPON_SUPPRESSED_FIRE.get()"),
                "M416 的判斷要在通用消音槍聲之前");
        String reload = Files.readString(JAVA.resolve("gun/PgReloadManager.java"));
        assertTrue(reload.contains("reloadSound(def, plan.emptyReload())"));
        assertTrue(reload.contains("empty ? PgSounds.WEAPON_M416_RELOAD_EMPTY.get() : PgSounds.WEAPON_M416_RELOAD_TACTICAL.get()"));
        // SOCOM556 就是 suppressor 配件；GunCompat.isSilenced 以 MUZZLE 是否含 suppressor 判斷
        assertTrue(json(RES.resolve("data/provinggrounds/weapons/m416.json")).getAsJsonObject("allowed_attachments")
                .getAsJsonArray("MUZZLE").toString().contains("suppressor"));
    }

    @Test
    void reloadCuesFollowTheLongGunAnimationTimeline() throws IOException {
        JsonObject weapon = json(RES.resolve("data/provinggrounds/weapons/m416.json"));
        float weight = weapon.getAsJsonObject("animation_profile").get("weight_factor").getAsFloat();
        JsonObject file = json(Path.of("assets_src/m416_audio_cues.json"));
        assertEquals(WeaponHandling.actionSoundPitch(weight), file.get("playback_pitch").getAsFloat(), 1e-3f,
                "音效檔的音高補償要與遊戲播放音高一致");
        JsonObject lengths = file.getAsJsonObject("lengths");
        float tactical = lengths.get("m416_reload_tactical").getAsFloat();
        float empty = lengths.get("m416_reload_empty").getAsFloat();
        assertEquals(weapon.get("tactical_reload_ticks").getAsInt() / 20.0f, tactical, 1e-3f);
        assertEquals(weapon.get("empty_reload_ticks").getAsInt() / 20.0f, empty, 1e-3f);
        JsonObject cues = file.getAsJsonObject("cues");
        for (var e : java.util.Map.of("m416_reload_tactical", tactical, "m416_reload_empty", empty).entrySet()) {
            JsonObject c = cues.getAsJsonObject(e.getKey());
            float len = e.getValue();
            boolean isEmpty = e.getKey().endsWith("empty");
            assertEquals(ReloadTimeline.MAG_RELEASE * len, f(c, "mag_release"), 2e-3f, "退匣");
            assertEquals(ReloadTimeline.magInsert(isEmpty) * len, f(c, "magwell_contact"), 2e-3f, "碰井口外緣（動畫頓點）");
            assertEquals(ReloadTimeline.MAG_SLAP * len, f(c, "mag_lock"), 2e-3f, "插匣鎖定");
            assertEquals(0.045f, f(c, "mag_lock") - f(c, "magwell_scrape"), 2e-3f, "magwell_scrape 在鎖定聲前 45ms");
            if (isEmpty) {
                assertEquals(ReloadTimeline.SLIDE_SLAM * len, f(c, "bolt_catch_slap"), 3e-3f, "空倉拍卡榫");
                assertEquals(0.015f, f(c, "bolt_home") - f(c, "bolt_catch_slap"), 2e-3f, "拍擊後 15ms 槍機復進閉鎖");
            } else {
                assertFalse(c.has("bolt_catch_slap"), "戰術換彈不拍卡榫");
            }
        }
    }

    @Test
    void fireIsAThreeLayerRifleShot() throws IOException {
        JsonObject m = metrics("m416_fire");
        assertTrue(f(m, "tonality") < 0.2f, "不可有哨音／單音");
        if (imported(m)) {
            assertTrue(f(m, "share_above_2000") > 0.25f);
            return;
        }
        assertTrue(f(m, "attack_ms") <= 3f, "起爆即到峰值");
        assertTrue(f(m, "crack_share_2500_6000") > 0.35f, "0~8ms 以 2.5k~6kHz 超音速音爆為主");
        assertTrue(f(m, "boom_share_120_450") > 0.4f, "5~45ms 有飽滿的 120~450Hz 火藥爆轟");
        assertTrue(f(m, "mech_share_2000_6000") > 0.2f, "18~42ms 聽得到鋼件閉鎖");
        assertTrue(f(m, "blast_share_55_160") < 0.3f, "不像低音鼓");
        assertTrue(f(m, "rms_first_60ms") > 0.15f, "存在感要夠");
        // 2026-12：尾音改成約 1.2 秒自然衰減的空間迴響（停火不死寂），仍要一路變小直到淡出
        assertTrue(f(m, "tail_rms_150_250_db") > -32f && f(m, "tail_rms_400_500_db") < f(m, "tail_rms_150_250_db") - 8f,
                "反射尾音聽得見、持續衰減");
        assertTrue(f(m, "tail_rms_700_800_db") > -60f, "0.7 秒後迴響還在（不會停火瞬間切斷）");
        assertTrue(f(m, "tail_rms_700_800_db") < f(m, "tail_rms_400_500_db") - 8f, "越來越小");
        assertTrue(f(m, "tail_rms_last_50ms_db") < -60f, "最後自然淡出到無聲");
        assertTrue(f(m, "length_s") >= 1.0f, "迴響至少延續 1 秒");
        assertTrue(f(m, "tail_centroid_200_300_hz") < f(m, "tail_centroid_80_160_hz"), "尾音越來越悶（空氣吸收）");
        assertTrue(f(m, "peak_after_interval_db") < -9f, "700RPM 下一發之前主聲波（乾聲）已收");
        assertTrue(f(m, "boom_share_120_450") > 0.6f, "130~420Hz 火藥爆轟是主體（不再乾扁像釘槍）");
        assertTrue(f(m, "peak_after_mech_db") < -40f, "槍機聲 42ms 後完全收乾（不留彈簧尾音）");
        JsonObject layers = m.getAsJsonObject("layers");
        assertTrue(span(layers, "crack", 1) <= 8.5f, "超音速音爆只在 0~8ms");
        assertTrue(span(layers, "boom", 0) >= 4.5f && span(layers, "boom", 1) <= 46f, "火藥爆轟在 5~45ms");
        assertTrue(span(layers, "mech", 0) >= 17.5f && span(layers, "mech", 1) <= 42.5f, "活塞與槍機閉鎖在 18~42ms");
        assertTrue(span(layers, "space", 0) >= 39f && span(layers, "space", 1) >= 150f, "反射尾音 40ms 起、延續到 150ms 後");
    }

    @Test
    void suppressedShotIsMufflerNotSilence() throws IOException {
        JsonObject loud = metrics("m416_fire"), m = metrics("m416_fire_suppressed");
        assertTrue(f(m, "tonality") < 0.2f, "不可有哨音／單音");
        if (imported(m) || imported(loud)) return;
        assertTrue(f(m, "boom_share_120_450") < f(loud, "boom_share_120_450") * 0.3f, "火藥爆轟大幅衰減");
        assertTrue(f(m, "share_above_2000") > 0.6f, "保留高壓氣流嘶聲");
        assertTrue(f(m, "mech_share_2000_6000") > 0.5f, "鋼鐵槍機往復撞擊清楚");
        assertTrue(f(m, "tail_rms_150_250_db") < f(loud, "tail_rms_150_250_db") - 5f, "地形回聲小很多");
        assertTrue(f(m, "head_share_1500_10000") > 0.3f, "5.56 超音速音爆仍在");
        assertTrue(f(m, "length_s") < f(loud, "length_s"), "比未消音短");
        assertTrue(f(m, "decoded_peak") < f(loud, "decoded_peak"));
    }

    @Test
    void reloadIsCrispDampedSteelInFourSegments() throws IOException {
        for (String name : new String[]{"m416_reload_tactical", "m416_reload_empty"}) {
            JsonObject m = metrics(name);
            assertTrue(f(m, "tonality") < 0.25f, name + " 不可有單音（玻璃聲）");
            if (imported(m)) {
                assertTrue(f(m, "share_100_450") < 0.08f && f(m, "share_2200_5800") > 0.25f, name);
                continue;
            }
            boolean empty = name.endsWith("empty");   // 空倉只有拍卡榫那一下刻意保留低頻瞬態
            assertTrue(f(m, "share_100_450") < (empty ? 0.05f : 0.01f), name + " 悶響要挖掉");
            assertTrue(f(m, "share_350_950") < (empty ? 0.04f : 0.02f), name + " 不像塑膠互敲");
            assertTrue(f(m, "share_2200_5800") > 0.5f, name + " 能量集中在 2.2k~5.8kHz（聽到的頻率）");
            float scrape = f(m, "scrape_peak_ratio");
            assertTrue(scrape > 0.04f && scrape < 0.25f, name + " magwell_scrape 是很輕的前導微音：" + scrape);
            assertTrue(f(m, "lock_peak_ratio") > 0.8f, name + " 插匣鎖定是重點");
            assertTrue(f(m, "release_peak_ratio") < f(m, "lock_peak_ratio") + 0.05f, name + " 退匣不比鎖定響");
            assertTrue(f(m, "pouch_peak_ratio") > 0.15f, name + " 從彈匣袋抽新匣聽得到（補上退匣到插匣的空白）");
            assertTrue(f(m, "contact_peak_ratio") > 0.08f, name + " 碰井口外緣的輕刮微音聽得到");
            assertTrue(f(m, "longest_silence_s") < 0.8f, name + " 中間不再空等");
            if (name.endsWith("empty")) {
                assertTrue(f(m, "bolt_home_peak_ratio") > 0.8f, "Bolt Catch Slap 後槍機閉鎖要清楚");
                assertTrue(f(m, "slap_share_150_900") > 0.3f, "拍擊是低頻瞬態");
                assertTrue(f(m, "bolt_share_2000_5000") > 0.5f, "槍機閉鎖強化 2k~5kHz 清脆度");
            } else {
                assertTrue(f(m, "after_lock_peak_db") < -40f, "戰術換彈鎖定後安靜");
            }
        }
    }

    @Test
    void reloadSegmentsAreTriggeredByAnimationKeyframes() throws IOException {
        JsonObject sounds = json(RES.resolve("assets/provinggrounds/sounds.json"));
        JsonObject cues = json(Path.of("assets_src/m416_audio_cues.json")).getAsJsonObject("cues");
        for (boolean empty : new boolean[] {false, true}) {
            String name = empty ? "m416_reload_empty" : "m416_reload_tactical";
            JsonObject segs = metrics(name).getAsJsonObject("segments");
            String[] keys = M416ReloadCues.segments(empty);
            float[] ratios = M416ReloadCues.ratios(empty);
            float len = json(Path.of("assets_src/m416_audio_cues.json")).getAsJsonObject("lengths").get(name).getAsFloat();
            assertEquals(M416ReloadCues.ratios(empty)[1] * len, f(cues.getAsJsonObject(name), "pouch"), 2e-3f, "抽新匣時間");
            for (int i = 0; i < keys.length; i++) {
                String key = M416ReloadCues.soundKey(empty, keys[i]);
                assertNotNull(sounds.getAsJsonObject(key), "sounds.json 缺少 " + key);
                assertTrue(Files.size(SOUNDS.resolve("weapon/" + key.substring("weapon.".length()) + ".ogg")) > 1000, key);
                assertEquals(ratios[i], f(segs.getAsJsonObject(keys[i]), "ratio"), 2e-3f, key + " 對齊動畫關鍵幀");
            }
        }
        assertArrayEquals(new int[] {0, 1}, M416ReloadCues.crossed(false, 0.0f, 0.3f));
        assertArrayEquals(new int[] {4}, M416ReloadCues.crossed(true, 0.80f, 0.90f));
        String anim = Files.readString(JAVA.resolve("ui/ClientGunAnim.java"));
        assertTrue(anim.contains("M416ReloadCues.crossed(emptyReload, lastReloadProgress, reloadP)"), "本人依動畫進度逐段觸發");
        String reload = Files.readString(JAVA.resolve("gun/PgReloadManager.java"));
        assertTrue(reload.contains("WeaponHandling.actionSoundPitch(weight), !m416)"), "M416 完整音軌只給旁人");
    }

    private static float span(JsonObject layers, String name, int i) {
        return layers.getAsJsonObject(name).getAsJsonArray("span_ms").get(i).getAsFloat();
    }
}
