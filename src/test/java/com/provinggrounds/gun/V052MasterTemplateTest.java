package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.registry.PgDataComponents;
import com.provinggrounds.ui.CrosshairConfig;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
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

        // v0.52.3 全掛點自動幾何對齊與 Press Check 機械音效驗證
        assertEquals(-0.3122f, glock.sockets().muzzlePos().z(), 0.005f);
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
    void fourPieceGlockKitAndAllItemTexturesAre128x128() throws Exception {
        JsonObject glockModel = JsonParser.parseString(
            Files.readString(ITEM_MODELS.resolve("glock_17.json"))).getAsJsonObject();
        JsonArray els = glockModel.getAsJsonArray("elements");
        assertTrue(els.size() >= 50 && els.size() <= 65, "glock_17 幾何零件數應介於 50..65，實際=" + els.size());

        for (String kit : List.of("glock_17", "glock_17_slide_back", "glock_17_mag", "glock_17_mag_empty", "ammo_9mm", "shell_9mm")) {
            assertTrue(Files.isRegularFile(ITEM_MODELS.resolve(kit + ".json")), "缺少四件組模型: " + kit);
        }

        try (var stream = Files.list(ITEM_TEX)) {
            List<Path> pngs = stream.filter(p -> p.toString().endsWith(".png")).toList();
            assertTrue(pngs.size() >= 150, "物品貼圖數量不應低於預期: " + pngs.size());
            for (Path p : pngs) {
                BufferedImage img = ImageIO.read(p.toFile());
                assertNotNull(img, "無法讀取 PNG: " + p);
                assertEquals(128, img.getWidth(), "貼圖寬度必須升級為 128px: " + p.getFileName());
                assertEquals(128, img.getHeight(), "貼圖高度必須升級為 128px: " + p.getFileName());
                int maxAlpha = 0;
                int solidPixels = 0;
                for (int y = 0; y < 128; y++) {
                    for (int x = 0; x < 128; x++) {
                        int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                        if (a > maxAlpha) maxAlpha = a;
                        if (a >= 200) solidPixels++;
                    }
                }
                assertTrue(maxAlpha >= 200 && solidPixels >= 400,
                    "物品貼圖不應為透明空格: " + p.getFileName() + " (maxA=" + maxAlpha + ", solid=" + solidPixels + ")");
            }
        }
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
}
