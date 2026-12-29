package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: CastleGorge.java
 * 目的: 山吹城（機關城，第 27 批）的地形與通道規則，全部是純函式（只看預設與種子，不碰方塊），可單元測試。
 *   座標一律用「標準方位」（canonX／canonZ）寫：河谷東西向，南岸是村落、北岸是山城；實際方位由 turn 旋轉或鏡射。
 *   五個區塊：南岸 SOUTH、北岸下層 NORTH_LOW、山腰 NORTH_HIGH、城內 CASTLE、河谷 RIVER。
 *   只有這些地方能往上或過河：三座橋（西、中接下層，高橋接山腰）、山道（下層到山腰）、大小城門（山腰到城內）、
 *   西端的淺灘（南岸到下層，永遠能走）。其餘是垂直岩壁或城牆，表面用不能攀爬的方塊。
 */
public final class CastleGorge {

    private CastleGorge() {}

    public static final int SOUTH = 0, NORTH_LOW = 1, NORTH_HIGH = 2, CASTLE = 3, RIVER = 4;

    public static final int WATER_TOP = 55;
    static final int FORD_BED = 54, RIVER_BED = 50;
    static final int LOW_Y = 75, HIGH_Y = 91, CASTLE_Y = 98, BASIN_Y = 60;
    /** 城牆比城內地面高幾格、牆厚。 */
    public static final int WALL_HEIGHT = 14, WALL_THICK = 3;
    /** 橋面半寬（含兩側矮護欄）、山道半寬、山道長度。 */
    public static final int BRIDGE_HALF = 3, TRAIL_HALF = 4, TRAIL_LENGTH = 38;
    static final int FORD_HALF = 13, CLEAR = 10;
    /** 河谷在地圖半徑外這麼遠就收掉（生成範圍是半徑＋16），水才不會流出去。 */
    private static final int RIVER_END = 6;

    public static boolean is(Preset p) { return p.theme() == Theme.GORGE; }

    /** 這個種子的各項位置（標準方位）。bridges＝西橋、中橋、高橋的 x。 */
    public record Geo(long seed, int radius, int[] bridges, int fordX, int trailX, int trailZ,
                      int castleX0, int castleX1, int castleZ0, int castleZ1, int smallGateZ) {
        public int gateX() { return (castleX0 + castleX1) / 2; }
    }

