package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.52.5 綜合驗收測試：
 *   1. glock_17 機械接觸掛點（mag_well_pos / slide_grip_pos / slide_release_pos）與 composite 配件外顯模型完整性。
 *   2. 4 張體積感高溫槍口火光貼圖（muzzle_flash_0..3.png）格式與半透明漸層檢查。
 *   3. 19 項真 3D 戰術道具多元件模型與 GUI 3D 圖示設定檢查。
 *   4. 無縫玻璃 particle 貼圖鍵檢查與 ADS 開鏡零晃動數學驗證。
 */
public class V0525CombatPolishTest {

    private static final Path RESOURCES = Path.of("src", "main", "resources");

    @Test
    void glockSocketsIncludeMechanicalAnchorsAndCompositeAttachments() throws Exception {
        JsonObject glockData = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("data/provinggrounds/weapons/glock_17.json"))
        ).getAsJsonObject();
        JsonObject sockets = glockData.getAsJsonObject("sockets");
        assertNotNull(sockets.get("mag_well_pos"), "Missing mag_well_pos");
        assertNotNull(sockets.get("slide_grip_pos"), "Missing slide_grip_pos");
        assertNotNull(sockets.get("slide_release_pos"), "Missing slide_release_pos");

        JsonObject itemDef = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("assets/provinggrounds/items/glock_17.json"))
        ).getAsJsonObject();
        // 外層依 weapon_id 分派長槍；Glock 的組合模型是 fallback
        JsonObject rootModel = itemDef.getAsJsonObject("model").getAsJsonObject("fallback");
        assertEquals("minecraft:composite", rootModel.get("type").getAsString());
        JsonArray children = rootModel.getAsJsonArray("models");
        assertEquals(5, children.size(), "Composite should combine base slide + 4 attachment slots");

        List<String> mountedModels = List.of(
            "pg_mounted_red_dot", "pg_mounted_compensator", "pg_mounted_suppressor",
            "pg_mounted_laser_sight", "pg_mounted_angled_grip", "pg_mounted_vertical_grip",
            "pg_mounted_extended_mag"
        );
        for (String name : mountedModels) {
            Path p = RESOURCES.resolve("assets/provinggrounds/models/item/" + name + ".json");
            assertTrue(Files.isRegularFile(p), "Missing mounted attachment model: " + name);
            JsonObject m = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            assertTrue(m.getAsJsonArray("elements").size() >= 4, name + " too simple");
            assertTrue(m.has("display"), name + " must carry aligned display transforms");
        }
    }

    @Test
    void volumetricMuzzleFlashSpritesAreValid128x128Rgba() throws Exception {
        for (int i = 0; i < 4; i++) {
            Path tex = RESOURCES.resolve("assets/provinggrounds/textures/particle/muzzle_flash_" + i + ".png");
            assertTrue(Files.isRegularFile(tex), "Missing muzzle flash sprite #" + i);
            BufferedImage img = ImageIO.read(tex.toFile());
            assertEquals(128, img.getWidth());
            assertEquals(128, img.getHeight());
            int maxAlpha = 0;
            int softPixels = 0;
            for (int y = 0; y < 128; y++) {
                for (int x = 0; x < 128; x++) {
                    int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                    if (a > maxAlpha) maxAlpha = a;
                    if (a > 12 && a < 245) softPixels++;
                }
            }
            assertTrue(maxAlpha >= 200, "Muzzle flash #" + i + " core too dim: " + maxAlpha);
            assertTrue(softPixels >= 400, "Muzzle flash #" + i + " lacks smooth gradient");
        }
    }

    @Test
    void tacticalItemsHaveTrue3dMultiElementModelsAndGuiDisplay() throws Exception {
        List<String> ids = List.of(
            "m67", "rgn", "molotov", "flash_grenade", "smoke_grenade",
            "ai2", "carfak", "surv12",
            "armor_battery", "armor_battery_low", "armor_battery_mid", "armor_battery_high",
            "tactical_dagger", "karambit", "baseball_bat",
            "light_ammo", "heavy_ammo", "sniper_ammo", "shotgun_ammo"
        );
        for (String id : ids) {
            Path modelPath = RESOURCES.resolve("assets/provinggrounds/models/item/" + id + ".json");
            assertTrue(Files.isRegularFile(modelPath), "Missing 3D item model: " + id);
            JsonObject obj = JsonParser.parseString(Files.readString(modelPath)).getAsJsonObject();
            assertTrue(obj.has("elements"), id + " must be a 3D cuboid model, not item/generated");
            assertTrue(obj.getAsJsonArray("elements").size() >= 5, id + " has too few 3D parts");
            assertTrue(obj.has("display") && obj.getAsJsonObject("display").has("gui"),
                id + " must specify display.gui for 3D inventory icon");
        }
    }

    @Test
    void glassModelsDefineParticleTextureAndAdsSuppressesWalkSway() throws Exception {
        JsonObject rootGlass = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("assets/provinggrounds/models/block/tactical_clear_glass.json"))
        ).getAsJsonObject();
        assertTrue(rootGlass.getAsJsonObject("textures").has("particle"), "tactical_clear_glass missing particle texture");

        try (var stream = Files.list(RESOURCES.resolve("assets/provinggrounds/models/block/glass"))) {
            List<Path> submodels = stream.filter(p -> p.toString().endsWith(".json")).toList();
            assertFalse(submodels.isEmpty(), "No glass multipart submodels found");
            for (Path sub : submodels) {
                JsonObject obj = JsonParser.parseString(Files.readString(sub)).getAsJsonObject();
                assertTrue(obj.getAsJsonObject("textures").has("particle"), sub.getFileName() + " missing particle");
            }
        }

        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        WeaponDefinition.Vec3f eye = new WeaponDefinition.Vec3f(0.0f, 0.171f, 0.036f);
        WeaponTransformHelper.FirstPersonMotionState adsStill = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f,
            0.0f, 0.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState adsMovingSprint = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f,
            2.4f, 1.25f, 1.0f
        );
        Matrix4f mStill = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, adsStill);
        Matrix4f mMove = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, adsMovingSprint);
        Vector3f pStill = WeaponTransformHelper.transformSocketToHudCamera(mStill, new WeaponDefinition.Vec3f(0, 0.06f, -0.31f), 1.0f);
        Vector3f pMove = WeaponTransformHelper.transformSocketToHudCamera(mMove, new WeaponDefinition.Vec3f(0, 0.06f, -0.31f), 1.0f);
        assertEquals(0.0f, pStill.distance(pMove), 1e-5f, "ADS must eliminate all walk sway and sprint motion");

        // v0.52.16+ Plan A + High Tang Grip SSOT: 驗證由 generate_gun_models.py 寫入 glock_17.json 之 0.72x 高握姿與 ads_eye_offset
        JsonObject glockSockets = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("data/provinggrounds/weapons/glock_17.json"))
        ).getAsJsonObject().getAsJsonObject("sockets");
        float gripY = glockSockets.getAsJsonObject("main_hand_grip").getAsJsonArray("pos").get(1).getAsFloat();
        assertTrue(gripY >= -0.160f && gripY <= -0.145f,
            "High Tang Grip palm must sit snugly beneath guard_bottom & beavertail, actual=" + gripY);
        assertEquals("glock_17_mag_empty", glockSockets.get("empty_mag_item_id").getAsString());
        // 2026-12 自然眼距＋機瞄彈著點在準星頂端上方一點點（由產生器依準星幾何解算）
        assertEquals(0.0778f, glockSockets.getAsJsonArray("ads_eye_offset").get(1).getAsFloat(), 1e-4f);
        assertEquals(-0.085f, glockSockets.getAsJsonArray("ads_eye_offset").get(2).getAsFloat(), 1e-4f);

        WeaponTransformHelper.FirstPersonMotionState magSlap = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.64f, true, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f
        );
        WeaponTransformHelper.FirstPersonMotionState seatedWait = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.56f, true, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f
        );
        Vector3f slapPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, magSlap).getTranslation(new Vector3f());
        Vector3f waitPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, seatedWait).getTranslation(new Vector3f());
        assertTrue(slapPos.y > waitPos.y + 0.02f, "Mag slap at p=0.64 must impart clear upward impulse");
    }
}
