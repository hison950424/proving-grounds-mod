package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: ObsidianBunkerBlueprintTest.java
 * 目的: 驗證室內近距團隊地圖「黑曜地堡」藍圖的封閉性、零木箱、走道寬度、掩體密度、
 *       全部重生點／佔點據點安全空間，以及 3D BFS（屏障關閉隔離、開啟全圖連通）。
 */
class ObsidianBunkerBlueprintTest {

    @Test
    void outerShellIsSealedAndZeroWoodenChestsOrBarrels() throws IOException {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        var g = b.grid;
        for (int x = 0; x < ObsidianBunkerBlueprint.WIDTH; x++) {
            for (int y = 0; y < ObsidianBunkerBlueprint.HEIGHT; y++) {
                assertEquals(ObsidianBunkerBlueprint.Cell.WALL_OUTER, g[x][y][0], "北外牆應完全密封");
                assertEquals(ObsidianBunkerBlueprint.Cell.WALL_OUTER, g[x][y][ObsidianBunkerBlueprint.DEPTH - 1], "南外牆應完全密封");
            }
        }
        for (int z = 0; z < ObsidianBunkerBlueprint.DEPTH; z++) {
            for (int y = 0; y < ObsidianBunkerBlueprint.HEIGHT; y++) {
                assertEquals(ObsidianBunkerBlueprint.Cell.WALL_OUTER, g[0][y][z], "西外牆應完全密封");
                assertEquals(ObsidianBunkerBlueprint.Cell.WALL_OUTER, g[ObsidianBunkerBlueprint.WIDTH - 1][y][z], "東外牆應完全密封");
            }
        }
        for (int x = 0; x < ObsidianBunkerBlueprint.WIDTH; x++) {
            for (int z = 0; z < ObsidianBunkerBlueprint.DEPTH; z++) {
                assertEquals(ObsidianBunkerBlueprint.Cell.WALL_OUTER, g[x][ObsidianBunkerBlueprint.HEIGHT - 1][z], "屋頂應完全密封");
            }
        }

        for (String name : List.of("ArenaMapGenerator.java", "ObsidianBunkerBlueprint.java")) {
            Path p = Paths.get("src", "main", "java", "com", "provinggrounds", "modes", "arena", name);
            assertTrue(Files.exists(p), "找不到原始碼: " + p);
            String src = Files.readString(p);
            assertFalse(src.contains("Blocks.CHEST"), name + " 不得使用 Blocks.CHEST");
            assertFalse(src.contains("Blocks.TRAPPED_CHEST"), name + " 不得使用 Blocks.TRAPPED_CHEST");
            assertFalse(src.contains("Blocks.BARREL"), name + " 不得使用 Blocks.BARREL");
        }
    }

    @Test
    void allSpawnsStandOnWalkableFloorWithHeadroom() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        assertEquals(3, b.redSpawns.size(), "紅隊應有 3 個重生點");
        assertEquals(3, b.blueSpawns.size(), "藍隊應有 3 個重生點");
        assertEquals(6, b.barriers.size(), "紅藍基地應合計 6 道出口屏障");
        assertTrue(b.gkSpawns.size() >= 40, "槍王重生點數量不足: " + b.gkSpawns.size());

