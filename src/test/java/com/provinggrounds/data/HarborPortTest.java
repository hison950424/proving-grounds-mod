package com.provinggrounds.data;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 鐵灣港城貨輪（第 29 批）：選址、座標換算、航線、船與吊臂的規則。 */
class HarborPortTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 預設種子與隨機種子都要有碼頭（種子 8、10 的第一版佈局沒有合適海岸，會自動換下一版）。 */
    @Test
    void everyHarborPlanHasAPort() {
        for (long seed : new long[] { 600300L, 1, 2, 3, 8, 10, 14, 20 }) {
            BRMapLayout.Plan plan = BRMapLayout.rollPlan(BRMapPresets.byDisplayName("鐵灣港城"), seed, 5000, -3000);
            List<HarborPort.Site> sites = HarborPort.sites(plan);
            assertFalse(sites.isEmpty(), "種子 " + seed + " 沒有碼頭位置");
            assertEquals(sites, HarborPort.sites(plan), "同一份佈局結果要固定");
            for (HarborPort.Site s : sites) {
                int water = 0, n = 0;
                for (int u = -18; u <= 18; u += 6) for (int v = 10; v <= 18; v += 4) {
                    n++;
                    if (plan.surfaceY(s.x(u, v), s.z(u, v)) < s.waterY()) water++;
                }
                assertTrue(water * 2 >= n, "種子 " + seed + " 停靠處大多要是海：" + s);
                int land = plan.surfaceY(s.x(0, -s.walk() - 1), s.z(0, -s.walk() - 1)), road = s.walk() > 0 ? s.walkY(s.walk()) : s.deckY();
                assertTrue(Math.abs(land - road) <= 2, "種子 " + seed + " 棧橋要接得上岸：路面 " + road + " 地面 " + land + " " + s);
                for (int i = 1; i <= s.walk(); i++) assertTrue(Math.abs(s.walkY(i) - (i == 1 ? s.deckY() : s.walkY(i - 1))) <= 1, "棧橋每格最多升一階");
            }
        }
    }

    @Test
    void onlyHarborHasPort() {
        assertTrue(HarborPort.sites(BRMapLayout.rollPlan(BRMapPresets.byDisplayName("萬象大陸"), 1, 0, 0)).isEmpty());
    }

    @Test
    void coordinatesRoundTripInEveryTurn() {
        for (int turn = 0; turn < 8; turn++) {
            HarborPort.Site s = new HarborPort.Site(100, -40, turn, 62, 12, 3, 1, 90, 15);
            for (int u = -20; u <= 20; u += 7) for (int v = -12; v <= 20; v += 5) {
                assertEquals(u, s.u(s.x(u, v), s.z(u, v)));
                assertEquals(v, s.v(s.x(u, v), s.z(u, v)));
            }
            assertTrue(s.covers(s.x(0, -12), s.z(0, -12), 0));
            assertFalse(s.covers(s.x(5, -12), s.z(5, -12), 0));
            assertTrue(s.covers(s.x(19, 18), s.z(19, 18), 0));
        }
    }

    @Test
    void routeStartsAtSeaAndEndsBerthed() {
        for (int side = -1; side <= 1; side += 2) {
            HarborPort.Pose in = HarborPort.pose(side, 90, 15, 1, false), out = HarborPort.pose(side, 90, 15, 0, true);
            assertEquals(0, in.u(), 1e-9);
            assertEquals(0, in.v(), 1e-9);
            assertEquals(-side, in.hu(), 1e-9);
            assertEquals(in.u(), out.u(), 1e-9);
            assertEquals(in.hu(), out.hu(), 1e-9, "進港停妥與離港起步的船頭方向要相同");
            assertEquals(side * 90, HarborPort.pose(side, 90, 15, 0, false).u(), 1e-9);
            assertEquals(-side * 90, HarborPort.pose(side, 90, 15, 1, true).u(), 1e-9);
        }
    }

    private static long key(HarborWorks.Cell c) { return ((long) (c.u() + 100) << 20) | ((c.y() + 100) << 10) | (c.v() + 100); }

    @Test
    void shipFitsBerthAndNothingOverlaps() {
        Set<Long> quay = new HashSet<>();
        for (HarborWorks.Cell c : HarborWorks.quay()) quay.add(key(c));
        for (int side = -1; side <= 1; side += 2) {
            Set<Long> ship = new HashSet<>();
            for (HarborWorks.Cell c : HarborWorks.ship(side)) {
                assertTrue(ship.add(key(c)), "船的方塊不可重複");
                assertFalse(quay.contains(key(c)), "船和碼頭重疊 " + c);
                assertTrue(Math.abs(c.u()) <= HarborPort.SHIP_LEN && Math.abs(c.v() - HarborPort.SHIP_V) <= HarborPort.SHIP_HALF, c.toString());
                assertTrue(c.y() < HarborWorks.BEAM_Y - 1, "船不可高過吊臂軌道");
            }
            for (int i = 0; i < HarborWorks.MAX_CONTAINERS; i++) {
                for (HarborWorks.Cell c : HarborWorks.supply(side, i)) {
                    assertTrue(ship.add(key(c)), "貨櫃和船或別的貨櫃重疊：第 " + i + " 個 " + c);
                    // 吊運路徑（高度 HIGH_Y）與卸貨位置都不可以撞到支架
                    for (int v = HarborWorks.DROP_V - 1; v <= HarborPort.SHIP_V + 1; v++) {
                        assertFalse(quay.contains(key(new HarborWorks.Cell(c.u(), HarborWorks.HIGH_Y + c.y() - HarborWorks.BOX_Y, v, c.part()))), "吊運路徑被擋：u=" + c.u() + " v=" + v);
                    }
                    assertFalse(quay.contains(key(new HarborWorks.Cell(c.u(), c.y(), HarborWorks.DROP_V, c.part()))));
                }
            }
            // 甲板靠碼頭側的缺口：人可以直接走上船
            for (int u = -5; u <= 5; u++) assertFalse(ship.contains(key(new HarborWorks.Cell(u, 3, 10, null))));
        }
    }

    /** 掉進水裡的人要爬得回來：爬梯每一格背後都有實心方塊、不和船或碼頭重疊，從水面下連到路面。 */
    @Test
    void laddersReachTheDeckFromTheWater() {
        Set<Long> quay = new HashSet<>();
        for (HarborWorks.Cell c : HarborWorks.quay()) assertTrue(quay.add(key(c)), "碼頭方塊不可重複 " + c);
        Set<Long> ship = new HashSet<>();
        for (int side = -1; side <= 1; side += 2) for (HarborWorks.Cell c : HarborWorks.ship(side)) ship.add(key(c));
        Set<Long> rungs = new HashSet<>();
        for (HarborWorks.Rung r : HarborWorks.ladders()) {
            long k = key(new HarborWorks.Cell(r.u(), r.y(), r.v(), null));
            assertTrue(rungs.add(k));
            assertFalse(quay.contains(k) || ship.contains(k), "爬梯位置被占用 " + r);
            assertTrue(quay.contains(key(new HarborWorks.Cell(r.u() - r.du(), r.y(), r.v() - r.dv(), null))), "爬梯背後是空的 " + r);
        }
        for (HarborWorks.Rung r : HarborWorks.ladders()) for (int y = -1; y <= HarborPort.DECK; y++) assertTrue(rungs.contains(key(new HarborWorks.Cell(r.u(), y, r.v(), null))));
    }

    @Test
    void craneMovesContinuouslyAndDropsEveryContainer() {
        for (int side = -1; side <= 1; side += 2) for (int n = 1; n <= HarborWorks.MAX_CONTAINERS; n++) {
            int picks = 0, drops = 0;
            HarborWorks.Crane last = HarborWorks.crane(side, n, 0);
            for (int t = 1; t <= n * HarborWorks.CYCLE + 80; t++) {
                HarborWorks.Crane c = HarborWorks.crane(side, n, t);
                assertTrue(Math.abs(c.u() - last.u()) < 1.2 && Math.abs(c.v() - last.v()) < 1.2 && Math.abs(c.y() - last.y()) < 1.2, "吊臂瞬移 t=" + t + " " + last + " → " + c);
                if (HarborWorks.picksAt(t, n) >= 0) { picks++; assertTrue(c.box()); assertEquals(HarborPort.SHIP_V, c.v(), 1e-9); assertEquals(HarborWorks.BOX_Y, c.y(), 1e-9); }
                if (HarborWorks.dropsAt(t, n) >= 0) { drops++; assertFalse(c.box()); assertEquals(HarborWorks.DROP_V, c.v(), 1e-9); assertEquals(HarborWorks.BOX_Y, c.y(), 1e-9); }
                last = c;
            }
            assertEquals(n, picks);
            assertEquals(n, drops);
        }
    }
}
