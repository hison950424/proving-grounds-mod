package com.provinggrounds.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 霓虹深城天橋：每個種子都要有橋、橋不穿建築、兩端接在牆的門位上、橋面連續且頭頂淨空。 */
class CyberSkybridgesTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static long k(int x, int y, int z) {
        return ((long) x * 73856093L) ^ ((long) y * 19349663L) ^ ((long) z * 83492791L);
    }

    @Test
    void bridgesConnectGatesAndStayClearOfBuildings() {
        Preset neon = BRMapPresets.byKeyOrSize("neon");
        int totalBridges = 0;
        for (int s = 0; s < 6; s++) {
            Preset p = neon.withSeed(77L * s + 11);
            Plan plan = BRMapLayout.rollPlan(p, p.seed(), 5000, 5000);
            List<PlacedBuilding> bs = plan.buildings;
            List<CyberSkybridges.Bridge> bridges = CyberSkybridges.plan(bs, plan.centerX, plan.centerZ, p.radius() - 14.0);
            totalBridges += bridges.size();
            Map<Long, Block> w = new HashMap<>();
            CyberSkybridges.build((x, y, z, b) -> w.put(k(x, y, z), b), bridges, bs);
            for (CyberSkybridges.Bridge br : bridges) {
                assertEquals(2, br.gates().size());
                for (CyberSkybridges.Gate g : br.gates()) {
                    // 門位在某棟大樓的外牆上，且那一面不是內縮的
                    boolean onWall = false;
                    for (PlacedBuilding b : bs) {
                        int[] o = CyberSkybridges.walls(b);
                        if (g.alongX() && (g.wallX() == o[1] || g.wallX() == o[0]) && g.wallZ() == (b.minZ() + b.maxZ()) / 2) onWall = true;
                        if (!g.alongX() && (g.wallZ() == o[3] || g.wallZ() == o[2]) && g.wallX() == (b.minX() + b.maxX()) / 2) onWall = true;
                    }
                    assertTrue(onWall, p.key() + " 橋的開口不在建築外牆中央 " + g);
                    // 從外牆走到橋面中途不能有缺口（佔地盒與外牆之間那 1～2 格）
                    for (int q = 1; q <= g.gap() + 1; q++) {
                        int x = g.wallX() + (g.alongX() ? g.out() * q : 0), z = g.wallZ() + (g.alongX() ? 0 : g.out() * q);
                        assertTrue(w.containsKey(k(x, br.deckY(), z)), "橋面沒接到外牆 " + x + "," + z);
                        assertEquals(Blocks.AIR, w.get(k(x, br.deckY() + 1, z)), "橋頭被擋 " + x + "," + z);
                    }
                    for (int d = -2; d <= 2; d++) {
                        int x = g.alongX() ? g.wallX() : g.wallX() + d, z = g.alongX() ? g.wallZ() + d : g.wallZ();
                        for (int y = br.deckY() + 1; y <= br.deckY() + 3; y++) {
                            assertEquals(Blocks.AIR, w.get(k(x, y, z)), "開口沒打通 " + x + "," + y + "," + z);
                        }
                    }
                }
                for (int[] c : br.center()) {
                    assertTrue(w.containsKey(k(c[0], br.deckY(), c[1])), "橋面斷了 " + c[0] + "," + c[1]);
                    assertEquals(Blocks.AIR, w.get(k(c[0], br.deckY() + 2, c[1])), "橋中心頭頂被擋");
                    for (PlacedBuilding b : bs) {
                        assertFalse(c[0] >= b.minX() && c[0] <= b.maxX() && c[1] >= b.minZ() && c[1] <= b.maxZ(), "橋穿過建築");
                    }
                }
            }
        }
        assertTrue(totalBridges >= 6, "6 個種子只有 " + totalBridges + " 條橋，太少");
        System.out.println("SKYBRIDGES total over 6 seeds = " + totalBridges);
    }
}