        verifySpawns("紅隊", b.grid, b.redSpawns);
        verifySpawns("藍隊", b.grid, b.blueSpawns);
        verifySpawns("槍王", b.grid, b.gkSpawns);
    }

    private static void verifySpawns(String label, ObsidianBunkerBlueprint.Cell[][][] g,
                                     List<ObsidianBunkerBlueprint.LocalSpawn> spawns) {
        for (var s : spawns) {
            int x = (int) Math.floor(s.x());
            int y = (int) Math.floor(s.y());
            int z = (int) Math.floor(s.z());
            assertTrue(x >= 1 && x < ObsidianBunkerBlueprint.WIDTH - 1
                    && y >= 1 && y < ObsidianBunkerBlueprint.HEIGHT - 2
                    && z >= 1 && z < ObsidianBunkerBlueprint.DEPTH - 1,
                label + "重生點超出界線: " + s);
            assertTrue(g[x][y - 1][z].isWalkableFloor(),
                label + "重生點腳下不是可站立地板: " + s + " -> " + g[x][y - 1][z]);
            assertEquals(ObsidianBunkerBlueprint.Cell.AIR, g[x][y][z],
                label + "重生點腳部不是空氣: " + s);
            assertEquals(ObsidianBunkerBlueprint.Cell.AIR, g[x][y + 1][z],
                label + "重生點頭部不是空氣: " + s);
        }
    }

    @Test
    void domPointsValidAndSafeFromAntiCampZones() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        assertEquals(3, b.domPoints.size(), "應有 A/B/C 三個佔點據點");

        for (var pt : b.domPoints) {
            int walkableInZone = 0;
            for (int x = pt.fx0(); x <= pt.fx1(); x++) {
                for (int z = pt.fz0(); z <= pt.fz1(); z++) {
                    if (b.grid[x][pt.cy()][z].isWalkableFloor()
                            && b.grid[x][pt.cy() + 1][z] == ObsidianBunkerBlueprint.Cell.AIR
                            && b.grid[x][pt.cy() + 2][z] == ObsidianBunkerBlueprint.Cell.AIR) {
                        walkableInZone++;
                    }
                }
            }
            assertTrue(walkableInZone >= 16, "據點 " + pt.name() + " 可站立空間過小: " + walkableInZone);

            for (var rs : b.redSpawns) {
                double d = Math.hypot(rs.x() - pt.cx(), rs.z() - pt.cz());
                assertTrue(d > ObsidianBunkerBlueprint.ANTI_CAMP_RADIUS + pt.radius(),
                    "據點 " + pt.name() + " 離紅隊基地過近: " + d);
            }
            for (var bs : b.blueSpawns) {
                double d = Math.hypot(bs.x() - pt.cx(), bs.z() - pt.cz());
                assertTrue(d > ObsidianBunkerBlueprint.ANTI_CAMP_RADIUS + pt.radius(),
                    "據點 " + pt.name() + " 離藍隊基地過近: " + d);
            }
        }
    }

    @Test
    void barriersSealBasesAndOpeningBarriersConnectsEverySpawnAndDomPoint() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        var r0 = b.redSpawns.get(0);
        var b0 = b.blueSpawns.get(0);

        // 1. 屏障關閉：紅藍雙方都不能離開各自基地抵達任何據點或對方基地
        boolean[][][] redClosed = bfs(b, (int) Math.floor(r0.x()), (int) Math.floor(r0.y()), (int) Math.floor(r0.z()), true);
        boolean[][][] blueClosed = bfs(b, (int) Math.floor(b0.x()), (int) Math.floor(b0.y()), (int) Math.floor(b0.z()), true);
        assertFalse(redClosed[(int) Math.floor(b0.x())][(int) Math.floor(b0.y())][(int) Math.floor(b0.z())],
            "屏障關閉時紅隊不應能走到藍隊重生點");
        assertFalse(blueClosed[(int) Math.floor(r0.x())][(int) Math.floor(r0.y())][(int) Math.floor(r0.z())],
            "屏障關閉時藍隊不應能走到紅隊重生點");
        for (var pt : b.domPoints) {
            assertFalse(reachesPoint(redClosed, pt), "屏障關閉時紅隊不應能走到據點 " + pt.name());
            assertFalse(reachesPoint(blueClosed, pt), "屏障關閉時藍隊不應能走到據點 " + pt.name());
        }

        // 2. 屏障開啟：從紅隊重生點可走到藍隊基地、三個據點以及全部槍王重生點（含 2F）
        boolean[][][] open = bfs(b, (int) Math.floor(r0.x()), (int) Math.floor(r0.y()), (int) Math.floor(r0.z()), false);
        for (var s : b.redSpawns) {
            assertTrue(open[(int) Math.floor(s.x())][(int) Math.floor(s.y())][(int) Math.floor(s.z())],
                "應可走到紅隊重生點 " + s);
        }
        for (var s : b.blueSpawns) {
            assertTrue(open[(int) Math.floor(s.x())][(int) Math.floor(s.y())][(int) Math.floor(s.z())],
                "應可走到藍隊重生點 " + s);
        }
        for (var pt : b.domPoints) {
            assertTrue(reachesPoint(open, pt), "屏障開啟後應可走到據點 " + pt.name());
        }
        for (var gk : b.gkSpawns) {
            assertTrue(open[(int) Math.floor(gk.x())][(int) Math.floor(gk.y())][(int) Math.floor(gk.z())],
                "應可走到槍王重生點（含 2F）: " + gk);
        }
    }

    /** 使用者的建築通則：室內越寬掩體要越多。寬敞處（落在 5×5 沒有牆的範圍裡）任何可站位置 3 格內都要有掩體。 */
    @Test
    void wideSpacesAlwaysHaveCoverNearby() {
        var g = ObsidianBunkerBlueprint.build().grid;
        java.util.Set<String> bad = new java.util.TreeSet<>();
        for (int y : new int[] { ObsidianBunkerBlueprint.LOWER, ObsidianBunkerBlueprint.UPPER })
            for (int x = 1; x + 5 < ObsidianBunkerBlueprint.WIDTH; x++) for (int z = 1; z + 5 < ObsidianBunkerBlueprint.DEPTH; z++) {
                boolean wall = false;
                for (int i = 0; i < 25 && !wall; i++) {
                    var c = g[x + i % 5][y + 1][z + i / 5];
                    wall = !c.isPassable() && !c.isCover();
                }
                for (int i = 0; i < 25 && !wall; i++) {
                    int px = x + i % 5, pz = z + i / 5;
                    if (g[px][y][pz] == ObsidianBunkerBlueprint.Cell.AIR && g[px][y - 1][pz].isWalkableFloor() && !coverNear(g, px, y, pz, 3)) bad.add(px + "," + y + "," + pz);
                }
            }
        assertTrue(bad.isEmpty(), "寬敞處 3 格內沒有掩體：" + bad);
    }

    private static boolean coverNear(ObsidianBunkerBlueprint.Cell[][][] g, int x, int y, int z, int r) {
        for (int i = Math.max(0, x - r); i <= Math.min(ObsidianBunkerBlueprint.WIDTH - 1, x + r); i++)
            for (int k = Math.max(0, z - r); k <= Math.min(ObsidianBunkerBlueprint.DEPTH - 1, z + r); k++) if (g[i][y][k].isCover()) return true;
        return false;
    }

    /** 走得到的地方只能放掩體，走道與掩體旁至少 2 格寬；全圖每一格都走得到，夠亮。 */
    @Test
    void onlyCoversInsideAndNothingBlocksTheWay() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        var g = b.grid;
        var r0 = b.redSpawns.get(0);
        boolean[][][] open = bfs(b, (int) r0.x(), (int) r0.y(), (int) r0.z(), false);
        int[][][] light = ObsidianBunkerBlueprint.blockLight(g);
        boolean[][][] none = new boolean[ObsidianBunkerBlueprint.WIDTH][ObsidianBunkerBlueprint.HEIGHT][ObsidianBunkerBlueprint.DEPTH];
        List<String> bad = new java.util.ArrayList<>();
        int covers = 0;
        for (int x = 1; x < ObsidianBunkerBlueprint.WIDTH - 1; x++) for (int z = 1; z < ObsidianBunkerBlueprint.DEPTH - 1; z++) for (int y = 1; y < 10; y++) {
            if (canStandAt(g, none, x, y, z)) {
                if (!open[x][y][z]) bad.add("走不到 " + x + "," + y + "," + z);
                if (g[x][y][z] == ObsidianBunkerBlueprint.Cell.AIR && light[x][y][z] < ObsidianBunkerBlueprint.MIN_LIGHT) bad.add("太暗 " + x + "," + y + "," + z);
            }
            // 走道至少 2 格寬：每一格走道都要屬於某個 2×2 的淨空，掩體旁邊也不可以留 1 格窄縫
            if ((y == ObsidianBunkerBlueprint.LOWER || y == ObsidianBunkerBlueprint.UPPER) && canStandAt(g, none, x, y, z)) {
                boolean wide = false;
                for (int i = 0; i < 4 && !wide; i++) {
                    wide = true;
                    for (int k = 0; k < 4; k++) {
                        int px = x - i % 2 + k % 2, pz = z - i / 2 + k / 2;
                        wide &= g[px][y][pz].isPassable() && g[px][y + 1][pz].isPassable();
                    }
                }
                if (!wide) bad.add("只有 1 格寬 " + x + "," + y + "," + z);
            }
            if (!g[x][y][z].isCover() || g[x][y - 1][z].isCover()) continue;
            covers++;
        }
        assertTrue(bad.isEmpty(), bad.toString());
        assertTrue(covers >= 100, "掩體太少：" + covers);
    }

    /** 東西兩半完全鏡射，兩隊條件相同。 */
    @Test
    void eastMirrorsWest() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        int w = ObsidianBunkerBlueprint.WIDTH;
        for (int x = 0; x < w / 2; x++) for (int y = 0; y < ObsidianBunkerBlueprint.HEIGHT; y++) for (int z = 0; z < ObsidianBunkerBlueprint.DEPTH; z++)
            assertEquals(b.grid[x][y][z].mirrored(), b.grid[w - 1 - x][y][z], "不對稱 " + x + "," + y + "," + z);
        for (int i = 0; i < 3; i++) {
            assertEquals(w - b.redSpawns.get(i).x(), b.blueSpawns.get(i).x(), 1e-9);
            assertEquals(b.redSpawns.get(i).z(), b.blueSpawns.get(i).z(), 1e-9);
        }
    }

    @Test
    void upperFloorIsReachableOnFoot() {
        ObsidianBunkerBlueprint.Built b = ObsidianBunkerBlueprint.build();
        var r0 = b.redSpawns.get(0);
        boolean[][][] open = bfs(b, (int) r0.x(), (int) r0.y(), (int) r0.z(), false);
        for (int[] p : new int[][] { { 36, 5, 16 }, { 42, 5, 21 }, { 42, 5, 27 }, { 21, 5, 32 }, { 42, 5, 37 }, { 42, 5, 43 }, { 36, 5, 48 } })
            assertTrue(open[p[0]][p[1]][p[2]], "二樓走不到 " + java.util.Arrays.toString(p));
    }

    private static boolean reachesPoint(boolean[][][] vis, ObsidianBunkerBlueprint.LocalPoint pt) {
        for (int x = pt.fx0(); x <= pt.fx1(); x++) {
            for (int z = pt.fz0(); z <= pt.fz1(); z++) {
                if (vis[x][pt.cy() + 1][z]) return true;
            }
        }
        return false;
    }

    private static boolean[][][] bfs(ObsidianBunkerBlueprint.Built b, int sx, int sy, int sz, boolean withBarriers) {
        boolean[][][] barrierMask = new boolean[ObsidianBunkerBlueprint.WIDTH][ObsidianBunkerBlueprint.HEIGHT][ObsidianBunkerBlueprint.DEPTH];
        if (withBarriers) {
            for (var box : b.barriers) {
                for (int x = Math.min(box.x0(), box.x1()); x <= Math.max(box.x0(), box.x1()); x++) {
                    for (int y = Math.min(box.y0(), box.y1()); y <= Math.max(box.y0(), box.y1()); y++) {
                        for (int z = Math.min(box.z0(), box.z1()); z <= Math.max(box.z0(), box.z1()); z++) {
                            barrierMask[x][y][z] = true;
                        }
                    }
                }
            }
        }
        boolean[][][] vis = new boolean[ObsidianBunkerBlueprint.WIDTH][ObsidianBunkerBlueprint.HEIGHT][ObsidianBunkerBlueprint.DEPTH];
        ArrayDeque<int[]> q = new ArrayDeque<>();
        if (canStandAt(b.grid, barrierMask, sx, sy, sz)) {
            vis[sx][sy][sz] = true;
            q.add(new int[] { sx, sy, sz });
        }
        int[][] dirs = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            int x = cur[0], y = cur[1], z = cur[2];
            for (int[] d : dirs) {
                int nx = x + d[0], nz = z + d[1];
                if (nx < 1 || nx >= ObsidianBunkerBlueprint.WIDTH - 1 || nz < 1 || nz >= ObsidianBunkerBlueprint.DEPTH - 1) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = y + dy;
                    if (ny < 1 || ny >= ObsidianBunkerBlueprint.HEIGHT - 2) continue;
                    if (vis[nx][ny][nz]) continue;
                    if (!canStandAt(b.grid, barrierMask, nx, ny, nz)) continue;
                    // 上下 1 格台階時也確認頭頂不會撞到原本這格的天花板
                    if (dy == 1 && !passable(b.grid, barrierMask, x, y + 2, z)) continue;
                    if (dy == -1 && !passable(b.grid, barrierMask, nx, ny + 2, nz)) continue;
                    vis[nx][ny][nz] = true;
                    q.add(new int[] { nx, ny, nz });
                }
            }
        }
        return vis;
    }

    private static boolean canStandAt(ObsidianBunkerBlueprint.Cell[][][] g, boolean[][][] bar, int x, int y, int z) {
        return g[x][y - 1][z].isWalkableFloor()
            && passable(g, bar, x, y, z)
            && passable(g, bar, x, y + 1, z);
    }

    private static boolean passable(ObsidianBunkerBlueprint.Cell[][][] g, boolean[][][] bar, int x, int y, int z) {
        return !bar[x][y][z] && g[x][y][z].isPassable();
    }
}
