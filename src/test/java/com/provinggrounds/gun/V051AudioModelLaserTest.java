package com.provinggrounds.gun;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.PgTacticalGlassPaneBlock;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證 v0.51.0 完整重構規格：
 * 1. 武器庫精簡為單一精雕示範手槍 glock_17（35+ 幾何零件、glock_17.bbmodel、滑套後定變體），搭配 14 種配件；
 * 2. 廢除槍械耐久度並修復彈藥更新重舉（shouldCauseReequipAnimation == false）；
 * 3. sounds.json 零原版 event 回退，全部指向實體 .ogg；
 * 4. 原生連接玻璃片 PgTacticalGlassPaneBlock 18 變體＋水平／垂直無縫連接＋中間 100% 純淨透明貼圖。
 */
final class V051AudioModelLaserTest {

    private static final Path RES = Path.of("src", "main", "resources");
    private static final Path BBMODELS = Path.of("assets_src", "bbmodel");
    private static final Set<Double> VALID_MC_ANGLES = Set.of(-45.0, -22.5, 0.0, 22.5, 45.0);

    @BeforeAll
    static void initRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void singleWeaponGlock17AndLaserSightAreConfiguredProperly() throws Exception {
        try (Stream<Path> s = Files.list(RES.resolve("data/provinggrounds/weapons"))) {
            List<String> files = s.filter(p -> p.toString().endsWith(".json"))
                .map(p -> p.getFileName().toString()).toList();
            assertEquals(List.of("glock_17.json", "m416.json"), files.stream().sorted().toList(),
                "Glock 17 示範武器＋長槍模板第一把 M416");
        }

        WeaponDefinition glock = GunDefinitionRegistry.parseWeaponJson("glock_17",
            JsonParser.parseString(Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject());
        assertEquals("glock_17", glock.id());
        assertEquals(17, glock.magazineSize());
        assertTrue(glock.isAttachmentAllowed(AttachmentSlot.GRIP, "laser_sight"));

        Path attPath = RES.resolve("data/provinggrounds/attachments/laser_sight.json");
        AttachmentDefinition laser = GunDefinitionRegistry.parseAttachmentJson(
            "laser_sight", JsonParser.parseString(Files.readString(attPath)).getAsJsonObject());
        assertEquals(AttachmentSlot.GRIP, laser.slot());
        assertEquals(0.72, laser.spreadMultiplier(), 1e-6);
        assertEquals(0.15, laser.adsSpeedBonus(), 1e-6);

        PgDataComponents.GunState state = PgDataComponents.GunState.EMPTY
            .withGunId("glock_17")
            .withAttachment(AttachmentSlot.GRIP, "laser_sight");
        assertTrue(state.laserEnabled());
        assertFalse(state.toggleLaser().laserEnabled());

        WeaponDefinition.EffectiveStats base = glock.computeEffectiveStats(List.of());
        WeaponDefinition.EffectiveStats withLaser = glock.computeEffectiveStats(List.of(laser));
        double sprintNoLaser = PgBulletBallistics.computeSpreadDeg(glock, base, false, false, false, true, false, false, false);
        double sprintWithLaser = PgBulletBallistics.computeSpreadDeg(glock, withLaser, false, false, false, true, false, false, true);
        assertTrue(sprintWithLaser < sprintNoLaser * 0.72 * 0.90);
    }

    @Test
    void glock17HasNoDurabilityBarAndSuppressesAmmoReequipBob() throws Exception {
        // 驗證 PgGunItem 已移除耐久與耐久條、且同槽位同槍械更新彈藥元件時嚴禁重舉抽搐
        assertFalse(PgGunItem.shouldCauseReequip(false, true, "glock_17", "glock_17"),
            "同槍械同槽位更新彈藥元件時不得觸發重舉動畫");
        assertTrue(PgGunItem.shouldCauseReequip(true, true, "glock_17", "glock_17"),
            "切換不同快捷欄槽位時應正常播放切槍動畫");
        assertTrue(PgGunItem.shouldCauseReequip(false, false, "glock_17", "glock_17"));

        String src = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/PgGunItem.java"));
        assertTrue(src.contains("public boolean isBarVisible(ItemStack stack) {\n        return false;")
            || src.contains("public boolean isBarVisible(ItemStack stack) {\r\n        return false;"));
        assertTrue(src.contains("public boolean isDamageable(ItemStack stack) {\n        return false;")
            || src.contains("public boolean isDamageable(ItemStack stack) {\r\n        return false;"));
        assertTrue(src.contains("public int getMaxDamage(ItemStack stack) {\n        return 0;")
            || src.contains("public int getMaxDamage(ItemStack stack) {\r\n        return 0;"));
    }

    @Test
    void glock17AndFourteenAttachmentsHaveBbmodelsDetailedModelsAndTextures() throws Exception {
        Path bb = BBMODELS.resolve("glock_17.bbmodel");
        assertTrue(Files.isRegularFile(bb), "缺少 Blockbench 工程檔: " + bb);
        JsonObject bbObj = JsonParser.parseString(Files.readString(bb)).getAsJsonObject();
        assertTrue(bbObj.getAsJsonArray("elements").size() >= 35, "glock_17.bbmodel 需含 35+ 零件");

        for (String modelName : List.of("glock_17", "glock_17_slide_back")) {
            Path mdl = RES.resolve("assets/provinggrounds/models/item/" + modelName + ".json");
            assertTrue(Files.isRegularFile(mdl), "缺少模型: " + mdl);
            JsonObject mObj = JsonParser.parseString(Files.readString(mdl)).getAsJsonObject();
            int elCount = mObj.getAsJsonArray("elements").size();
            assertTrue(elCount >= 35 && elCount <= 65, modelName + " 分件數應 >= 35 且 <= 65，目前: " + elCount);
            verifyModelElementsAndTexture(mObj, modelName);
        }
        assertTrue(Files.isRegularFile(RES.resolve("assets/provinggrounds/items/glock_17.json")));

        List<String> attachments = List.of(
            "red_dot", "scope_2x", "scope_4x", "scope_8x",
            "suppressor", "compensator",
            "vertical_grip", "angled_grip", "laser_sight",
            "extended_mag", "drum_mag", "precision_mag",
            "tactical_stock", "lightweight_stock"
        );
        for (String aid : attachments) {
            Path abb = BBMODELS.resolve(aid + ".bbmodel");
            assertTrue(Files.isRegularFile(abb), "缺少配件 Blockbench 工程檔: " + abb);
            Path mdl = RES.resolve("assets/provinggrounds/models/item/pg_att_" + aid + ".json");
            assertTrue(Files.isRegularFile(mdl), "缺少配件模型: " + mdl);
            JsonObject mObj = JsonParser.parseString(Files.readString(mdl)).getAsJsonObject();
            assertTrue(mObj.getAsJsonArray("elements").size() >= 12);
            verifyModelElementsAndTexture(mObj, "pg_att_" + aid);
        }
    }

    @Test
    void glassAndPaneTexturesArePureTransparentInsideAndPanesSupportSixWaySeams() throws Exception {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            PgTacticalGlassPaneBlock pane = PGBlocks.tacticalGlassPane(v);
            var def = pane.defaultBlockState();
            assertFalse(def.getValue(PgTacticalGlassPaneBlock.UP));
            assertFalse(def.getValue(PgTacticalGlassPaneBlock.DOWN));

            Path outerPng = RES.resolve("assets/provinggrounds/textures/block/" + v.id + ".png");
            Path innerPng = RES.resolve("assets/provinggrounds/textures/block/" + v.id + "_inner.png");
            BufferedImage outerImg = ImageIO.read(outerPng.toFile());
            BufferedImage innerImg = ImageIO.read(innerPng.toFile());
            assertNotNull(outerImg);
            assertNotNull(innerImg);
            int firstInnerRgb = innerImg.getRGB(0, 0);
            for (int y = 1; y <= 14; y++) {
                for (int x = 1; x <= 14; x++) {
                    int argb = outerImg.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    assertTrue(alpha >= 75 && alpha <= 95,
                        v.id + " 中間區域必須為半透明統一著色 (Alpha 75..95)，實際=" + alpha);
                    assertEquals(firstInnerRgb, argb, v.id + " 玻璃內部不應有斜線雜紋或顆粒斑點");
                }
            }
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = innerImg.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    assertTrue(alpha >= 75 && alpha <= 95,
                        v.id + "_inner 必須為半透明統一著色 (Alpha 75..95)，實際=" + alpha);
                    assertEquals(firstInnerRgb, argb, v.id + "_inner 不可含內接線或斑點");
                }
            }

