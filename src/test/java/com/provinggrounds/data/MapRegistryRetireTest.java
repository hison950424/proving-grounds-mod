package com.provinggrounds.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 沒有作者授權的舊地圖 #3「櫻峰之城」、#5「普羅米修斯禁區」讀檔時要被移除或換成主題空位。 */
class MapRegistryRetireTest {

    private static CompoundTag map(int id, String name, double cx, double cz, double r) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putString("name", name);
        t.putDouble("cx", cx);
        t.putDouble("cz", cz);
        t.putDouble("radius", r);
        t.put("points", new LongArrayTag(new long[] { 1L, 2L }));
        t.put("labels", new ListTag());
        return t;
    }

    private static CompoundTag save(CompoundTag... maps) {
        ListTag list = new ListTag();
        for (CompoundTag m : maps) list.add(m);
        CompoundTag root = new CompoundTag();
        root.put("maps", list);
        return root;
    }

    @Test
    void oldSaveWithoutThemeMapsBecomesEmptyThemeSlots() {
        MapRegistry r = MapRegistry.load(save(
            map(1, "經典", 0, 0, 400), map(3, "櫻峰之城", -86, 5037, 450),
            map(4, "山吹城", 5002, 4, 300), map(5, "普羅米修斯禁區", -4, -5001, 300)));
        assertEquals("緋櫻古城", r.getMap(3).name);
        assertEquals(600, r.getMap(3).radius);
        assertEquals(-86, r.getMap(3).centerX);
        assertTrue(r.getMap(3).lootPoints.isEmpty());
        assertEquals("極光要塞", r.getMap(5).name);
        assertEquals(500, r.getMap(5).radius);
        assertEquals(-5001, r.getMap(5).centerZ);
        assertEquals(2, r.retiredForTest().size());
        assertEquals("經典", r.getMap(1).name);
        assertEquals(2, r.getMap(1).lootPoints.size());
    }

    @Test
    void oldMapsAreDroppedWhenThemeMapAlreadyExists() {
        MapRegistry r = MapRegistry.load(save(
            map(3, "櫻峰之城", -86, 5037, 450), map(5, "普羅米修斯禁區", -4, -5001, 300),
            map(8, "極光要塞", 4992, -5008, 500), map(9, "緋櫻古城", 4992, 4992, 600)));
        assertNull(r.getMap(3));
        assertNull(r.getMap(5));
        assertEquals(2, r.all().size());
        assertEquals(2, r.retiredForTest().size());
    }

    @Test
    void migrationRunsOnlyOnceAndDoesNotTouchOtherMaps() {
        CompoundTag first = save(map(3, "櫻峰之城", -86, 5037, 450));
        MapRegistry r = MapRegistry.load(first);
        MapRegistry again = MapRegistry.load(r.save(new CompoundTag()));
        assertTrue(again.retiredForTest().isEmpty());
        assertEquals("緋櫻古城", again.getMap(3).name);
        // 同編號但名字不同的地圖不動
        MapRegistry other = MapRegistry.load(save(map(3, "我的地圖", 0, 0, 100)));
        assertEquals("我的地圖", other.getMap(3).name);
        assertTrue(other.retiredForTest().isEmpty());
    }
}
