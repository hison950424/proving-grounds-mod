package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.48.0 Stage 3：26.x.x 跨版本升版架構密封三項審計驗證。 */
final class Stage3MigrationReadinessTest {

    @Test
    void allItemStackNbtAccessIsSealedInsidePgItemDataHelper() throws Exception {
        Path srcRoot = Path.of("src", "main", "java", "com", "provinggrounds");
        Pattern nbtPattern = Pattern.compile("\\.(getOrCreateTag|getTag|setTag|hasTag|removeTagKey|getOrCreateTagElement)\\s*\\(");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> s = Files.walk(srcRoot)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                String rel = srcRoot.relativize(p).toString().replace('\\', '/');
                if ("data/helper/PgItemDataHelper.java".equals(rel)) continue;
                List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    String trimmed = lines.get(i).trim();
                    if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")) continue;
                    if (nbtPattern.matcher(trimmed).find()) {
                        violations.add(rel + ":" + (i + 1) + ": " + trimmed);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Direct ItemStack NBT calls found outside data/helper/PgItemDataHelper:\n"
            + String.join("\n", violations));
    }

    @Test
    void serverAndCommonPackagesDoNotImportClientClasses() throws Exception {
        Path srcRoot = Path.of("src", "main", "java", "com", "provinggrounds");
        Pattern clientPattern = Pattern.compile("(?:import\\s+|instanceof\\s+|var\\s+\\w+\\s*=\\s*)(net\\.minecraft\\.client|com\\.mojang\\.blaze3d|org\\.lwjgl)\\.");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> s = Files.walk(srcRoot)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                String rel = srcRoot.relativize(p).toString().replace('\\', '/');
                if (rel.startsWith("client/") || rel.startsWith("ui/") || rel.startsWith("special/client/")
                        || rel.startsWith("mixin/") || rel.contains("/Client") || rel.startsWith("gun/Client")) {
                    continue;
                }
                List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (clientPattern.matcher(line).find()) {
                        violations.add(rel + ":" + (i + 1) + ": " + line.trim());
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Client classes referenced from non-client classes:\n"
            + String.join("\n", violations));
    }

    @Test
    void gameplayBalanceWeaponsLootAndZoneParamsAreDataDriven() throws Exception {
        Path res = Path.of("src", "main", "resources");
        try (Stream<Path> weapons = Files.list(res.resolve("data/provinggrounds/weapons"));
             Stream<Path> atts = Files.list(res.resolve("data/provinggrounds/attachments"))) {
            assertEquals(2, weapons.filter(p -> p.toString().endsWith(".json")).count());   // glock_17＋m416
            assertTrue(atts.filter(p -> p.toString().endsWith(".json")).count() >= 14);
        }
        assertTrue(Files.exists(res.resolve("data/br/loot_tables/crates/airdrop.json")));
        assertTrue(Files.exists(res.resolve("data/provinggrounds/arena/shop.json")));
        assertTrue(Files.exists(res.resolve("data/provinggrounds/arena/gk.json")));
        assertTrue(Files.exists(Path.of("src/main/java/com/provinggrounds/config/PGConfig.java")));
        assertTrue(Files.exists(Path.of("src/main/java/com/provinggrounds/modes/br/Circle.java")));
    }
}
