package com.provinggrounds.special;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.network.DroneInputPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SpecialBatchThreeTest.java  目的: 批 15（偵測、欺敵、防護類 7 種）：順序、右鍵直接施放、無人機操控、護盾角度、X 光移動判定、資源。 */
class SpecialBatchThreeTest {

    private static final List<SpecialType> NEW = List.of(SpecialType.DRONE, SpecialType.XRAY, SpecialType.FAKE_CORPSE,
        SpecialType.FAKE_FLARE, SpecialType.FAKE_SOUND, SpecialType.REFLECT_SHIELD, SpecialType.AIMBOT);

    @Test
    void appendedAndClickToUse() {
        for (int i = 0; i < NEW.size(); i++) {
            SpecialType t = NEW.get(i);
            assertEquals(85 + i, t.ordinal(), t.id);
            assertEquals(1, t.maxUses(), t.id);
            assertFalse(SpecialPreviewSpec.isThrowable(t), t.id);
            assertEquals(t, SpecialPreviewSpec.decodeSyncCode(SpecialPreviewSpec.encodeSyncCode(t)));
        }
    }

    @Test
    void fakeFlareLooksLikeTheRealOne() {
        assertEquals(SpecialType.FLARE_GUN.zh, SpecialType.FAKE_FLARE.zh);
        assertEquals(SpecialType.FLARE_GUN.en, SpecialType.FAKE_FLARE.en);
        assertEquals(SpecialType.FLARE_GUN.desc, SpecialType.FAKE_FLARE.desc);
        assertEquals(SpecialType.FLARE_GUN.color, SpecialType.FAKE_FLARE.color);
    }

    @Test
    void droneHeading() {
        near(new Vec3(0, 0, 1), ReconSpecials.heading(0, 0, ReconSpecials.FORWARD));
        near(new Vec3(-1, 0, 0), ReconSpecials.heading(0, 0, ReconSpecials.RIGHT));
        near(new Vec3(0, 1, 0), ReconSpecials.heading(30, 40, ReconSpecials.UP));
        assertEquals(Vec3.ZERO, ReconSpecials.heading(30, 40, 0));
        assertEquals(Vec3.ZERO, ReconSpecials.heading(30, 40, ReconSpecials.UP | ReconSpecials.DOWN), "同時按互相抵消");
        assertEquals(1, ReconSpecials.heading(30, -20, ReconSpecials.FORWARD | ReconSpecials.LEFT | ReconSpecials.UP).length(), 1e-6, "斜飛不會比較快");
    }

    @Test
    void droneInputRoundTrip() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        DroneInputPacket sent = new DroneInputPacket(-123.5f, 45f, 63);
        sent.encode(buf);
        assertEquals(sent, DroneInputPacket.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void shieldCoversOnlyTheFront() {
        assertTrue(ReconSpecials.frontal(0, 0, 5));
        assertTrue(ReconSpecials.frontal(0, Math.sin(Math.toRadians(59)), Math.cos(Math.toRadians(59))));
        assertFalse(ReconSpecials.frontal(0, Math.sin(Math.toRadians(61)), Math.cos(Math.toRadians(61))));
        assertFalse(ReconSpecials.frontal(0, 0, -5));
        assertTrue(ReconSpecials.frontal(180, 0, -5));
    }

    @Test
    void xrayOnlyShowsMovement() {
        Vec3 at = new Vec3(10, 64, 10);
        assertFalse(ReconSpecials.moved(null, at), "第一次看到還不知道有沒有在動");
        assertFalse(ReconSpecials.moved(at, at));
        assertTrue(ReconSpecials.moved(at, at.add(0.2, 0, 0)), "蹲走 4 tick 約 0.25 格");
        assertTrue(ReconSpecials.moved(at, at.add(0, -0.5, 0)));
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
        assertEquals(en.get("item.provinggrounds.flare_gun.desc"), en.get("item.provinggrounds.fake_flare.desc"));
        for (String e : List.of("aimbot", "reflect_shield", "drone_ctrl")) {
            assertTrue(zh.has("effect.provinggrounds." + e) && en.has("effect.provinggrounds." + e), e);
            assertNotNull(url("assets/provinggrounds/textures/mob_effect/" + e + ".png"), e);
        }
    }

    private static void near(Vec3 want, Vec3 got) { assertEquals(0, want.distanceTo(got), 1e-3, got.toString()); }

    private static java.net.URL url(String path) { return SpecialBatchThreeTest.class.getClassLoader().getResource(path); }

    private static JsonObject json(String path) throws IOException {
        try (InputStream in = SpecialBatchThreeTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
