package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.core.AirStrafePhysics;
import com.provinggrounds.item.PgMeleeItem;
import com.provinggrounds.registry.PgDataComponents;
import com.provinggrounds.ui.ClientGunAnim;
import com.provinggrounds.ui.ClientMeleeAnim;
import com.provinggrounds.ui.CrosshairConfig;
import net.minecraft.world.phys.Vec3;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.52.0「Master Weapon Template & Realistic Refactor」自動化驗證測試：
 * 1. Master Weapon Template Sockets / AnimationProfile / BallisticsHeatProfile JSON 解析與網路序列化；
 * 2. 上膛、拉栓與防快速切槍取消狀態機、槍管積熱冷卻曲線；
 * 3. 下蹲戰術側傾（Canted Stance）25% 散布縮減驗證；
 * 4. glock_17 50–65 零件＋四件組模型、全模組非方塊道具 128x128 寫實貼圖與半透明連接玻璃驗證；
 * 5. 自訂準心分享代碼編解碼還原一致性驗證。
 */
class V052MasterTemplateTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path ITEM_TEX = RES.resolve("assets/provinggrounds/textures/item");
    private static final Path ITEM_MODELS = RES.resolve("assets/provinggrounds/models/item");

    @Test
    void masterTemplateSocketsAndProfilesParseAndSerializeCleanly() throws Exception {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject();
        WeaponDefinition glock = GunDefinitionRegistry.parseWeaponJson("glock_17", obj);

        assertEquals("glock_17_mag", glock.sockets().magItemId());
        assertEquals("glock_17_mag_empty", glock.sockets().emptyMagItemId());
        assertEquals("ammo_9mm", glock.sockets().ammoItemId());
        assertEquals("shell_9mm", glock.sockets().shellItemId());
        assertEquals(28.0f, glock.sockets().cantedAngleDeg(), 0.01f);
        assertEquals(8, glock.animationProfile().drawTicks());
        assertEquals(0.75, glock.ballisticsProfile().cantedSpreadMultiplier(), 1e-4);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        glock.toBuffer(buf);
        WeaponDefinition decoded = WeaponDefinition.fromBuffer(buf);
        assertEquals(glock.sockets(), decoded.sockets());
        assertEquals(glock.animationProfile(), decoded.animationProfile());
        assertEquals(glock.ballisticsProfile(), decoded.ballisticsProfile());

        // v0.52.2 HandGripAnchor & 前握把配件動態換姿覆寫驗證
        assertEquals(WeaponDefinition.HandGripPreset.PISTOL_GRIP, glock.sockets().mainHandGrip().preset());
        assertEquals(WeaponDefinition.HandGripPreset.PISTOL_SUPPORT, glock.sockets().offHandHold().preset());

        AttachmentDefinition vert = GunDefinitionRegistry.parseAttachmentJson("vertical_grip",
            JsonParser.parseString(Files.readString(RES.resolve("data/provinggrounds/attachments/vertical_grip.json"))).getAsJsonObject());
        assertNotNull(vert.offHandOverride());
        assertEquals(WeaponDefinition.HandGripPreset.VERTICAL_GRIP, vert.offHandOverride().preset());
        FriendlyByteBuf abuf = new FriendlyByteBuf(Unpooled.buffer());
        vert.toBuffer(abuf);
        AttachmentDefinition decodedVert = AttachmentDefinition.fromBuffer(abuf);
        assertEquals(vert.offHandOverride(), decodedVert.offHandOverride());
        assertEquals(vert.offHandOverride(), glock.resolveOffHandAnchor(List.of(vert)));
        assertEquals(glock.sockets().offHandHold(), glock.resolveOffHandAnchor(List.of()));

        // v0.52.2 創造模式無限備彈驗證（背包 0 備彈仍可滿匣換彈且消耗為 0）
        var creativePlan = PgReloadManager.decideReload(4, 17, 0, true, true, 26, 38);
        assertTrue(creativePlan.allowed() && !creativePlan.emptyReload());
        var creativeFill = PgReloadManager.computeReloadFill(4, 17, 0, true);
        assertEquals(17, creativeFill.newAmmo());
        assertEquals(0, creativeFill.consumedReserve());

        // v0.52.3+ 全掛點自動幾何對齊與 Press Check 機械音效驗證
        assertEquals(-0.3247f, glock.sockets().muzzlePos().z(), 0.005f);
        assertTrue(glock.sockets().ejectionPos().x() > 0.04f, "拋殼窗應位於滑套右側");
        assertTrue(glock.sockets().ejectionVel().x() > 0.15f && glock.sockets().ejectionVel().z() < 0.0f,
            "空彈殼應向右上後方彈出");
        assertTrue(glock.sockets().mainHandGrip().pos().y() < -0.14f, "主手握把座標應位於握把中段而非滑套上方");
        assertTrue(glock.sockets().offHandHold().pos().y() < -0.13f, "支援手握持座標應對齊護弓下方");
        Path pressCheckOgg = RES.resolve("assets/provinggrounds/sounds/weapon/press_check.ogg");
        assertTrue(Files.exists(pressCheckOgg) && Files.size(pressCheckOgg) > 1000,
            "應具備 > 1KB 的 weapon/press_check.ogg 機械音效");
    }

    @Test
    void weaponTransformHelperAlignsBlockbenchCenterAndRelativeSockets() throws Exception {
        WeaponTransformHelper.FirstPersonDisplayTransform disp =
            WeaponTransformHelper.resolveDisplayTransform("glock_17");
        assertEquals(0.78f, disp.scaleX(), 1e-4f);
        assertEquals(-4.8f / 16.0f, disp.transX(), 1e-4f);
        assertEquals(3.92f / 16.0f, disp.transY(), 1e-4f);
        assertEquals(-3.8f / 16.0f, disp.transZ(), 1e-4f);

        Vector3f center = WeaponTransformHelper.blockbenchToGunSpace(8.0f, 8.0f, 8.0f, disp);
        assertEquals(0.0f, center.x, 1e-5f);
        assertEquals(0.0f, center.y, 1e-5f);
        assertEquals(0.0f, center.z, 1e-5f);

        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject();
        WeaponDefinition glock = GunDefinitionRegistry.parseWeaponJson("glock_17", obj);
        Vector3f boreFromBb = WeaponTransformHelper.blockbenchToGunSpace(8.0f, 9.31f, 1.34f, disp);
        assertEquals(glock.sockets().muzzlePos().x(), boreFromBb.x, 0.002f);
        assertEquals(glock.sockets().muzzlePos().y(), boreFromBb.y, 0.002f);
        assertEquals(glock.sockets().muzzlePos().z(), boreFromBb.z, 0.002f);

        // 驗證局部座標相對方向向量：槍口相對於握把必須朝前 (-Z) 與偏上 (+Y)，拋殼窗在右側 (+X)
        Vector3f gripPos = new Vector3f(
            glock.sockets().mainHandGrip().pos().x(),
            glock.sockets().mainHandGrip().pos().y(),
            glock.sockets().mainHandGrip().pos().z()
        );
        Vector3f gripToMuzzle = new Vector3f(boreFromBb).sub(gripPos);
        assertTrue(gripToMuzzle.z < -0.45f && gripToMuzzle.y > 0.18f,
            "槍口相對於握把應朝前 (-Z) 且偏上 (+Y)，實際: " + gripToMuzzle);

        // 驗證經 WeaponTransformHelper 統一矩陣變換鏈（含 28° 側傾／ADS）轉換後，剛體距離與相對向量完全不變
        WeaponTransformHelper.FirstPersonMotionState hipCant = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 1.0f, 28.0f,
            0.0f, glock.sockets().adsEyeOffset(),
            1.0f, 19.0f, 0.14f
        );
        Matrix4f matCant = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hipCant);
        Vector3f camMuzzleCant = WeaponTransformHelper.transformSocketToHudCamera(matCant, glock.sockets().muzzlePos(), 1.0f);
        Vector3f camGripCant = WeaponTransformHelper.transformSocketToHudCamera(matCant, glock.sockets().mainHandGrip().pos(), 1.0f);
        Vector3f camEjectCant = WeaponTransformHelper.transformSocketToHudCamera(matCant, glock.sockets().ejectionPos(), 1.0f);
        assertEquals(gripToMuzzle.length(), camMuzzleCant.distance(camGripCant), 1e-3f,
            "經統一變換鏈旋轉平移後，槍口與握把之間距應嚴格等長");
        assertTrue(camEjectCant.x > camMuzzleCant.x && camEjectCant.z > camMuzzleCant.z,
            "拋殼窗轉換後應維持於槍口右後方 (+X, +Z)");

        // 驗證 ADS 開鏡下中心準線回歸至相機視野中央 (x≈0)
        WeaponTransformHelper.FirstPersonMotionState adsState = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0.0f, 28.0f,
            1.0f, glock.sockets().adsEyeOffset(),
            1.0f, 19.0f, 0.14f
        );
        Matrix4f matAds = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, adsState);
        Vector3f camMuzzleAds = WeaponTransformHelper.transformSocketToHudCamera(matAds, glock.sockets().muzzlePos(), 1.0f);
        assertEquals(0.0f, camMuzzleAds.x, 1e-3f, "ADS 開鏡時槍口 X 軸應精準對準準心中央");
        assertTrue(WeaponTransformHelper.hudToWorldProjectionScale(70.0f, 100.0f) > 1.6f,
            "World FOV > HUD FOV 時應正確產生透視比例放大倍率");
    }

    @Test
    void chamberAndAntiQuickSwitchStateMachineEnforcesCompletion() {
        PgDataComponents.GunState freshEmpty = new PgDataComponents.GunState(
            "glock_17", 0, "SEMI", 0, 0, false, Map.of(), true);
        assertFalse(freshEmpty.chambered());
        assertFalse(freshEmpty.isReadyToFire());

        // 空倉換彈尚未 100% 完成前：彈匣雖已補入（ammo=17），chambered 仍應保持 false 且不可開火
        PgDataComponents.GunState midReloadMagInserted = freshEmpty
            .withReload(10, 38, true)
            .withAmmoPreserveChamber(17);
        assertEquals(17, midReloadMagInserted.ammo());
        assertFalse(midReloadMagInserted.chambered());
        assertFalse(midReloadMagInserted.isReadyToFire());

        // 玩家切槍中斷換彈後：殘留 reload 讀條清除，但 !chambered 必須持久化留在 GunState 中禁止直接開火
        PgDataComponents.GunState quickSwitchedOut = midReloadMagInserted.withoutReload();
        assertEquals(17, quickSwitchedOut.ammo());
        assertFalse(quickSwitchedOut.chambered());
        assertFalse(quickSwitchedOut.isReadyToFire());

        // 切回強制補拉滑套並達 100% 完成後，才可設為 chambered=true 解鎖開火
        PgDataComponents.GunState cycling = quickSwitchedOut.withCycle(12, 12);
        assertFalse(cycling.isReadyToFire());
        PgDataComponents.GunState ready = cycling.withoutCycle().withChambered(true);
        assertTrue(ready.chambered());
        assertTrue(ready.isReadyToFire());

        // 戰術換彈判定 vs 未上膛強迫空倉換彈判定
        var tac = PgReloadManager.decideReload(10, 17, 64, true, 26, 38);
        assertTrue(tac.allowed() && !tac.emptyReload());
        assertEquals(26, tac.totalTicks());

        var unchambered = PgReloadManager.decideReload(10, 17, 64, false, 26, 38);
        assertTrue(unchambered.allowed() && unchambered.emptyReload());
        assertEquals(38, unchambered.totalTicks());
    }

    @Test
    void barrelHeatDecaysSmoothlyAndCantedStanceReducesHipSpread() throws Exception {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))).getAsJsonObject();
        WeaponDefinition def = GunDefinitionRegistry.parseWeaponJson("glock_17", obj);
        WeaponDefinition.EffectiveStats stats = def.computeEffectiveStats(List.of());

        double standHip = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false, false);
        double cantedHip = PgBulletBallistics.computeSpreadDeg(def, stats, false, true, false, false, false, false, false);
        assertEquals(standHip * 0.75, cantedHip, 1e-4, "下蹲非開鏡側傾應精確降低 25% 腰射散布");

        float h0 = 0.80f;
        float h1 = GunDataHelper.computeCooledHeat(h0, 1000L, def.ballisticsProfile());
        float h2 = GunDataHelper.computeCooledHeat(h0, 5000L, def.ballisticsProfile());
        assertTrue(h1 < h0 && h1 > 0.0f);
        assertTrue(h2 < h1);
    }

    @Test
    void fourPieceGlockKitAndUpgraded512x512TexturesAndSpecial3dModelsAreValid() throws Exception {
        JsonObject glockModel = JsonParser.parseString(
            Files.readString(ITEM_MODELS.resolve("glock_17.json"))).getAsJsonObject();
        JsonArray els = glockModel.getAsJsonArray("elements");
        assertTrue(els.size() >= 50 && els.size() <= 65, "glock_17 幾何零件數應介於 50..65，實際=" + els.size());

        for (String kit : List.of("glock_17", "glock_17_slide_back", "glock_17_mag", "glock_17_mag_empty", "ammo_9mm", "shell_9mm")) {
            assertTrue(Files.isRegularFile(ITEM_MODELS.resolve(kit + ".json")), "缺少四件組模型: " + kit);
        }

        // 所有高精細改版武器／近戰／投擲／醫療／拋繩梯／全部 SpecialType 必須具備 512x512 貼圖＋專屬 3D 模型＋統一右前方 GUI 視角 [26,225,0]
        List<String> must512And3D = new java.util.ArrayList<>(List.of(
            "glock_17", "m67", "rgn", "molotov", "flash_grenade", "smoke_grenade", "rope_ladder",
            "ai2", "carfak", "surv12", "tactical_dagger", "karambit", "baseball_bat",
            "armor_battery", "armor_battery_high", "armor_battery_mid", "armor_battery_low",
            "light_ammo", "heavy_ammo", "sniper_ammo", "shotgun_ammo"
        ));
        for (com.provinggrounds.special.SpecialType st : com.provinggrounds.special.SpecialType.values()) {
            must512And3D.add(st.id);
        }
        for (String id : must512And3D) {
            Path tex = ITEM_TEX.resolve(id + ".png");
            assertTrue(Files.isRegularFile(tex), "缺少 512x512 貼圖: " + id);
            BufferedImage img = ImageIO.read(tex.toFile());
            assertEquals(512, img.getWidth(), "貼圖必須升級為 512px: " + id);
            assertEquals(512, img.getHeight(), "貼圖高度必須升級為 512px: " + id);

            Path mp = ITEM_MODELS.resolve(id + ".json");
            assertTrue(Files.isRegularFile(mp), "缺少 3D 模型 JSON: " + id);
            JsonObject mObj = JsonParser.parseString(Files.readString(mp)).getAsJsonObject();
            assertFalse("minecraft:item/generated".equals(mObj.has("parent") ? mObj.get("parent").getAsString() : ""),
                "禁止使用平面 item/generated 佔位模型: " + id);
            assertTrue(mObj.has("elements") && mObj.getAsJsonArray("elements").size() >= 4,
                "應具備多元件真 3D 幾何模型: " + id);
            JsonArray guiRot = mObj.getAsJsonObject("display").getAsJsonObject("gui").getAsJsonArray("rotation");
            assertEquals(26.0, guiRot.get(0).getAsDouble(), 0.5, id + " gui_rot[0]");
            assertEquals(225.0, guiRot.get(1).getAsDouble(), 0.5, id + " gui_rot[1]");
            assertEquals(0.0, guiRot.get(2).getAsDouble(), 0.5, id + " gui_rot[2]");
        }

        try (var stream = Files.list(ITEM_TEX)) {
            List<Path> pngs = stream.filter(p -> p.toString().endsWith(".png")).toList();
            assertTrue(pngs.size() >= 150, "物品貼圖數量不應低於預期: " + pngs.size());
            for (Path p : pngs) {
                BufferedImage img = ImageIO.read(p.toFile());
                assertNotNull(img, "無法讀取 PNG: " + p);
                int w = img.getWidth(), h = img.getHeight();
                assertTrue((w == 128 || w == 512) && w == h, "貼圖尺寸必須為 128x128 或 512x512: " + p.getFileName() + " (" + w + "x" + h + ")");
                int maxAlpha = 0;
                int solidPixels = 0;
                int step = w >= 512 ? 4 : 1;
                for (int y = 0; y < h; y += step) {
                    for (int x = 0; x < w; x += step) {
                        int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                        if (a > maxAlpha) maxAlpha = a;
                        if (a >= 200) solidPixels++;
                    }
                }
                assertTrue(maxAlpha >= 200 && solidPixels >= 400,
                    "物品貼圖不應為透明空格: " + p.getFileName() + " (maxA=" + maxAlpha + ", solid=" + solidPixels + ")");
            }
        }

        // 自繪棉花團狀體積煙霧貼圖必須存在且邊緣柔化（無黑框）
        BufferedImage smokeSprite = ImageIO.read(RES.resolve("assets/provinggrounds/textures/particle/tactical_smoke.png").toFile());
        assertNotNull(smokeSprite);
        assertEquals(128, smokeSprite.getWidth());
        assertEquals(0, (smokeSprite.getRGB(0, 0) >>> 24) & 0xFF, "煙霧貼圖四角須完全透明漸變");
        assertTrue(((smokeSprite.getRGB(64, 64) >>> 24) & 0xFF) >= 210, "煙霧貼圖中心須具高飽和遮蔽濃度");

        // 語系檔名稱鎖定「格洛克17」／「Glock 17」與戰術拋繩梯
        JsonObject zh = JsonParser.parseString(Files.readString(RES.resolve("assets/provinggrounds/lang/zh_tw.json"))).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(RES.resolve("assets/provinggrounds/lang/en_us.json"))).getAsJsonObject();
        assertEquals("格洛克17", zh.get("item.provinggrounds.glock_17").getAsString());
        assertEquals("Glock 17", en.get("item.provinggrounds.glock_17").getAsString());
        assertTrue(zh.has("item.provinggrounds.rope_ladder") && en.has("item.provinggrounds.rope_ladder"));
    }

    @Test
    void allGlassTexturesAreUniformTranslucentAndCrosshairShareCodesRoundTrip() throws Exception {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            BufferedImage img = ImageIO.read(
                RES.resolve("assets/provinggrounds/textures/block/" + v.id + ".png").toFile());
            int centerA = (img.getRGB(8, 8) >>> 24) & 0xFF;
            assertTrue(centerA >= 75 && centerA <= 95, v.id + " alpha=" + centerA);
        }

        CrosshairConfig orig = new CrosshairConfig(true, 3, true, 7, 2, 5, false, true, 0xCC22FF88);
        String code = orig.encodeShareCode();
        assertTrue(code.startsWith("PGXH:v1:"));
        CrosshairConfig parsed = CrosshairConfig.decodeShareCode(code);
        assertNotNull(parsed);
        assertEquals(orig.showDot, parsed.showDot);
        assertEquals(orig.dotSize, parsed.dotSize);
        assertEquals(orig.armLength, parsed.armLength);
        assertEquals(orig.armThickness, parsed.armThickness);
        assertEquals(orig.innerGap, parsed.innerGap);
        assertEquals(orig.outline, parsed.outline);
        assertEquals(orig.dynamicSpread, parsed.dynamicSpread);
        assertEquals(orig.colorArgb, parsed.colorArgb);
    }

    @Test
    void v0527VanillaArmScaleLockedMeleeHandleAnchorsAndCounterStrafeUncapped() throws Exception {
        // 1. 方案 A（0.72x 修長手臂截面縮放 0.18m / 半徑 0.090m，長度維持 1.0x 保留原版 Skin 與袖口細節）
        assertEquals(0.72f, ClientGunAnim.ARM_CROSS_SECTION_SCALE, 1e-6f);
        assertEquals(0.18f, ClientGunAnim.SLIM_ARM_WIDTH_M, 1e-5f);
        assertEquals(0.09f, ClientGunAnim.SLIM_ARM_HALF_THICKNESS_M, 1e-5f);
        String gunAnimSrc = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        int drawArmIdx = gunAnimSrc.indexOf("private static void drawGunSpaceArm");
        assertTrue(drawArmIdx >= 0);
        String drawArmBody = gunAnimSrc.substring(drawArmIdx, gunAnimSrc.indexOf("static void renderMeleeGripArm", drawArmIdx));
        assertTrue(drawArmBody.contains("ps.scale(ARM_CROSS_SECTION_SCALE, 1.0f, ARM_CROSS_SECTION_SCALE)"),
            "drawGunSpaceArm must scale cross-section to 0.72x while preserving 1.0f length");

        // 2. 近戰武器握持點皆位於刀柄中段區間（遠離刀刃與護手）
        for (PgMeleeItem.Style style : PgMeleeItem.Style.values()) {
            Vector3f rightGrip = ClientMeleeAnim.mainHandGripFor(style, 1.0f);
            Vector3f leftGrip = ClientMeleeAnim.mainHandGripFor(style, -1.0f);
            assertEquals(-rightGrip.x, leftGrip.x, 1e-5f, style + " grip X must mirror symmetrically");
            assertTrue(rightGrip.y >= -0.10f && rightGrip.y <= 0.02f,
                style + " grip Y (with Golden Rule -0.125m*0.45 compensation) must stay on handle below crossguard/blade, actual=" + rightGrip.y);
            assertTrue(rightGrip.z >= 0.01f && rightGrip.z <= 0.09f,
                style + " grip Z must match tilted handle grip depth, actual=" + rightGrip.z);
        }

        // 3. 空中反方向變向（夾角 > 90°）與側向轉向解除基礎速度上限，落地後自然衰減回正常跑速
        Vec3 movingSouth = new Vec3(0.0, 0.15, 0.28);
        assertTrue(AirStrafePhysics.isCounterStrafeInput(movingSouth, 0.0f, -1.0f, 0.0f), "S against +Z velocity (>90 deg) must trigger counter-strafe");
        assertTrue(AirStrafePhysics.isCounterStrafeInput(movingSouth, 0.0f, -0.5f, 1.0f), "A+S (>90 deg) must trigger counter-strafe");
        assertFalse(AirStrafePhysics.isCounterStrafeInput(movingSouth, 0.0f, 1.0f, 0.0f), "W aligned with velocity (<90 deg) is not counter-strafe");

        Vec3 v = new Vec3(0.0, 0.2, 0.28);
        float yaw = 0.0f;
        for (int t = 0; t < 12; t++) {
            // 連續空中側向甩動（Air Strafe）突破起跳速度上限 0.28 * 1.05 = 0.294
            v = AirStrafePhysics.stepCounterStrafeAir(v, yaw, 0.0f, 1.0f, 0.28, true);
            yaw -= 12.0f;
        }
        double airPeak = Math.hypot(v.x, v.z);
        assertTrue(airPeak > 0.28 * AirStrafePhysics.STRAFE_CAP_MULT + 0.05,
            "Air strafe overdrive must break base 1.05x takeoff cap, actual=" + airPeak);
        assertTrue(airPeak <= AirStrafePhysics.MAX_OVERDRIVE_AIR_SPEED + 1e-6);

        // 落地後摩擦力平滑衰減回正常跑速（BASE_AIR_RUN_SPEED）
        Vec3 landed = new Vec3(v.x, 0.0, v.z);
        for (int t = 0; t < 20; t++) {
            landed = AirStrafePhysics.applyLandingFriction(landed, AirStrafePhysics.BASE_AIR_RUN_SPEED);
        }
        assertEquals(AirStrafePhysics.BASE_AIR_RUN_SPEED, Math.hypot(landed.x, landed.z), 0.01);
    }

    @Test
    void v0528TaczReloadCantIdleBreathingAndShotRollWorkCleanly() {
        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        WeaponDefinition.Vec3f eye = new WeaponDefinition.Vec3f(0.0f, 0.092f, 0.0f);

        // 1. COD/三角洲行動換彈張力：0%~30% 明顯抬高至胸前並向右側傾轉 42°
        WeaponTransformHelper.FirstPersonMotionState reloadMid = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.25f, true, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f
        );
        Matrix4f reloadMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, reloadMid);
        Vector3f localXWorld = reloadMat.transformDirection(new Vector3f(1, 0, 0), new Vector3f());
        // 向右側傾轉 42°（Roll -42° -> +X 右側朝 -Y 下傾 sin(-42°) ≈ -0.669），且明顯抬高至胸前視野
        assertTrue(localXWorld.y < -0.50f, "COD reload must roll gun right (~42 deg), y=" + localXWorld.y);
        assertTrue(reloadMat.getTranslation(new Vector3f()).y > -0.22f,
            "COD reload must lift gun cleanly into chest view, y=" + reloadMat.getTranslation(new Vector3f()).y);

        // 2. 腰射靜止呼吸微動存在，且 ADS 開鏡維持完全零晃動鎖定
        WeaponTransformHelper.FirstPersonMotionState hipBreathA = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f, (float) (-Math.PI / 0.88), 0.0f, 0.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState hipBreathB = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f, (float) (Math.PI / 0.88), 0.0f, 0.0f, 0.0f
        );
        float yA = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hipBreathA).getTranslation(new Vector3f()).y;
        float yB = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hipBreathB).getTranslation(new Vector3f()).y;
        assertTrue(Math.abs(yB - yA) > 0.004f, "Hip idle breathing must animate subtly over time, diff=" + Math.abs(yB - yA));

        WeaponTransformHelper.FirstPersonMotionState adsA = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f, 0.0f, 0.0f, 0.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState adsB = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f, 3.5f, 0.0f, 0.0f, 0.0f
        );
        assertEquals(
            WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, adsA).getTranslation(new Vector3f()).y,
            WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, adsB).getTranslation(new Vector3f()).y,
            1e-5f,
            "ADS must completely freeze breathing motion"
        );

        // 3. 連射 ±1.2° 隨機滾轉確實在開火後座矩陣產生差異
        WeaponTransformHelper.FirstPersonMotionState rollPos = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 0.018f, 18f, 0.06f, 0f, 0f, 0f, 1.2f
        );
        WeaponTransformHelper.FirstPersonMotionState rollNeg = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 0.018f, 18f, 0.06f, 0f, 0f, 0f, -1.2f
        );
        Vector3f dirPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, rollPos).transformDirection(new Vector3f(1, 0, 0), new Vector3f());
        Vector3f dirNeg = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, rollNeg).transformDirection(new Vector3f(1, 0, 0), new Vector3f());
        assertTrue(Math.abs(dirPos.y - dirNeg.y) > 0.03f, "Per-shot random roll must visibly tilt recoil roll");
    }

    @Test
    void v05212AsymmetricHandsCenteredFramingEaseOutAdsAndWallSlideGuards() throws Exception {
        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        JsonObject glockJson = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))
        ).getAsJsonObject();
        WeaponDefinition glock = GunDefinitionRegistry.parseWeaponJson("glock_17", glockJson);
        WeaponDefinition.Vec3f eye = glock.sockets().adsEyeOffset();

        WeaponTransformHelper.FirstPersonMotionState hip = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0.0f, eye, 1.0f, 18f, 0.06f
        );
        WeaponTransformHelper.FirstPersonMotionState ads = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f
        );
        Matrix4f hipMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hip);
        Matrix4f adsMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, ads);
        Vector3f hipPos = hipMat.getTranslation(new Vector3f());
        Vector3f adsPos = adsMat.getTranslation(new Vector3f());

        // 1. TACZ 級拉近抬高構圖（Z +0.20m -> -0.9575m、Y +0.07m -> -0.275m、X 落於 58~64% 黃金視窗區）與三分之二立體視角
        double tanHalfHoriz = Math.tan(Math.toRadians(35.0)) * (16.0 / 9.0);
        double hipScreenXPct = 50.0 + 50.0 * (hipPos.x / (tanHalfHoriz * (-hipPos.z)));
        assertTrue(hipScreenXPct >= 58.0 && hipScreenXPct <= 64.5,
            "Hipfire gun must sit in centered TACZ golden window (58~64%), actual=" + hipScreenXPct);
        assertTrue(hipPos.z >= -1.00f && hipPos.z <= -0.92f, "Hipfire must sit +0.20m closer at ~-0.9575m, actual z=" + hipPos.z);
        assertTrue(hipPos.y >= -0.29f && hipPos.y <= -0.25f, "Hipfire must sit +0.07m higher at ~-0.275m, actual y=" + hipPos.y);
        Vector3f hipDir = WeaponTransformHelper.transformDirectionToHudCamera(hipMat);
        Vector3f hipUp = hipMat.transformDirection(new Vector3f(0, 1, 0), new Vector3f()).normalize();
        assertTrue(hipDir.x < -0.20f && hipUp.x < -0.10f,
            "Hipfire 3/4 view must turn Yaw +15 deg inward and Roll +8 deg, dir=" + hipDir + " up=" + hipUp);

        // 2. 開鏡 ADS 抬升對齊視線（-0.130m）並恢復 0° Yaw / 0° Roll 精準對準螢幕中心
        float dy = adsPos.y - hipPos.y;
        float dz = adsPos.z - hipPos.z;
        assertEquals(0.145f, dy, 1e-3f, "ADS must align sights to horizon (-0.275 + 0.145 = -0.130m), actual dy=" + dy);
        assertTrue(dz <= -0.18f && dz >= -0.24f, "ADS must push gun FORWARD (-Z), actual dz=" + dz);
        assertEquals(0.0f, adsPos.x, 0.01f, "ADS must center gun horizontally on crosshair");

        // 3. Ease-Out Cubic 遞減曲線與 0.88f 手槍 FOV 縮放
        assertTrue(WeaponTransformHelper.easeOutCubic(0.25f) > 0.55f, "Ease-Out must accelerate quickly at start");
        assertTrue(WeaponTransformHelper.easeOutCubic(0.50f) > 0.85f, "Ease-Out at 50% must exceed 0.85");
        assertEquals(1.0f, WeaponTransformHelper.easeOutCubic(1.0f), 1e-5f);

        assertEquals(0.88, glock.computeEffectiveStats(List.of()).adsFovMultiplier(), 1e-4,
            "Pistol iron-sight ADS FOV multiplier must equal 0.88");

        // 4. 方案 A（0.72x / 半徑 0.090m）：單一座標真相讀取 ＋ 整條手臂 HUD 70° 視錐空間與滑套／護弓防遮擋檢查
        Vector3f hipMainLocal = ClientGunAnim.computeMainGripPalmTarget(glock.sockets().mainHandGrip(), 1.0f, 0.0f);
        Vector3f hipOffLocal = ClientGunAnim.computeSupportTargetWithGoldenRule(
            glock.sockets().mainHandGrip(), glock.sockets().offHandHold(), 0.0f, 1.0f);
        Vector3f adsMainLocal = ClientGunAnim.computeMainGripPalmTarget(glock.sockets().mainHandGrip(), 1.0f, 1.0f);
        Vector3f adsOffLocal = ClientGunAnim.computeSupportTargetWithGoldenRule(
            glock.sockets().mainHandGrip(), glock.sockets().offHandHold(), 1.0f, 1.0f);

        float armHalf = ClientGunAnim.SLIM_ARM_HALF_THICKNESS_M; // 0.090f
        float hipMainTopY = hipMainLocal.y + armHalf;
        float adsMainTopY = adsMainLocal.y + armHalf;
        assertEquals(0.0f, hipMainLocal.x, 1e-4f, "Right hand X must align dead-center on grip_core");
        assertEquals(0.1866f, hipMainLocal.z, 1e-4f, "Right hand Z must align dead-center on grip_core");
        assertTrue(hipMainLocal.y >= -0.160f && hipMainLocal.y <= -0.145f,
            "High Tang Grip palm must hug beneath trigger guard & beavertail, actual=" + hipMainLocal.y);
        assertTrue(0.0317f - hipMainTopY >= 0.085f && 0.0317f - adsMainTopY >= 0.085f,
            "Right fist top must stay well below slide bottom (+0.0317m), gap=" + (0.0317f - hipMainTopY));

        float lateralCenterGap = Math.abs(adsMainLocal.x - adsOffLocal.x);
        assertTrue(lateralCenterGap >= 0.075f && lateralCenterGap <= 0.090f,
            "Thumbs-Forward lateral center distance must be 0.075~0.090m, actual=" + lateralCenterGap);
        assertEquals(-0.020f, adsOffLocal.y - adsMainLocal.y, 1e-4f, "Left hand Y must sit 0.020m lower than right hand");
        assertEquals(-0.025f, adsOffLocal.z - adsMainLocal.z, 1e-4f, "Left hand Z must sit 0.025m forward of right hand");

        // 相機空間整條手臂 3D 線段包圍盒驗證（HUD 70° FOV：開鏡與腰射整條手臂上緣嚴格低於黑鋼滑套底緣與準星水平線）
        Vector3f adsMainPalmCam = WeaponTransformHelper.transformSocketToHudCamera(adsMat, glock.sockets().mainHandGrip().pos(), 1.0f);
        Vector3f adsOffPalmCam = WeaponTransformHelper.transformSocketToHudCamera(adsMat, glock.sockets().offHandHold().pos(), 1.0f);
        Vector3f adsMainShCam = ClientGunAnim.computeCameraSpaceShoulder(1.0f, 1.0f, true);
        Vector3f adsOffShCam = ClientGunAnim.computeCameraSpaceShoulder(1.0f, 1.0f, false);
        float adsSlideBottomCamY = WeaponTransformHelper.transformSocketToHudCamera(adsMat, new WeaponDefinition.Vec3f(0.0f, 0.0317f, 0.0f), 1.0f).y;

        assertTrue(ClientGunAnim.isArmSegmentClearOfSlideAndSights(adsMainShCam, adsMainPalmCam, armHalf, adsSlideBottomCamY, 0.0f),
            "Full ADS right-arm 3D capsule must stay strictly below slide bottom and eye sight line");
        assertTrue(ClientGunAnim.isArmSegmentClearOfSlideAndSights(adsOffShCam, adsOffPalmCam, armHalf, adsSlideBottomCamY, 0.0f),
            "Full ADS left-arm 3D capsule must stay strictly below slide bottom and eye sight line");
        assertTrue(Math.abs(adsMainPalmCam.x) <= 0.01f, "ADS right hand X must stay centered beneath grip, actual=" + adsMainPalmCam.x);
        assertTrue(adsOffPalmCam.y < adsMainPalmCam.y, "ADS support hand must sit lower than right hand");

        Vector3f adsMainAxis = new Vector3f(adsMainPalmCam).sub(adsMainShCam).normalize();
        assertTrue(adsMainAxis.z < -0.75f && adsMainAxis.y > 0.10f,
            "Arm bone must reach forward-up from lower chest (-Z, +Y), actual=" + adsMainAxis);

        // 5. 貼牆滑行：第一下地面起跳 (jumpHeldFromGroundTakeoff=true) 嚴禁觸發，必須於滯空重新按住／按下才觸發
        assertFalse(com.provinggrounds.ui.ClientWallClimb.shouldTriggerWallSlide(true, true, false));
        assertFalse(com.provinggrounds.ui.ClientWallClimb.shouldTriggerWallSlide(false, false, false));
        assertFalse(com.provinggrounds.ui.ClientWallClimb.shouldTriggerWallSlide(false, true, true));
        assertTrue(com.provinggrounds.ui.ClientWallClimb.shouldTriggerWallSlide(false, true, false));

        // 6. v0.52.14 黃金握持法則（0.125m 半徑補償）、投擲物可掐／不可掐雙色條、超時 0.5m 零水平速與大逃殺投擲物權重／拋繩梯
        assertEquals(0.25f, com.provinggrounds.ui.ClientGunAnim.VANILLA_ARM_WIDTH_M, 1e-6f);
        assertEquals(0.125f, com.provinggrounds.ui.ClientGunAnim.VANILLA_ARM_HALF_THICKNESS_M, 1e-6f);
        assertTrue(com.provinggrounds.item.PgThrowableItem.Kind.FLASH_GRENADE.cookable);
        assertTrue(com.provinggrounds.item.PgThrowableItem.Kind.SMOKE_GRENADE.cookable);
        assertFalse(com.provinggrounds.item.PgThrowableItem.Kind.MOLOTOV.cookable);
        assertFalse(com.provinggrounds.item.PgThrowableItem.Kind.RGN.cookable);
        assertFalse(com.provinggrounds.item.PgThrowableItem.Kind.ROPE_LADDER.cookable);

        var cookTimeout = com.provinggrounds.item.PgThrowableEntity.computeCookTimeoutPos(
            new net.minecraft.world.phys.Vec3(0.0, 64.0, 0.0), new net.minecraft.world.phys.Vec3(0.0, 0.0, -1.0), null);
        assertEquals(0.0, cookTimeout.x, 1e-4);
        assertEquals(63.85, cookTimeout.y, 1e-4);
        assertEquals(-0.50, cookTimeout.z, 1e-4);

        String lowLoot = Files.readString(RES.resolve("data/br/loot_tables/crates/low.json"));
        String midLoot = Files.readString(RES.resolve("data/br/loot_tables/crates/mid.json"));
        String genPool = Files.readString(RES.resolve("data/br/loot_tables/pools/general.json"));
        String throwTag = Files.readString(RES.resolve("data/provinggrounds/tags/item/throwable.json"));
        assertTrue(lowLoot.contains("37") && midLoot.contains("49"), "BR 補給箱投擲池權重須提升 +20%~+25%");
        assertTrue(genPool.contains("provinggrounds:rope_ladder") && throwTag.contains("provinggrounds:rope_ladder"),
            "戰術拋繩梯須列入投擲物標籤與 BR 戰利品池");

        int floored = com.provinggrounds.ui.ClientGunAnim.applyAmbientLightFloor(0, 5, 6);
        assertTrue(net.minecraft.util.LightCoordsUtil.block(floored) >= 5);
        assertTrue(net.minecraft.util.LightCoordsUtil.sky(floored) >= 6);

        // 6. 開槍者本人第一人稱專屬音效必須採用 Attenuation.NONE ＋ 頭部中心 relative=true，且伺服器排除開槍者雙重播放
        var fireSndId = net.minecraft.resources.Identifier.fromNamespaceAndPath("provinggrounds", "weapon.glock19_fire");
        var localInst = com.provinggrounds.client.ClientSpatialAudio.createLocalShooterFireSound(fireSndId, 1.0f, 1.02f);
        assertEquals(net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE, localInst.getAttenuation());
        assertTrue(localInst.isRelative(), "Local shooter fire audio must be head-relative (no movement stereo drift)");
        assertEquals(0.0, localInst.getX(), 1e-6);
        assertEquals(0.0, localInst.getY(), 1e-6);
        assertEquals(0.0, localInst.getZ(), 1e-6);
        assertEquals(net.minecraft.sounds.SoundSource.PLAYERS, localInst.getSource());

        String fireServiceSrc = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/PgWeaponFireService.java"));
        assertTrue(fireServiceSrc.contains("S2CLocalGunshotAudioPacket") && fireServiceSrc.contains("level.playSound(sp,"),
            "Server must split local shooter gunshot audio packet and exclude shooter sp from 3D world broadcast");
    }

    @Test
    void v05215CrosshairSwitchesShellVolumeLaser32mBr85SpeedAnd3pPoseSync() throws Exception {
        // (a) 預設隱藏準心 ＋ 紅外線開啟時準心顯示控制開關
        assertFalse(com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshair.getDefault(),
            "showCrosshair must default to false");
        assertFalse(com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshairWithLaser.getDefault(),
            "showCrosshairWithLaser must default to false");
        assertFalse(com.provinggrounds.ui.ClientGunHudAndAds.shouldShowCrosshair(false, false, false, false));
        assertFalse(com.provinggrounds.ui.ClientGunHudAndAds.shouldShowCrosshair(false, true, true, true));
        assertTrue(com.provinggrounds.ui.ClientGunHudAndAds.shouldShowCrosshair(true, false, false, false));
        assertFalse(com.provinggrounds.ui.ClientGunHudAndAds.shouldShowCrosshair(true, false, true, true));
        assertTrue(com.provinggrounds.ui.ClientGunHudAndAds.shouldShowCrosshair(true, true, true, true));

        // (b) 彈殼掉落極微音量 (0.06f..0.10f) 與 3.5 格極短距離衰減
        assertTrue(com.provinggrounds.client.ClientGunEffectsRenderer.SHELL_DROP_VOLUME >= 0.06f
                && com.provinggrounds.client.ClientGunEffectsRenderer.SHELL_DROP_VOLUME <= 0.10f,
            "Shell drop volume must stay in ambient 0.06f..0.10f range");
        assertEquals(3.5, com.provinggrounds.client.ClientGunEffectsRenderer.SHELL_DROP_MAX_RANGE, 1e-6);
        assertEquals(com.provinggrounds.client.ClientGunEffectsRenderer.SHELL_DROP_VOLUME,
            com.provinggrounds.client.ClientGunEffectsRenderer.computeShellDropVolume(0.0), 1e-4f);
        assertEquals(0.0f, com.provinggrounds.client.ClientGunEffectsRenderer.computeShellDropVolume(3.5), 1e-4f);
        assertEquals(0.0f, com.provinggrounds.client.ClientGunEffectsRenderer.computeShellDropVolume(4.5), 1e-4f);

        // (c) 真實槍口方向紅外線 (32 格射程 ＋ 距離漸層透明度衰減)
        assertEquals(32.0, com.provinggrounds.client.ClientLaserRenderer.MAX_LASER_RANGE, 1e-6);
        assertEquals(0.75f, com.provinggrounds.client.ClientLaserRenderer.computeBeamAlphaAtDistance(0.0), 1e-4f);
        assertEquals(0.375f, com.provinggrounds.client.ClientLaserRenderer.computeBeamAlphaAtDistance(16.0), 1e-4f);
        assertEquals(0.0f, com.provinggrounds.client.ClientLaserRenderer.computeBeamAlphaAtDistance(32.0), 1e-4f);

        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        WeaponTransformHelper.FirstPersonMotionState sprintState = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0.0f, false, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f,
            0.0f, new WeaponDefinition.Vec3f(0.0f, 0.092f, 0.0f),
            1.0f, 18.0f, 0.0f,
            0.0f, 1.0f, 1.0f, 0.0f
        );
        Matrix4f sprintMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, sprintState);
        Vector3f sprintDir = WeaponTransformHelper.transformDirectionToHudCamera(sprintMat);
        assertTrue(sprintDir.x < -0.20f, "Sprint left-cant barrel dir must point sharply toward left (-X), actual=" + sprintDir);

        // (d)(e) 大逃殺 85% 基準移速、跳距 +1 格、貼牆／窺探 5.0 秒 (100 ticks)
        assertEquals(0.85, com.provinggrounds.config.PGConfig.SERVER.brSpeedMultiplier.getDefault(), 1e-6);
        assertEquals(0.10000000149011612, com.provinggrounds.modes.br.BRMovement.VANILLA_BASE_SPEED, 1e-12);
        assertEquals(0.10000000149011612 * 0.85, com.provinggrounds.modes.br.BRMovement.computeBrEffectiveSpeed(com.provinggrounds.modes.br.BRMovement.VANILLA_BASE_SPEED), 1e-9);
        assertEquals(-0.15, com.provinggrounds.modes.br.BRMovement.computeBrMultiplyBaseAmount(0.85), 1e-9);
        assertEquals(3.5, com.provinggrounds.core.WallMovementMath.WALL_JUMP_TARGET_DISTANCE, 1e-6);
        assertEquals(4.5, com.provinggrounds.core.WallMovementMath.DIVE_TARGET_DISTANCE, 1e-6);
        assertEquals(100, com.provinggrounds.core.WallMovementMath.PEEK_MAX_TICKS);
        assertEquals(100, com.provinggrounds.core.WallMovementMath.WALL_SLIDE_MAX_TICKS);
        assertEquals(5.0, com.provinggrounds.core.WallMovementMath.PEEK_MAX_SECONDS, 1e-6);
        assertEquals(5.0, com.provinggrounds.core.WallMovementMath.WALL_SLIDE_MAX_SECONDS, 1e-6);

        // (f) 第三人稱動作姿勢分類與角度特徵驗證
        var sprintPose = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.SPRINT, true, 0f, 0f, 2.0f, 1.0f, 0f, 0f, 10f);
        assertTrue(sprintPose.mainArmXRot() < -1.70f && sprintPose.mainArmYRot() < -0.60f,
            "Sprint 3P pose must raise gun across chest upper-left");

        var adsFlat = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.ADS, true, 0f, 0f, 0f, 0f, 1.0f, 0f, 0f);
        var adsLookUp = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.ADS, true, -0.45f, 0f, 0f, 0f, 1.0f, 0f, 0f);
        assertTrue(adsLookUp.mainArmXRot() < adsFlat.mainArmXRot() - 0.35f && Math.abs(adsFlat.headZRot()) > 0.10f,
            "ADS 3P pose must track pitch and apply cheek-weld head tilt");

        var throwHold = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.THROW_HOLD, true, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        assertTrue(throwHold.mainArmYRot() < -0.40f && throwHold.offArmYRot() > 0.40f,
            "Throw idle must cradle throwable inward in front of chest");

        var throwCocked = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.THROW_READY, true, 0f, 0f, 0f, 0f, 0f, 0.0f, 0f);
        var throwWhip = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.THROW_READY, true, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f);
        assertTrue(throwCocked.mainArmXRot() < -2.3f && throwCocked.offArmXRot() < -1.2f,
            "Throw ready must raise right arm overhead and extend left arm forward");
        assertTrue(throwWhip.mainArmXRot() > throwCocked.mainArmXRot() + 1.2f,
            "Throw release must whip right arm forward");

        var medHold = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.MEDICAL_HOLD, true, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        var medUse = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.USE_MEDICAL, true, 0f, 0f, 0f, 0f, 0f, 0f, 8f);
        assertTrue(medHold.mainArmYRot() < -0.45f && medHold.offArmYRot() > 0.45f);
        assertTrue(medUse.headXRot() >= Math.toRadians(15.0) && medUse.headXRot() <= Math.toRadians(22.0),
            "Using medical item must bow player head ~18 deg toward chest, actual rad=" + medUse.headXRot());

        var meleeIdle = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.MELEE, true, 0f, 0f, 0f, 0f, 0f, 0.0f, 0f);
        var meleeSlashStart = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.MELEE, true, 0f, 0f, 0f, 0f, 0f, 0.20f, 0f);
        var meleeSlashEnd = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
            com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.MELEE, true, 0f, 0f, 0f, 0f, 0f, 0.65f, 0f);
        assertTrue(Math.abs(meleeSlashEnd.mainArmXRot() - meleeSlashStart.mainArmXRot()) > 1.0f
                && meleeIdle.mainArmXRot() != meleeSlashEnd.mainArmXRot(),
            "Melee swing must produce distinct diagonal slash arc in 3P");
    }

    @Test
    void firstPersonGripCenterOverlapCenteredHipEaseOutAdsAndCentralSprintAndGuiIcon() throws Exception {
        WeaponTransformHelper.FirstPersonDisplayTransform disp = WeaponTransformHelper.resolveDisplayTransform("glock_17");
        WeaponDefinition.Vec3f eye = new WeaponDefinition.Vec3f(0.0f, 0.092f, 0.0f);

        // 1. 非線性 Ease-Out Deceleration：前段加速度大、後段速度遞減收斂，嚴格區別於線性插值
        float p25 = com.provinggrounds.ui.ClientGunHudAndAds.stepAdsEaseOut(0.25f, 0.0f, 1.0f);
        float p50 = com.provinggrounds.ui.ClientGunHudAndAds.stepAdsEaseOut(0.50f, 0.0f, 1.0f);
        float p75 = com.provinggrounds.ui.ClientGunHudAndAds.stepAdsEaseOut(0.75f, 0.0f, 1.0f);
        assertEquals(0.875f, p50, 1e-4f, "Cubic Ease-Out at t=0.50 must equal 1-(0.5)^3 = 0.875");
        assertTrue(p25 > 0.55f && (p50 - p25) > (p75 - p50) && (p75 - p50) > (1.0f - p75),
            "Ease-Out deltas must monotonically decelerate toward target");

        // 2. 腰射向畫面中心靠攏 (-4.8/16 = -0.300m -> hipPos.x = +0.260m) 且 ADS 準星對齊螢幕中心
        JsonObject glockJson = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))
        ).getAsJsonObject();
        WeaponDefinition.Vec3f ssotEye = GunDefinitionRegistry.parseWeaponJson("glock_17", glockJson).sockets().adsEyeOffset();
        WeaponTransformHelper.FirstPersonMotionState hip = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0.0f, false, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f, 0.0f, ssotEye, 1.0f, 18.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState ads = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0.0f, false, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f, 1.0f, ssotEye, 1.0f, 18.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState sprint = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0.0f, false, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f, 0.0f, ssotEye, 1.0f, 18.0f, 0.0f,
            0.0f, 1.0f, 1.0f, 0.0f
        );
        Vector3f hipPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hip).getTranslation(new Vector3f());
        Vector3f adsPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, ads).getTranslation(new Vector3f());
        Matrix4f sprintMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, sprint);
        Vector3f sprintPos = sprintMat.getTranslation(new Vector3f());
        Vector3f sprintDir = WeaponTransformHelper.transformDirectionToHudCamera(sprintMat);

        assertEquals(0.260f, hipPos.x, 1e-4f, "Hipfire X from glock_17.json SSOT must equal +0.260m");
        assertEquals(-0.275f, hipPos.y, 1e-4f, "Hipfire Y must sit +0.07m higher at -0.275m");
        assertEquals(-0.9575f, hipPos.z, 1e-4f, "Hipfire Z must sit +0.20m closer at -0.9575m");
        assertEquals(0.0f, adsPos.x, 1e-4f, "ADS X must lock dead-center on screen");
        assertEquals(0.145f, adsPos.y - hipPos.y, 1e-4f, "ADS lift must align sights cleanly at Y=-0.130m (tritium Y=0.000)");
        assertEquals(-0.225f, adsPos.z - hipPos.z, 1e-4f, "ADS push must match -0.200 - 0.025 = -0.225m");

        // 3. aroundPivot 一致性與中央沉穩跑步：X 維持於右側中央區（絕不甩至左側）、Y 下沉約 0.040m、槍口下壓 18°、Yaw 內偏 14°
        assertTrue(sprintPos.x > 0.15f && sprintPos.x < hipPos.x,
            "Sprint aroundPivot must keep gun in centered right-lower area, sprintPos=" + sprintPos);
        assertEquals(hipPos.x - 0.024f, sprintPos.x, 0.006f,
            "aroundPivot rotation must eliminate -1.16m camera boom horizontal throw");
        assertTrue(sprintPos.y <= hipPos.y - 0.038f, "Sprint must lower gun height ~0.040m, dy=" + (sprintPos.y - hipPos.y));
        assertTrue(sprintDir.y < -0.28f && sprintDir.x < -0.18f && sprintDir.x > -0.34f,
            "Sprint low-ready must dip ~18 deg and yaw ~14 deg, dir=" + sprintDir);

        // 3b. 驗證 COD 空倉換彈前震閉鎖與 VALORANT 近戰出鞘翻轉／三段弧線／重擊蓄力曲線
        WeaponTransformHelper.FirstPersonMotionState lockJolt = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.80f, true, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f, 0.0f, ssotEye, 1.0f, 18.0f, 0.0f
        );
        WeaponTransformHelper.FirstPersonMotionState afterLock = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.85f, true, false, 0.0f, false,
            1.0f, 1.0f, 0.0f, 28.0f, 0.0f, ssotEye, 1.0f, 18.0f, 0.0f
        );
        assertTrue(
            WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, lockJolt).getTranslation(new Vector3f()).z
                < WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, afterLock).getTranslation(new Vector3f()).z - 0.02f,
            "Empty slide-release at p=0.80 must kick forward (-Z) mechanically");

        assertEquals(-65.0f, com.provinggrounds.ui.ClientMeleeAnim.computeEquipFlourishRollDeg(0.0f), 1e-3f);
        assertEquals(0.0f, com.provinggrounds.ui.ClientMeleeAnim.computeEquipFlourishRollDeg(1.0f), 1e-3f);
        assertTrue(com.provinggrounds.ui.ClientMeleeAnim.computeLightSweepCurve(0.36f) >= 0.99f,
            "Light melee combo must reach full sweep peak cleanly by 36% phase");
        assertTrue(com.provinggrounds.ui.ClientMeleeAnim.computeLightSweepCurve(0.85f) < 0.25f,
            "Light melee combo tail must settle smoothly via Ease-Out");
        float[] heavyWind = com.provinggrounds.ui.ClientMeleeAnim.computeHeavyWindupAndBurst(0.28f, 480L);
        assertTrue(heavyWind[0] > 0.70f && heavyWind[1] == 0.0f,
            "Heavy attack must complete ~0.18s backhand pull-back before forward thrust");

        // 4. 快捷欄與物品欄 glock_17 維持右前方 3D 雙色標準視角
        JsonObject slideBack = JsonParser.parseString(
            Files.readString(ITEM_MODELS.resolve("glock_17_slide_back.json"))).getAsJsonObject();
        JsonArray sbGuiRot = slideBack.getAsJsonObject("display").getAsJsonObject("gui").getAsJsonArray("rotation");
        assertEquals(26.0, sbGuiRot.get(0).getAsDouble(), 0.5);
        assertEquals(225.0, sbGuiRot.get(1).getAsDouble(), 0.5);
        assertEquals(0.0, sbGuiRot.get(2).getAsDouble(), 0.5);
        JsonObject itemDispatch = JsonParser.parseString(
            Files.readString(RES.resolve("assets/provinggrounds/items/glock_17.json"))).getAsJsonObject();
        assertEquals("minecraft:composite", itemDispatch.getAsJsonObject("model").get("type").getAsString());
    }
}
