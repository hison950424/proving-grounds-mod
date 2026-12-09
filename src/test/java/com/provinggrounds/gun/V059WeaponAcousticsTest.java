package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 第三批：武器動作音效頭中定位、Glock 17 槍聲與金屬換彈聲規格（量測值由 glock_acoustics.py 寫出）。 */
class V059WeaponAcousticsTest {

    private static final Path JAVA = Path.of("src/main/java/com/provinggrounds");

    private static JsonObject metrics() throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("assets_src/audio_metrics.json"))).getAsJsonObject();
    }

    /** scripts/import_foley.py 匯入的真實素材（source=imported）：頻譜規格放寬，但仍不可是悶響或單頻玻璃聲。 */
    private static boolean imported(JsonObject m) {
        return m.has("source") && "imported".equals(m.get("source").getAsString());
    }

    // 舊配方（試聽期間不播放）；glock19_fire 與兩種換彈是新樣本，規格見 sample* 測試
    private static final String[] SHOTS = {"glock19_fire_b", "glock19_fire_c"};

    @Test
    void glockShotIsACrispShortHighFrequencyCrack() throws IOException {
        for (String name : SHOTS) {
            JsonObject m = metrics().getAsJsonObject(name);
            assertTrue(m.get("attack_ms").getAsFloat() <= 0.2f, name + " 0.2ms 內達峰值");
            assertTrue(m.get("head_share_3000_12000").getAsFloat() > 0.5f, name + " 開頭以 3~12kHz 音爆為主體");
            assertTrue(m.get("head_share_800_2500").getAsFloat() > 0.08f, name + " 要有中頻衝擊");
            assertTrue(m.get("slide_share_4000_10000").getAsFloat() > 0.5f, name + " 滑套金屬聲清脆");
            assertTrue(m.get("share_80_220").getAsFloat() > 0.05f, name + " 要有 Punch 衝擊");
            assertTrue(m.get("share_80_220").getAsFloat() < 0.25f, name + " 低頻不可蓋過音爆");
            assertTrue(m.get("share_300_500").getAsFloat() < 0.02f, name + " 紙箱／鼓聲頻段要挖掉");
            assertTrue(m.get("share_below_60").getAsFloat() < 0.02f, name + " 不可有笨重超低頻");
            float length = m.get("length_s").getAsFloat();
            assertTrue(length >= 0.095f && length <= 0.135f, name + " 單發 95~135ms");
            assertTrue(m.get("decay_30db_s").getAsFloat() <= 0.13f, name);
        }
    }

    @Test
    void sampleShotIsABrightExplosiveCrackWithTrimmedLows() throws IOException {
        JsonObject m = metrics().getAsJsonObject("glock19_fire");
        if (imported(m)) {             // 真實槍聲：只要求瞬間起爆、以高頻為主、不是單音、長度相近
            assertTrue(m.get("attack_ms").getAsFloat() <= 5f, "起爆即到峰值");
            assertTrue(m.get("share_above_2000").getAsFloat() > 0.4f, "以高頻爆裂為主");
            assertTrue(m.get("tonality").getAsFloat() < 0.3f, "不可有哨音／單音");
            assertTrue(m.get("rms_first_60ms").getAsFloat() > 0.1f, "存在感要夠");
            return;
        }
        // 加入 55~140Hz 胸腔衝擊後，低頻半波把最高點推到約 2ms 處，仍是瞬間起爆
        assertTrue(m.get("attack_ms").getAsFloat() <= 3f, "起爆即到峰值");
        assertTrue(m.get("head_share_3500_10000").getAsFloat() > 0.4f, "前 12ms 以高頻爆裂為主");
        assertTrue(m.get("share_above_2000").getAsFloat() > 0.65f, "整體以高頻爆裂為主");
        float punch = m.get("share_70_180").getAsFloat();
        assertTrue(punch > 0.04f && punch < 0.16f, "有胸腔衝擊，但不可像低音鼓");
        assertTrue(m.get("rms_first_60ms").getAsFloat() > 0.2f, "存在感要夠");
        assertTrue(m.get("tonality").getAsFloat() < 0.2f, "不可有哨音／單音");
        float length = m.get("length_s").getAsFloat();
        assertTrue(length >= 0.43f && length <= 0.45f, "總長約 440ms（尾音延長到 420ms）");
        assertTrue(m.get("decay_30db_s").getAsFloat() >= 0.15f, "要有擴散尾音");
        // 初瞬爆炸感（0~35ms）：胸腔衝擊、火藥爆裂、寬頻瞬態三段都要在
        assertTrue(m.get("blast_share_55_140").getAsFloat() > 0.06f, "55~140Hz 胸腔衝擊");
        assertTrue(m.get("blast_share_200_800").getAsFloat() > 0.06f, "200~800Hz 火藥爆裂");
        assertTrue(m.get("blast_share_1500_9000").getAsFloat() > 0.5f, "1.5k~9kHz 瞬態爆音仍是主體");
        // 尾音（40~420ms）：初始＝主聲波峰值 35~45%、指數衰減、高頻逐漸被空氣吸收
        float tail = m.get("tail_to_main_peak").getAsFloat();
        assertTrue(tail >= 0.35f && tail <= 0.45f, "尾音初始增益 " + tail);
        float mid = m.get("tail_rms_100_200_db").getAsFloat(), late = m.get("tail_rms_300_400_db").getAsFloat();
        assertTrue(mid > -26f && late < mid - 12f && late > -55f, "尾音聽得見、持續衰減到 420ms");
        assertTrue(m.get("tail_centroid_280_400_hz").getAsFloat() < 0.5f * m.get("tail_centroid_80_160_hz").getAsFloat(),
                "後段尾音比前段悶（空氣吸收）");
        JsonObject layers = m.getAsJsonObject("layers");
        assertTrue(spanEnd(layers, "crack") <= 12f, "Crack 只在前 12ms");
        assertTrue(spanEnd(layers, "blast") <= 50f, "爆炸撕裂聲短而集中");
        assertTrue(spanStart(layers, "mechanic") >= 20f && spanEnd(layers, "mechanic") <= 55f, "滑套兩擊在 20~55ms");
        assertTrue(spanStart(layers, "tail") >= 39f && spanEnd(layers, "tail") >= 140f, "尾音從 40ms 起、延續到 140ms 之後");
        assertTrue(spanEnd(layers, "punch") <= 36f && spanEnd(layers, "powder") <= 36f, "胸腔衝擊與火藥爆裂只在 0~35ms");
    }

    @Test
    void reloadFoleyIsCrispSteelNotMuffledPlastic() throws IOException {
        // 第五版：100~450Hz 塑膠悶響挖掉，能量集中在 2.2k~5.8kHz 的鋼鐵擦撞與卡榫瞬態
        for (String name : new String[]{"reload_tactical", "reload_empty", "reload_complete", "equip", "unload", "unload_mag"}) {
            JsonObject m = metrics().getAsJsonObject(name);
            if (imported(m)) {         // 真實素材有自然的低中頻：只擋住明顯悶響，仍要以清脆頻段為主、不可是單頻
                assertTrue(m.get("share_100_450").getAsFloat() < 0.08f, name + " 匯入素材低頻切除不足");
                assertTrue(m.get("share_350_950").getAsFloat() < 0.15f, name + " 匯入素材太悶");
                assertTrue(m.get("share_2200_5800").getAsFloat() > 0.25f, name + " 匯入素材缺少金屬清脆度");
                assertTrue(m.get("tonality").getAsFloat() < 0.3f, name + " 不可有單音（玻璃聲）");
                continue;
            }
            assertTrue(m.get("share_100_450").getAsFloat() < 0.01f, name + " 100~450Hz 悶響要挖掉");
            assertTrue(m.get("share_350_950").getAsFloat() < 0.02f, name + " 不再有塑膠殼的低中頻本體");
            assertTrue(m.get("share_2200_5800").getAsFloat() > 0.5f, name + " 能量集中在 2.2k~5.8kHz");
            assertTrue(m.get("tonality").getAsFloat() < 0.25f, name + " 不可有單音（玻璃聲）");
        }
    }

    @Test
    void steelHitsDieOutWithin45msAndUseNonHarmonicNoiseBands() throws IOException {
        String src = Files.readString(Path.of("scripts/glock_acoustics.py"));
        assertTrue(src.contains("SAMPLE_HIT_END = 0.045"), "每記撞擊連同餘震 45ms 內收乾");
        assertTrue(src.contains("(SAMPLE_HIT_END - i / SR) / fade"), "餘震在 45ms 前淡出到零");
        java.util.regex.Matcher bands = java.util.regex.Pattern
            .compile("FOLEY_STEEL_BANDS = \\(\\((.*)\\)\\)").matcher(src);
        assertTrue(bands.find());
        java.util.List<Float> centers = new java.util.ArrayList<>();
        for (String band : bands.group(1).split("\\), \\(")) {
            String[] parts = band.split(",");
            float center = Float.parseFloat(parts[0].trim());
            float tau = Float.parseFloat(parts[2].trim());
            assertTrue(center >= 2200f && center <= 5800f, "餘震頻帶在 2.2k~5.8kHz: " + center);
            assertTrue(tau <= 0.010f, "高阻尼：時間常數 10ms 以內 " + tau);
            centers.add(center);
        }
        for (int i = 0; i < centers.size(); i++) {
            for (int j = i + 1; j < centers.size(); j++) {
                float r = centers.get(j) / centers.get(i);
                assertTrue(Math.abs(r - Math.round(r)) > 0.08f, "頻帶彼此不成整數比（非諧波）" + r);
            }
        }
        assertTrue(src.contains("x = biquad(x, \"highpass\", FOLEY_HIGHPASS_HZ)"), "換彈音效經過高通去悶響");
    }

    @Test
    void onlyTheEmptyReloadRacksTheSlideAndItSoundsBrighter() throws IOException {
        JsonObject cues = JsonParser.parseString(Files.readString(Path.of("assets_src/audio_cues.json"))).getAsJsonObject();
        assertFalse(cues.getAsJsonObject("reload_tactical").has("slide_slam"));
        assertTrue(cues.getAsJsonObject("reload_empty").has("slide_slam"));
        JsonObject tactical = metrics().getAsJsonObject("reload_tactical");
        assertTrue(tactical.get("after_slap_peak_db").getAsFloat() < (imported(tactical) ? -30f : -40f),
                "拍緊彈匣之後必須安靜（匯入素材有自然殘響，放寬到 -30dB）");
        JsonObject empty = metrics().getAsJsonObject("reload_empty");
        float ratio = empty.get("centroid_slide_hz").getAsFloat() / empty.get("centroid_mag_hz").getAsFloat();
        if (imported(empty)) {
            assertTrue(ratio > 0.8f && ratio < 3.0f, "匯入素材上膛與彈匣段亮度差在合理範圍: " + ratio);
        } else {
            assertTrue(ratio > 1.15f && ratio < 2.2f, "上膛比彈匣段亮一些但不刺耳: " + ratio);
        }
    }

    @Test
    void generatorNeverOverwritesImportedFoley() throws IOException {
        String src = Files.readString(Path.of("scripts/glock_acoustics.py"));
        assertTrue(src.contains("skip = import_targets() if skip is None else set(skip)"), "預設跳過 import.json 啟用中的目標");
        assertTrue(src.contains("if name in skip:"), "跳過名單內的 .ogg 不寫入");
        JsonObject cfg = JsonParser.parseString(Files.readString(Path.of("raw_audio/import.json"))).getAsJsonObject();
        assertTrue(cfg.has("clips"));
        float hp = cfg.get("highpass_hz").getAsFloat();
        assertTrue(hp >= 80f && hp <= 900f, "低頻切除");
        JsonObject presence = cfg.getAsJsonObject("presence");
        float f = presence.get("freq_hz").getAsFloat();
        assertTrue(f >= 2000f && f <= 5000f, "金屬清脆度 EQ 在 2~5kHz");
        assertTrue(presence.get("q").getAsFloat() <= 1.0f, "寬 Q，不可是高 Q 窄帶（玻璃聲）");
        String imp = Files.readString(Path.of("scripts/import_foley.py"));
        assertTrue(imp.contains("ga.FOLEY_CUES"), "匯入素材依動作時間點對齊");
    }

    @Test
    void sampleRecipeUsesNoOscillatorForMetalImpacts() throws IOException {
        String src = Files.readString(Path.of("scripts/glock_acoustics.py"));
        String block = src.substring(src.indexOf("試聽樣本（只套用"), src.indexOf("def tonality("));
        assertFalse(block.contains("phase +="), "累加相位＝掃頻振盪器");
        // 唯一允許的 math.sin 是低頻重擊的單一半波
        assertEquals(1, block.split(java.util.regex.Pattern.quote("math.sin("), -1).length - 1);
        assertTrue(block.contains("math.sin(math.pi * i / samples(0.0045))"));
    }

    @Test
    void fourLayersAreTimeAligned() throws IOException {
        for (String name : SHOTS) {
            JsonObject layers = metrics().getAsJsonObject(name).getAsJsonObject("layers");
            assertTrue(spanEnd(layers, "punch") <= 45f, name + " Punch 短而緊");
            assertTrue(spanStart(layers, "crack") <= 0.2f && spanEnd(layers, "crack") <= 12f, name + " Crack 只在 0~12ms");
            assertTrue(spanStart(layers, "mechanic") >= 18f && spanStart(layers, "mechanic") <= 30f, name + " 滑套在 18ms 之後");
            assertTrue(spanEnd(layers, "mechanic") <= 70f, name);
            assertTrue(spanEnd(layers, "tail") <= 125f, name + " 尾音短");
        }
    }

    private static float spanStart(JsonObject layers, String layer) {
        return layers.getAsJsonObject(layer).getAsJsonArray("span_ms").get(0).getAsFloat();
    }

    private static float spanEnd(JsonObject layers, String layer) {
        return layers.getAsJsonObject(layer).getAsJsonArray("span_ms").get(1).getAsFloat();
    }

    @Test
    void masterBusHasEqSlowCompressorAndSaturation() throws IOException {
        JsonObject dsp = metrics().getAsJsonObject("dsp");
        assertTrue(dsp.get("eq_gain_db_400").getAsFloat() <= -9f, "300~500Hz 大幅削減");
        assertTrue(dsp.get("eq_gain_db_3200").getAsFloat() >= 3f, "2k~5kHz 提升");
        assertTrue(dsp.get("comp_reduction_db_first_2ms").getAsFloat() < 1f, "瞬態原樣通過");
        assertTrue(dsp.get("comp_reduction_db_after_100ms").getAsFloat() > 4f, "後段才壓縮");
        assertTrue(dsp.get("saturation_gain_ratio").getAsFloat() > 1.2f, "非線性軟削波");
    }

    @Test
    void glockOggFilesAreMono44100AndNeitherSilentNorClipped() throws IOException {
        String[] names = {"glock19_fire", "glock19_fire_b", "glock19_fire_c", "pistol_fire", "dry_fire",
                "reload_tactical", "reload_empty", "reload_complete", "equip", "unload", "unload_mag"};
        for (String name : names) {
            byte[] ogg = Files.readAllBytes(Path.of("src/main/resources/assets/provinggrounds/sounds/weapon/" + name + ".ogg"));
            int id = new String(ogg, StandardCharsets.ISO_8859_1).indexOf("vorbis");
            assertTrue(id > 0, name + " 是 Ogg Vorbis");
            ByteBuffer header = ByteBuffer.wrap(ogg, id + 11, 5).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(1, header.get(), name + " 單聲道");
            assertEquals(44100, header.getInt(), name + " 採樣率");
            JsonObject m = metrics().getAsJsonObject(name);
            float peak = m.get("decoded_peak").getAsFloat();
            assertTrue(peak > 0.5f && peak < 0.99f, name + " 峰值 " + peak);
            assertTrue(m.get("decoded_rms").getAsFloat() > 0.01f, name + " 不可近乎靜音");
        }
    }

    @Test
    void everyFoleyHasDampedSteelTailNotGlass() throws IOException {
        for (String name : new String[]{"reload_tactical", "reload_empty", "reload_complete", "equip", "unload", "unload_mag"}) {
            JsonObject m = metrics().getAsJsonObject(name);
            if (imported(m)) {         // 真實素材的餘震是錄到的，不套合成餘震規格；只確認沒有鼓聲般低頻
                assertTrue(m.get("share_below_400").getAsFloat() < 0.08f, name + " 匯入素材低頻太重");
                continue;
            }
            // 撞擊後 12~40ms 的鋼件餘震約為撞擊峰值 30%（拍匣後 19ms 的卡榫咬合也落在窗內，所以上限放寬）
            assertTrue(m.get("steel_tail_ratio_min").getAsFloat() >= 0.20f, name + " 餘震太小");
            assertTrue(m.get("steel_tail_ratio_max").getAsFloat() <= 1.0f, name + " 餘震不可比撞擊大");
            assertTrue(m.get("steel_tail_share_2200_5800").getAsFloat() > 0.55f, name + " 餘震落在 2.2k~5.8kHz 鋼鐵頻帶");
            assertTrue(m.get("steel_tail_tonality").getAsFloat() < 0.25f, name + " 餘震不可是單頻玻璃聲");
            assertTrue(m.get("share_below_400").getAsFloat() < 0.01f, name + " 沒有鼓聲般的低頻");
        }
    }

    @Test
    void ownWeaponSoundsAreHeadLockedNotPositional() throws IOException {
        for (String file : new String[]{"gun/PgReloadManager.java", "gun/PgAttachmentService.java"}) {
            String src = Files.readString(JAVA.resolve(file));
            assertFalse(src.contains("level().playSound("), file + " 的武器動作音效要走 WeaponActionAudio");
            assertTrue(src.contains("WeaponActionAudio.play("), file);
        }
        for (String file : new String[]{"ui/ClientGunAnim.java", "ui/ClientGunHudAndAds.java", "ui/ClientMeleeAnim.java"}) {
            String src = Files.readString(JAVA.resolve(file));
            assertFalse(src.contains("player.playSound("), file);
            assertTrue(src.contains("playOwnWeaponSound("), file);
        }
        String audio = Files.readString(JAVA.resolve("client/ClientSpatialAudio.java"));
        assertTrue(audio.contains("SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true"), "相對聽者、原點、不衰減");
        String server = Files.readString(JAVA.resolve("gun/WeaponActionAudio.java"));
        assertTrue(server.contains("playSound(owner,"), "有方位的版本不送給本人，避免重複");
    }
}
