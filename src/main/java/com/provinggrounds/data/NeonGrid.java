package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapPresets.DistrictDef;
import com.provinggrounds.data.BRMapPresets.Preset;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 檔案: NeonGrid.java
 * 目的: 霓虹深城的棋盤式街廓（現代城市）。純規則，不碰 Minecraft 方塊，同一份預設永遠算出同一個結果：
 *   - 6×6 個街廓（36 格）：32 棟高樓＋4 座祭壇廣場（祭壇放在四個角落街區最外側那一格）；
 *   - 街道：中央十字大道（寬 9，有中線）＋外圍環道（寬 7，有中線）＋其餘次要街道（寬 5），全部筆直、等寬；
 *   - 街廓大小依實際建築量身決定（同一欄等寬、同一列等深），建築置中、朝向中心，
 *     用簡單的爬山法挑「每棟樓的朝向（影響佔地盒長寬）與同一區內的格子分配」，讓整座城盡量緊湊；
 *   - 座標以中央十字大道的交叉點為原點（相對座標），呼叫端再平移到地圖中心。
 * 9 個城區（3×3 的大街區，每區 2×2 格）：四個角落的城區只有 3 棟樓，各留一格做祭壇廣場。
 */
final class NeonGrid {

    private NeonGrid() {}

    static final int N = 6;
    /** 相鄰街廓佔地盒之間的距離＝路寬＋兩側各留 1 格：次要街道、中央大道、外圍環道。 */
    static final int GAP_STREET = 7, GAP_AVENUE = 11, GAP_RING = 9;
    /** 路面半寬（路寬 = 2 × 半寬 + 1）。 */
    static final int HALF_STREET = 2, HALF_AVENUE = 4, HALF_RING = 3;
    /** 祭壇廣場的街廓大小（需容納廣場範圍）。 */
    static final int PLAZA = 33;
    /** 大道往外延伸到離地圖邊緣幾格。 */
    static final int ARM_MARGIN = 14;
    /** 建築與祭壇離地圖中心最遠不超過「半徑減這個數」（與 BRMapLayout.CIRCLE_MARGIN 相同）。 */
    static final int EDGE_MARGIN = 16;

    /** 一格街廓（相對座標，含兩端）。 */
    record Lot(int col, int row, int x0, int x1, int z0, int z1) {
        int cx() { return (x0 + x1) / 2; }

        int cz() { return (z0 + z1) / 2; }
    }

    /** 一棟樓：相對座標的原點、佔地盒、朝向與所屬城區編號。 */
    record Tower(int district, String id, Lot lot, int originX, int originZ, Direction facing, int minX, int maxX, int minZ, int maxZ) {}

    /** 整座城：樓、祭壇廣場中心、街道中心線（xs／zs 各 7 條，k＝0 與 6 是外圍環道，3 是大道）。 */
    record Layout(List<Tower> towers, List<Lot> plazas, int[] xs, int[] zs, int[] districtOfMacro, List<int[]> macroRects, boolean fits) {}

