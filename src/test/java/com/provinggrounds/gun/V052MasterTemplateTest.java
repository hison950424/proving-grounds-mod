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
        assertEquals(-4.0f / 16.0f, disp.transX(), 1e-4f);
        assertEquals(2.8f / 16.0f, disp.transY(), 1e-4f);
        assertEquals(-7.0f / 16.0f, disp.transZ(), 1e-4f);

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
        // 1. 原版 1.0 手部黃金比例鎖定（嚴禁非等比壓細或拉長手臂）
        assertEquals(1.0f, ClientGunAnim.ARM_MODEL_SCALE, 1e-6f);
        String gunAnimSrc = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        int drawArmIdx = gunAnimSrc.indexOf("private static void drawGunSpaceArm");
        assertTrue(drawArmIdx >= 0);
        String drawArmBody = gunAnimSrc.substring(drawArmIdx, gunAnimSrc.indexOf("static void renderMeleeGripArm", drawArmIdx));
        assertFalse(drawArmBody.contains("ps.scale("), "drawGunSpaceArm must not scale player arm non-uniformly");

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

        // 1. TACZ 換彈：0%~30% 向左翻轉 ~38° 露出拋殼窗並微舉
        WeaponTransformHelper.FirstPersonMotionState reloadMid = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, true, 0.25f, true, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0f, eye, 1.0f, 18f, 0.06f
        );
        Matrix4f reloadMat = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, reloadMid);
        Vector3f localXWorld = reloadMat.transformDirection(new Vector3f(1, 0, 0), new Vector3f());
        // +X 右側應明顯朝 +Y 抬起（sin(38°) ≈ 0.615），確保拋殼窗面朝視角方向
        assertTrue(localXWorld.y > 0.48f, "TACZ reload must cant gun left (~38 deg) exposing right-side port, y=" + localXWorld.y);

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
        WeaponDefinition.Vec3f eye = new WeaponDefinition.Vec3f(0.0f, 0.092f, 0.0f);

        WeaponTransformHelper.FirstPersonMotionState hip = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 0.0f, eye, 1.0f, 18f, 0.06f
        );
        WeaponTransformHelper.FirstPersonMotionState ads = new WeaponTransformHelper.FirstPersonMotionState(
            1.0f, false, 0f, false, false, 0f, false,
            1.0f, 1.0f, 0f, 28f, 1.0f, eye, 1.0f, 18f, 0.06f
        );
        Vector3f hipPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hip).getTranslation(new Vector3f());
        Vector3f adsPos = WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, ads).getTranslation(new Vector3f());

        // 1. 腰射更置中（16:9 / 70° FOV 落於畫面水平 58% ~ 64% 黃金位置）且推遠縮小畫面佔比
        double tanHalfHoriz = Math.tan(Math.toRadians(35.0)) * (16.0 / 9.0);
        double hipScreenXPct = 50.0 + 50.0 * (hipPos.x / (tanHalfHoriz * (-hipPos.z)));
        assertTrue(hipScreenXPct >= 58.0 && hipScreenXPct <= 64.5,
            "Hipfire gun must sit in centered TACZ golden window (58~64%), actual=" + hipScreenXPct);
        assertTrue(hipPos.z <= -1.12f, "Hipfire must push forward to shrink screen footprint, actual z=" + hipPos.z);

        // 2. 開鏡 ADS 必須向上抬升（+Y >= +0.18）並明顯前推（-Z <= -0.18），絕不貼臉
        float dy = adsPos.y - hipPos.y;
        float dz = adsPos.z - hipPos.z;
        assertTrue(dy >= 0.18f && dy <= 0.28f, "ADS must push gun UP (+Y), actual dy=" + dy);
        assertTrue(dz <= -0.18f && dz >= -0.24f, "ADS must push gun FORWARD (-Z), actual dz=" + dz);
        assertEquals(0.0f, adsPos.x, 0.01f, "ADS must center gun horizontally on crosshair");

        // 3. Ease-Out Cubic 遞減曲線：前半快速就位、後半柔和定格
        assertTrue(WeaponTransformHelper.easeOutCubic(0.25f) > 0.55f, "Ease-Out must accelerate quickly at start");
        assertTrue(WeaponTransformHelper.easeOutCubic(0.50f) > 0.85f, "Ease-Out at 50% must exceed 0.85");
        assertEquals(1.0f, WeaponTransformHelper.easeOutCubic(1.0f), 1e-5f);

        // 4. 不對稱 TACZ 雙手幾何：右手主握（正下方偏右、幾乎零偏航）＋ 左手斜向輔助（更靠前 -Z 且從左下內轉 34°~45°）
        JsonObject glockJson = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/glock_17.json"))
        ).getAsJsonObject();
        WeaponDefinition glock = GunDefinitionRegistry.parseWeaponJson("glock_17", glockJson);
        double zoom = 1.0 / glock.computeEffectiveStats(List.of()).adsFovMultiplier();
        assertTrue(zoom >= 1.15 && zoom <= 1.22, "Iron-sight ADS zoom should be ~1.18x, actual=" + zoom);

        // 4. 扣除原版手臂半徑（0.125m）並將雙手收攏於握把最底端正下方中心交疊托握（右手握把、左手托底）
        float hipMainLocalY = glock.sockets().mainHandGrip().pos().y() - 0.24f;
        float hipOffLocalY = glock.sockets().offHandHold().pos().y() - 0.29f;
        float hipMainTopY = hipMainLocalY + 0.125f;
        float hipOffTopY = hipOffLocalY + 0.125f;
        assertTrue(hipMainTopY <= -0.14f && hipMainTopY < -0.0909f,
            "Right fist top edge (+0.125m) must stay at/below mid-grip (-0.14m) and guard_bottom (-0.0909m), actual=" + hipMainTopY);
        assertTrue(0.0317f - hipMainTopY >= 0.17f,
            "Right fist top must stay >= 17cm clear below slide bottom (+0.0317m), gap=" + (0.0317f - hipMainTopY));
        assertTrue(hipOffTopY < hipMainTopY, "Support hand must sit strictly below grip hand cradling mag_baseplate");

        Vector3f hipMainPalm = new Vector3f(
            0.0f,
            hipMainLocalY,
            glock.sockets().mainHandGrip().pos().z() + 0.025f
        ).mulPosition(WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hip), new Vector3f());
        Vector3f hipOffPalm = new Vector3f(
            -0.015f,
            hipOffLocalY,
            glock.sockets().offHandHold().pos().z() + 0.105f
        ).mulPosition(WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, hip), new Vector3f());
        Vector3f adsMainPalm = new Vector3f(
            0.0f,
            glock.sockets().mainHandGrip().pos().y() - 0.52f,
            glock.sockets().mainHandGrip().pos().z() + 0.025f
        ).mulPosition(WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, ads), new Vector3f());
        Vector3f adsOffPalm = new Vector3f(
            -0.015f,
            glock.sockets().offHandHold().pos().y() - 0.60f,
            glock.sockets().offHandHold().pos().z() + 0.105f
        ).mulPosition(WeaponTransformHelper.buildFirstPersonGunRootMatrix(disp, ads), new Vector3f());

        assertTrue(Math.abs(adsMainPalm.x) <= 0.01f, "ADS right hand must center cleanly under grip (x≈0), actual=" + adsMainPalm.x);
        assertTrue(Math.abs(adsMainPalm.x - adsOffPalm.x) <= 0.025f,
            "ADS hands must converge centrally beneath grip instead of flanking sides, actual dx=" + Math.abs(adsMainPalm.x - adsOffPalm.x));
        assertTrue(adsOffPalm.y < adsMainPalm.y, "ADS support hand must cradle beneath right hand at mag_baseplate");

        double tan35 = Math.tan(Math.toRadians(35.0));
        Vector3f adsMainAxis = new Vector3f(adsMainPalm).sub(0.12f, -1.04f, 0.06f).normalize();
        assertTrue(adsMainAxis.z < -0.85f && adsMainAxis.y > 0.10f,
            "Arm bone must reach forward-up from lower chest (-Z, +Y), actual=" + adsMainAxis);
        Vector3f adsMainSleeve = new Vector3f(adsMainPalm).sub(new Vector3f(adsMainAxis).mul(0.32f));
        double sleeveVisTop = (adsMainSleeve.y + 0.125) - (-tan35 * (-adsMainSleeve.z));
        assertTrue(sleeveVisTop <= 0.01, "ADS sleeve region must clip below 70deg bottom frustum, actual=" + sleeveVisTop);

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
}
