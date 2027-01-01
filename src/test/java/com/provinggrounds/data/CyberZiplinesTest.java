package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 霓虹深城滑索：每個種子都有線、端點成對不重複、線不穿大樓與天橋、吊臂在大樓外、施工放出馬達座。 */
class CyberZiplinesTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void ziplinesAreClearAndPaired() {
        Preset neon = BRMapPresets.byKeyOrSize("neon");
        int total = 0, roofRoof = 0, roofGround = 0;
        for (int s = 0; s < 6; s++) {
            Preset p = neon.withSeed(77L * s + 11);
            Plan plan = BRMapLayout.rollPlan(p, p.seed(), 5000, 5000);
            List<PlacedBuilding> bs = plan.buildings;
            List<CyberSkybridges.Bridge> bridges = CyberSkybridges.plan(bs, plan.centerX, plan.centerZ, p.radius() - 14.0);
            List<CyberZiplines.Line> lines = CyberZiplines.plan(bs, bridges, plan.altars, plan.centerX, plan.centerZ,
                p.radius() - 14.0, (x, z) -> 70);
            assertFalse(lines.isEmpty(), p.key() + " seed " + s + " 沒有滑索");
            Set<Long> anchors = new HashSet<>();
            for (CyberZiplines.Line l : lines) {
                total++;
                assertTrue(l.a().roof(), "每條線的 a 端都在屋頂");
                if (l.b().roof()) roofRoof++; else roofGround++;
                for (CyberZiplines.End e : new CyberZiplines.End[] { l.a(), l.b() }) {
                    assertTrue(anchors.add(e.pos().asLong()), "馬達座位置重複 " + e.pos());
                    if (e.roof()) {
                        // 吊臂真的從某棟樓的外牆接出去
                        assertTrue(bs.stream().anyMatch(b -> {
                            int[] o = CyberSkybridges.walls(b);
                            return e.nx() > 0 ? e.edgeX() == o[1] : e.nx() < 0 ? e.edgeX() == o[0] : e.nz() > 0 ? e.edgeZ() == o[3] : e.edgeZ() == o[2];
                        }), "吊臂沒接到外牆 " + e);
                        // 馬達座在所屬大樓之外
                        for (PlacedBuilding b : bs) {
                            boolean inside = e.x() >= b.minX() && e.x() <= b.maxX() && e.z() >= b.minZ() && e.z() <= b.maxZ();
                            assertFalse(inside, "吊臂馬達座在大樓內 " + e.pos());
                        }
                    }
                    assertTrue(Math.hypot(e.x() - plan.centerX, e.z() - plan.centerZ) <= p.radius() - 14.0 + 0.5, "超出地圖範圍");
                }
                double h = Math.hypot(l.b().x() - l.a().x(), l.b().z() - l.a().z());
                assertTrue(h >= 15, "線太短 " + h);
            }
            // 施工：兩端都放出馬達座
            Set<String> placed = new HashSet<>();
            CyberZiplines.build((x, y, z, b) -> { if (b == Blocks.BEACON) placed.add(x + "," + y + "," + z); }, lines, Blocks.BEACON);
            assertEquals(lines.size() * 2, placed.size(), "馬達座數量不對");
            // 門型固定架：馬達座正下方兩格淨空（站人）、腳下有地板、左右柱子、頂上橫樑
            java.util.Map<String, net.minecraft.world.level.block.Block> w = new java.util.HashMap<>();
            CyberZiplines.build((x, y, z, b) -> w.put(x + "," + y + "," + z, b), lines, Blocks.BEACON);
            for (CyberZiplines.Line l : lines) {
                for (CyberZiplines.End e : new CyberZiplines.End[] { l.a(), l.b() }) {
                    int nx = e.nx(), nz = e.nz(), base = e.baseY();
                    assertEquals(base + CyberZiplines.POLE, e.y(), "馬達座高度");
                    for (int lat = -1; lat <= 1; lat++) {
                        int x = e.x() - nz * lat, z = e.z() + nx * lat;
                        assertTrue(isAir(w.get(x + "," + (base + 1) + "," + z)), "站立空間被擋住 " + e.pos());
                        assertTrue(isAir(w.get(x + "," + (base + 2) + "," + z)), "頭頂空間被擋住 " + e.pos());
                        assertTrue(w.get(x + "," + base + "," + z) != null && !isAir(w.get(x + "," + base + "," + z)), "沒有地板 " + e.pos());
                        assertTrue(w.get(x + "," + (base + 3) + "," + z) != null && !isAir(w.get(x + "," + (base + 3) + "," + z)), "沒有橫樑 " + e.pos());
                    }
                    for (int side = -1; side <= 1; side += 2) {
                        int x = e.x() - nz * side * CyberZiplines.POST, z = e.z() + nx * side * CyberZiplines.POST;
                        for (int y = base + 1; y <= base + 3; y++) assertTrue(!isAir(w.get(x + "," + y + "," + z)), "缺柱子 " + e.pos());
                    }
                }
            }
        }
        System.out.println("ZIPLINES total over 6 seeds = " + total + "（屋頂對屋頂 " + roofRoof + "、屋頂對地面 " + roofGround + "）");
        assertTrue(total >= 18, "6 個種子只有 " + total + " 條滑索，太少");
    }

    private static boolean isAir(net.minecraft.world.level.block.Block b) { return b == null || b == Blocks.AIR; }
}
