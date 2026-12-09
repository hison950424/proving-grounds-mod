package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 全武器／配件／彈匣／彈殼本地化名稱齊全（HUD 不會顯示 item.provinggrounds... 原始翻譯鍵）。 */
class V094WeaponLangTest {

    private static final Path DATA = Path.of("src/main/resources/data/provinggrounds");
    private static final Path LANG = Path.of("src/main/resources/assets/provinggrounds/lang");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static String bare(String id) {
        int i = id.indexOf(':');
        return i >= 0 ? id.substring(i + 1) : id;
    }

    @Test
    void everyWeaponAndAttachmentHasNames() throws IOException {
        List<String> keys = new ArrayList<>();
        try (Stream<Path> files = Files.list(DATA.resolve("weapons"))) {
            for (Path f : files.toList()) {
                JsonObject w = json(f);
                String id = bare(w.has("id") ? w.get("id").getAsString() : f.getFileName().toString().replace(".json", ""));
                keys.add("item.provinggrounds.gun." + id);
                keys.add("item.provinggrounds." + id);
                JsonObject s = w.getAsJsonObject("sockets");
                for (String k : new String[] {"mag_item_id", "empty_mag_item_id", "shell_item_id"}) {
                    if (s != null && s.has(k) && !s.get(k).getAsString().isBlank()) {
                        keys.add("item.provinggrounds." + bare(s.get(k).getAsString()));
                    }
                }
            }
        }
        try (Stream<Path> files = Files.list(DATA.resolve("attachments"))) {
            for (Path f : files.toList()) {
                keys.add("item.provinggrounds.attachment." + f.getFileName().toString().replace(".json", ""));
            }
        }
        for (String lang : new String[] {"zh_tw", "en_us"}) {
            JsonObject l = json(LANG.resolve(lang + ".json"));
            for (String k : keys) assertTrue(l.has(k), lang + " 缺少 " + k);
        }
    }

    @Test
    void anyMountedOpticFoldsIronSights() throws IOException {
        String anim = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunAnim.java"));
        assertTrue(anim.contains("opticMounted(stack) ? \"sights_up\" : \"sights_folded\""), "第一人稱：裝任何瞄具就放平照門");
        String events = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientModEvents.java"));
        assertTrue(events.contains("if (v < 0.5f && sid != null && !sid.isBlank()) v = 0.75f;"), "物品模型：未知瞄具也放平");
    }
}
