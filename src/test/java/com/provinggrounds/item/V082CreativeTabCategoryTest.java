package com.provinggrounds.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.registry.PgCreativeCategory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 創造模式六個分類分頁：分類規則、自動擺放、繁中／英文分頁名稱。 */
class V082CreativeTabCategoryTest {

    private static final Path REGISTRY = Path.of("src/main/java/com/provinggrounds/registry");

    @Test
    void resolveOrderIsOverrideThenMarkerThenTypeThenFallback() {
        assertEquals(PgCreativeCategory.HIDDEN,
            PgCreativeCategory.resolve("parachute_canopy", PgCreativeCategory.TACTICAL, null, false), "id 標記最優先");
        assertEquals(PgCreativeCategory.MEDICAL,
            PgCreativeCategory.resolve("new_item", PgCreativeCategory.MEDICAL, PgCreativeCategory.WEAPONS, false), "Marked 介面勝過類別預設");
        assertEquals(PgCreativeCategory.AMMO,
            PgCreativeCategory.resolve("new_item", null, PgCreativeCategory.AMMO, true), "類別預設勝過方塊規則");
        assertEquals(PgCreativeCategory.ADMIN, PgCreativeCategory.resolve("new_block", null, null, true), "方塊 → 管理與建築");
        assertEquals(PgCreativeCategory.TACTICAL, PgCreativeCategory.resolve("new_item", null, null, false), "其餘 → 戰術道具");
        assertEquals(PgCreativeCategory.TACTICAL, PgCreativeCategory.resolve("revive_card", null, null, false));
    }

    @Test
    void onlyTheCanopyModelIsHidden() {
        PgCreativeCategory.OVERRIDES.forEach((id, c) ->
            assertTrue(c != PgCreativeCategory.HIDDEN || id.equals("parachute_canopy"), id + " 不可被隱藏"));
    }

    @Test
    void existingItemTypesMapToTheRequestedTabs() throws IOException {
        String src = Files.readString(REGISTRY.resolve("PgCreativeCategory.java"));
        assertTrue(src.contains("item instanceof PgGunItem || item instanceof PgMeleeItem) return WEAPONS"));
        assertTrue(src.contains("item instanceof PgAttachmentItem) return ATTACHMENTS"));
        assertTrue(src.contains("item instanceof PgAmmoItem) return AMMO"));
        assertTrue(src.contains("item instanceof PgMedkitItem) return MEDICAL"));
        assertTrue(src.contains("return blockItem ? ADMIN : TACTICAL"), "投擲物、背包、護甲電池、特殊道具等其餘物品進戰術道具");
    }

    @Test
    void everyTabScansAllRegisteredItemsInsteadOfAHandList() throws IOException {
        String src = Files.readString(REGISTRY.resolve("PGBlocks.java"));
        assertTrue(src.contains("new java.util.ArrayList<>(ITEMS.getEntries())"), "掃描 PGBlocks 全部物品");
        assertTrue(src.contains("all.addAll(SpecialRegistry.ITEMS.getEntries())"), "掃描全部特殊道具");
        assertTrue(src.contains("PgCreativeCategory.of(entry.getId().getPath(), item) == category"));
        for (PgCreativeCategory c : PgCreativeCategory.values()) {
            if (c.tabId == null) continue;
            assertTrue(src.contains("categoryTab(PgCreativeCategory." + c.name() + ","), c + " 要有分頁");
        }
        assertFalse(src.contains("out.accept(M67.get())"), "不可再手寫物品清單");
        // 分頁順序：槍械 → 配件 → 彈藥 → 醫療 → 戰術 → 管理
        int last = -1;
        for (String tab : new String[]{"WEAPONS_TAB", "ATTACHMENTS_TAB", "AMMO_TAB", "MEDICAL_TAB", "TACTICAL_TAB", "ADMIN_TAB"}) {
            int at = src.indexOf("CreativeModeTab> " + tab + " =");
            assertTrue(at > last, tab + " 註冊順序");
            last = at;
        }
    }

    @Test
    void everyTabHasChineseAndEnglishNames() throws IOException {
        Path lang = Path.of("src/main/resources/assets/provinggrounds/lang");
        JsonObject zh = JsonParser.parseString(Files.readString(lang.resolve("zh_tw.json"))).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(lang.resolve("en_us.json"))).getAsJsonObject();
        for (PgCreativeCategory c : PgCreativeCategory.values()) {
            if (c.tabId == null) continue;
            assertTrue(zh.has(c.translationKey()) && zh.get(c.translationKey()).getAsString().startsWith("Proving Grounds："), c + " 繁中");
            assertTrue(en.has(c.translationKey()), c + " 英文");
        }
        assertEquals("Proving Grounds：槍械", zh.get("itemGroup.provinggrounds.weapons").getAsString());
        assertEquals("Proving Grounds：戰術道具", zh.get("itemGroup.provinggrounds.tactical_gear").getAsString());
    }
}
