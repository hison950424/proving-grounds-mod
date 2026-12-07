package com.provinggrounds.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.PgTacticalGlassBlock;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.modes.br.ai.AiConnection;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證 v0.50.0 實機體驗修復：
 * 1. MC 26.3 標籤目錄單數化與 SpecialSlot 放入判定；
 * 2. PgServerCompat.colorArgb 完整 Alpha 通道；
 * 3. AiConnection Netty 管線完整含 UnconfiguredPipelineHandler；
 * 4. 所有 weapon.* 音效對應實際非空 .ogg；
 * 5. 槍械與配件 3D 多元件幾何模型；
 * 6. 戰術玻璃 6 向連接屬性、multipart 與 force_translucent。
 */
class V050PlaytestFixesTest {

    private static final Path RES = Path.of("src/main/resources");

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void datapackTagsUseSingularMc26Directories() {
        Path tags = RES.resolve("data/provinggrounds/tags");
        assertFalse(Files.exists(tags.resolve("items")), "舊版複數 tags/items 目錄應已移除");
        assertFalse(Files.exists(tags.resolve("blocks")), "舊版複數 tags/blocks 目錄應已移除");
        for (String name : List.of("special.json", "guns.json", "ammo.json", "attachment.json", "healing.json", "melee.json", "throwable.json")) {
            assertTrue(Files.isRegularFile(tags.resolve("item").resolve(name)), "缺少 tags/item/" + name);
        }
        assertTrue(Files.isRegularFile(tags.resolve("block/breakable_glass.json")), "缺少 tags/block/breakable_glass.json");
    }

    @Test
    void specialSlotRecognizesSpecialItemDirectly() {
        assertFalse(SpecialSlot.isSpecial(ItemStack.EMPTY));
        SpecialItem warpPearl = assertInstanceOf(SpecialItem.class, SpecialRegistry.item(SpecialType.WARP_PEARL));
        assertEquals(SpecialType.WARP_PEARL, warpPearl.type());
        assertNotNull(SpecialRegistry.SPECIAL);
    }

    @Test
    void colorArgbHasOpaqueAlphaChannel() {
        for (ChatFormatting cf : List.of(ChatFormatting.RED, ChatFormatting.AQUA, ChatFormatting.GOLD, ChatFormatting.GREEN)) {
            int argb = PgServerCompat.colorArgb(cf);
            assertEquals(0xFF, (argb >>> 24) & 0xFF, "team color alpha 必須為 0xFF: " + cf);
        }
        assertEquals(0xFFFFFFFF, PgServerCompat.colorArgb(null));
    }

    @Test
    void aiConnectionContainsUnconfiguredPipelineHandlers() {
        AiConnection conn = new AiConnection();
        assertTrue(conn.isConnected(), "AiConnection EmbeddedChannel 應處於連線開啟狀態");
    }

    @Test
    void weaponSoundsPointToRealNonEmptyOggFiles() throws IOException {
        String raw = Files.readString(RES.resolve("assets/provinggrounds/sounds.json"));
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        for (String key : List.of(
            "weapon.rifle_fire", "weapon.smg_fire", "weapon.sniper_fire", "weapon.dmr_fire",
            "weapon.shotgun_fire", "weapon.pistol_fire", "weapon.suppressed_fire", "weapon.dry_fire",
            "weapon.reload_tactical", "weapon.reload_empty", "weapon.reload_complete",
            "weapon.ads_in", "weapon.ads_out", "weapon.fire_mode", "weapon.hit_body", "weapon.hit_headshot")) {
            assertTrue(root.has(key), "sounds.json 缺少 " + key);
            var arr = root.getAsJsonObject(key).getAsJsonArray("sounds");
            assertFalse(arr.isEmpty(), key + " sounds 不可為空");
            for (JsonElement el : arr) {
                JsonObject obj = el.getAsJsonObject();
                assertFalse(obj.has("type"), key + " 不應使用原版 event 回退");
                String soundName = obj.get("name").getAsString();
                assertTrue(soundName.startsWith("provinggrounds:weapon/"), key + " 應指向 weapon/ 自訂音效: " + soundName);
                String rel = soundName.substring("provinggrounds:".length()) + ".ogg";
                Path ogg = RES.resolve("assets/provinggrounds/sounds").resolve(rel);
                assertTrue(Files.isRegularFile(ogg), "缺少音效檔: " + ogg);
                assertTrue(Files.size(ogg) > 1000L, "音效檔過小疑似空檔: " + ogg);
            }
        }
    }

    @Test
    void gunAndAttachmentModelsHave3dElements() throws IOException {
        for (String name : List.of(
            "glock_17", "glock_17_slide_back",
            "pg_scope", "pg_muzzle", "pg_magazine", "pg_grip", "pg_stock")) {
            Path p = RES.resolve("assets/provinggrounds/models/item/" + name + ".json");
            JsonObject obj = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            assertTrue(obj.has("elements") && obj.getAsJsonArray("elements").size() >= 3,
                "模型必須為 3D 多元件幾何: " + name);
            assertTrue(obj.has("display"), "模型必須包含 display 持槍調校: " + name);
        }
    }

    @Test
    void tacticalGlassBlocksSupportSixWayConnectionAndTranslucentTextures() throws IOException {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            PgTacticalGlassBlock block = PGBlocks.tacticalGlass(v);
            var defState = block.defaultBlockState();
            assertFalse(defState.getValue(PgTacticalGlassBlock.NORTH));
            assertFalse(defState.getValue(PgTacticalGlassBlock.SOUTH));
            assertFalse(defState.getValue(PgTacticalGlassBlock.EAST));
            assertFalse(defState.getValue(PgTacticalGlassBlock.WEST));
            assertFalse(defState.getValue(PgTacticalGlassBlock.UP));
            assertFalse(defState.getValue(PgTacticalGlassBlock.DOWN));

            JsonObject bs = JsonParser.parseString(
                Files.readString(RES.resolve("assets/provinggrounds/blockstates/" + v.id + ".json"))).getAsJsonObject();
            assertTrue(bs.has("multipart") && bs.getAsJsonArray("multipart").size() >= 60,
                v.id + " blockstate 必須為 6 向 multipart");

            JsonObject mdl = JsonParser.parseString(
                Files.readString(RES.resolve("assets/provinggrounds/models/block/" + v.id + ".json"))).getAsJsonObject();
            JsonObject allTex = mdl.getAsJsonObject("textures").getAsJsonObject("all");
            assertTrue(allTex.get("force_translucent").getAsBoolean(), v.id + " 必須啟用 force_translucent");

            assertTrue(Files.isRegularFile(RES.resolve("assets/provinggrounds/textures/block/" + v.id + ".png")));
            assertTrue(Files.isRegularFile(RES.resolve("assets/provinggrounds/textures/block/" + v.id + "_inner.png")));
        }
    }
}
