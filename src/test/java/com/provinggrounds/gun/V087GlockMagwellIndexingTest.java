package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Glock 17 換彈插匣 Magwell Indexing：新彈匣帶約 2° 側向微偏上來 → 側緣輕觸井口 45ms 阻力頓點（右手腕微顫）
 * → 順斜角側滑對正 → 沿井軸推入；音效在插匣聲前 45ms 疊一段 15～25ms 的 magwell_scrape 輕刮。
 */
class V087GlockMagwellIndexingTest {

    private final BedrockKeyframeAnimator anim =
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");

    private Map<String, BedrockKeyframeAnimator.BonePose> at(String clip, float t) {
        return anim.evaluateClip(clip, t);
    }

    @Test
    void freshMagApproachesTiltedThenStallsOnTheMagwellEdge() {
        for (String clip : new String[]{"reload_tactical", "reload_empty"}) {
            float length = anim.getClip(clip).animationLength();
            float insert = (clip.equals("reload_tactical") ? ReloadTimeline.MAG_INSERT_TACTICAL : ReloadTimeline.MAG_INSERT_EMPTY) * length;
            float contact = insert - 0.045f;
            var touch = at(clip, contact).get("magazine");
            assertEquals(2.0f, touch.rotationDeg.z, 0.05f, clip + " 碰邊緣時帶約 2° 側傾");
            assertTrue(touch.position.x > 0.3f, clip + " 碰邊緣時帶側向偏移");
            // 頓點 35～50ms：彈匣幾乎不動（只被壓進一點點）
            float a = at(clip, contact + 0.002f).get("magazine").position.length();
            float b = at(clip, insert).get("magazine").position.length();
            assertTrue(a - b > 0.0f && a - b < 0.10f, clip + " 阻力頓點中彈匣只被壓進一點點: " + (a - b));
            // 頓點時右手腕（＝槍身）微顫，之後收回
            float y0 = at(clip, contact).get("weapon_anchor").position.y;
            float y1 = at(clip, contact + 0.010f).get("weapon_anchor").position.y;
            assertTrue(Math.abs(y1 - y0) > 0.05f && Math.abs(y1 - y0) < 0.3f, clip + " 右手腕微顫: " + (y1 - y0));
            // 側滑對正後回到井軸、側傾歸零，之後才推入
            var aligned = at(clip, insert + 0.036f).get("magazine");
            assertEquals(0.0f, aligned.position.x, 1e-3f, clip + " 側滑對正");
            assertEquals(0.0f, aligned.rotationDeg.z, 1e-3f, clip + " 側傾歸零");
            assertTrue(aligned.position.length() < b, clip + " 對正後繼續推入");
        }
    }

    @Test
    void magwellScrapeLeadsTheInsertBy45ms() throws IOException {
        String src = Files.readString(Path.of("scripts/glock_acoustics.py"));
        assertTrue(src.contains("MAGWELL_SCRAPE_LEAD = 0.045"), "插匣聲前約 45ms");
        java.util.regex.Matcher dur = java.util.regex.Pattern.compile("MAGWELL_SCRAPE_DUR = ([0-9.]+)").matcher(src);
        assertTrue(dur.find());
        float d = Float.parseFloat(dur.group(1));
        assertTrue(d >= 0.015f && d <= 0.025f, "輕刮聲長 15～25ms: " + d);
        java.util.regex.Matcher gain = java.util.regex.Pattern.compile("MAGWELL_SCRAPE_GAIN = ([0-9.]+)").matcher(src);
        assertTrue(gain.find());
        assertTrue(Float.parseFloat(gain.group(1)) < 0.25f, "低音量（遠低於插匣喀噠 0.50）");
        assertTrue(src.contains("place(buf, cue[\"mag_insert\"] - MAGWELL_SCRAPE_LEAD, magwell_scrape(name), MAGWELL_SCRAPE_GAIN)"),
            "疊在第五版換彈配方的插匣聲之前");
        String gen = Files.readString(Path.of("scripts/generate_gun_models.py"));
        assertTrue(gen.contains("MAG_INDEX_DWELL = 0.045"), "動畫頓點與輕刮聲同時開始");
    }
}
