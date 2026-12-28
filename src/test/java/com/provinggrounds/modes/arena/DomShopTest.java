package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 佔點商店規則：價格、持有上限、耐久上限損耗與修理、買護甲、超額電池收回。 */
final class DomShopTest {

    @Test
    void prices() {
        assertEquals(300, DomShop.Product.FRAG.price);
        assertEquals(200, DomShop.Product.BATTERY_SMALL.price);
        assertEquals(400, DomShop.Product.BATTERY_LARGE.price);
        assertEquals(150, DomShop.Product.HEAL_SMALL.price);
        assertEquals(300, DomShop.Product.HEAL_LARGE.price);
        assertEquals(2, DomShop.Product.BATTERY_LARGE.units);
        assertEquals(2, DomShop.Product.HEAL_LARGE.units);
        int[] want = { 0, 300, 800, 1500, 2500 };
        for (int i = 0; i < want.length; i++) assertEquals(want[i], DomShop.armorPrice(i));
    }

    @Test
    void capsFollowArmor() {
        assertEquals(2, DomShop.cap(DomShop.Cat.THROW, 0));
        assertEquals(4, DomShop.cap(DomShop.Cat.HEAL, 4));
        int[] want = { 0, 4, 6, 8, 10 };
        for (int i = 0; i < want.length; i++) assertEquals(want[i], DomShop.cap(DomShop.Cat.BATTERY, i));
        assertFalse(DomShop.fits(DomShop.Cat.BATTERY, 0, 1, 0));
        assertTrue(DomShop.fits(DomShop.Cat.BATTERY, 2, 2, 1));
        assertFalse(DomShop.fits(DomShop.Cat.HEAL, 3, 2, 4));
    }

    @Test
    void deathLossStopsAtHalf() {
        assertEquals(0, DomShop.lossAfterDeath(0, 0), 1e-9);
        assertEquals(15, DomShop.lossAfterDeath(0, 1), 1e-9);
        assertEquals(15, DomShop.lossAfterDeath(15, 1), 1e-9); // 白甲 30 的一半
        assertEquals(15, DomShop.lossAfterDeath(0, 2), 1e-9);
        assertEquals(22.5, DomShop.lossAfterDeath(15, 2), 1e-9); // 藍甲 45 的一半
        assertEquals(37.5, DomShop.lossAfterDeath(30, 4), 1e-9);
    }

    @Test
    void repairCost() {
        assertEquals(0, DomShop.repairCost(0));
        assertEquals(200, DomShop.repairCost(15));
        assertEquals(400, DomShop.repairCost(22.5));
        assertEquals(400, DomShop.repairCost(30));
    }

    @Test
    void armorBuy() {
        assertEquals(300, DomShop.armorBuyCost(0, 0, 1));
        assertEquals(500, DomShop.armorBuyCost(1, 0, 2));
        assertEquals(500, DomShop.armorBuyCost(1, 15, 2)); // 升級付差價並一併修好
        assertEquals(300, DomShop.armorBuyCost(1, 15, 1)); // 同階有損耗：重買含修理
        assertEquals(-1, DomShop.armorBuyCost(1, 0, 1));   // 同階全新：不用買
        assertEquals(-1, DomShop.armorBuyCost(3, 0, 2));   // 不能降階
        assertEquals(-1, DomShop.armorBuyCost(0, 0, 0));
    }

    @Test
    void batteryRemoval() {
        assertArrayEquals(new int[] { 0, 0 }, DomShop.batteryRemoval(2, 2, 6));
        assertArrayEquals(new int[] { 0, 1 }, DomShop.batteryRemoval(2, 3, 6));   // 超 2 單位：收 1 個大
        assertArrayEquals(new int[] { 1, 0 }, DomShop.batteryRemoval(5, 0, 4));   // 全是小：收 1 個小
        assertArrayEquals(new int[] { 0, 1 }, DomShop.batteryRemoval(0, 3, 4));   // 超 2：收 1 個大
        assertArrayEquals(new int[] { 0, 3 }, DomShop.batteryRemoval(0, 3, 0));   // 無甲：全收
        assertArrayEquals(new int[] { 1, 0 }, DomShop.batteryRemoval(1, 2, 4));   // 超 1：優先收小的
        assertArrayEquals(new int[] { 0, 1 }, DomShop.batteryRemoval(0, 3, 5));   // 只有大電池且超 1：多收一個大
    }

    @Test
    void productIndex() {
        assertEquals(DomShop.Product.FRAG, DomShop.Product.byIndex(0));
        assertNull(DomShop.Product.byIndex(-1));
        assertNull(DomShop.Product.byIndex(99));
    }
}
