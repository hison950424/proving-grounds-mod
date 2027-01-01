package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 槍王之王：步槍／射手步槍／狙擊槍照 TACZ 分類重新分組。 */
class GkRegroupTest {
    private static ArenaData.GkCategory cat(String name, String... guns) {
        return new ArenaData.GkCategory(name, java.util.Arrays.stream(guns).map(g -> new ArenaData.GkEntry(g, null, 1)).toList());
    }

    private static List<String> names(List<ArenaData.GkCategory> l) { return l.stream().map(ArenaData.GkCategory::name).toList(); }

    @Test
    void regroupsByTaczType() {
        Map<String, String> types = Map.of("a:ak", "rifle", "a:mk14", "dmr", "a:svd", "sniper", "a:awp", "sniper");
        var in = List.of(cat("手槍", "a:p"), cat("步槍", "a:ak", "a:mk14", "a:x"), cat("機槍", "a:m"), cat("狙擊槍", "a:svd", "a:awp"));
        var out = GkMode.regroupMarksman(in, types::get);
        assertEquals(List.of("手槍", "步槍", "射手步槍", "狙擊槍", "機槍"), names(out));
        assertEquals("a:mk14", out.get(2).items().get(0).gun());
        assertEquals(List.of("a:ak", "a:x"), out.get(1).items().stream().map(ArenaData.GkEntry::gun).toList()); // 查不到槍種留在原分類
    }

    @Test
    void noDmrMeansNoDmrCategory() {
        var out = GkMode.regroupMarksman(List.of(cat("步槍", "a:ak"), cat("狙擊槍", "a:svd")), id -> id.equals("a:ak") ? "rifle" : "sniper");
        assertEquals(List.of("步槍", "狙擊槍"), names(out));
    }
}
