package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 佔點 AI 購物規劃：不超過錢、不超過攜帶上限、一定會結束。 */
final class DomAiShopTest {

    private static final List<DomShop.Product> PREF = List.of(DomShop.Product.FRAG, DomShop.Product.SMOKE);

    @Test
    void firstBuyIsAHeal() {
        var a = DomAiShop.next(1000, 0, 0, 0, 0, 0, PREF);
        assertEquals(DomAiShop.Kind.BUY, a.kind());
        assertEquals(DomShop.Product.HEAL_SMALL.ordinal(), a.arg());
    }

    @Test
    void thenBestAffordableArmorKeepingHealMoney() {
        var a = DomAiShop.next(1000, 0, 0, 0, 1, 0, PREF); // 已有 1 單位補品：留 150 → 850 買得起藍甲 800
        assertEquals(DomAiShop.Kind.ARMOR, a.kind());
        assertEquals(2, a.arg());
    }

    @Test
    void repairWhenDamaged() {
        var a = DomAiShop.next(400, 2, 15, 0, 2, 4, PREF);
        assertEquals(DomAiShop.Kind.REPAIR, a.kind());
    }

    @Test
    void noBatteriesWithoutArmor() {
        for (int money = 0; money <= 5000; money += 50) {
            var a = DomAiShop.next(money, 0, 0, 2, 2, 0, PREF);
            if (a.kind() == DomAiShop.Kind.BUY) assertNotEquals(DomShop.Product.BATTERY_SMALL.ordinal(), a.arg());
        }
    }

    /** 模擬連續購買：永遠買得起上限內、不欠錢，且一定在有限步內結束。 */
    @Test
    void simulationTerminatesAndRespectsCaps() {
        for (int money0 = 0; money0 <= 6000; money0 += 100) {
            for (int level0 = 0; level0 <= 4; level0++) {
                int money = money0, level = level0, heal = 0, thr = 0, bat = 0;
                double loss = level0 > 0 ? 10 : 0;
                int steps = 0;
                while (true) {
                    var a = DomAiShop.next(money, level, loss, thr, heal, bat, PREF);
                    if (a.kind() == DomAiShop.Kind.NONE) break;
                    assertTrue(++steps < 40, "購物沒有結束");
                    switch (a.kind()) {
                        case ARMOR -> {
                            int c = DomShop.armorBuyCost(level, loss, a.arg());
                            assertTrue(c > 0 && c <= money);
                            money -= c; level = a.arg(); loss = 0;
                        }
                        case REPAIR -> {
                            int c = DomShop.repairCost(loss);
                            assertTrue(c > 0 && c <= money);
                            money -= c; loss = 0;
                        }
                        default -> {
                            var p = DomShop.Product.byIndex(a.arg());
                            assertTrue(p.price <= money);
                            assertTrue(DomShop.fits(p.cat, switch (p.cat) { case THROW -> thr; case HEAL -> heal; case BATTERY -> bat; }, p.units, level));
                            money -= p.price;
                            switch (p.cat) { case THROW -> thr += p.units; case HEAL -> heal += p.units; case BATTERY -> bat += p.units; }
                        }
                    }
                    assertTrue(money >= 0);
                }
            }
        }
    }
}