            JsonObject paneBs = JsonParser.parseString(
                Files.readString(RES.resolve("assets/provinggrounds/blockstates/" + v.paneId + ".json"))).getAsJsonObject();
            assertTrue(paneBs.has("multipart") && paneBs.getAsJsonArray("multipart").size() >= 40,
                v.paneId + " 必須包含水平＋垂直無縫 multipart");
        }
    }

    @Test
    void soundsJsonHasZeroVanillaEventFallbacksAndAllOggsExist() throws Exception {
        String raw = Files.readString(RES.resolve("assets/provinggrounds/sounds.json"));
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        for (var entry : root.entrySet()) {
            var arr = entry.getValue().getAsJsonObject().getAsJsonArray("sounds");
            assertFalse(arr.isEmpty(), entry.getKey() + " sounds 不可為空");
            for (JsonElement el : arr) {
                JsonObject obj = el.getAsJsonObject();
                assertFalse(obj.has("type"), "sounds.json 禁止保留原版 event 回退: " + entry.getKey());
                String name = obj.get("name").getAsString();
                assertTrue(name.startsWith("provinggrounds:"), entry.getKey() + " 必須指向 provinggrounds 命名空間");
                Path ogg = RES.resolve("assets/provinggrounds/sounds")
                    .resolve(name.substring("provinggrounds:".length()) + ".ogg");
                assertTrue(Files.isRegularFile(ogg) && Files.size(ogg) > 1000L, "缺少或空音效檔: " + ogg);
            }
        }
    }

    private static void verifyModelElementsAndTexture(JsonObject mObj, String name) throws Exception {
        assertTrue(mObj.has("display"), name + " 缺少 display 調校");
        String tex = mObj.getAsJsonObject("textures").get("gun").getAsString();
        assertTrue(tex.startsWith("provinggrounds:item/"), name + " 貼圖路徑錯誤: " + tex);
        Path png = RES.resolve("assets/provinggrounds/textures")
            .resolve(tex.substring("provinggrounds:".length()) + ".png");
        assertTrue(Files.isRegularFile(png) && Files.size(png) > 128L, "缺少貼圖 PNG: " + png);

        for (JsonElement el : mObj.getAsJsonArray("elements")) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("rotation")) {
                double ang = obj.getAsJsonObject("rotation").get("angle").getAsDouble();
                assertTrue(VALID_MC_ANGLES.contains(ang), name + " 含有非 MC 合法角度: " + ang);
            }
        }
    }
}
