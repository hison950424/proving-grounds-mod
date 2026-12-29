package com.provinggrounds.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 沒有作者授權的舊地圖 #3「櫻峰之城」、#5「普羅米修斯禁區」讀檔時要被移除或換成主題空位（第 19 批起換成霓虹深城、焦土廢城），
 * 而且新主題地圖只在第一次讀檔時補位一次。
 */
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

    /** 使用者伺服器的實際狀況：#3、#5 早已不存在，緋櫻古城與極光要塞在 #9、#8。 */
    @Test
    void realServerGetsNewMapsAtIds3And5WithoutTouchingExistingOnes() {
        MapRegistry r = MapRegistry.load(save(
            map(1, "經典", 0, 0, 400), map(2, "腐蝕之地", -5306, 308, 300), map(4, "山吹城", 5002, 4, 300),
            map(8, "極光要塞", 4992, -5008, 500), map(9, "緋櫻古城", 4992, 4992, 600)));
        assertEquals("霓虹深城", r.getMap(3).name);
        assertEquals(300, r.getMap(3).radius);
        assertEquals(-86, r.getMap(3).centerX);
        assertEquals(5037, r.getMap(3).centerZ);
        assertTrue(r.getMap(3).lootPoints.isEmpty());
        assertEquals("焦土廢城", r.getMap(5).name);
        assertEquals(400, r.getMap(5).radius);
        assertEquals(-5001, r.getMap(5).centerZ);
        assertEquals(7, r.all().size());
        assertEquals(2, r.getMap(1).lootPoints.size());
        assertEquals("極光要塞", r.getMap(8).name);
        assertEquals("緋櫻古城", r.getMap(9).name);
        assertTrue(r.retiredForTest().isEmpty());
    }

    @Test
    void oldSaveWithRetiredMapsGetsThemSwappedInPlace() {
        MapRegistry r = MapRegistry.load(save(
            map(1, "經典", 0, 0, 400), map(3, "櫻峰之城", -86, 5037, 450),
            map(4, "山吹城", 5002, 4, 300), map(5, "普羅米修斯禁區", -4, -5001, 300)));
        assertEquals("霓虹深城", r.getMap(3).name);
        assertEquals(300, r.getMap(3).radius);
        assertEquals(-86, r.getMap(3).centerX);
        assertTrue(r.getMap(3).lootPoints.isEmpty());
        assertEquals("焦土廢城", r.getMap(5).name);
        assertEquals(400, r.getMap(5).radius);
        assertEquals(2, r.retiredForTest().size());
        assertEquals("經典", r.getMap(1).name);
        assertEquals(2, r.getMap(1).lootPoints.size());
    }

    @Test
    void oldMapsAreDroppedWhenThemeMapAlreadyExists() {
        MapRegistry r = MapRegistry.load(save(
            map(3, "櫻峰之城", -86, 5037, 450), map(5, "普羅米修斯禁區", -4, -5001, 300),
            map(6, "霓虹深城", 100, 5000, 300), map(7, "焦土廢城", 100, -5000, 400)));
        assertNull(r.getMap(3));
        assertNull(r.getMap(5));
        assertEquals(2, r.all().size());
        assertEquals(2, r.retiredForTest().size());
    }

    @Test
    void seedingRunsOnlyOnceSoDeletedMapsDoNotComeBack() {
        MapRegistry r = MapRegistry.load(save(map(1, "經典", 0, 0, 400)));
        assertEquals(3, r.all().size());
        CompoundTag saved = r.save(new CompoundTag());
        // 管理員把兩張新圖刪掉後存檔，再讀一次不會又冒出來
        MapRegistry again = MapRegistry.load(saved);
        assertEquals(3, again.all().size());
        ListTag only = new ListTag();
        only.add(map(1, "經典", 0, 0, 400));
        saved.put("maps", only);
        MapRegistry afterDelete = MapRegistry.load(saved);
        assertEquals(1, afterDelete.all().size());
        // 同編號但名字不同的地圖不動；偏好編號被占用就換最小的空編號
        MapRegistry other = MapRegistry.load(save(map(3, "我的地圖", 0, 0, 100)));
        assertEquals("我的地圖", other.getMap(3).name);
        assertTrue(other.retiredForTest().isEmpty());
        assertEquals("霓虹深城", other.getMap(1).name);
        assertEquals("焦土廢城", other.getMap(5).name);
    }

    @Test
    void newMapSlotIsSkippedWhenItWouldOverlapAnExistingMap() {
        MapRegistry r = MapRegistry.load(save(map(1, "我的大地圖", -86, 5000, 400)));
        assertEquals(2, r.all().size());
        assertEquals("焦土廢城", r.getMap(5).name);
    }
}
