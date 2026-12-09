package com.provinggrounds.gun;

import com.google.gson.JsonParser;
import com.provinggrounds.registry.PgDataComponents;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.47.0 Stage 1：驗證武器／配件 JSON 載入解析、雙端序列化、有效屬性計算與 GunDataHelper NBT 封裝。 */
final class GunEngineStage1Test {

    @Test
    void bundledWeaponAndAttachmentJsonsParseAndCoverAllCategoriesAndSlots() throws Exception {
        Path resRoot = Path.of("src", "main", "resources", "data", "provinggrounds");
        Map<String, WeaponDefinition> weapons = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(resRoot.resolve("weapons"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String fallback = p.getFileName().toString().replace(".json", "");
                WeaponDefinition def = GunDefinitionRegistry.parseWeaponJson(fallback,
                    JsonParser.parseString(Files.readString(p)).getAsJsonObject());
                weapons.put(def.id(), def);
            }
        }

        Map<String, AttachmentDefinition> attachments = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(resRoot.resolve("attachments"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String fallback = p.getFileName().toString().replace(".json", "");
                AttachmentDefinition def = GunDefinitionRegistry.parseAttachmentJson(fallback,
                    JsonParser.parseString(Files.readString(p)).getAsJsonObject());
                attachments.put(def.id(), def);
            }
        }

        assertEquals(2, weapons.size());   // glock_17＋m416（長槍模板第一把）
        assertTrue(attachments.size() >= 14);

        Set<WeaponCategory> coveredCats = EnumSet.noneOf(WeaponCategory.class);
        for (WeaponDefinition w : weapons.values()) {
            coveredCats.add(w.category());
            // 每個白名單配件 ID 都必須存在於預設配件集合且槽位一致
            for (var entry : w.allowedAttachments().entrySet()) {
                for (String aid : entry.getValue()) {
                    AttachmentDefinition ad = attachments.get(aid);
                    assertNotNull(ad, "Missing allowed attachment " + aid + " referenced by " + w.id());
                    assertEquals(entry.getKey(), ad.slot());
                }
            }
        }
        assertTrue(coveredCats.contains(WeaponCategory.PISTOL));
        assertTrue(coveredCats.contains(WeaponCategory.AR));

        Set<AttachmentSlot> coveredSlots = EnumSet.noneOf(AttachmentSlot.class);
        for (AttachmentDefinition a : attachments.values()) coveredSlots.add(a.slot());
        assertEquals(EnumSet.allOf(AttachmentSlot.class), coveredSlots);

        // 雙端序列化往返檢查
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        WeaponDefinition glock = weapons.get("glock_17");
        assertNotNull(glock);
        glock.toBuffer(buf);
        WeaponDefinition glockDecoded = WeaponDefinition.fromBuffer(buf);
        assertEquals(glock, glockDecoded);

        AttachmentDefinition redDot = attachments.get("red_dot");
        assertNotNull(redDot);
        redDot.toBuffer(buf);
        assertEquals(redDot, AttachmentDefinition.fromBuffer(buf));

        // 配件生效數值加成驗算
        WeaponDefinition.EffectiveStats modded = glock.computeEffectiveStats(List.of(
            redDot,
            attachments.get("suppressor"),
            attachments.get("laser_sight"),
            attachments.get("extended_mag")
        ));
        assertEquals(27, modded.magazineSize());
        assertEquals(0.90, modded.adsFovMultiplier(), 1e-6);
        assertTrue(modded.soundRangeMultiplier() < 0.40);
        assertTrue(modded.recoilPitch() < glock.recoilPitch());
        assertTrue(modded.hipSpread() < glock.hipSpread());
    }

    @Test
    void gunDataHelperReadsAndWritesStateWithoutLeakage() {
        PgDataComponents.GunState state = PgDataComponents.GunState.EMPTY;
        assertEquals(0, GunDataHelper.getAmmoCountFromState(state));
        state = state.withAmmo(-5);
        assertEquals(0, GunDataHelper.getAmmoCountFromState(state));
        state = state.withAmmo(27);
        assertEquals(27, GunDataHelper.getAmmoCountFromState(state));

        List<FireMode> modes = List.of(FireMode.AUTO, FireMode.BURST, FireMode.SEMI);
        state = GunDataHelper.cycleFireModeOnState(state, modes);
        assertEquals(FireMode.AUTO, GunDataHelper.getFireModeFromState(state));
        state = GunDataHelper.cycleFireModeOnState(state, modes);
        assertEquals(FireMode.BURST, GunDataHelper.getFireModeFromState(state));
        state = GunDataHelper.cycleFireModeOnState(state, modes);
        assertEquals(FireMode.SEMI, GunDataHelper.getFireModeFromState(state));
        state = GunDataHelper.cycleFireModeOnState(state, modes);
        assertEquals(FireMode.AUTO, GunDataHelper.getFireModeFromState(state));

        state = state
            .withAttachment(AttachmentSlot.SCOPE, "scope_2x")
            .withAttachment(AttachmentSlot.MUZZLE, "suppressor")
            .withAttachment(AttachmentSlot.GRIP, "angled_grip")
            .withAttachment(AttachmentSlot.MAGAZINE, "extended_mag")
            .withAttachment(AttachmentSlot.STOCK, "tactical_stock");
        assertEquals(5, GunDataHelper.getAllAttachmentsFromState(state).size());
        assertEquals("scope_2x", GunDataHelper.getAttachmentFromState(state, AttachmentSlot.SCOPE));

        state = state.withAttachment(AttachmentSlot.SCOPE, null);
        assertNull(GunDataHelper.getAttachmentFromState(state, AttachmentSlot.SCOPE));
        assertEquals(4, GunDataHelper.getAllAttachmentsFromState(state).size());
    }

    @Test
    void malformedJsonThrowsClearValidationException() {
        var badWeapon = JsonParser.parseString("{\"id\":\"broken\",\"category\":\"LASER\",\"ammo_type\":\"light_ammo\",\"base_damage\":5,\"rpm\":600,\"magazine_size\":30,\"muzzle_velocity\":8}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> GunDefinitionRegistry.parseWeaponJson("broken", badWeapon));

        var badAttach = JsonParser.parseString("{\"id\":\"bad\",\"slot\":\"TRIGGER\"}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> GunDefinitionRegistry.parseAttachmentJson("bad", badAttach));
    }
}
