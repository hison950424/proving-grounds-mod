package com.provinggrounds.special;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.network.PlayerFlagsPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SpecialBatchFourTest.java  目的: 批 16（干擾類 11 種）：順序、右鍵直接施放、佔點強度、斷線滑行、旗標封包、資源；以及 41 種道具與 15 種效果到齊。 */
class SpecialBatchFourTest {

    private static final List<SpecialType> NEW = List.of(SpecialType.BIG_HEAD, SpecialType.KEYBOARD_WET, SpecialType.GO_TO_SLEEP,
        SpecialType.BLIND_SNIPER, SpecialType.HEAVY_GUN, SpecialType.EMPTY_MAG, SpecialType.HIGH_SENSITIVITY, SpecialType.FLOOR_LOOK,
        SpecialType.SERVER_LAG, SpecialType.SHOELACE, SpecialType.VIEW_SWAP);

    @Test
    void appendedAndClickToUse() {
        for (int i = 0; i < NEW.size(); i++) {
            SpecialType t = NEW.get(i);
            assertEquals(92 + i, t.ordinal(), t.id);
            assertEquals(1, t.maxUses(), t.id);
            assertFalse(SpecialPreviewSpec.isThrowable(t), t.id);
            assertEquals(t, SpecialPreviewSpec.decodeSyncCode(SpecialPreviewSpec.encodeSyncCode(t)));
            assertTrue(DomGear.tier(t) > 0, "佔點可以選：" + t.id);
        }
    }

    /** 1.20.1 移植的 41 種（批 9、14、15、16）全部都在。 */
    @Test
    void allFortyOnePorted() {
        List<String> ids = List.of("dash", "grapple_hook", "updraft", "spring_pad", "phase_tunnel", "giant_form", "shrink_form",
            "bomb_pack", "dragon_bomb", "chicken_strike", "black_hole", "freeze_bomb", "fire_wall", "static_coil", "sonic_bomb", "slow_ball",
            "stink_bomb", "acid_rain", "snow_storm", "quick_cement", "flash_tripwire", "quake_tripwire", "root_tripwire",
            "drone", "xray", "fake_corpse", "fake_flare", "fake_sound", "reflect_shield", "aimbot",
            "big_head", "keyboard_wet", "go_to_sleep", "blind_sniper", "heavy_gun", "empty_mag", "high_sensitivity", "floor_look",
            "server_lag", "shoelace", "view_swap");
        assertEquals(41, ids.size());
        for (String id : ids) assertNotNull(SpecialType.byId(id), id);
    }

    @Test
    void lagDriftIsFlatAndCapped() {
        near(new Vec3(0.2, 0, 0.1), PrankSpecials.drift(new Vec3(0.2, -0.5, 0.1)));
        assertEquals(0.8, PrankSpecials.drift(new Vec3(3, 1, 4)).length(), 1e-6);
        near(Vec3.ZERO, PrankSpecials.drift(Vec3.ZERO));
    }

    @Test
    void mobHeadGrowsFromTheNeck() {
        var head = com.provinggrounds.core.HitboxBigHead.mob(Vec3.ZERO, 0.6, 1.95);
        assertTrue(head.minY > 1.3 && head.maxY > 2.8, "往上長，不往下蓋住身體");
        assertTrue(head.getXsize() > 1.3 && head.getXsize() < 1.6, "約 3 倍頭寬");
        assertTrue(head.clip(new Vec3(-5, 2.5, 0), new Vec3(5, 2.5, 0)).isPresent(), "原本碰撞箱上方現在打得到");
    }

    @Test
    void flagsRoundTrip() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PlayerFlagsPacket sent = new PlayerFlagsPacket(Map.of(new UUID(1, 2), PrankSpecials.FLAG_BIG_HEAD, new UUID(3, 4), 6));
        sent.encode(buf);
        assertEquals(sent, PlayerFlagsPacket.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void resources() throws IOException {
        JsonObject zh = json("assets/provinggrounds/lang/zh_tw.json"), en = json("assets/provinggrounds/lang/en_us.json");
        String loot = json("data/br/loot_tables/special.json").toString(), tag = json("data/provinggrounds/tags/items/special.json").toString();
        for (SpecialType t : NEW) {
            String key = "item.provinggrounds." + t.id;
            assertEquals(t.zh, zh.get(key).getAsString());
            assertEquals(t.desc, zh.get(key + ".desc").getAsString());
            assertEquals(t.en, en.get(key).getAsString());
            assertTrue(en.has(key + ".desc"));
            String tex = json("assets/provinggrounds/models/item/" + t.id + ".json").getAsJsonObject("textures").get("layer0").getAsString();
            assertNotNull(url("assets/provinggrounds/textures/" + tex.substring(tex.indexOf(':') + 1) + ".png"), "缺貼圖：" + t.id);
            assertTrue(loot.contains("\"provinggrounds:" + t.id + "\"") && tag.contains("\"provinggrounds:" + t.id + "\""), t.id);
        }
        List<String> effects = List.of("giant", "shrunk", "blizzard", "aimbot", "reflect_shield", "drone_ctrl",
            "hypersense", "floor_lock", "server_lag", "big_head", "key_invert", "sleepy", "no_ads", "view_swap", "heavy_gun");
        assertEquals(15, effects.size());
        for (String e : effects) {
            assertTrue(zh.has("effect.provinggrounds." + e) && en.has("effect.provinggrounds." + e), e);
            assertNotNull(url("assets/provinggrounds/textures/mob_effect/" + e + ".png"), e);
        }
    }

    private static void near(Vec3 want, Vec3 got) { assertEquals(0, want.distanceTo(got), 1e-3, got.toString()); }

    private static java.net.URL url(String path) { return SpecialBatchFourTest.class.getClassLoader().getResource(path); }

    private static JsonObject json(String path) throws IOException {
        try (InputStream in = SpecialBatchFourTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
