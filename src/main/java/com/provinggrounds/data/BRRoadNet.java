package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.MicroPoi;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapPresets.Preset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;

/**
 * 分層道路網（第 18 批，只在生成主題用，手工匯入地圖不經過這裡）。
 * 主幹道（種類 {@link #MAIN}）由 {@link BRMapLayout} 負責；這裡負責往下三層：
 * 支路 {@link #BRANCH}（小房區通往主幹道，順地勢找路、過河架橋）、
 * 田埂與林間步道 {@link #LANE}（從小房區或支路岔出去，有死路）、
 * 獸徑 {@link #TRAIL}（通往野外據點與野地岔路）。
 * 全部是純函式：只看預設、種子、規劃結果，不碰 Minecraft 方塊，所以可以單元測試。
 */
final class BRRoadNet {
    static final int MAIN = 0;
    static final int BRANCH = 1;
    static final int LANE = 2;
    static final int TRAIL = 3;

    /** 尋路格子邊長。 */
    static final int CELL = 4;
    private static final int[] DI = { 1, -1, 0, 0, 1, 1, -1, -1 };
    private static final int[] DJ = { 0, 0, 1, -1, 1, -1, 1, -1 };
    /** 支路最長可以連多遠（直線距離）。 */
    private static final double MAX_LINK = 230.0;
    /** 離地圖邊緣至少留這麼多格。 */
    private static final int EDGE_MARGIN = 16;

    /** 偵錯統計（單元測試印出）：0 找不到路、1 繞太遠、2 擋到障礙、3 水上太長、4 成功。 */
    static final int[] LINK_STATS = new int[5];

    private BRRoadNet() {}

    // ── 路面寬度（畫路與規劃共用）──────────────────────────────────────────────

    /** 這一格的實際半寬：同一條路寬窄會變，不是一條等寬的線。 */
    static double effHalf(RoadSeg s, int wx, int wz, long seed) {
        double n = BRMapPresets.noise2D(wx * 0.11 + 3.0, wz * 0.11 - 7.0, seed ^ 0x6A9L);
        return switch (s.kind()) {
            // 筆直的橫向或縱向路段（霓虹深城的棋盤街道）路寬固定，才整齊；其餘主幹道維持寬窄起伏
            case MAIN -> (s.x0() == s.x1() || s.z0() == s.z1()) ? s.halfWidth() : s.halfWidth() + (n - 0.5) * 0.8;
            case BRANCH -> 1.2 + (n - 0.4) * 1.2;
            case LANE -> 0.95 + (n - 0.5) * 0.7;
            default -> 0.75 + (n - 0.5) * 0.4;
        };
    }

    /** 獸徑時有時無：回傳 true 表示這一段中斷（不鋪）。 */
    static boolean trailBroken(int wx, int wz, long seed) {
        return BRMapPresets.noise2D(wx * 0.12 + 40.0, wz * 0.12 - 11.0, seed ^ 0x6AAL) > 0.74;
    }

    // ── 地形取樣（快取）──────────────────────────────────────────────────────

    /** 整張地圖每 4 格取一次自然高程與是否有水，用到才算。 */
    static final class Terrain {
        final Preset preset;
        final int radius;
        final int n;
        private final float[] h;
        private final byte[] wet;

        Terrain(Preset preset) {
            this.preset = preset;
            this.radius = preset.radius();
            this.n = 2 * radius / CELL + 2;
            this.h = new float[n * n];
            this.wet = new byte[n * n];
            Arrays.fill(h, Float.NaN);
        }

        int cellOf(double rel) {
            return Math.floorDiv((int) Math.floor(rel) + radius, CELL);
        }

        double centerOf(int c) {
            return c * CELL - radius + CELL / 2.0;
        }

        boolean inside(int ci, int cj) {
            return ci >= 0 && cj >= 0 && ci < n && cj < n;
        }

        private void fill(int ci, int cj) {
            int k = cj * n + ci;
            double rx = centerOf(ci), rz = centerOf(cj);
            double v = BRMapLayout.evalNaturalHeight(preset, rx, rz);
            h[k] = (float) v;
            wet[k] = (byte) (isWetValue(preset, rx, rz, v) ? 2 : 1);
        }

        double height(int ci, int cj) {
            int k = cj * n + ci;
            if (Float.isNaN(h[k])) fill(ci, cj);
            return h[k];
        }

