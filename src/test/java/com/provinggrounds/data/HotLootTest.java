package com.provinggrounds.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 第 34 批：熱點加密的挑選規則與存檔相容。 */
class HotLootTest {

    private static final HotZones.Zone ZONE = new HotZones.Zone(0, 0, 50);

    private static List<BlockPos> row(int n, int z) {
        List<BlockPos> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new BlockPos(i * 3 - 30, 70, z));
        return out;
    }

    @Test
    void doublesInsideOnlyAndSpreadsOverBuildings() {
        List<BlockPos> base = new ArrayList<>(row(10, 0));
        base.addAll(row(10, 10));
        base.add(new BlockPos(500, 70, 0)); // 熱點外
        List<HotLoot.Spare> spares = new ArrayList<>(HotLoot.ranked(row(20, 3), 10)); // 第一棟備用點很多
        spares.addAll(HotLoot.ranked(row(20, 13), 10));
        spares.addAll(HotLoot.ranked(List.of(new BlockPos(503, 70, 0)), 1));
        List<BlockPos> got = HotLoot.pick(base, spares, List.of(ZONE), 2.0, p -> true);
        assertEquals(20, got.size());
        assertEquals(10, got.stream().filter(p -> p.getZ() == 3).count(), "兩棟平均加密");
        assertTrue(got.stream().allMatch(p -> HotLoot.inside(ZONE, p)));
        Collections.shuffle(spares, new Random(3));
        assertEquals(got, HotLoot.pick(base, spares, List.of(ZONE), 2.0, p -> true), "與順序無關");
    }

    @Test
    void skipsBlockedSpotsAndAcceptsShortage() {
        List<BlockPos> base = row(10, 0);
        List<HotLoot.Spare> spares = HotLoot.ranked(row(12, 3), 10);
        List<BlockPos> got = HotLoot.pick(base, spares, List.of(ZONE), 2.0, p -> p.getX() >= -21);
        assertEquals(9, got.size());
        assertTrue(got.stream().allMatch(p -> p.getX() >= -21));
        assertTrue(HotLoot.pick(base, spares, List.of(ZONE), 1.0, p -> true).isEmpty());
        assertEquals(5, HotLoot.pick(base, spares, List.of(ZONE), 1.5, p -> true).size());
    }

    private static MapRegistry sample(List<BlockPos> base, List<BlockPos> extra) {
        MapRegistry r = new MapRegistry();
        MapRegistry.BRMap m = r.setMap(7, "萬象大陸", 0, 0, 400);
        m.lootPoints.addAll(base);
        r.addSpares(m, HotLoot.ranked(row(12, 3), 10));
        r.setHotLoot(m, List.of(ZONE), extra);
        return r;
    }

    @Test
    void savesAndLoads() {
        List<BlockPos> base = row(10, 0), extra = row(5, 3);
        MapRegistry.BRMap m = MapRegistry.load(sample(base, extra).save(new CompoundTag())).getMap(7);
        assertTrue(m.hotDoubled);
        assertEquals(15, m.lootPoints.size());
        assertEquals(new java.util.LinkedHashSet<>(extra), m.hotExtra);
        assertEquals(base, m.basePoints());
        assertEquals(HotLoot.ranked(row(12, 3), 10), m.hotSpares());
    }

    /** 舊存檔沒有加密紀錄：照樣載入、點位不變、維持舊規則。 */
    @Test
    void oldSaveKeepsOldRules() {
        CompoundTag tag = sample(row(10, 0), List.of()).save(new CompoundTag());
        for (Tag t : tag.getList("maps", Tag.TAG_COMPOUND)) ((CompoundTag) t).remove("hot_v34");
        MapRegistry.BRMap m = MapRegistry.load(tag).getMap(7);
        assertFalse(m.hotDoubled);
        assertEquals(10, m.lootPoints.size());
        assertTrue(m.hotExtra.isEmpty());
        assertFalse(new MapRegistry().save(new CompoundTag()).getList("maps", Tag.TAG_COMPOUND).toString().contains("hot_v34"));
    }

    @Test
    void redoReplacesOldExtrasAndClearForgets() {
        MapRegistry r = sample(row(10, 0), row(5, 3));
        MapRegistry.BRMap m = r.getMap(7);
        r.setHotLoot(m, List.of(ZONE), List.of(new BlockPos(0, 70, 3)));
        assertEquals(11, m.lootPoints.size(), "重做時不會越加越多");
        r.removePointsIn(m, p -> p.getX() <= 0);
        assertTrue(m.hotExtra.isEmpty());
        assertTrue(m.hotSpares().stream().allMatch(s -> s.pos().getX() > 0));
        r.setMap(7, "萬象大陸", 0, 0, 380);
        assertTrue(m.hotDoubled, "只改半徑不影響");
        r.clearPoints(m);
        assertFalse(m.hotDoubled);
        assertTrue(m.hotSpares().isEmpty());
    }

    @Test
    void openingBoxesReachInward() {
        assertArrayEquals(new int[] { 7, 81, 18, 13, 83, 22 }, BRMapGenerator.opening(10, 80, 20, 1, 0));
        assertArrayEquals(new int[] { 8, 81, 17, 12, 83, 23 }, BRMapGenerator.opening(10, 80, 20, 0, -1));
    }
}
