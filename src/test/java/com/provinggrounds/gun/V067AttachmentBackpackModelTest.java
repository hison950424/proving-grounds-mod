package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 1. 程式以 ITEM_MODEL 指名的模型必須有 items/&lt;id&gt;.json（缺了會畫出紫黑缺失方塊）。
 * 2. 三種背包是立體模型，且寬高逐級變大。
 */
public class V067AttachmentBackpackModelTest {

    private static final Path ASSETS = Path.of("src", "main", "resources", "assets", "provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void everyMountedAttachmentUsedInFirstPersonHasAnItemDefinition() throws IOException {
        // 第一人稱掛載模型名稱改由 gun/AttachmentModelIndex.mountedModel 決定（Glock 沿用舊檔名）
        Set<String> ids = new HashSet<>();
        for (String aid : com.provinggrounds.gun.AttachmentModelIndex.ORDER) {
            String model = com.provinggrounds.gun.AttachmentModelIndex.mountedModel("glock_17", aid);
            if (model != null) ids.add(model);
        }
        assertEquals(5, ids.size(), "Glock 掛載配件（白名單後：RMR、制退器、手槍消音器、雷射、手槍擴容彈匣）：" + ids);
        for (String id : ids) {
            Path def = ASSETS.resolve("items/" + id + ".json");
            assertTrue(Files.isRegularFile(def), "缺少物品定義：" + id);
            String model = json(def).getAsJsonObject("model").get("model").getAsString();
            assertEquals("provinggrounds:item/" + id, model);
            assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/" + id + ".json")), "缺少模型：" + id);
        }
    }

    @Test
    void backpacksAreLayered3dModelsThatGrowWithTier() throws IOException {
        double lastWidth = 0, lastHeight = 0;
        int lastParts = 0;
        for (int tier = 1; tier <= 3; tier++) {
            JsonObject model = json(ASSETS.resolve("models/item/backpack_" + tier + ".json"));
            assertFalse(model.has("parent"), "背包不可退回平面貼圖模型");
            JsonArray elements = model.getAsJsonArray("elements");
            double minX = 99, maxX = -99, minY = 99, maxY = -99;
            for (JsonElement e : elements) {
                JsonArray from = e.getAsJsonObject().getAsJsonArray("from");
                JsonArray to = e.getAsJsonObject().getAsJsonArray("to");
                minX = Math.min(minX, from.get(0).getAsDouble());
                maxX = Math.max(maxX, to.get(0).getAsDouble());
                minY = Math.min(minY, from.get(1).getAsDouble());
                maxY = Math.max(maxY, to.get(1).getAsDouble());
            }
            assertTrue(elements.size() > lastParts, "等級 " + tier + " 零件數");
            assertTrue(maxX - minX >= lastWidth + 2.0, "等級 " + tier + " 寬度要明顯加大");
            assertTrue(maxY - minY > lastHeight, "等級 " + tier + " 高度");
            assertTrue(model.getAsJsonObject("display").has("gui"));
            lastParts = elements.size();
            lastWidth = maxX - minX;
            lastHeight = maxY - minY;
        }
    }
}
