package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 0.52.15 開鏡瞬間金屬輕碰 weapon.ads_tick：觸發時機、資源與註冊。 */
class V081AdsTickSoundTest {

    private static final Path RES = Path.of("src/main/resources");

    @Test
    void 親手開鏡只響一次() {
        AdsTickTrigger t = new AdsTickTrigger();
        assertFalse(t.update(false, false));
        assertTrue(t.update(true, true), "按下開鏡的那一 tick 要響");
        for (int i = 0; i < 20; i++) assertFalse(t.update(true, true), "維持開鏡、連射不重複");
        assertFalse(t.update(false, false));
        assertTrue(t.update(true, true), "放開再按算新的開鏡");
    }

    @Test
    void 換彈結束自動回鏡不響() {
        AdsTickTrigger t = new AdsTickTrigger();
        t.update(true, true);
        for (int i = 0; i < 30; i++) assertFalse(t.update(true, false), "換彈中按著開鏡、實際收鏡");
        assertFalse(t.update(true, true), "換彈結束自動回鏡不算玩家開鏡");
    }

    @Test
    void 按下時被擋住之後自動開鏡不響() {
        AdsTickTrigger t = new AdsTickTrigger();
        assertFalse(t.update(true, false), "抬槍或選單擋住");
        assertFalse(t.update(true, true), "解除後自動開鏡不響");
    }

    @Test
    void 音效資源與註冊() throws Exception {
        JsonObject root = JsonParser.parseString(
            Files.readString(RES.resolve("assets/provinggrounds/sounds.json"))).getAsJsonObject();
        JsonObject entry = root.getAsJsonObject("weapon.ads_tick").getAsJsonArray("sounds").get(0).getAsJsonObject();
        assertEquals("provinggrounds:weapon/glock19_ads_in", entry.get("name").getAsString());
        assertEquals(2, entry.get("attenuation_distance").getAsInt());
        assertTrue(Files.size(RES.resolve("assets/provinggrounds/sounds/weapon/glock19_ads_in.ogg")) > 0);

        String reg = Files.readString(Path.of("src/main/java/com/provinggrounds/registry/PgSounds.java"));
        assertTrue(reg.contains("regFixed(\"weapon.ads_tick\", 2.0f)"));
        String client = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunHudAndAds.java"));
        assertTrue(client.contains("ADS_TICK.update(holdsGun && adsInput, wantAds)"));
        assertTrue(client.contains("playOwnWeaponSound(PgSounds.WEAPON_ADS_TICK.get()"), "只在本機播放，不發封包");
        assertFalse(client.contains("WEAPON_ADS_OUT"), "開鏡／收鏡不再播放布料摩擦聲");
        assertFalse(client.contains("PgSounds.WEAPON_ADS_IN.get() :"), "開鏡不再播放布料摩擦聲");
    }
}