    private static final Map<String, Layout> CACHE = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Layout> eldest) { return size() > 6; }
    };

    /** 預設的城區位置（arrangeNeon 放的 −85／0／85）換成 3×3 大街區的編號 0～2。 */
    static int macroOf(int rel) { return rel < -42 ? 0 : rel > 42 ? 2 : 1; }

    static synchronized Layout layout(Preset p) {
        String key = p.key() + ":" + p.seed();
        Layout l = CACHE.get(key);
        if (l == null) {
            l = solve(p);
            CACHE.put(key, l);
        }
        return l;
    }

    // ── 佔地盒尺寸 ───────────────────────────────────────────────────────

    /** 朝向南北（orient 0）或東西（orient 1）時佔地盒的 { 東西長, 南北長 }。 */
    static int[] boxSize(BuildingBlueprint bp, int orient) {
        int[] b = BRMapLayout.footprint(bp.width(), bp.depth(), 0, 0, orient == 0 ? Direction.NORTH : Direction.EAST);
        return new int[] { b[1] - b[0] + 1, b[3] - b[2] + 1 };
    }

    // ── 求解 ─────────────────────────────────────────────────────────────

    private static final class State {
        /** cell[col][row]：放哪棟樓（藍圖 ID），祭壇廣場是 null。 */
        final String[][] id = new String[N][N];
        final int[][] orient = new int[N][N];
        final int[][] district = new int[N][N];
        final boolean[][] plaza = new boolean[N][N];
        final BuildingBlueprint[][] bp = new BuildingBlueprint[N][N];

        State copy() {
            State s = new State();
            for (int c = 0; c < N; c++) {
                s.id[c] = id[c].clone();
                s.orient[c] = orient[c].clone();
                s.district[c] = district[c].clone();
                s.plaza[c] = plaza[c].clone();
                s.bp[c] = bp[c].clone();
            }
            return s;
        }

        int[] widths() {
            int[] w = new int[N];
            for (int c = 0; c < N; c++) {
                for (int r = 0; r < N; r++) w[c] = Math.max(w[c], plaza[c][r] ? PLAZA : boxSize(bp[c][r], orient[c][r])[0]);
            }
            return w;
        }

        int[] depths() {
            int[] d = new int[N];
            for (int r = 0; r < N; r++) {
                for (int c = 0; c < N; c++) d[r] = Math.max(d[r], plaza[c][r] ? PLAZA : boxSize(bp[c][r], orient[c][r])[1]);
            }
            return d;
        }

        double cost() {
            int s = 0;
            for (int v : widths()) s += v;
            for (int v : depths()) s += v;
            return s;
        }
    }

    private static Layout solve(Preset p) {
        List<DistrictDef> ds = p.districts();
        long seed = p.seed();
        State best = null;
        double bestCost = Double.MAX_VALUE;
        boolean bestFits = false;
        for (int attempt = 0; attempt < 12; attempt++) {
            State s = initial(ds, new Random(seed * 31 + attempt * 0x9E3779B97F4A7C15L));
            Random rnd = new Random(seed ^ (0xA5A5L + attempt * 7919L));
            double cost = score(p, s);
            for (int step = 0; step < 1500; step++) {
                State t = s.copy();
                mutate(t, rnd);
                double c2 = score(p, t);
                if (c2 <= cost) {
                    s = t;
                    cost = c2;
                }
            }
            boolean fits = maxCornerRadius(build(p, s)) <= p.radius() - EDGE_MARGIN;
            if (best == null || (fits && !bestFits) || (fits == bestFits && cost < bestCost)) {
                best = s;
                bestCost = cost;
                bestFits = fits;
            }
            if (bestFits && attempt >= 3) break;
        }
        return build(p, best);
    }

    /** 總長度加上超出地圖範圍的重罰（最遠角超過半徑減邊界再減 6 就開始扣分）。 */
    private static double score(Preset p, State s) {
        double over = Math.max(0, maxCornerRadius(build(p, s)) - (p.radius() - EDGE_MARGIN - 6));
        return s.cost() + over * 30;
    }

    /** 初始狀態：每個城區的樓隨機排進自己那 2×2 格，3 棟的城區把最外側那格留給祭壇廣場。 */
    private static State initial(List<DistrictDef> ds, Random rnd) {
        State s = new State();
        for (int d = 0; d < ds.size(); d++) {
            DistrictDef def = ds.get(d);
            int mx = macroOf(def.relX()), mz = macroOf(def.relZ());
            List<int[]> cells = new ArrayList<>();
            for (int dc = 0; dc < 2; dc++) for (int dr = 0; dr < 2; dr++) cells.add(new int[] { mx * 2 + dc, mz * 2 + dr });
            List<String> ids = new ArrayList<>(def.buildingIds());
            boolean plaza = ids.size() < 4;
            if (plaza) {
                // 最外側（離整張棋盤中心最遠）的一格做祭壇廣場
                int far = 0;
                for (int i = 1; i < cells.size(); i++) if (distSq(cells.get(i)) > distSq(cells.get(far))) far = i;
                int[] c = cells.remove(far);
                s.plaza[c[0]][c[1]] = true;
                s.district[c[0]][c[1]] = d;
            }
            java.util.Collections.shuffle(ids, rnd);
            for (int i = 0; i < cells.size() && i < ids.size(); i++) {
                int[] c = cells.get(i);
                s.id[c[0]][c[1]] = ids.get(i);
                s.bp[c[0]][c[1]] = BuildingCatalog.byId(ids.get(i));
                s.orient[c[0]][c[1]] = rnd.nextInt(2);
                s.district[c[0]][c[1]] = d;
            }
        }
        return s;
    }

    private static double distSq(int[] c) {
        double dx = c[0] - 2.5, dz = c[1] - 2.5;
        return dx * dx + dz * dz;
    }

    /** 隨機改一步：翻轉一棟樓的朝向，或把同一城區內的兩棟樓對調。 */
    private static void mutate(State s, Random rnd) {
        int c = rnd.nextInt(N), r = rnd.nextInt(N);
        if (s.plaza[c][r]) return;
        if (rnd.nextInt(3) != 0) {
            s.orient[c][r] ^= 1;
            return;
        }
        int c2 = rnd.nextInt(N), r2 = rnd.nextInt(N);
        if (s.plaza[c2][r2] || s.district[c][r] != s.district[c2][r2] || s.id[c][r] == null || s.id[c2][r2] == null) return;
        String id = s.id[c][r];
        BuildingBlueprint bp = s.bp[c][r];
        s.id[c][r] = s.id[c2][r2];
        s.bp[c][r] = s.bp[c2][r2];
        s.id[c2][r2] = id;
        s.bp[c2][r2] = bp;
    }

    /** 由狀態算出所有座標。 */
    private static Layout build(Preset p, State s) {
        int[] cw = s.widths(), rd = s.depths();
        int[] colStart = new int[N], rowStart = new int[N];
        int x = 0, z = 0;
        for (int i = 0; i < N; i++) {
            colStart[i] = x;
            rowStart[i] = z;
            x += cw[i] + (i < N - 1 ? gapAfter(i) : 0);
            z += rd[i] + (i < N - 1 ? gapAfter(i) : 0);
        }
        // 街道中心線：0＝左外圍環道、1～5＝每兩欄之間、6＝右外圍環道
        int[] xs = new int[N + 1], zs = new int[N + 1];
        xs[0] = colStart[0] - (GAP_RING + 1) / 2;
        zs[0] = rowStart[0] - (GAP_RING + 1) / 2;
        for (int k = 1; k < N; k++) {
            int g = gapAfter(k - 1);
            xs[k] = colStart[k - 1] + cw[k - 1] - 1 + (g + 1) / 2;
            zs[k] = rowStart[k - 1] + rd[k - 1] - 1 + (g + 1) / 2;
        }
        xs[N] = colStart[N - 1] + cw[N - 1] - 1 + (GAP_RING + 1) / 2;
        zs[N] = rowStart[N - 1] + rd[N - 1] - 1 + (GAP_RING + 1) / 2;
        // 原點放在中央大道的交叉點
        int ox = xs[3], oz = zs[3];
        for (int k = 0; k <= N; k++) {
            xs[k] -= ox;
            zs[k] -= oz;
        }
        for (int i = 0; i < N; i++) {
            colStart[i] -= ox;
            rowStart[i] -= oz;
        }

        List<Tower> towers = new ArrayList<>();
        List<Lot> plazas = new ArrayList<>();
        int[] districtOfMacro = new int[9];
        java.util.Arrays.fill(districtOfMacro, -1);
        List<DistrictDef> ds = p.districts();
        for (int d = 0; d < ds.size(); d++) districtOfMacro[macroOf(ds.get(d).relZ()) * 3 + macroOf(ds.get(d).relX())] = d;
        for (int c = 0; c < N; c++) {
            for (int r = 0; r < N; r++) {
                Lot lot = new Lot(c, r, colStart[c], colStart[c] + cw[c] - 1, rowStart[r], rowStart[r] + rd[r] - 1);
                if (s.plaza[c][r]) {
                    plazas.add(lot);
                    continue;
                }
                BuildingBlueprint bp = s.bp[c][r];
                if (bp == null) continue;
                int orient = s.orient[c][r];
                int[] size = boxSize(bp, orient);
                // 朝向中心（沿用大城區的習慣：建築往內側伸展）
                Direction facing;
                if (orient == 0) facing = lot.cz() > 0 ? Direction.NORTH : Direction.SOUTH;
                else facing = lot.cx() > 0 ? Direction.WEST : Direction.EAST;
                int[] at0 = BRMapLayout.footprint(bp.width(), bp.depth(), 0, 0, facing);
                int minX = lot.cx() - Math.floorDiv(size[0] - 1, 2), minZ = lot.cz() - Math.floorDiv(size[1] - 1, 2);
                int ox2 = minX - at0[0], oz2 = minZ - at0[2];
                int[] box = BRMapLayout.footprint(bp.width(), bp.depth(), ox2, oz2, facing);
                towers.add(new Tower(s.district[c][r], s.id[c][r], lot, ox2, oz2, facing, box[0], box[1], box[2], box[3]));
            }
        }
        // 各大街區（2×2 格）的範圍，給城區外框用
        List<int[]> macroRects = new ArrayList<>();
        for (int mz = 0; mz < 3; mz++) {
            for (int mx = 0; mx < 3; mx++) {
                macroRects.add(new int[] { colStart[mx * 2], colStart[mx * 2 + 1] + cw[mx * 2 + 1] - 1,
                    rowStart[mz * 2], rowStart[mz * 2 + 1] + rd[mz * 2 + 1] - 1 });
            }
        }
        Layout l = new Layout(towers, plazas, xs, zs, districtOfMacro, macroRects, true);
        return new Layout(towers, plazas, xs, zs, districtOfMacro, macroRects, maxCornerRadius(l) <= p.radius() - EDGE_MARGIN);
    }

    private static int gapAfter(int i) { return i == 2 ? GAP_AVENUE : GAP_STREET; }

    /** 所有佔地盒、廣場與外圍環道的最遠一角離原點多遠（相對座標）。 */
    static double maxCornerRadius(Layout l) {
        double m = 0;
        for (Tower t : l.towers()) m = Math.max(m, corner(t.minX(), t.maxX(), t.minZ(), t.maxZ()));
        for (Lot lot : l.plazas()) m = Math.max(m, corner(lot.x0(), lot.x1(), lot.z0(), lot.z1()));
        // 外圍環道只是路，允許比建築多 10 格
        m = Math.max(m, corner(l.xs()[0] - HALF_RING, l.xs()[N] + HALF_RING, l.zs()[0] - HALF_RING, l.zs()[N] + HALF_RING) - 10);
        return m;
    }

    private static double corner(int x0, int x1, int z0, int z1) {
        return Math.max(Math.max(Math.hypot(x0, z0), Math.hypot(x1, z0)), Math.max(Math.hypot(x0, z1), Math.hypot(x1, z1)));
    }

    // ── 轉成佈局資料 ─────────────────────────────────────────────────────

    /** 街道：每條一段筆直的線（主幹道種類，等寬），大道兩端再延伸到地圖邊緣。 */
    static List<RoadSeg> roads(Preset p, int cx, int cz) {
        Layout l = layout(p);
        int[] xs = l.xs(), zs = l.zs();
        List<RoadSeg> out = new ArrayList<>();
        for (int k = 0; k <= N; k++) {
            int half = k == 0 || k == N ? HALF_RING : k == 3 ? HALF_AVENUE : HALF_STREET;
            out.add(new RoadSeg(cx + xs[k], cz + zs[0], cx + xs[k], cz + zs[N], half, false));
            out.add(new RoadSeg(cx + xs[0], cz + zs[k], cx + xs[N], cz + zs[k], half, false));
        }
        int reach = p.radius() - ARM_MARGIN;
        out.add(new RoadSeg(cx + xs[3], cz + zs[0], cx + xs[3], cz - reach, HALF_AVENUE, false));
        out.add(new RoadSeg(cx + xs[3], cz + zs[N], cx + xs[3], cz + reach, HALF_AVENUE, false));
        out.add(new RoadSeg(cx + xs[0], cz + zs[3], cx - reach, cz + zs[3], HALF_AVENUE, false));
        out.add(new RoadSeg(cx + xs[N], cz + zs[3], cx + reach, cz + zs[3], HALF_AVENUE, false));
        return out;
    }

    /** 大樓（已換成世界座標）。y＝建築基準高度。 */
    static List<PlacedBuilding> buildings(Preset p, int cx, int cz, int y) {
        Layout l = layout(p);
        List<PlacedBuilding> out = new ArrayList<>();
        for (Tower t : l.towers()) {
            DistrictDef d = p.districts().get(t.district());
            out.add(new PlacedBuilding(BuildingCatalog.byId(t.id()), d.name(), d.biome(), cx + t.originX(), y, cz + t.originZ(), t.facing(),
                cx + t.minX(), cx + t.maxX(), cz + t.minZ(), cz + t.maxZ()));
        }
        return out;
    }

    /** 城區外框：每個大街區（含街道與祭壇廣場）一個，往外多留 3 格。 */
    static List<DistrictBox> districts(Preset p, int cx, int cz, int y) {
        Layout l = layout(p);
        List<DistrictBox> out = new ArrayList<>();
        for (int m = 0; m < 9; m++) {
            int d = l.districtOfMacro()[m];
            if (d < 0) continue;
            DistrictDef def = p.districts().get(d);
            int[] r = l.macroRects().get(m);
            out.add(new DistrictBox(def.name(), def.biome(), cx + (r[0] + r[1]) / 2, cz + (r[2] + r[3]) / 2, y,
                cx + r[0] - 3, cx + r[1] + 3, cz + r[2] - 3, cz + r[3] + 3));
        }
        return out;
    }

    /** 祭壇廣場中心（世界座標，還沒有高度）。 */
    static List<int[]> altarSpots(Preset p, int cx, int cz) {
        List<int[]> out = new ArrayList<>();
        for (Lot lot : layout(p).plazas()) out.add(new int[] { cx + lot.cx(), cz + lot.cz() });
        return out;
    }
}
