package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 口徑視覺分級、腰射散射收斂、配件疊加下限。 */
class V110RecoilBalanceTest {

    private static final Path DATA = Path.of("src/main/resources/data/provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static WeaponDefinition weapon(String id) throws IOException {
        return GunDefinitionRegistry.parseWeaponJson(id, json(DATA.resolve("weapons/" + id + ".json")));
    }

    private static AttachmentDefinition extreme(String id) {
        JsonObject o = JsonParser.parseString(
            "{\"slot\":\"MUZZLE\",\"spread_multiplier\":0.1,\"recoil_multiplier\":0.1}").getAsJsonObject();
        return GunDefinitionRegistry.parseAttachmentJson(id, o);
    }

    @Test
    void standardVisualIsAboutFortyPercentSmallerAndHighCaliberKeepsFull() throws IOException {
        for (String id : new String[] {"m416", "glock_17"}) {
            assertEquals(RecoilClass.STANDARD, weapon(id).animationProfile().recoilClass());
        }
        float s = RecoilClass.STANDARD.visualShakeScale;
        assertTrue(s >= 0.55f && s <= 0.65f);
        assertEquals(1.0f, RecoilClass.HEAVY.visualShakeScale, 0f);
        assertEquals(RecoilClass.HEAVY, RecoilClass.parse("high_caliber", RecoilClass.STANDARD));
        assertEquals(RecoilClass.HEAVY, RecoilClass.defaultFor(WeaponCategory.SG));

        JsonObject rifle = json(DATA.resolve("weapons/m416.json"));
        rifle.getAsJsonObject("animation_profile").addProperty("recoil_class", "high_caliber");
        assertEquals(RecoilClass.HEAVY,
            GunDefinitionRegistry.parseWeaponJson("test_762", rifle).animationProfile().recoilClass());
    }

    @Test
    void stackedAttachmentsNeverGoBelowTheFloor() throws IOException {
        WeaponDefinition def = weapon("m416");
        var stats = def.computeEffectiveStats(List.of(extreme("a"), extreme("b")));
        assertEquals(WeaponHandling.MIN_RECOIL_SCALE, stats.recoilMultiplier(), 1e-6);
        assertEquals(WeaponHandling.MIN_SPREAD_SCALE, stats.spreadMultiplier(), 1e-6);
        assertEquals(0.35f, WeaponHandling.finalRecoilScale(0.49, 0.65f), 1e-6f, "趴下疊配件也有下限");
        double prone = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, true, false, false, false);
        assertEquals(def.hipSpread() * WeaponHandling.MIN_SPREAD_SCALE, prone, 1e-6);
    }

    @Test
    void everyShippedAttachmentOnlyImprovesStability() throws IOException {
        try (Stream<Path> files = Files.list(DATA.resolve("attachments"))) {
            for (Path p : files.toList()) {
                String id = p.getFileName().toString().replace(".json", "");
                AttachmentDefinition a = GunDefinitionRegistry.parseAttachmentJson(id, json(p));
                assertTrue(a.recoilMultiplier() <= 1.0, id);
            }
        }
    }

    @Test
    void hipStaysWiderThanAds() throws IOException {
        for (String id : new String[] {"m416", "glock_17"}) {
            WeaponDefinition def = weapon(id);
            var stats = def.computeEffectiveStats(List.of());
            double base = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false);
            double ads = PgBulletBallistics.computeSpreadDeg(def, stats, true, false, false, false, false, false);
            assertTrue(RecoilAccumulation.hipSpreadDeg(def, stats, base, 0f) > ads, id);
        }
    }
}