    private static final Map<String, Geo> CACHE = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Geo> e) { return size() > 16; }
    };

    private static volatile Geo last;

    public static Geo geo(Preset p) {
        Geo l = last;
        if (l != null && l.seed == p.seed() && l.radius == p.radius()) return l;
        synchronized (CACHE) {
            l = CACHE.computeIfAbsent(p.seed() + ":" + p.radius(), k -> compute(p.seed(), p.radius()));
        }
        last = l;
        return l;
    }

    private static int vary(long seed, int n, int amount) {
        return (int) Math.round((BRMapPresets.hash01(n, 27, seed ^ 0xCA57L) - 0.5) * 2 * amount);
    }

    private static Geo compute(long seed, int radius) {
        int[] b = { -40 + vary(seed, 1, 9), 52 + vary(seed, 2, 8), 172 + vary(seed, 3, 8) };
        int tx = b[0] - 28 + vary(seed, 4, 5), cx = 39 + vary(seed, 6, 8);
        int tz = (int) Math.round(cliffRaw(seed, tx));
        return new Geo(seed, radius, b, -214 + vary(seed, 5, 6), tx, tz, cx - 59, cx + 59, -256, -160, -214 + vary(seed, 7, 6));
    }

    static double ss(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    /** 靠近橋的地方把河道拉直，橋才會正對兩岸。 */
    private static double straight(Geo g, double cx) {
        for (int b : g.bridges) if (Math.abs(cx - b) <= 7) return b;
        return cx;
    }

    /** 河道中心線的 z。 */
    public static double riverZ(Geo g, double cx) {
        double x = straight(g, cx);
        return 13.0 * Math.sin(x * 0.0125 + (g.seed & 7)) + 4.0 * Math.sin(x * 0.041);
    }

    /** 河谷半寬。 */
    public static double riverHalf(Geo g, double cx) {
        double x = straight(g, cx);
        return 13.0 + (BRMapPresets.noise2D(x * 0.035, 3.0, g.seed ^ 0x61L) - 0.5) * 4.0;
    }

    private static double cliffRaw(long seed, double cx) {
        double t = ss((cx - 62.0) / 68.0);
        return -113.0 + 121.0 * t + 4.0 * Math.sin(cx * 0.045 + (seed & 3)) * (1.0 - t);
    }

    /** 下層與山腰交界崖線的 z；山道口附近拉直。東段往南彎到河邊，再往東山腰直接臨河。 */
    public static double cliffZ(Geo g, double cx) {
        return Math.abs(cx - g.trailX) <= 9 ? g.trailZ : cliffRaw(g.seed, cx);
    }

    static boolean inTrail(Geo g, double cx, double cz) {
        return Math.abs(cx - g.trailX) <= TRAIL_HALF && cz < g.trailZ && cz >= g.trailZ - TRAIL_LENGTH;
    }

    /** 山道關門所在的那一排。 */
    public static int trailGateZ(Geo g) { return g.trailZ - 3; }

    private static boolean inCastle(Geo g, double cx, double cz) {
        return cx >= g.castleX0 && cx <= g.castleX1 && cz >= g.castleZ0 && cz <= g.castleZ1;
    }

    /** 標準方位座標所在區塊（不看高度；橋面上算 RIVER）。 */
    public static int region(Geo g, double cx, double cz) {
        double d = cz - riverZ(g, cx);
        if (Math.abs(d) <= riverHalf(g, cx) && Math.hypot(cx, cz) < g.radius + RIVER_END) return RIVER;
        if (d > 0) return SOUTH;
        if (inCastle(g, cx, cz)) return CASTLE;
        if (inTrail(g, cx, cz)) return cz > trailGateZ(g) ? NORTH_LOW : NORTH_HIGH;
        return cz < cliffZ(g, cx) ? NORTH_HIGH : NORTH_LOW;
    }

    public static int region(Preset p, double relX, double relZ) {
        return region(geo(p), p.canonX(relX, relZ), p.canonZ(relX, relZ));
    }

    private static double rectDist(double x, double z, double x0, double x1, double z0, double z1) {
        return Math.hypot(Math.max(0, Math.max(x0 - x, x - x1)), Math.max(0, Math.max(z0 - z, z - z1)));
    }

    /** 到最近屏障（河谷邊、崖線、山道、城牆）的約略距離；建築、祭壇、接坡都要離開。 */
    public static double barrierDist(Preset p, double relX, double relZ) {
        Geo g = geo(p);
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        double d = cz - riverZ(g, cx);
        double best = Math.max(0.0, Math.abs(d) - riverHalf(g, cx));
        if (d < 0) {
            double line = cliffZ(g, cx);
            // 崖線在東段是斜的，用左右取樣修正垂直距離
            double slope = Math.abs(cliffRaw(g.seed, cx + 4) - cliffRaw(g.seed, cx - 4)) / 8.0;
            best = Math.min(best, Math.abs(cz - line) / Math.sqrt(1 + slope * slope));
            best = Math.min(best, rectDist(cx, cz, g.trailX - TRAIL_HALF, g.trailX + TRAIL_HALF, g.trailZ - TRAIL_LENGTH, g.trailZ));
            if (inCastle(g, cx, cz)) {
                best = Math.min(best, Math.max(0, Math.min(Math.min(cx - g.castleX0, g.castleX1 - cx), Math.min(cz - g.castleZ0, g.castleZ1 - cz)) - WALL_THICK));
            } else {
                best = Math.min(best, rectDist(cx, cz, g.castleX0, g.castleX1, g.castleZ0, g.castleZ1));
            }
        }
        return best;
    }

    /** 平台與接坡在屏障旁要收掉，岩壁才不會被填成斜坡（0＝不接坡、1＝照常）。 */
    static double blendScale(Preset p, double relX, double relZ) {
        return Math.max(0.0, Math.min(1.0, (barrierDist(p, relX, relZ) - 2.0) / 8.0));
    }

    /** 自然高程（最上面一格方塊的 y，未取整）。 */
    static double height(Preset p, double relX, double relZ) {
        Geo g = geo(p);
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        double riv = riverZ(g, cx), half = riverHalf(g, cx), d = cz - riv, out = Math.abs(d) - half;
        double fordOff = Math.max(0.0, Math.abs(cx - g.fordX) - FORD_HALF);
        if (out <= 0) {
            if (Math.hypot(cx, cz) >= g.radius + RIVER_END) return LOW_Y;
            return Math.max(RIVER_BED + (BRMapPresets.noise2D(cx * 0.08, cz * 0.08, g.seed ^ 0x62L) - 0.5) * 1.6, FORD_BED - fordOff * 0.7);
        }
        double n = (BRMapPresets.noise2D(cx * 0.02, cz * 0.02, g.seed ^ 0x63L) - 0.5) * 3.0;
        double h;
        if (d > 0) {
            // 南岸：由河邊往外一階一階升高的山坡，東側是接高橋的山頭
            double steps = LOW_Y + n + 6.0 * ss((d - 78.0) / 20.0) + 6.0 * ss((d - 150.0) / 20.0);
            double east = ss((cx - 66.0) / 78.0);
            h = steps + (HIGH_Y + n - steps) * east;
            // 西側河岸低地（河邊町屋、碼頭、淺灘）
            double x0 = g.fordX - FORD_HALF - 2, x1 = g.fordX + 124, over = Math.max(0, Math.max(x0 - cx, cx - x1));
            double low = WATER_TOP + Math.min(BASIN_Y - WATER_TOP, Math.max(0.0, out - 1.0) * 0.4) + 0.5 * Math.max(over, d - 96.0 < 0 ? 0 : d - 96.0);
            if (over > 0 && d > 96.0) low = BASIN_Y + 0.5 * Math.hypot(over, d - 96.0);
            h = Math.min(h, low);
        } else if (inTrail(g, cx, cz)) {
            return LOW_Y + (HIGH_Y - LOW_Y) * Math.min(1.0, (g.trailZ - cz) / (TRAIL_LENGTH - 2.0));
        } else if (cz < cliffZ(g, cx)) {
            double castle = inCastle(g, cx, cz) ? 0.0 : rectDist(cx, cz, g.castleX0, g.castleX1, g.castleZ0, g.castleZ1);
            double up = ss(1.0 - (castle - 5.0) / 26.0);
            h = HIGH_Y + n * 0.6;
            h = h + (CASTLE_Y - h) * up;
            double near = rectDist(cx, cz, g.trailX - 5, g.trailX + 5, g.trailZ - TRAIL_LENGTH - 6, g.trailZ - TRAIL_LENGTH + 4);
            h += (HIGH_Y - h) * ss(1.0 - near / 12.0);
        } else {
            h = LOW_Y + n;
            double near = rectDist(cx, cz, g.trailX - 8, g.trailX + 8, g.trailZ, g.trailZ + 8);
            h += (LOW_Y - h) * ss(1.0 - near / 12.0);
            // 淺灘北岸的坡道：寬 2×FORD_HALF，兩側 1:1 的邊坡
            h = Math.min(h, WATER_TOP + Math.max(0.0, out - 1.0) * 0.5 + fordOff);
        }
        // 橋頭：與橋面齊平的平台
        for (int i = 0; i < 3; i++) {
            double near = Math.hypot(Math.max(0, Math.abs(cx - g.bridges[i]) - 7), Math.max(0, out - 10));
            if (near < 14) h += (deckY(i) - h) * ss(1.0 - near / 14.0);
        }
        return h;
    }

    /** 橋面方塊的 y（與兩岸地面同高）。 */
    public static int deckY(int bridge) { return bridge == 2 ? HIGH_Y : LOW_Y; }

    static int waterTop(Preset p, double relX, double relZ) {
        Geo g = geo(p);
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        return Math.hypot(cx, cz) < g.radius + RIVER_END && Math.abs(cz - riverZ(g, cx)) <= riverHalf(g, cx) ? WATER_TOP : BRHydrology.NONE;
    }

    static boolean nearRiver(Preset p, double relX, double relZ) {
        Geo g = geo(p);
        double cx = p.canonX(relX, relZ), cz = p.canonZ(relX, relZ);
        return Math.abs(cz - riverZ(g, cx)) <= riverHalf(g, cx) + 4;
    }

    /** 這個範圍（相對座標）能不能放東西：整塊在同一區、離屏障 margin 格以上、與 y 的高低差不超過 rise。 */
    static boolean fits(Preset p, double x0, double x1, double z0, double z1, double margin, double y, double rise) {
        int want = region(p, (x0 + x1) / 2, (z0 + z1) / 2);
        if (want == RIVER) return false;
        int nx = Math.max(1, (int) Math.ceil((x1 - x0) / 4)), nz = Math.max(1, (int) Math.ceil((z1 - z0) / 4));
        for (int i = 0; i <= nx; i++) {
            for (int k = 0; k <= nz; k++) {
                double x = x0 + (x1 - x0) * i / nx, z = z0 + (z1 - z0) * k / nz;
                if (region(p, x, z) != want || barrierDist(p, x, z) < margin) return false;
                if (Math.abs(height(p, x, z) - y) > rise) return false;
            }
        }
        return true;
    }

    // ── 城區與道路 ────────────────────────────────────────────────────────────

    /** 各城區中心（標準方位），順序同預設的 districts：主城、武家屋敷、城下町、河岸町、山吹村、東見臺、高地湯宿。 */
    static int[][] districtSpots(long seed, int radius) {
        Geo g = compute(seed, radius);
        return new int[][] {
            { g.gateX(), -206 },
            { g.trailX - 54, -176 + vary(seed, 11, 4) },
            { g.trailX - 52 + vary(seed, 12, 5), -62 + vary(seed, 13, 3) },
            { g.fordX + 68 + vary(seed, 14, 5), 62 },
            { 18 + vary(seed, 15, 10), 122 + vary(seed, 16, 8) },
            { 176 + vary(seed, 17, 6), 108 + vary(seed, 18, 6) },
            { 196 + vary(seed, 19, 5), -92 + vary(seed, 20, 5) }
        };
    }

    /** 主幹道：依橋、山道、城門的位置拉固定路線，不讓道路亂穿河谷與崖壁。 */
    static List<RoadSeg> mainRoads(Preset p, int mapCx, int mapCz) {
        Geo g = geo(p);
        int[][] c = districtSpots(g.seed, g.radius);
        int a = g.bridges[0], b = g.bridges[1], h = g.bridges[2], gx = g.gateX(), top = g.trailZ - TRAIL_LENGTH;
        List<int[][]> lines = new ArrayList<>();
        // 南岸
        lines.add(new int[][] { c[3], { g.fordX + 128, 66 }, { a - 26, 58 }, { a, 56 }, { (a + b) / 2, 74 }, { b, 58 }, { b + 42, 70 }, { h - 34, 88 }, c[5] });
        lines.add(new int[][] { { (a + b) / 2, 74 }, c[4] });
        // 三座橋
        lines.add(new int[][] { { a, 56 }, { a, -58 } });
        lines.add(new int[][] { { b, 58 }, { b, -50 } });
        lines.add(new int[][] { c[5], { h, 74 }, { h, -56 }, c[6] });
        // 淺灘
        lines.add(new int[][] { c[3], { g.fordX, 56 }, { g.fordX, -58 }, { g.fordX + 24, -66 }, c[2] });
        // 北岸下層
        lines.add(new int[][] { c[2], { g.trailX, -66 }, { a, -58 }, { (a + b) / 2, -62 }, { b, -50 } });
        // 山道、山腰、兩座城門
        lines.add(new int[][] { { g.trailX, -66 }, { g.trailX, top - 6 }, c[1] });
        lines.add(new int[][] { { g.trailX, top - 6 }, { gx - 40, -141 }, { gx, -140 }, { gx, g.castleZ1 - 22 }, c[0] });
        lines.add(new int[][] { c[1], { g.castleX0 - 16, g.smallGateZ }, { g.castleX0 + 18, g.smallGateZ }, { gx - 14, -206 }, c[0] });
        lines.add(new int[][] { { gx, -140 }, { gx + 46, -126 }, { gx + 92, -112 }, c[6] });
        List<RoadSeg> segs = new ArrayList<>();
        for (int[][] line : lines) {
            for (int i = 0; i + 1 < line.length; i++) {
                int[] s = line[i], e = line[i + 1];
                int parts = Math.max(1, (int) Math.round(Math.hypot(e[0] - s[0], e[1] - s[1]) / 13.0));
                int px = s[0], pz = s[1];
                for (int k = 1; k <= parts; k++) {
                    double t = k / (double) parts;
                    double x = s[0] + (e[0] - s[0]) * t, z = s[1] + (e[1] - s[1]) * t;
                    // 橋、山道、城門這些直線段不抖；其餘的路中段左右彎一點
                    if (k < parts && s[0] != e[0] && s[1] != e[1]) {
                        double w = (BRMapPresets.noise2D(x * 0.03, z * 0.03, g.seed ^ 0x64L) - 0.5) * 14.0 * Math.sin(t * Math.PI);
                        double len = Math.hypot(e[0] - s[0], e[1] - s[1]);
                        x += -(e[1] - s[1]) / len * w;
                        z += (e[0] - s[0]) / len * w;
                    }
                    int nx = (int) Math.round(x), nz = (int) Math.round(z);
                    segs.add(new RoadSeg(mapCx + worldX(p, px, pz), mapCz + worldZ(p, px, pz), mapCx + worldX(p, nx, nz), mapCz + worldZ(p, nx, nz), 2, false));
                    px = nx;
                    pz = nz;
                }
            }
        }
        return segs;
    }

    // ── 方位轉換 ──────────────────────────────────────────────────────────────

    /** 標準方位 → 世界相對座標（canonX／canonZ 的反函式）。 */
    public static int worldX(Preset p, int cx, int cz) {
        int t = p.turn();
        return ((t & 1) != 0 ? -1 : 1) * ((t & 4) != 0 ? cz : cx);
    }

    public static int worldZ(Preset p, int cx, int cz) {
        int t = p.turn();
        return ((t & 2) != 0 ? -1 : 1) * ((t & 4) != 0 ? cx : cz);
    }
}
