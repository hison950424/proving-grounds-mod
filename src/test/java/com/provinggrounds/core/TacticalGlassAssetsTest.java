package com.provinggrounds.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.TacticalGlassVariant;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.BlockModelDefinition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: TacticalGlassAssetsTest.java  目的: 用 1.20.1 原版的解析器檢查戰術玻璃的方塊狀態、模型、貼圖、語言與標籤。 */
class TacticalGlassAssetsTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path ASSETS = RES.resolve("assets/provinggrounds");
    private static final String[] SIDES = { "north", "south", "east", "west", "up", "down" };

    /** 先用原版解析器讀過一次（格式不合會丟例外），再回傳原始的 multipart 條目。 */
    private static JsonArray multipart(String id) throws IOException {
        String json = Files.readString(ASSETS.resolve("blockstates/" + id + ".json"));
        var parsed = BlockModelDefinition.fromStream(new BlockModelDefinition.Context(), new StringReader(json));
        assertTrue(parsed.isMultiPart(), id);
        JsonArray parts = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("multipart");
        assertEquals(parts.size(), parsed.getMultiPart().getSelectors().size(), id);
        return parts;
    }

    /** state 的第 i 個位元＝SIDES[i] 有沒有接起來。條件規則與原版 multipart 相同。 */
    private static boolean matches(JsonObject when, int state) {
        for (var e : when.entrySet()) {
            boolean ok;
            if (e.getKey().equals("OR") || e.getKey().equals("AND")) {
                boolean or = e.getKey().equals("OR");
                ok = !or;
                for (var c : e.getValue().getAsJsonArray()) {
                    boolean m = matches(c.getAsJsonObject(), state);
                    ok = or ? ok || m : ok && m;
                }
            } else {
                int side = java.util.Arrays.asList(SIDES).indexOf(e.getKey());
                assertTrue(side >= 0, "方塊沒有這個屬性：" + e.getKey());
                ok = Boolean.toString((state >> side & 1) == 1).equals(e.getValue().getAsString());
            }
            if (!ok) return false;
        }
        return true;
    }

    private static int pieces(JsonArray parts, int state, Set<String> done) throws IOException {
        int n = 0;
        for (var part : parts) {
            JsonObject o = part.getAsJsonObject();
            if (o.has("when") && !matches(o.getAsJsonObject("when"), state)) continue;
            n++;
            checkModel(o.getAsJsonObject("apply").get("model").getAsString(), done);
        }
        return n;
    }

    /** 模型與它的上層模型、貼圖都存在，而且 1.20.1 讀得懂。 */
    private static void checkModel(String location, Set<String> done) throws IOException {
        if (location.startsWith("minecraft:") || !done.add(location)) return;
        assertTrue(location.startsWith("provinggrounds:"), location);
        String json = Files.readString(ASSETS.resolve("models/" + location.substring("provinggrounds:".length()) + ".json"));
        assertNotNull(BlockModel.fromStream(new StringReader(json)), location);
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        if (o.has("textures")) {
            for (var e : o.getAsJsonObject("textures").entrySet()) {
                String tex = e.getValue().getAsString();
                if (tex.startsWith("provinggrounds:")) {
                    assertTrue(Files.exists(ASSETS.resolve("textures/" + tex.substring("provinggrounds:".length()) + ".png")), tex);
                }
            }
        }
        if (o.has("parent")) checkModel(o.get("parent").getAsString(), done);
    }

    @Test
    void everyConnectionStateHasTheRightFacePieces() throws IOException {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            JsonArray parts = multipart(v.id);
            Set<String> done = new HashSet<>();
            for (int state = 0; state < 64; state++) {
                assertEquals((6 - Integer.bitCount(state)) * 9, pieces(parts, state, done),
                    v.id + " " + state + "：每個沒接起來的面都要剛好 9 片");
            }
        }
    }

    @Test
    void everyPaneStateHasModels() throws IOException {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            JsonArray parts = multipart(v.paneId);
            Set<String> done = new HashSet<>();
            for (int state = 0; state < 64; state++) {
                assertTrue(pieces(parts, state, done) >= 12, v.paneId + " " + state);
            }
        }
    }

    @Test
    void itemsNamesAndTagsAreComplete() throws IOException {
        JsonObject zh = JsonParser.parseString(Files.readString(ASSETS.resolve("lang/zh_tw.json"))).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(ASSETS.resolve("lang/en_us.json"))).getAsJsonObject();
        String tag = Files.readString(RES.resolve("data/provinggrounds/tags/blocks/breakable_glass.json"));
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            for (String id : new String[] { v.id, v.paneId }) {
                checkModel("provinggrounds:item/" + id, new HashSet<>());
                assertTrue(zh.has("block.provinggrounds." + id) && en.has("block.provinggrounds." + id), id);
                assertTrue(tag.contains("\"provinggrounds:" + id + "\""), id);
            }
        }
    }

    /** 無色玻璃中間要完全透明，只有外圈看得見。 */
    @Test
    void clearGlassIsOnlyABorder() throws IOException {
        var face = javax.imageio.ImageIO.read(ASSETS.resolve("textures/block/tactical_clear_glass.png").toFile());
        var inner = javax.imageio.ImageIO.read(ASSETS.resolve("textures/block/tactical_clear_glass_inner.png").toFile());
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean border = x == 0 || y == 0 || x == 15 || y == 15;
                assertEquals(border ? 255 : 0, face.getRGB(x, y) >>> 24, x + "," + y);
                assertEquals(0, inner.getRGB(x, y) >>> 24, x + "," + y);
            }
        }
    }
}
