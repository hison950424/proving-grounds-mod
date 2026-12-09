package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.core.TacticalThirdPersonPose;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 批次 A：擴容彈匣綁彈匣骨骼、寫實配件白名單、動態副手握把錨點。 */
class V084AttachmentRealismTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path ATT_DIR = RES.resolve("data/provinggrounds/attachments");
    private static final Path ASSETS = RES.resolve("assets/provinggrounds");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static WeaponDefinition weapon(String id) throws IOException {
        return GunDefinitionRegistry.parseWeaponJson(id, json(RES.resolve("data/provinggrounds/weapons/" + id + ".json")));
    }

    private static Map<String, AttachmentDefinition> attachments() throws IOException {
        java.util.TreeMap<String, AttachmentDefinition> out = new java.util.TreeMap<>();
        try (Stream<Path> s = Files.list(ATT_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                AttachmentDefinition a = GunDefinitionRegistry.parseAttachmentJson(
                    p.getFileName().toString().replace(".json", ""), json(p));
                out.put(a.id(), a);
            }
        }
        return out;
    }

    @Test
    void pistolOnlyTakesPistolParts() throws IOException {
        WeaponDefinition glock = weapon("glock_17");
        assertEquals(List.of("red_dot"), glock.allowedAttachments().get(AttachmentSlot.SCOPE), "手槍只能裝 RMR 微型紅點");
        assertEquals(List.of("laser_sight"), glock.allowedAttachments().get(AttachmentSlot.GRIP), "手槍不可裝步槍握把");
        assertTrue(glock.allowedAttachments().get(AttachmentSlot.MUZZLE).contains("pistol_suppressor"));
        assertFalse(glock.allowedAttachments().get(AttachmentSlot.MUZZLE).contains("suppressor"));
        assertEquals(List.of("pistol_extended_mag"), glock.allowedAttachments().get(AttachmentSlot.MAGAZINE));
    }

    @Test
    void rifleTakesFullSizeParts() throws IOException {
        WeaponDefinition m = weapon("m416");
        assertEquals(Set.of("compm4", "holo", "scope_2x", "scope_4x", "scope_6x", "scope_8x"),
            Set.copyOf(m.allowedAttachments().get(AttachmentSlot.SCOPE)));
        assertFalse(m.allowedAttachments().get(AttachmentSlot.SCOPE).contains("red_dot"), "RMR 不上長槍");
        assertEquals(Set.of("vertical_grip", "angled_grip", "laser_sight"), Set.copyOf(m.allowedAttachments().get(AttachmentSlot.GRIP)));
        assertEquals(Set.of("suppressor", "compensator"), Set.copyOf(m.allowedAttachments().get(AttachmentSlot.MUZZLE)));
        assertEquals(List.of("extended_mag"), m.allowedAttachments().get(AttachmentSlot.MAGAZINE));
    }

    @Test
    void everyWhitelistedPartFitsTheWeaponCategory() throws IOException {
        Map<String, AttachmentDefinition> atts = attachments();
        List<String> bad = new ArrayList<>();
        for (String id : List.of("glock_17", "m416")) {
            WeaponDefinition w = weapon(id);
            w.allowedAttachments().forEach((slot, list) -> {
                for (String aid : list) {
                    AttachmentDefinition a = atts.get(aid);
                    if (a == null || a.slot() != slot || !a.fitsCategory(w.category())) bad.add(id + ":" + aid);
                }
            });
        }
        assertTrue(bad.isEmpty(), "白名單與配件 weapon_classes 不符：" + bad);
        // 配件本身的類別限制
        assertFalse(atts.get("vertical_grip").fitsCategory(WeaponCategory.PISTOL));
        assertFalse(atts.get("angled_grip").fitsCategory(WeaponCategory.PISTOL));
        for (String scope : List.of("scope_2x", "scope_4x", "scope_6x", "scope_8x", "compm4", "holo")) {
            assertFalse(atts.get(scope).fitsCategory(WeaponCategory.PISTOL), scope + " 不可上手槍");
        }
        assertFalse(atts.get("red_dot").fitsCategory(WeaponCategory.AR));
        assertFalse(atts.get("pistol_suppressor").fitsCategory(WeaponCategory.AR));
        assertEquals(16, atts.get("pistol_extended_mag").magazineBonus(), "Glock 17 + 16 = 33 發");
        assertEquals(10, atts.get("extended_mag").magazineBonus(), "M416 30 + 10 = 40 發");
    }

    @Test
    void attachmentIconOrderMatchesGeneratorAndFiles() throws IOException {
        List<String> files;
        try (Stream<Path> s = Files.list(ATT_DIR)) {
            files = s.map(p -> p.getFileName().toString().replace(".json", "")).sorted().toList();
        }
        assertEquals(files, AttachmentModelIndex.ORDER, "AttachmentModelIndex.ORDER 要與配件 JSON 同步（字母排序）");
        JsonObject scope = json(ASSETS.resolve("items/pg_scope.json")).getAsJsonObject("model");
        var entries = scope.getAsJsonArray("entries");
        assertEquals(files.size(), entries.size());
        for (int i = 0; i < files.size(); i++) {
            String model = entries.get(i).getAsJsonObject().getAsJsonObject("model").get("model").getAsString();
            assertEquals("provinggrounds:item/pg_att_" + files.get(i), model, "第 " + i + " 個門檻");
            float th = entries.get(i).getAsJsonObject().get("threshold").getAsFloat();
            assertTrue(AttachmentModelIndex.iconValue(files.get(i)) >= th - 1e-4f, files.get(i));
            assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/pg_att_" + files.get(i) + ".json")));
        }
    }

    @Test
    void mountedModelsExistForEveryWhitelistedPart() throws IOException {
        for (String id : List.of("glock_17", "m416")) {
            for (var e : weapon(id).allowedAttachments().entrySet()) {
                for (String aid : e.getValue()) {
                    String model = AttachmentModelIndex.mountedModel(id, aid);
                    assertNotNull(model, id + ":" + aid);
                    assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/" + model + ".json")), "缺少 " + model);
                }
            }
        }
        // 長槍組合模型：RMR（值 1）低於第一個門檻，不會畫在 M416 上；全尺寸紅點／全息有自己的門檻
        String m416 = json(ASSETS.resolve("items/glock_17.json")).getAsJsonObject("model")
            .getAsJsonArray("entries").get(0).toString();
        assertTrue(m416.contains("pg_mounted_m416_compm4") && m416.contains("pg_mounted_m416_holo"));
        assertFalse(m416.contains("pg_mounted_m416_red_dot"));
        assertEquals(5.0f, AttachmentModelIndex.mountedScope("compm4"));
        assertEquals(AttachmentModelIndex.mountedMuzzle("suppressor"), AttachmentModelIndex.mountedMuzzle("pistol_suppressor"));
    }

    @Test
    void magazinePartsFollowTheMagazineBone() throws IOException {
        assertTrue(AttachmentModelIndex.followsMagazineBone(AttachmentSlot.MAGAZINE));
        for (AttachmentSlot s : AttachmentSlot.values()) {
            if (s != AttachmentSlot.MAGAZINE) assertFalse(AttachmentModelIndex.followsMagazineBone(s), s.name());
        }
        String renderer = Files.readString(Path.of("src/main/java/com/provinggrounds/client/anim/BedrockGeoRenderer.java"));
        assertTrue(renderer.contains("\"magazine\".equals(name)") && renderer.contains("onMagazinePose.run()"),
            "magazine 骨骼要有掛載回呼");
        String anim = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertTrue(anim.contains("submitMountedAttachmentOverlays(stack, weaponId, player, pose, collector, handLight, disp, true)"),
            "彈匣類配件在 magazine 骨骼回呼裡畫");
        // 換彈動畫確實會移動 magazine 骨骼
        JsonObject clips = json(ASSETS.resolve("animations/glock_17.animation.json")).getAsJsonObject("animations");
        assertTrue(clips.getAsJsonObject("reload_tactical").getAsJsonObject("bones").has("magazine"));
    }

    @Test
    void offHandSnapsToForegripAndFallsBackToHandguard() throws IOException {
        WeaponDefinition m = weapon("m416");
        Map<String, AttachmentDefinition> atts = attachments();
        var guard = m.sockets().offHandHold();
        assertEquals(WeaponDefinition.HandGripPreset.RIFLE_HANDGUARD, m.resolveOffHandAnchor(List.of()).preset());
        assertSame(guard, m.resolveOffHandAnchor(List.of(atts.get("laser_sight"), atts.get("compm4"))), "雷射不算握把");
        var vg = m.resolveOffHandAnchor(List.of(atts.get("vertical_grip")));
        var ag = m.resolveOffHandAnchor(List.of(atts.get("angled_grip")));
        assertEquals(WeaponDefinition.HandGripPreset.VERTICAL_GRIP, vg.preset());
        assertEquals(WeaponDefinition.HandGripPreset.ANGLED_GRIP, ag.preset());
        assertSame(m.sockets().gripHandAnchors().get("vertical_grip"), vg, "用武器自己的 grip_hand_anchor，不用配件的 Glock 座標");
        assertTrue(vg.pos().y() < guard.pos().y() && vg.pos().z() < guard.pos().z(), "握把在護木下方、偏前");
        assertTrue(Math.abs(vg.pos().x()) < 1e-4f);

        // 第三人稱：位移方向（往下＝模型 +y、往前＝模型 -z）且有上限
        Vector3f shift = TacticalThirdPersonPose.supportGripShiftPx(guard.pos().x(), guard.pos().y(), guard.pos().z(),
            vg.pos().x(), vg.pos().y(), vg.pos().z(), true, 0.0f);
        assertTrue(shift.y > 0f && shift.z < 0f, "副手往下、往前");
        assertTrue(shift.length() <= TacticalThirdPersonPose.SUPPORT_GRIP_MAX_SHIFT_PX + 1e-4f);
        String mixin = Files.readString(Path.of("src/main/java/com/provinggrounds/mixin/HumanoidArmsMixin.java"));
        assertTrue(mixin.contains("supportGripShiftPx"));
    }

    @Test
    void gripAnchorSurvivesNetworkRoundTrip() throws IOException {
        WeaponDefinition m = weapon("m416");
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        m.sockets().write(buf);
        var back = WeaponDefinition.WeaponSockets.read(buf);
        assertEquals(m.sockets().gripHandAnchors(), back.gripHandAnchors());

        AttachmentDefinition rmr = attachments().get("red_dot");
        var buf2 = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        rmr.toBuffer(buf2);
        assertEquals(rmr.weaponClasses(), AttachmentDefinition.fromBuffer(buf2).weaponClasses());
    }

    @Test
    void lootShopAndGunGameOfferTheNewParts() throws IOException {
        for (String f : List.of("data/br/loot_tables/pools/attach.json", "data/provinggrounds/arena/gk.json",
                                "data/provinggrounds/arena/shop.json")) {
            String text = Files.readString(RES.resolve(f));
            for (String aid : List.of("compm4", "holo", "pistol_suppressor", "pistol_extended_mag")) {
                assertTrue(text.contains("\\\"" + aid + "\\\""), f + " 缺 " + aid);
            }
        }
        for (String lang : List.of("zh_tw", "en_us")) {
            JsonObject l = json(ASSETS.resolve("lang/" + lang + ".json"));
            for (String aid : AttachmentModelIndex.ORDER) {
                assertTrue(l.has("item.provinggrounds.attachment." + aid), lang + " 缺 " + aid);
            }
        }
    }
}
