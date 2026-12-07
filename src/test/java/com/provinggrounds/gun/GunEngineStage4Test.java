package com.provinggrounds.gun;

import com.provinggrounds.modes.arena.ArenaClass;
import com.provinggrounds.modes.arena.ArenaData;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.47.0 Stage 4：驗證戰利品表、商店、GK 與職業武器全面切換為 provinggrounds 原生定義且無 TACZ 殘留。 */
final class GunEngineStage4Test {

    @Test
    void lootTablesAndArenaDataUseOnlyNativeGunsWithoutTacz() throws Exception {
        Path resRoot = Path.of("src", "main", "resources");
        List<Path> checkFiles = new java.util.ArrayList<>();
        try (Stream<Path> s = Files.walk(resRoot.resolve("data"))) {
            s.filter(p -> p.toString().endsWith(".json")).forEach(checkFiles::add);
        }
        assertFalse(checkFiles.isEmpty());
        for (Path p : checkFiles) {
            String text = Files.readString(p).toLowerCase();
            for (String banned : List.of("tacz", "lrtactical", "cs2_wt", "suffuse", "connectedglass", "supermartijn642", "doomsday_decoration")) {
                assertFalse(text.contains(banned), "Found stale external reference (" + banned + ") in " + p);
            }
        }

        // 商店與槍王之王配置解析完整
        var shop = ArenaData.shop();
        assertFalse(shop.isEmpty());
        assertTrue(shop.stream().anyMatch(it -> it.item().contains("provinggrounds:glock_17")));
        assertTrue(shop.stream().anyMatch(it -> it.item().contains("provinggrounds:pg_scope")));
        assertTrue(shop.stream().anyMatch(it -> it.item().equals("provinggrounds:tactical_dagger")));
        assertTrue(shop.stream().anyMatch(it -> it.item().equals("provinggrounds:m67")));
        assertTrue(shop.stream().anyMatch(it -> it.item().equals("provinggrounds:flash_shield")));

        var gkCats = ArenaData.gkCategories();
        assertTrue(gkCats.stream().anyMatch(c -> c.takesAttachments()));
        assertEquals(126, ArenaData.gkSpawns().size());
        assertEquals("provinggrounds:glock_17", ArenaClass.Kits.STARTER_PISTOL);
        assertEquals("provinggrounds:ai2", ArenaClass.Kits.AI2_MEDKIT);
        assertEquals("provinggrounds:tactical_dagger", ArenaClass.Kits.DAGGER);
    }
}