        boolean isWet(int ci, int cj) {
            if (!inside(ci, cj)) return true;
            int k = cj * n + ci;
            if (wet[k] == 0) fill(ci, cj);
            return wet[k] == 2;
        }
    }

    private static boolean isWetValue(Preset preset, double rx, double rz, double h) {
        if (h <= preset.waterLevel() + 0.5) return true;
        int top = BRMapLayout.hydroWaterTop(preset, rx, rz);
        return top != BRHydrology.NONE && h <= top + 0.5;
    }

    private static final Map<String, Terrain> TERRAIN_CACHE = new LinkedHashMap<String, Terrain>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Terrain> eldest) {
            return size() > 4;
        }
    };

    static synchronized Terrain terrainOf(Preset preset) {
        String key = preset.key() + ":" + preset.seed() + ":" + preset.turn();
        return TERRAIN_CACHE.computeIfAbsent(key, k -> new Terrain(preset));
    }

    // ── 規劃情境 ─────────────────────────────────────────────────────────────

    /** 一次規劃用的狀態：障礙（城區、小房區、祭壇、據點）、已有的路與新增的路。 */
    static final class Ctx {
        final Preset preset;
        final long seed;
        final int mapCx;
        final int mapCz;
        final Terrain t;
        final List<int[]> boxes = new ArrayList<>(); // minX,maxX,minZ,maxZ（已含邊距）
        final List<RoadSeg> all;
        final List<RoadSeg> out = new ArrayList<>();
        private final byte[] blocked;
        private final byte[] onRoad;
        private final HashMap<Long, List<int[]>> pts = new HashMap<>();

        Ctx(Preset preset, long seed, int mapCx, int mapCz, List<RoadSeg> existing) {
            this.preset = preset;
            this.seed = seed;
            this.mapCx = mapCx;
            this.mapCz = mapCz;
            this.t = terrainOf(preset);
            this.blocked = new byte[t.n * t.n];
            this.onRoad = new byte[t.n * t.n];
            this.all = new ArrayList<>(existing);
            double lim = preset.radius() - EDGE_MARGIN;
            for (int cj = 0; cj < t.n; cj++) {
                for (int ci = 0; ci < t.n; ci++) {
                    if (Math.hypot(t.centerOf(ci), t.centerOf(cj)) > lim || nearBarrier(t.centerOf(ci), t.centerOf(cj))) blocked[cj * t.n + ci] = 1;
                }
            }
            this.existing = existing;
        }

        private final List<RoadSeg> existing;

        /** 山吹城：小路不靠近河谷、岩壁、山道與城牆（那些地方只有主幹道能過）。 */
        private boolean nearBarrier(double rx, double rz) {
            return CastleGorge.is(preset) && CastleGorge.barrierDist(preset, rx, rz) < 7.0;
        }

        /** 障礙都加好之後呼叫：把已有的道路記進去（在障礙範圍內的取樣點不能當接點）。 */
        Ctx ready() {
            for (RoadSeg s : existing) index(s);
            return this;
        }

        /** 加一個障礙範圍（世界座標，margin 往外擴），回傳可當「自己的範圍」比對用的陣列。 */
        int[] addBox(int minX, int maxX, int minZ, int maxZ, int margin) {
            int[] b = { minX - margin, maxX + margin, minZ - margin, maxZ + margin };
            boxes.add(b);
            int i0 = Math.max(0, t.cellOf(b[0] - mapCx) - 0), i1 = Math.min(t.n - 1, t.cellOf(b[1] - mapCx));
            int j0 = Math.max(0, t.cellOf(b[2] - mapCz) - 0), j1 = Math.min(t.n - 1, t.cellOf(b[3] - mapCz));
            for (int cj = j0; cj <= j1; cj++) for (int ci = i0; ci <= i1; ci++) blocked[cj * t.n + ci] = 1;
            return b;
        }

        boolean pointBlocked(double x, double z, int[] own) {
            if (Math.hypot(x - mapCx, z - mapCz) > preset.radius() - EDGE_MARGIN || nearBarrier(x - mapCx, z - mapCz)) return true;
            for (int[] b : boxes) {
                if (b == own) continue;
                if (x >= b[0] && x <= b[1] && z >= b[2] && z <= b[3]) return true;
            }
            return false;
        }

        boolean cellBlocked(int ci, int cj, int[] own) {
            if (!t.inside(ci, cj)) return true;
            if (blocked[cj * t.n + ci] == 0) return false;
            if (own != null) {
                double x = mapCx + t.centerOf(ci), z = mapCz + t.centerOf(cj);
                if (x >= own[0] - CELL && x <= own[1] + CELL && z >= own[2] - CELL && z <= own[3] + CELL) return false;
            }
            return true;
        }

        double natH(double x, double z) {
            return BRMapLayout.evalNaturalHeight(preset, x - mapCx, z - mapCz);
        }

        boolean wetPoint(double x, double z) {
            double rx = x - mapCx, rz = z - mapCz;
            return isWetValue(preset, rx, rz, BRMapLayout.evalNaturalHeight(preset, rx, rz));
        }

        private void index(RoadSeg s) {
            double len = Math.hypot(s.x1() - s.x0(), s.z1() - s.z0());
            int steps = Math.max(1, (int) Math.ceil(len / 3.0));
            for (int i = 0; i <= steps; i++) {
                int x = (int) Math.round(s.x0() + (s.x1() - s.x0()) * i / (double) steps);
                int z = (int) Math.round(s.z0() + (s.z1() - s.z0()) * i / (double) steps);
                if (pointBlocked(x, z, null)) continue;
                pts.computeIfAbsent(key(x, z), k -> new ArrayList<>()).add(new int[] { x, z });
                int ci = t.cellOf(x - mapCx), cj = t.cellOf(z - mapCz);
                if (t.inside(ci, cj)) onRoad[cj * t.n + ci] = 1;
            }
        }

        private static long key(int x, int z) {
            return ((long) Math.floorDiv(x, 16) << 32) ^ (Math.floorDiv(z, 16) & 0xFFFFFFFFL);
        }

        void addRoad(RoadSeg s) {
            all.add(s);
            out.add(s);
            index(s);
        }

        /** 離 (x,z) 最近的已有道路取樣點，超過 maxD 回 null。 */
        int[] nearestRoadPoint(double x, double z, double maxD) {
            int r = (int) Math.ceil(maxD / 16.0);
            int cx = Math.floorDiv((int) Math.floor(x), 16), cz = Math.floorDiv((int) Math.floor(z), 16);
            int[] best = null;
            double bd = maxD;
            for (int gx = cx - r; gx <= cx + r; gx++) {
                for (int gz = cz - r; gz <= cz + r; gz++) {
                    List<int[]> l = pts.get(((long) gx << 32) ^ (gz & 0xFFFFFFFFL));
                    if (l == null) continue;
                    for (int[] p : l) {
                        double d = Math.hypot(p[0] - x, p[1] - z);
                        if (d < bd) {
                            bd = d;
                            best = p;
                        }
                    }
                }
            }
            return best;
        }
    }

    // ── 尋路 ────────────────────────────────────────────────────────────────

    /**
     * 從起點找一條順地勢、避開障礙、盡量不下水的路，到最近的已有道路為止。
     * 回傳格子中心（世界座標）由起點到接上道路的那格；找不到回 null。
     */
    private static List<double[]> route(Ctx c, double sx, double sz, int[] own, double wetMult, boolean clearance) {
        Terrain t = c.t;
        int[] hint = c.nearestRoadPoint(sx, sz, MAX_LINK);
        if (hint == null) return null;
        int si = t.cellOf(sx - c.mapCx), sj = t.cellOf(sz - c.mapCz);
        int gi = t.cellOf(hint[0] - c.mapCx), gj = t.cellOf(hint[1] - c.mapCz);
        for (int pad : new int[] { 14, 40 }) {
            List<double[]> r = dijkstra(c, si, sj, Math.min(si, gi) - pad, Math.max(si, gi) + pad,
                Math.min(sj, gj) - pad, Math.max(sj, gj) + pad, own, wetMult, clearance);
            if (r != null) return r;
        }
        return null;
    }

    private static List<double[]> dijkstra(Ctx c, int si, int sj, int i0, int i1, int j0, int j1, int[] own, double wetMult, boolean clearance) {
        Terrain t = c.t;
        i0 = Math.max(1, i0);
        j0 = Math.max(1, j0);
        i1 = Math.min(t.n - 2, i1);
        j1 = Math.min(t.n - 2, j1);
        if (si < i0 || si > i1 || sj < j0 || sj > j1) return null;
        int w = i1 - i0 + 1, hgt = j1 - j0 + 1;
        float[] dist = new float[w * hgt];
        int[] par = new int[w * hgt];
        boolean[] done = new boolean[w * hgt];
        Arrays.fill(dist, Float.MAX_VALUE);
        Arrays.fill(par, -1);
        PriorityQueue<double[]> q = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        int s0 = (sj - j0) * w + (si - i0);
        dist[s0] = 0f;
        q.add(new double[] { 0, s0 });
        int goal = -1;
        while (!q.isEmpty()) {
            double[] top = q.poll();
            int k = (int) top[1];
            if (done[k]) continue;
            done[k] = true;
            int ci = i0 + k % w, cj = j0 + k / w;
            if (c.onRoad[cj * t.n + ci] != 0) {
                goal = k;
                break;
            }
            double ha = t.height(ci, cj);
            boolean wa = t.isWet(ci, cj);
            for (int d = 0; d < 8; d++) {
                int ni = ci + DI[d], nj = cj + DJ[d];
                if (ni < i0 || ni > i1 || nj < j0 || nj > j1) continue;
                int nk = (nj - j0) * w + (ni - i0);
                if (done[nk]) continue;
                // 目標格（已有道路）就算在障礙邊緣也可以接上
                if (c.cellBlocked(ni, nj, own) && c.onRoad[nj * t.n + ni] == 0) continue;
                // 第二輪：離障礙再遠一格，平滑後的路線才不會擦到障礙
                if (clearance && c.onRoad[nj * t.n + ni] == 0 && (c.cellBlocked(ni + 1, nj, own) || c.cellBlocked(ni - 1, nj, own)
                    || c.cellBlocked(ni, nj + 1, own) || c.cellBlocked(ni, nj - 1, own))) continue;
                double len = d < 4 ? CELL : CELL * 1.4142;
                double hb = t.height(ni, nj);
                double dh = Math.abs(hb - ha);
                if (dh > len * 0.5) continue;
                double slope = dh / len;
                double mult = 1.0 + 16.0 * slope + 36.0 * slope * slope;
                boolean wb = t.isWet(ni, nj);
                if (wa || wb) mult *= wetMult;
                else if (t.isWet(ni + 1, nj) || t.isWet(ni - 1, nj) || t.isWet(ni, nj + 1) || t.isWet(ni, nj - 1)) mult *= 1.6;
                double rx = t.centerOf(ni), rz = t.centerOf(nj);
                mult *= 0.8 + 0.6 * BRMapPresets.noise2D(rx * 0.03 + 21.0, rz * 0.03 - 5.0, c.seed ^ 0x6B1L);
                float nd = (float) (dist[k] + len * mult);
                if (nd < dist[nk]) {
                    dist[nk] = nd;
                    par[nk] = k;
                    q.add(new double[] { nd, nk });
                }
            }
        }
        if (goal < 0) return null;
        List<double[]> rev = new ArrayList<>();
        for (int k = goal; k >= 0; k = par[k]) {
            int ci = i0 + k % w, cj = j0 + k / w;
            rev.add(new double[] { c.mapCx + t.centerOf(ci), c.mapCz + t.centerOf(cj) });
            if (k == s0) break;
        }
        java.util.Collections.reverse(rev);
        return rev;
    }

    // ── 折線處理 ─────────────────────────────────────────────────────────────

    private static List<double[]> chaikin(List<double[]> p, int rounds) {
        List<double[]> cur = p;
        for (int r = 0; r < rounds && cur.size() > 2; r++) {
            List<double[]> n = new ArrayList<>();
            n.add(cur.get(0));
            for (int i = 0; i + 1 < cur.size(); i++) {
                double[] a = cur.get(i), b = cur.get(i + 1);
                n.add(new double[] { 0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1] });
                n.add(new double[] { 0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1] });
            }
            n.add(cur.get(cur.size() - 1));
            cur = n;
        }
        return cur;
    }

    /** 沿折線每隔 6～9 格取一點（含首尾），中間的點再左右抖一點。 */
    private static List<double[]> resample(List<double[]> p, long key, double wobble, long seed) {
        List<double[]> out = new ArrayList<>();
        out.add(p.get(0));
        double need = 6.0 + 3.0 * BRMapPresets.hash01(key, 1, seed ^ 0x6C1L);
        double acc = 0;
        for (int i = 0; i + 1 < p.size(); i++) {
            double[] a = p.get(i), b = p.get(i + 1);
            double seg = Math.hypot(b[0] - a[0], b[1] - a[1]);
            double pos = 0;
            while (acc + (seg - pos) >= need) {
                pos += need - acc;
                double f = seg <= 1e-9 ? 0 : pos / seg;
                double x = a[0] + (b[0] - a[0]) * f, z = a[1] + (b[1] - a[1]) * f;
                if (wobble > 0 && seg > 1e-9) {
                    double nx = -(b[1] - a[1]) / seg, nz = (b[0] - a[0]) / seg;
                    double o = (BRMapPresets.noise2D(x * 0.09, z * 0.09, seed ^ 0x6C2L) - 0.5) * 2.0 * wobble;
                    x += nx * o;
                    z += nz * o;
                }
                out.add(new double[] { x, z });
                acc = 0;
                need = 6.0 + 3.0 * BRMapPresets.hash01(key, out.size() + 1, seed ^ 0x6C1L);
            }
            acc += seg - pos;
        }
        double[] last = p.get(p.size() - 1);
        double[] prev = out.get(out.size() - 1);
        if (Math.hypot(last[0] - prev[0], last[1] - prev[1]) < 2.5 && out.size() > 1) out.remove(out.size() - 1);
        out.add(last);
        return out;
    }

    /** 折線上連續有水的最長長度（格）。 */
    private static double longestWet(Ctx c, List<double[]> p) {
        double run = 0, best = 0;
        for (int i = 0; i + 1 < p.size(); i++) {
            double[] a = p.get(i), b = p.get(i + 1);
            double seg = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int steps = Math.max(1, (int) Math.ceil(seg / 2.0));
            for (int s = 1; s <= steps; s++) {
                double x = a[0] + (b[0] - a[0]) * s / steps, z = a[1] + (b[1] - a[1]) * s / steps;
                if (c.wetPoint(x, z)) {
                    run += seg / steps;
                    best = Math.max(best, run);
                } else {
                    run = 0;
                }
            }
        }
        return best;
    }

    private static boolean polylineBlocked(Ctx c, List<double[]> p, int[] own) {
        for (int i = 0; i + 1 < p.size(); i++) {
            double[] a = p.get(i), b = p.get(i + 1);
            double seg = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int steps = Math.max(1, (int) Math.ceil(seg / 2.0));
            for (int s = 0; s <= steps; s++) {
                if (c.pointBlocked(a[0] + (b[0] - a[0]) * s / steps, a[1] + (b[1] - a[1]) * s / steps, own)) return true;
            }
        }
        return false;
    }

    private static void emit(Ctx c, List<double[]> p, int kind) {
        for (int i = 0; i + 1 < p.size(); i++) {
            int x0 = (int) Math.round(p.get(i)[0]), z0 = (int) Math.round(p.get(i)[1]);
            int x1 = (int) Math.round(p.get(i + 1)[0]), z1 = (int) Math.round(p.get(i + 1)[1]);
            if (x0 == x1 && z0 == z1) continue;
            c.addRoad(new RoadSeg(x0, z0, x1, z1, 1, kind));
        }
    }

    // ── 把一個點接到既有路網 ────────────────────────────────────────────────

    private static boolean link(Ctx c, double sx, double sz, int[] own, int kind, double wetCapBlocks, long key) {
        double[][] tries = { { 6.0, 0.0 }, { 6.0, 1.0 }, { 80.0, 1.0 } };
        for (double[] tr : tries) {
            List<double[]> cells = route(c, sx, sz, own, tr[0], tr[1] > 0.5);
            if (cells == null) {
                LINK_STATS[0]++;
                return false;
            }
            List<double[]> p = new ArrayList<>();
            p.add(new double[] { sx, sz });
            for (int i = 1; i < cells.size(); i++) p.add(cells.get(i));
            double[] end = p.get(p.size() - 1);
            int[] join = c.nearestRoadPoint(end[0], end[1], 14.0);
            if (join != null) p.add(new double[] { join[0], join[1] });
            if (p.size() < 2) return false;
            p = chaikin(p, 2);
            p = resample(p, key, kind == BRANCH ? 1.2 : 0.9, c.seed);
            if (p.size() < 2) return false;
            double straight = Math.hypot(p.get(p.size() - 1)[0] - sx, p.get(p.size() - 1)[1] - sz);
            double len = 0;
            for (int i = 0; i + 1 < p.size(); i++) len += Math.hypot(p.get(i + 1)[0] - p.get(i)[0], p.get(i + 1)[1] - p.get(i)[1]);
            if (len > straight * 2.8 + 50.0) {
                LINK_STATS[1]++;
                return false;
            }
            if (polylineBlocked(c, p, own)) {
                LINK_STATS[2]++;
                continue;
            }
            if (longestWet(c, p) > wetCapBlocks) {
                LINK_STATS[3]++;
                continue;
            }
            LINK_STATS[4]++;
            emit(c, p, kind);
            return true;
        }
        return false;
    }

    // ── 隨機漫步的岔路（有死路）────────────────────────────────────────────────

    private static List<double[]> walk(Ctx c, double sx, double sz, double heading, double maxLen, double step, double minLen,
                                       SplittableRandom rng, boolean joinRoads) {
        List<double[]> pts = new ArrayList<>();
        pts.add(new double[] { sx, sz });
        double x = sx, z = sz, hd = heading, len = 0, hCur = c.natH(sx, sz);
        while (len < maxLen) {
            hd += (rng.nextDouble() - 0.5) * 0.34;
            double bestScore = Double.MAX_VALUE, bx = 0, bz = 0, bh = 0, bhd = 0;
            for (double off : new double[] { -0.45, 0.0, 0.45 }) {
                double a = hd + off;
                double nx = x + Math.cos(a) * step, nz = z + Math.sin(a) * step;
                if (c.pointBlocked(nx, nz, null)) continue;
                double nh = c.natH(nx, nz);
                if (isWetValue(c.preset, nx - c.mapCx, nz - c.mapCz, nh)) continue;
                double dh = Math.abs(nh - hCur);
                if (dh > 1.15) continue;
                double score = dh * 2.0 + (off == 0.0 ? 0.0 : 0.25) + rng.nextDouble() * 0.35;
                if (score < bestScore) {
                    bestScore = score;
                    bx = nx;
                    bz = nz;
                    bh = nh;
                    bhd = a;
                }
            }
            if (bestScore == Double.MAX_VALUE) break;
            x = bx;
            z = bz;
            hd = bhd;
            hCur = bh;
            len += step;
            pts.add(new double[] { x, z });
            if (joinRoads && pts.size() >= 4 && Math.hypot(x - sx, z - sz) > 16.0) {
                int[] np = c.nearestRoadPoint(x, z, 7.0);
                if (np != null) {
                    pts.add(new double[] { np[0], np[1] });
                    len = Math.max(len, minLen);
                    break;
                }
            }
        }
        return len >= minLen ? pts : null;
    }

    private static void walkRoad(Ctx c, double sx, double sz, double heading, double minLen, double maxLen, double step,
                                 int kind, SplittableRandom rng, boolean join) {
        List<double[]> p = walk(c, sx, sz, heading, maxLen, step, minLen, rng, join);
        if (p == null || p.size() < 2) return;
        p = resample(chaikin(p, 2), rng.nextLong(), 0.6, c.seed);
        if (p.size() >= 2) emit(c, p, kind);
    }

    /** 田埂：從小房區邊緣沿東西或南北筆直往外，遇到起伏、水、障礙就停；中段可能再橫出一條。 */
    private static void ridge(Ctx c, CompoundBox cb, int[] own, SplittableRandom rng) {
        int side = rng.nextInt(4);
        int dx = side == 0 ? 1 : side == 1 ? -1 : 0, dz = side == 2 ? 1 : side == 3 ? -1 : 0;
        double sx = side == 0 ? cb.maxX() : side == 1 ? cb.minX() : cb.minX() + rng.nextInt(cb.maxX() - cb.minX() + 1);
        double sz = side == 2 ? cb.maxZ() : side == 3 ? cb.minZ() : cb.minZ() + rng.nextInt(cb.maxZ() - cb.minZ() + 1);
        int maxLen = 18 + rng.nextInt(30);
        List<double[]> main = straight(c, sx, sz, dx, dz, maxLen, own);
        if (main == null) return;
        emit(c, main, LANE);
        if (rng.nextInt(100) < 70 && main.size() >= 4) {
            double[] at = main.get(Math.max(1, (int) (main.size() * (0.45 + 0.25 * rng.nextDouble()))));
            int sign = rng.nextBoolean() ? 1 : -1;
            List<double[]> cross = straight(c, at[0], at[1], dz == 0 ? 0 : sign, dz == 0 ? sign : 0, 8 + rng.nextInt(14), own);
            if (cross != null) emit(c, cross, LANE);
        }
    }

    private static List<double[]> straight(Ctx c, double sx, double sz, int dx, int dz, int maxLen, int[] own) {
        List<double[]> p = new ArrayList<>();
        p.add(new double[] { sx, sz });
        double hPrev = c.natH(sx, sz);
        int n = 0;
        for (int l = 2; l <= maxLen; l += 2) {
            double x = sx + dx * l, z = sz + dz * l;
            if (c.pointBlocked(x, z, own)) break;
            double h = c.natH(x, z);
            if (isWetValue(c.preset, x - c.mapCx, z - c.mapCz, h) || Math.abs(h - hPrev) > 1.05) break;
            if (l > 6 && c.nearestRoadPoint(x, z, 6.0) != null) break;
            hPrev = h;
            n = l;
        }
        if (n < 10) return null;
        // 只留成幾段筆直線，不要每 2 格一個點
        p.add(new double[] { sx + dx * n, sz + dz * n });
        return p;
    }

    private static double heading(RoadSeg s) {
        return Math.atan2(s.z1() - s.z0(), s.x1() - s.x0());
    }

    // ── 對外：小層（支路與田埂、林間步道）────────────────────────────────────────

    /**
     * 從每個小房區接一條支路到最近的道路（可以接在別的支路上，長成樹狀），再補田埂與林間步道。
     * 新增的道路直接加進 roads。
     */
    static void buildSmallNet(Preset preset, long seed, int mapCx, int mapCz, List<DistrictBox> districts,
                              List<CompoundBox> compounds, List<BlockPos> altars, List<MicroPoi> keepMicros, List<RoadSeg> roads) {
        if (compounds.isEmpty() || roads.isEmpty()) return;
        Ctx c = new Ctx(preset, seed, mapCx, mapCz, roads);
        for (DistrictBox d : districts) c.addBox(d.minX(), d.maxX(), d.minZ(), d.maxZ(), 10);
        for (BlockPos a : altars) c.addBox(a.getX(), a.getX(), a.getZ(), a.getZ(), 14);
        for (MicroPoi m : keepMicros) c.addBox(m.x() - m.halfX(), m.x() + m.halfX(), m.z() - m.halfZ(), m.z() + m.halfZ(), 8);
        IdentityHashMap<CompoundBox, int[]> own = new IdentityHashMap<>();
        for (CompoundBox cb : compounds) own.put(cb, c.addBox(cb.minX(), cb.maxX(), cb.minZ(), cb.maxZ(), 5));
        c.ready();

        // 離現有道路近的先接，後面的才能接在它們身上
        // 每次挑「離現有路網最近」的先接，所以離主幹道很遠的也能接在別人的支路上
        IdentityHashMap<CompoundBox, Boolean> linked = new IdentityHashMap<>();
        List<CompoundBox> pending = new ArrayList<>(compounds);
        while (!pending.isEmpty()) {
            CompoundBox best = null;
            double bd = Double.MAX_VALUE;
            for (CompoundBox cb : pending) {
                double d = roadDist(c, cb.centerX(), cb.centerZ());
                if (d < bd) {
                    bd = d;
                    best = cb;
                }
            }
            if (best == null || bd > MAX_LINK) break;
            pending.remove(best);
            if (link(c, best.centerX(), best.centerZ(), own.get(best), BRANCH, 32.0, best.centerX() * 31L + best.centerZ())) linked.put(best, true);
        }
        List<RoadSeg> branches = new ArrayList<>(c.out);

        // 田埂
        for (CompoundBox cb : compounds) {
            if (!linked.containsKey(cb)) continue;
            SplittableRandom rng = new SplittableRandom(seed ^ (cb.centerX() * 0x9E3779B1L) ^ (cb.centerZ() * 0x85EBCA6BL) ^ 0x7101L);
            if (rng.nextInt(100) < 70) ridge(c, cb, own.get(cb), rng);
        }
        // 林間步道：沿支路隔一段岔出去，有的接回別條路、有的是死路
        SplittableRandom rng = new SplittableRandom(seed ^ 0x7102L);
        double acc = 0, next = 24.0 + rng.nextDouble() * 24.0;
        for (RoadSeg s : branches) {
            acc += Math.hypot(s.x1() - s.x0(), s.z1() - s.z0());
            if (acc < next) continue;
            acc = 0;
            next = 34.0 + rng.nextDouble() * 30.0;
            if (rng.nextInt(100) >= 60) continue;
            double mx = (s.x0() + s.x1()) / 2.0, mz = (s.z0() + s.z1()) / 2.0;
            double hd = heading(s) + (rng.nextBoolean() ? 1 : -1) * (Math.PI / 2 + (rng.nextDouble() - 0.5) * 0.7);
            walkRoad(c, mx, mz, hd, 14.0, 34.0 + rng.nextInt(50), 5.0, LANE, rng, true);
        }
        roads.addAll(c.out);
    }

    // ── 對外：野外層（獸徑）──────────────────────────────────────────────────

    /** 通往野外據點的獸徑與野地裡的死路岔路；只回傳新增的路，不改 roads。 */
    static List<RoadSeg> buildTrails(Preset preset, long seed, int mapCx, int mapCz, List<DistrictBox> districts,
                                     List<CompoundBox> compounds, List<BlockPos> altars, List<MicroPoi> micros, List<RoadSeg> roads) {
        if (roads.isEmpty() || preset.theme() == BRMapPresets.Theme.NEON) return List.of(); // 霓虹深城是棋盤街道，沒有獸徑
        Ctx c = new Ctx(preset, seed, mapCx, mapCz, roads);
        for (DistrictBox d : districts) c.addBox(d.minX(), d.maxX(), d.minZ(), d.maxZ(), 10);
        for (CompoundBox cb : compounds) c.addBox(cb.minX(), cb.maxX(), cb.minZ(), cb.maxZ(), 5);
        for (BlockPos a : altars) c.addBox(a.getX(), a.getX(), a.getZ(), a.getZ(), 14);
        IdentityHashMap<MicroPoi, int[]> own = new IdentityHashMap<>();
        for (MicroPoi m : micros) own.put(m, c.addBox(m.x() - m.halfX(), m.x() + m.halfX(), m.z() - m.halfZ(), m.z() + m.halfZ(), 6));
        c.ready();

        for (MicroPoi m : micros) {
            double d = roadDist(c, m.x(), m.z());
            if (d < 22.0 || d > 190.0) continue;
            SplittableRandom rng = new SplittableRandom(seed ^ (m.x() * 0x9E3779B1L) ^ (m.z() * 0x85EBCA6BL) ^ 0x7201L);
            if (rng.nextInt(100) >= 85) continue;
            link(c, m.x(), m.z(), own.get(m), TRAIL, 12.0, m.x() * 17L + m.z());
        }
        // 野地岔路：沿現有的路隔一段岔出去，多半是死路
        SplittableRandom rng = new SplittableRandom(seed ^ 0x7202L);
        double acc = 0, next = 40.0 + rng.nextDouble() * 40.0;
        for (RoadSeg s : new ArrayList<>(c.all)) {
            if (s.kind() == MAIN) continue;
            acc += Math.hypot(s.x1() - s.x0(), s.z1() - s.z0());
            if (acc < next) continue;
            acc = 0;
            next = 60.0 + rng.nextDouble() * 60.0;
            if (rng.nextInt(100) >= 45) continue;
            double mx = (s.x0() + s.x1()) / 2.0, mz = (s.z0() + s.z1()) / 2.0;
            double hd = heading(s) + (rng.nextBoolean() ? 1 : -1) * (Math.PI / 2 + (rng.nextDouble() - 0.5) * 1.0);
            walkRoad(c, mx, mz, hd, 14.0, 22.0 + rng.nextInt(40), 4.0, TRAIL, rng, rng.nextInt(100) < 25);
        }
        return c.out;
    }

    private static double roadDist(Ctx c, double x, double z) {
        int[] p = c.nearestRoadPoint(x, z, MAX_LINK + 10.0);
        return p == null ? Double.MAX_VALUE : Math.hypot(p[0] - x, p[1] - z);
    }
}
