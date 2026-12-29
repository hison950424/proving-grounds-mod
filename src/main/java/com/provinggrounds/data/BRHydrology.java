package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapPresets.DistrictDef;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 檔案: BRHydrology.java
 * 目的: 大逃殺程序化地圖的水系（第 16 批）。純函式、只靠主題預設（種子、方位、半徑）決定，不存檔：
 *   1. 在 8 格的粗網格上取自然高程，做「填窪」（priority-flood）：填窪的深度＝湖，水往下游流的方向＝河流方向；
 *   2. 依上游集水面積累計流量，流量夠大的格子成為河（從高處發源、支流匯流、流經湖泊、入海或出圖）；
 *   3. 河道中心線用 Catmull-Rom 平滑並加蜿蜒，水面高度只會往下游降（約每 6 格最多 1 格），
 *      河床與河谷依水面高度雕刻地形，兩岸與水面齊平再緩升；
 *   4. 少數孤立小水塘（圓形）隨機散在平坦處。
 * 其他程式一律問 {@link #carve}（地形）與 {@link #waterTop}（水面高度），不要直接讀內部資料。
 */
final class BRHydrology {

    /** 沒有水。 */
    static final int NONE = Integer.MIN_VALUE;

    static final int CELL = 8;
    private static final int BUCKET = 32;
    /** 河谷邊坡：離河岸每遠 1 格，谷壁升高 0.7 格。 */
    private static final double WALL_SLOPE = 0.7;
    /** 河谷影響到離水邊多遠。 */
    private static final double INFLUENCE = 48.0;
    /** 水面每降 1 格至少要走的格數（河床坡度上限）。 */
    private static final double RUN_PER_DROP = 6.0;
    /** 湖最深（水面到湖底）。 */
    static final int LAKE_MAX_DEPTH = 6;
    private static final double EPS = 0.0005;
    private static final int SALTS = 10;

    private static final int CACHE_MAX = 6;
    private static final Map<String, BRHydrology> CACHE = new LinkedHashMap<String, BRHydrology>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BRHydrology> eldest) {
            return size() > CACHE_MAX;
        }
    };

    /** 同一份預設（鑰匙＋種子）只算一次。 */
    static synchronized BRHydrology of(Preset preset) {
        String key = preset.key() + ":" + preset.seed() + ":" + preset.turn();
        BRHydrology h = CACHE.get(key);
        if (h == null) {
            h = choose(preset);
            CACHE.put(key, h);
        }
        return h;
    }

    // ── 資料 ────────────────────────────────────────────────────────────────

    final Preset preset;
    private final boolean gorge;
    private final int radius;
    private final int n;
    private final int off;
    private final int salt;
    private final int[] parent;
    private final int[] acc;
    private final boolean[] outlet;
    private final int[] lakeLvl;
    private final boolean[] lakeNear;
    private double[] seg = new double[0]; // 每段 8 個值：x0 z0 x1 z1 w0 w1 l0 l1
    private int segCount;
    private int[][] bucket;
    private int bucketN;
    private final List<double[]> ponds = new ArrayList<>(); // cx, cz, r, level
    /** 河流總長（格）與湖泊格數，給品質檢查與測試用。 */
    double riverLength;
    int lakeCells;
    int conflicts;

    private BRHydrology(Preset preset, int salt) {
        this.preset = preset;
        this.gorge = CastleGorge.is(preset);
        this.radius = preset.radius();
        this.salt = salt;
        int half = radius + 40;
        this.n = (2 * half) / CELL + 1;
        this.off = -half;
        int total = n * n;
        parent = new int[total];
        acc = new int[total];
        outlet = new boolean[total];
        lakeLvl = new int[total];
        lakeNear = new boolean[total];
        if (!isDry(preset)) build();
    }

    /** 不經快取重新計算（測試用）。 */
    static BRHydrology compute(Preset preset) {
        return choose(preset);
    }

    /** 不建水系的主題：霓虹深城、焦土廢城查詢一律回「沒水」；山吹城的河谷由 CastleGorge 決定。 */
    static boolean isDry(Preset preset) {
        return preset.theme() == Theme.NEON || preset.theme() == Theme.WASTELAND || preset.theme() == Theme.GORGE;
    }

    private static BRHydrology choose(Preset preset) {
        if (isDry(preset)) return new BRHydrology(preset, 0);
        BRHydrology best = null;
        for (int salt = 0; salt < SALTS; salt++) {
            BRHydrology h = new BRHydrology(preset, salt);
            if (best == null || h.score() < best.score()) best = h;
            if (h.conflicts == 0 && h.acceptable()) return h;
        }
        return best;
    }

    private double score() {
        return conflicts * 100.0 + (acceptable() ? 0.0 : 50.0);
    }

    /** 太少（看不到水）或太多（淹掉地圖）都不要。 */
    private boolean acceptable() {
        double area = Math.PI * radius * (double) radius;
        double need = preset.theme() == Theme.DESERT ? 0.12 : 0.35;
        return riverLength >= need * radius && riverLength <= 40.0 * radius && lakeCells * (double) CELL * CELL <= area * 0.10;
    }

    // ── 建構 ────────────────────────────────────────────────────────────────

    private double cx(int i) { return off + i * (double) CELL + CELL / 2.0; }

    private double cz(int j) { return off + j * (double) CELL + CELL / 2.0; }

    private int idx(int i, int j) { return j * n + i; }

    private void build() {
        int total = n * n;
        double[] h0 = new double[total];
        long s = preset.seed() ^ (salt * 0x9E3779B1L);
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                double x = cx(i), z = cz(j);
                double v = BRMapLayout.baseHeight(preset, x, z, false);
                // 換種子的小擾動：換一種河道走向，用來躲開城區
                v += (BRMapPresets.noise2D(x * 0.02 + salt * 13.0, z * 0.02 - salt * 7.0, s) - 0.5) * (salt == 0 ? 0.0 : 3.0);
                h0[idx(i, j)] = v;
            }
        }

        double[] hr = h0.clone(); // 真實高度（沒有下面只給水系規劃看的墊高）
        // 只給水系規劃看的墊高：城區（含整平外緣）與主幹道讓河繞開，不會穿過去或沿著道路跑
        double[] est = new double[preset.districts().size()];
        for (int k = 0; k < est.length; k++) est[k] = townRadius(preset.districts().get(k));
        List<RoadSeg> roads = BRMapLayout.mainRoads(preset, 0, 0);
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                double x = cx(i), z = cz(j);
                double bump = 0.0;
                for (int k = 0; k < est.length; k++) {
                    DistrictDef d = preset.districts().get(k);
                    double dist = Math.hypot(d.relX() - x, d.relZ() - z) - est[k];
                    if (dist < 50.0) bump = Math.max(bump, 16.0 * smooth(1.0 - Math.max(0.0, dist) / 50.0));
                }
                for (RoadSeg rs : roads) {
                    double dist = distToSeg(x, z, rs.x0(), rs.z0(), rs.x1(), rs.z1());
                    if (dist < 12.0) bump = Math.max(bump, 3.0 * smooth(1.0 - dist / 12.0));
                }
                h0[idx(i, j)] += bump;
            }
        }

        int water = preset.waterLevel();
        double outR = radius - 4.0;
        double[] hf = new double[total];
        boolean[] seen = new boolean[total];
        int[] order = new int[total];
        int oc = 0;
        PriorityQueue<Integer> pq = new PriorityQueue<>((a, b) -> Double.compare(hf[a], hf[b]));
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = idx(i, j);
                parent[c] = -1;
                lakeLvl[c] = NONE;
                double r = Math.hypot(cx(i), cz(j));
                boolean border = i == 0 || j == 0 || i == n - 1 || j == n - 1;
                if (border || r >= outR || h0[c] <= water) {
                    outlet[c] = true;
                    seen[c] = true;
                    hf[c] = h0[c];
                    pq.add(c);
                }
            }
        }
        int[] dx = { 1, -1, 0, 0, 1, 1, -1, -1 };
        int[] dz = { 0, 0, 1, -1, 1, -1, 1, -1 };
        while (!pq.isEmpty()) {
            int c = pq.poll();
            order[oc++] = c;
            int ci = c % n, cj = c / n;
            for (int k = 0; k < 8; k++) {
                int ni = ci + dx[k], nj = cj + dz[k];
                if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                int nb = idx(ni, nj);
                if (seen[nb]) continue;
                seen[nb] = true;
                parent[nb] = c;
                hf[nb] = Math.max(h0[nb], hf[c] + EPS);
                pq.add(nb);
            }
        }

        // 集水面積
        for (int c = 0; c < total; c++) {
            double x = cx(c % n), z = cz(c / n);
            acc[c] = Math.hypot(x, z) <= radius - 4 ? 1 : 0;
            // 城區腹地的雨水不算（河不從城裡發源）
            for (int k = 0; k < est.length && acc[c] > 0; k++) {
                DistrictDef d = preset.districts().get(k);
                if (Math.hypot(d.relX() - x, d.relZ() - z) < est[k]) acc[c] = 0;
            }
        }
        for (int k = oc - 1; k >= 0; k--) {
            int c = order[k];
            if (parent[c] >= 0) acc[parent[c]] += acc[c];
        }

        findLakes(h0, hf, hr);
        buildRivers(hf, order, oc, h0);
        scatterPonds();
        countConflicts();
    }

    /**
     * 填窪深度夠的連通區域就是湖候選；只留體積最大的幾個（數量隨半徑），其餘淺窪地不積水。
     * 水面＝出水口高度；太大的湖把水面壓低（變成沒有出水口的內陸湖）。
     */
    private void findLakes(double[] h0, double[] hf, double[] hr) {
        int total = n * n;
        double areaCap = Math.PI * radius * (double) radius * 0.03 / (CELL * CELL);
        int[] comp = new int[total];
        java.util.Arrays.fill(comp, -1);
        int[] stack = new int[total];
        List<List<Integer>> found = new ArrayList<>();
        List<Double> volume = new ArrayList<>();
        double minDepth = 2.0;
        for (int c = 0; c < total; c++) {
            if (comp[c] >= 0 || outlet[c] || hf[c] - h0[c] < minDepth) continue;
            int sp = 0;
            stack[sp++] = c;
            comp[c] = c;
            List<Integer> cells = new ArrayList<>();
            double vol = 0;
            while (sp > 0) {
                int u = stack[--sp];
                cells.add(u);
                vol += hf[u] - h0[u];
                int ui = u % n, uj = u / n;
                int[][] d4 = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
                for (int[] d : d4) {
                    int ni = ui + d[0], nj = uj + d[1];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int v = idx(ni, nj);
                    if (comp[v] >= 0 || outlet[v] || hf[v] - h0[v] < minDepth) continue;
                    comp[v] = c;
                    stack[sp++] = v;
                }
            }
            if (cells.size() < 3) continue;
            boolean nearTown = false;
            for (int u : cells) {
                for (DistrictDef d : preset.districts()) {
                    if (Math.hypot(cx(u % n) - d.relX(), cz(u / n) - d.relZ()) < townRadius(d) + 8.0) {
                        nearTown = true;
                        break;
                    }
                }
                if (nearTown) break;
            }
            if (nearTown) continue;
            found.add(cells);
            volume.add(vol);
        }
        Integer[] rank = new Integer[found.size()];
        for (int k = 0; k < rank.length; k++) rank[k] = k;
        java.util.Arrays.sort(rank, (a, b) -> Double.compare(volume.get(b), volume.get(a)));
        int keepLakes = Math.max(2, radius / 110 + 1);
        for (int ri = 0; ri < Math.min(keepLakes, rank.length); ri++) {
            List<Integer> cells = found.get(rank[ri]);
            int cnt = cells.size();
            double minHf = Double.MAX_VALUE;
            for (int u : cells) minHf = Math.min(minHf, hf[u]);
            int level = (int) Math.floor(minHf + 1e-6);
            // 規劃用的 hf 含道路墊高，真實的最低湖岸可能比它低；水面不能比真實湖岸高太多，否則周圍要築出一圈高堤擋水
            boolean[] inLake = new boolean[total];
            for (int u : cells) inLake[u] = true;
            double rimMin = Double.MAX_VALUE;
            for (int u : cells) {
                int ui = u % n, uj = u / n;
                int[][] d4 = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
                for (int[] d : d4) {
                    int ni = ui + d[0], nj = uj + d[1];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int v = idx(ni, nj);
                    if (!inLake[v]) rimMin = Math.min(rimMin, hr[v]);
                }
            }
            // 岸邊本來就有約 2 格填窪深度的緩坡，所以允許高出最低真實湖岸 2 格，只修掉道路墊高（最多 3 格）造成的高堤
            if (rimMin < Double.MAX_VALUE) level = Math.min(level, (int) Math.floor(rimMin + 1e-6) + 2);
            if (cnt > areaCap) {
                double[] hs = new double[cnt];
                for (int k = 0; k < cnt; k++) hs[k] = h0[cells.get(k)];
                java.util.Arrays.sort(hs);
                int keep = Math.max(3, (int) areaCap);
                level = Math.min(level, (int) Math.floor(hs[Math.min(keep, cnt - 1)]));
            }
            for (int u : cells) {
                if (hr[u] < level - 0.4) {
                    lakeLvl[u] = level;
                    lakeCells++;
                }
            }
        }
        for (int j = 1; j < n - 1; j++) {
            for (int i = 1; i < n - 1; i++) {
                boolean near = false;
                for (int a = -2; a <= 2 && !near; a++) {
                    for (int b = -2; b <= 2 && !near; b++) {
                        int ci = i + a, cj = j + b;
                        if (ci >= 0 && cj >= 0 && ci < n && cj < n && lakeLvl[idx(ci, cj)] != NONE) near = true;
                    }
                }
                lakeNear[idx(i, j)] = near;
            }
        }
    }

    /** 城區腹地半徑估計（建築總佔地開方×1.25＋22，加上外緣 22 格整平緩坡與河岸餘裕 12）。 */
    static double townRadius(DistrictDef d) {
        double area = 0;
        for (String id : d.buildingIds()) {
            BuildingBlueprint bp = BuildingCatalog.byId(id);
            if (bp != null) area += (double) bp.width() * bp.depth();
        }
        return Math.sqrt(area) * 1.25 + 22.0 + 22.0 + 12.0;
    }

    private double themeDensity() {
        return switch (preset.theme()) {
            case DESERT -> 0.06;
            case HARBOR -> 0.03;
            case ARCTIC -> 0.022;
            case IMPERIAL -> 0.022;
            case CONTINENT -> 0.02;
            case NEON, WASTELAND, GORGE -> 0.0;
        };
    }

    private double widthFactor() {
        return preset.theme() == Theme.DESERT ? 0.75 : 1.0;
    }

    private void buildRivers(double[] hf, int[] order, int oc, double[] h0) {
        int total = n * n;
        int land = 0;
        for (int c = 0; c < total; c++) if (acc[c] > 0 && !outlet[c]) land++;
        int threshold = Math.max(12, (int) Math.round(land * themeDensity()));
        boolean[] river = new boolean[total];
        for (int c = 0; c < total; c++) {
            river[c] = !outlet[c] && acc[c] >= threshold && parent[c] >= 0 && acc[c] > 0;
        }
        // 水面高度（只算河格）：從出口往上游，往上游每 RUN_PER_DROP 格最多高 1 格，且不高過河格地面下 1 格
        double[] lf = new double[total];
        int water = preset.waterLevel();
        for (int k = 0; k < oc; k++) {
            int c = order[k];
            if (!river[c]) continue;
            int p = parent[c];
            double lp;
            if (outlet[p]) {
                lp = h0[p] <= water + 0.5 ? water : Math.floor(h0[p]) - 1.0;
            } else {
                lp = lf[p];
            }
            if (lakeLvl[c] != NONE) {
                lf[c] = Math.max(lp, lakeLvl[c]);
            } else {
                double dist = Math.hypot(cx(c % n) - cx(p % n), cz(c / n) - cz(p / n));
                lf[c] = Math.max(lp, Math.min(Math.floor(hf[c]) - 1.0, lp + dist / RUN_PER_DROP));
            }
        }
        // 每格最大流量的上游支流（Catmull-Rom 用來取切線）
        int[] bestChild = new int[total];
        java.util.Arrays.fill(bestChild, -1);
        for (int c = 0; c < total; c++) {
            if (!river[c]) continue;
            int p = parent[c];
            if (bestChild[p] < 0 || acc[c] > acc[bestChild[p]]) bestChild[p] = c;
        }
        double[] px = new double[total], pz = new double[total];
        for (int c = 0; c < total; c++) {
            double jx = (BRMapPresets.hash01(c, 1, preset.seed() ^ 0x4A1L) - 0.5) * 0.55 * CELL;
            double jz = (BRMapPresets.hash01(c, 2, preset.seed() ^ 0x4A2L) - 0.5) * 0.55 * CELL;
            px[c] = cx(c % n) + jx;
            pz[c] = cz(c / n) + jz;
        }
        for (int c = 0; c < total; c++) {
            if (!river[c]) continue;
            int p = parent[c];
            int ch = bestChild[c];
            double p0x = ch >= 0 ? px[ch] : 2 * px[c] - px[p];
            double p0z = ch >= 0 ? pz[ch] : 2 * pz[c] - pz[p];
            int pp = parent[p];
            double p3x = (pp >= 0 && !outlet[p]) ? px[pp] : 2 * px[p] - px[c];
            double p3z = (pp >= 0 && !outlet[p]) ? pz[pp] : 2 * pz[p] - pz[c];
            double w0 = widthOf(acc[c], threshold);
            double w1 = outlet[p] ? w0 : widthOf(acc[p], threshold);
            double lp = outlet[p] ? (h0[p] <= water + 0.5 ? water : Math.floor(h0[p]) - 1.0) : lf[p];
            addEdge(px[c], pz[c], px[p], pz[p], p0x, p0z, p3x, p3z, w0, w1, lf[c], lp, c);
        }
        buildBuckets();
    }

    private double widthOf(int a, int threshold) {
        double w = (3.0 + 1.7 * Math.sqrt(a / (double) threshold)) * widthFactor();
        return Math.max(3.0, Math.min(11.0, w));
    }

    private void addEdge(double x1, double z1, double x2, double z2, double x0, double z0, double x3, double z3,
                         double w0, double w1, double l0, double l1, int cell) {
        int parts = 4;
        double len = Math.hypot(x2 - x1, z2 - z1);
        double nx = len < 1e-6 ? 0 : -(z2 - z1) / len, nz = len < 1e-6 ? 0 : (x2 - x1) / len;
        double lastX = x1, lastZ = z1;
        for (int k = 1; k <= parts; k++) {
            double u = k / (double) parts;
            double u2 = u * u, u3 = u2 * u;
            double x = 0.5 * (2 * x1 + (-x0 + x2) * u + (2 * x0 - 5 * x1 + 4 * x2 - x3) * u2 + (-x0 + 3 * x1 - 3 * x2 + x3) * u3);
            double z = 0.5 * (2 * z1 + (-z0 + z2) * u + (2 * z0 - 5 * z1 + 4 * z2 - z3) * u2 + (-z0 + 3 * z1 - 3 * z2 + z3) * u3);
            if (k < parts) {
                double bend = (BRMapPresets.noise2D(x * 0.045, z * 0.045, preset.seed() ^ 0x6E7L) - 0.5) * 2.0
                    * CELL * 0.6 * Math.sin(Math.PI * u);
                x += nx * bend;
                z += nz * bend;
            }
            addSeg(lastX, lastZ, x, z,
                w0 + (w1 - w0) * ((k - 1) / (double) parts), w0 + (w1 - w0) * u,
                l0 + (l1 - l0) * ((k - 1) / (double) parts), l0 + (l1 - l0) * u);
            lastX = x;
            lastZ = z;
        }
        riverLength += len;
    }

    private void addSeg(double x0, double z0, double x1, double z1, double w0, double w1, double l0, double l1) {
        if ((segCount + 1) * 8 > seg.length) seg = java.util.Arrays.copyOf(seg, Math.max(64, seg.length * 2));
        int b = segCount * 8;
        seg[b] = x0;
        seg[b + 1] = z0;
        seg[b + 2] = x1;
        seg[b + 3] = z1;
        seg[b + 4] = w0;
        seg[b + 5] = w1;
        seg[b + 6] = l0;
        seg[b + 7] = l1;
        segCount++;
    }

    private void buildBuckets() {
        bucketN = (2 * (radius + 40)) / BUCKET + 2;
        @SuppressWarnings("unchecked")
        List<Integer>[] lists = new List[bucketN * bucketN];
        for (int s = 0; s < segCount; s++) {
            int b = s * 8;
            double infl = Math.max(seg[b + 4], seg[b + 5]) / 2.0 + INFLUENCE + 2.0;
            int bx0 = bucketIndex(Math.min(seg[b], seg[b + 2]) - infl), bx1 = bucketIndex(Math.max(seg[b], seg[b + 2]) + infl);
            int bz0 = bucketIndex(Math.min(seg[b + 1], seg[b + 3]) - infl), bz1 = bucketIndex(Math.max(seg[b + 1], seg[b + 3]) + infl);
            for (int bz = bz0; bz <= bz1; bz++) {
                for (int bx = bx0; bx <= bx1; bx++) {
                    int k = bz * bucketN + bx;
                    if (lists[k] == null) lists[k] = new ArrayList<>();
                    lists[k].add(s);
                }
            }
        }
        bucket = new int[bucketN * bucketN][];
        for (int k = 0; k < lists.length; k++) {
            if (lists[k] == null) continue;
            int[] a = new int[lists[k].size()];
            for (int q = 0; q < a.length; q++) a[q] = lists[k].get(q);
            bucket[k] = a;
        }
    }

    private int bucketIndex(double v) {
        return Math.max(0, Math.min(bucketN - 1, (int) Math.floor((v - off) / BUCKET)));
    }

    /** 少數孤立小水塘：挑平坦、離河與湖與城區都遠的低處，圓形。 */
    private void scatterPonds() {
        int want = Math.max(2, radius / 130);
        int tries = 0;
        long s = preset.seed() ^ 0x70D5L;
        while (ponds.size() < want && tries++ < 400) {
            double x = (BRMapPresets.hash01(tries, 1, s) * 2 - 1) * radius * 0.8;
            double z = (BRMapPresets.hash01(tries, 2, s) * 2 - 1) * radius * 0.8;
            if (Math.hypot(x, z) > radius * 0.8) continue;
            double r = 5.0 + BRMapPresets.hash01(tries, 3, s) * 5.0;
            double hc = BRMapLayout.baseHeight(preset, x, z, true);
            if (hc < preset.waterLevel() + 5) continue;
            double lo = hc, hi = hc;
            for (int k = 0; k < 8; k++) {
                double hh = BRMapLayout.baseHeight(preset, x + Math.cos(k * Math.PI / 4) * (r + 6), z + Math.sin(k * Math.PI / 4) * (r + 6), true);
                lo = Math.min(lo, hh);
                hi = Math.max(hi, hh);
            }
            if (hi - lo > 2.5) continue;
            if (nearDistrict(x, z, 80.0)) continue;
            if (riverNear(x, z, r + 30.0) || lakeNearPoint(x, z)) continue;
            boolean close = false;
            for (double[] p : ponds) close |= Math.hypot(p[0] - x, p[1] - z) < 70;
            if (close) continue;
            ponds.add(new double[] { x, z, r, Math.floor(lo) - 1.0 });
        }
    }

    private boolean nearDistrict(double x, double z, double dist) {
        for (DistrictDef d : preset.districts()) if (Math.hypot(d.relX() - x, d.relZ() - z) < dist) return true;
        return false;
    }

    private boolean riverNear(double x, double z, double dist) {
        if (bucket == null) return false;
        int[] list = bucket[bucketIndex(z) * bucketN + bucketIndex(x)];
        if (list == null) return false;
        for (int s : list) {
            int b = s * 8;
            if (distToSeg(x, z, seg[b], seg[b + 1], seg[b + 2], seg[b + 3]) < dist) return true;
        }
        return false;
    }

    private boolean lakeNearPoint(double x, double z) {
        int i = (int) Math.floor((x - off) / CELL), j = (int) Math.floor((z - off) / CELL);
        if (i < 0 || j < 0 || i >= n || j >= n) return false;
        return lakeNear[idx(i, j)];
    }

    /** 衝突：河或湖離城區太近、道路在水上太長（橋太長）。 */
    private void countConflicts() {
        int count = 0;
        for (DistrictDef d : preset.districts()) {
            double need = townRadius(d) - 8.0;
            for (int s = 0; s < segCount; s++) {
                int b = s * 8;
                double dist = distToSeg(d.relX(), d.relZ(), seg[b], seg[b + 1], seg[b + 2], seg[b + 3]);
                if (dist < need + Math.max(seg[b + 4], seg[b + 5]) / 2.0) {
                    count++;
                    break;
                }
            }
            for (int c = 0; c < lakeLvl.length; c++) {
                if (lakeLvl[c] != NONE && Math.hypot(cx(c % n) - d.relX(), cz(c / n) - d.relZ()) < need) {
                    count++;
                    break;
                }
            }
        }
        for (RoadSeg rs : BRMapLayout.mainRoads(preset, 0, 0)) {
            int len = (int) Math.max(Math.abs(rs.x1() - rs.x0()), Math.abs(rs.z1() - rs.z0()));
            int run = 0, worst = 0;
            for (int i = 0; i <= len; i++) {
                double x = rs.x0() + (rs.x1() - rs.x0()) * i / (double) Math.max(1, len);
                double z = rs.z0() + (rs.z1() - rs.z0()) * i / (double) Math.max(1, len);
                run = waterTop(x, z) != NONE ? run + 1 : 0;
                worst = Math.max(worst, run);
            }
            if (worst > 26) count++;
        }
        conflicts = count;
    }

    // ── 取樣 ────────────────────────────────────────────────────────────────

    /** 一個位置的雕刻結果。 */
    static final class Col {
        double h;
        int water = NONE;
    }

    private static double distToSeg(double px, double pz, double x0, double z0, double x1, double z1) {
        double vx = x1 - x0, vz = z1 - z0;
        double len = vx * vx + vz * vz;
        double t = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((px - x0) * vx + (pz - z0) * vz) / len));
        return Math.hypot(px - (x0 + vx * t), pz - (z0 + vz * t));
    }

    /** 這附近可能有水面高過海平面（含河、湖、塘）。用來決定要不要多算鄰格。 */
    boolean nearWater(double rx, double rz) {
        if (gorge) return CastleGorge.nearRiver(preset, rx, rz);
        if (bucket != null) {
            int bx = bucketIndex(rx), bz = bucketIndex(rz);
            if (bucket[bz * bucketN + bx] != null) return true;
        }
        if (lakeNearPoint(rx, rz)) return true;
        for (double[] p : ponds) if (Math.abs(p[0] - rx) < p[2] * 1.5 + 4 && Math.abs(p[1] - rz) < p[2] * 1.5 + 4) return true;
        return false;
    }

    /** 這個位置的雕刻高度與水面（base 是原本的自然高程，含稜線與城區墊高）。 */
    Col at(double rx, double rz, double base) {
        Col col = new Col();
        double h = base;
        if (bucket != null) {
            int[] list = bucket[bucketIndex(rz) * bucketN + bucketIndex(rx)];
            if (list != null) {
                double bestDd = Double.MAX_VALUE, bestHalf = 0, bestL = 0;
                for (int s : list) {
                    int b = s * 8;
                    double vx = seg[b + 2] - seg[b], vz = seg[b + 3] - seg[b + 1];
                    double len = vx * vx + vz * vz;
                    double t = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((rx - seg[b]) * vx + (rz - seg[b + 1]) * vz) / len));
                    double d = Math.hypot(rx - (seg[b] + vx * t), rz - (seg[b + 1] + vz * t));
                    double half = (seg[b + 4] + (seg[b + 5] - seg[b + 4]) * t) / 2.0;
                    double dd = d - half;
                    if (dd < bestDd) {
                        bestDd = dd;
                        bestHalf = half;
                        bestL = seg[b + 6] + (seg[b + 7] - seg[b + 6]) * t;
                    }
                }
                if (bestDd < INFLUENCE) {
                    int lw = (int) Math.floor(bestL + 1e-6);
                    if (bestDd <= 0) {
                        double u = bestHalf <= 0 ? 1 : (bestHalf + bestDd) / bestHalf; // 1 在河心，0 在岸邊
                        int depth = 1 + (int) Math.round(1.6 * u * u);
                        h = Math.min(base, lw - depth);
                        h = Math.min(h, lw - 1);
                        col.water = lw;
                    } else {
                        double wall = lw + WALL_SLOPE * bestDd;
                        double cut = smoothMin(base, wall, 2.5);
                        double floor = lw - Math.max(0.0, bestDd - 4.0) * WALL_SLOPE;
                        double v = Math.max(cut, floor);
                        double fade = smooth((bestDd - 30.0) / (INFLUENCE - 30.0));
                        h = v * (1 - fade) + base * fade;
                    }
                }
            }
        }
        // 湖
        int lakeLevel = NONE;
        double m = 0;
        if (lakeNearPoint(rx, rz)) {
            double wx = rx + (BRMapPresets.noise2D(rx * 0.06, rz * 0.06, preset.seed() ^ 0x1A4EL) - 0.5) * 9.0;
            double wz = rz + (BRMapPresets.noise2D(rx * 0.06 + 40, rz * 0.06 - 40, preset.seed() ^ 0x1A4FL) - 0.5) * 9.0;
            double gx = (wx - off) / CELL - 0.5, gz = (wz - off) / CELL - 0.5;
            int i0 = (int) Math.floor(gx), j0 = (int) Math.floor(gz);
            double fx = gx - i0, fz = gz - j0;
            double bestW = 0;
            for (int a = 0; a < 2; a++) {
                for (int b2 = 0; b2 < 2; b2++) {
                    int ci = i0 + a, cj = j0 + b2;
                    if (ci < 0 || cj < 0 || ci >= n || cj >= n) continue;
                    double w = (a == 0 ? 1 - fx : fx) * (b2 == 0 ? 1 - fz : fz);
                    if (lakeLvl[idx(ci, cj)] != NONE) {
                        m += w;
                        if (w > bestW) {
                            bestW = w;
                            lakeLevel = lakeLvl[idx(ci, cj)];
                        }
                    }
                }
            }
        }
        if (lakeLevel != NONE && m > 0.2) {
            h = applyPool(h, m, lakeLevel, col);
        }
        for (double[] p : ponds) {
            double dist = Math.hypot(rx - p[0], rz - p[1]);
            if (dist > p[2] * 1.3 + 1) continue;
            double pm = Math.max(0.0, Math.min(1.0, 0.5 + (p[2] - dist) / (0.6 * p[2])));
            if (pm > 0.2) h = applyPool(h, pm, (int) p[3], col);
        }
        col.h = h;
        return col;
    }

    /** 湖與塘共用：m ≥ 0.5 是水裡（越中間越深，最深 LAKE_MAX_DEPTH），0.2～0.5 是岸邊（與水面齊平）。 */
    private static double applyPool(double h, double m, int level, Col col) {
        if (m >= 0.5) {
            double depth = 1 + 4 * smooth((m - 0.5) * 2.0);
            double g = Math.max(level - LAKE_MAX_DEPTH, Math.min(h, level - depth));
            col.water = Math.max(col.water, level);
            return Math.min(h, Math.max(g, level - LAKE_MAX_DEPTH));
        }
        double floor = level - Math.max(0.0, 0.3 - m) * 12.0;
        return Math.max(h, floor);
    }

    double carve(double rx, double rz, double base) {
        if (gorge || !nearWater(rx, rz)) return base;
        return at(rx, rz, base).h;
    }

    /** 這個位置的水面高度（水裡最上面那格水方塊的 y）；沒有河湖塘就是 NONE。海不算，海平面由預設的 waterLevel 決定。 */
    int waterTop(double rx, double rz) {
        if (gorge) return CastleGorge.waterTop(preset, rx, rz);
        if (!nearWater(rx, rz)) return NONE;
        return at(rx, rz, 0.0).water;
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private static double smoothMin(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0.0) / k;
        return Math.min(a, b) - h * h * k * 0.25;
    }

    // ── 給測試與圖用 ─────────────────────────────────────────────────────────

    int segments() { return segCount; }

    int ponds() { return ponds.size(); }

    int salt() { return salt; }
}
