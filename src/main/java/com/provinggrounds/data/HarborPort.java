package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Theme;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: HarborPort.java
 * 目的: 鐵灣港城「貨輪靠港」的碼頭選址與航線（第 29 批）。純函式：同一份佈局結果固定，不碰世界，可單元測試。
 *   座標用「碼頭座標」：u＝沿岸、v＝往外海（0＝碼頭平台靠陸地那排），以佈局的標準方位（海在 +z）換算到世界，八種方位共用。
 *   碼頭平台 u -19～19、v 0～9；貨輪停在 v 10～18（中心 14）；棧橋從平台往陸地延伸 walk 格。
 */
public final class HarborPort {

    private HarborPort() {}

    /** 碼頭平台半長、深度；棧橋半寬。 */
    public static final int QUAY = 19, DEPTH = 9, WALK_HALF = 2;
    /** 貨輪中心線的 v、半寬、半長。 */
    public static final int SHIP_V = 14, SHIP_HALF = 4, SHIP_LEN = 19;
    /** 甲板與碼頭路面比水面方塊高幾格。 */
    public static final int DECK = 2;
    private static final int MAX_WALK = 64, MAX_RISE = 10;

    /**
     * 一個碼頭位置。ox／oz＝(u=0, v=0) 的世界座標；turn＝佈局方位；waterY＝水面方塊高度；walk＝棧橋長度；rise＝接岸處比碼頭路面高幾格；
     * side＝貨輪從 u 的正（1）或負（-1）側進港、往另一側離港；runU／runV＝航線在沿岸與外海方向的長度。
     */
    public record Site(int ox, int oz, int turn, int waterY, int walk, int rise, int side, int runU, int runV) {
        public int x(int u, int v) { return ox + dx(turn, u, v); }
        public int z(int u, int v) { return oz + dz(turn, u, v); }
        public int deckY() { return waterY + DECK; }
        public BlockPos at(int u, int y, int v) { return new BlockPos(x(u, v), y, z(u, v)); }

        /** 棧橋第 n 格（1＝靠平台、walk＝靠岸）的路面高度：靠岸那段一格一階爬上去。 */
        public int walkY(int n) { return deckY() + Math.max(0, rise - (walk - n)); }

        /** 世界座標換回碼頭座標（dx、dz 的反函式）。 */
        public int u(int wx, int wz) { return (turn & 4) != 0 ? sz(turn) * (wz - oz) : sx(turn) * (wx - ox); }
        public int v(int wx, int wz) { return (turn & 4) != 0 ? sx(turn) * (wx - ox) : sz(turn) * (wz - oz); }

        /** 這一欄在貨輪停靠、碼頭平台或棧橋的範圍內（外加 margin 格）。 */
        public boolean covers(int wx, int wz, int margin) {
            int u = u(wx, wz), v = v(wx, wz);
            if (Math.abs(u) <= QUAY + margin && v >= -margin && v <= SHIP_V + SHIP_HALF + margin) return true;
            return Math.abs(u) <= WALK_HALF + margin && v < 0 && v >= -walk - margin;
        }
    }

    private static int sx(int turn) { return (turn & 1) != 0 ? -1 : 1; }
    private static int sz(int turn) { return (turn & 2) != 0 ? -1 : 1; }
    public static int dx(int turn, int u, int v) { return sx(turn) * ((turn & 4) != 0 ? v : u); }
    public static int dz(int turn, int u, int v) { return sz(turn) * ((turn & 4) != 0 ? u : v); }
    public static double dx(int turn, double u, double v) { return sx(turn) * ((turn & 4) != 0 ? v : u); }
    public static double dz(int turn, double u, double v) { return sz(turn) * ((turn & 4) != 0 ? u : v); }

    // ── 航線 ────────────────────────────────────────────────────────────────

    /**
     * 貨輪相對停靠位置的位移（u、v）與船頭方向（碼頭座標的單位向量）。
     * progress：0＝外海起點、1＝靠妥；out＝離港（同一條曲線的另一側，1 時已在外海）。
     */
    public record Pose(double u, double v, double hu, double hv) {}

    public static Pose pose(int side, int runU, int runV, double progress, boolean out) {
        double p = Math.max(0, Math.min(1, progress));
        double far = out ? p * p : (1 - p) * (1 - p); // 進港減速、離港加速
        double u = (out ? -side : side) * runU * far, v = runV * far * far;
        double hu = -side * (double) runU, hv = (out ? 2 : -2) * runV * far;
        double len = Math.hypot(hu, hv);
        return new Pose(u, v, hu / len, hv / len);
    }

    // ── 選址 ────────────────────────────────────────────────────────────────

    /** 為了讓貨輪通過與停靠，最多願意挖掉幾格淺灘（開局挖、對局結束由方塊帳本還原）。 */
    static final int[] MAX_DREDGE = { 3200, 7500 }; // 先找好挖的，真的沒有才放寬
    /** 航道要挖到水面下幾格。 */
    public static final int CLEAR = 3;
    private static final int[] RUN_U = { 160, 125, 90, 60 }, RUN_V = { 45, 15 };

    /** 碼頭座標系的地面高度（惰性計算，選址時同一欄會問很多次）。 */
    private static final class Ground {
        final Plan plan;
        final int turn, r, w;
        final short[] h;

        Ground(Plan plan) {
            this.plan = plan;
            turn = plan.preset.turn();
            r = plan.preset.radius() + 80;
            w = 2 * r + 1;
            h = new short[w * w];
            java.util.Arrays.fill(h, Short.MIN_VALUE);
        }

        int at(int cx, int cz) {
            if (Math.abs(cx) > r || Math.abs(cz) > r) return 0;
            int i = (cx + r) * w + cz + r;
            if (h[i] == Short.MIN_VALUE) h[i] = (short) plan.surfaceY(plan.centerX + dx(turn, cx, cz), plan.centerZ + dz(turn, cx, cz));
            return h[i];
        }
    }

    private record Rough(int cx, int cz, int side, int runU, int runV, double score) {}

    /** 依合適程度排序的碼頭位置（最多 6 個）；不是鐵灣港城或沒有合適海岸就回空清單。 */
    public static List<Site> sites(Plan plan) {
        if (plan.preset.theme() != Theme.HARBOR) return List.of();
        Ground g = new Ground(plan);
        for (int max : MAX_DREDGE) {
            List<Site> out = sites(plan, g, max);
            if (!out.isEmpty()) return out;
        }
        return List.of();
    }

    private static List<Site> sites(Plan plan, Ground g, int maxDredge) {
        List<Site> out = new ArrayList<>();
        int water = plan.preset.waterLevel();
        List<Rough> rough = new ArrayList<>();
        for (int cx = -200; cx <= 200; cx += 8) {
            for (int cz = 40; cz <= plan.preset.radius() - 18; cz += 4) {
                if (g.at(cx, cz + SHIP_V) >= water || g.at(cx, cz + DEPTH) > water + 1) continue;
                for (int runV : RUN_V) for (int runU : RUN_U) for (int side = -1; side <= 1; side += 2) {
                    double c = roughCost(g, cx, cz, side, runU, runV, water);
                    // 挖得少、離中心近、航程長的優先
                    if (c < maxDredge * 1.5) rough.add(new Rough(cx, cz, side, runU, runV, c + Math.hypot(cx, cz) * 4 - runU * 14 - runV * 6));
                }
            }
        }
        rough.sort(java.util.Comparator.comparingDouble(Rough::score));
        int tried = 0;
        for (Rough q : rough) {
            if (out.size() >= 6 || ++tried > 400) break;
            boolean near = false;
            for (Site o : out) if (Math.abs(o.ox - plan.centerX - dx(g.turn, q.cx, q.cz)) + Math.abs(o.oz - plan.centerZ - dz(g.turn, q.cx, q.cz)) < 24) near = true;
            if (near) continue;
            Site s = new Site(plan.centerX + dx(g.turn, q.cx, q.cz), plan.centerZ + dz(g.turn, q.cx, q.cz), g.turn, water, 0, 0, q.side, q.runU, q.runV);
            if (!quayFree(plan, s)) continue;
            int walk = walkLength(plan, g, q.cx, q.cz, s);
            if (walk < 0 || dredge(plan, g, q.cx, q.cz, s) > maxDredge) continue;
            out.add(new Site(s.ox, s.oz, g.turn, water, walk & 255, walk >> 8, q.side, q.runU, q.runV));
        }
        return out;
    }

    /** 粗估要挖的格數（航線抽樣）；超出地圖回很大的值。 */
    private static double roughCost(Ground g, int cx, int cz, int side, int runU, int runV, int water) {
        double cost = 0, limit = g.plan.preset.radius() + 14;
        for (int leg = 0; leg < 2; leg++) {
            for (int i = 0; i < 10; i++) {
                Pose p = pose(side, runU, runV, 1 - Math.sqrt(i / 10.0), false);
                double pu = leg == 0 ? p.u : -p.u;
                for (int b = -SHIP_HALF; b <= SHIP_HALF; b += SHIP_HALF) {
                    int x = (int) Math.round(cx + pu), z = (int) Math.round(cz + SHIP_V + p.v + b);
                    if (Math.hypot(x, z) > limit) return 1e9;
                    cost += Math.max(0, g.at(x, z) - (water - CLEAR)) * (runU / 10.0) * 3.5;
                }
            }
        }
        return cost;
    }

    /** 航線與停靠範圍掃過的所有欄（碼頭座標，打包成 long），選址算土方與開局挖航道共用。 */
    public static java.util.Set<Long> channel(Site s) {
        java.util.Set<Long> cells = new java.util.HashSet<>();
        for (int leg = 0; leg < 2; leg++) {
            for (int i = 0; i <= 160; i++) {
                double far = i / 160.0; // 沿岸位移的比例：等距取樣
                Pose p = pose(s.side, s.runU, s.runV, leg == 0 ? 1 - Math.sqrt(far) : Math.sqrt(far), leg == 1);
                for (int f = -SHIP_LEN - 1; f <= SHIP_LEN + 1; f++) {
                    if (f != -SHIP_LEN - 1 && f != SHIP_LEN + 1 && i % 8 != 0) continue; // 中段每 8 步補一次就連得起來
                    for (int b = -SHIP_HALF - 1; b <= SHIP_HALF + 1; b++) {
                        int u = (int) Math.round(p.u + p.hu * f - p.hv * b), v = (int) Math.round(SHIP_V + p.v + p.hv * f + p.hu * b);
                        if (v > DEPTH) cells.add(((long) u << 32) ^ (v & 0xffffffffL));
                    }
                }
            }
        }
        return cells;
    }

    public static int cellU(long c) { return (int) (c >> 32); }
    public static int cellV(long c) { return (int) c; }

    private static int dredge(Plan plan, Ground g, int cx, int cz, Site s) {
        int n = 0, k = 0;
        for (long c : channel(s)) {
            int u = cellU(c), v = cellV(c);
            int h = g.at(cx + u, cz + v);
            n += Math.max(0, h - (s.waterY - CLEAR));
            if (h > s.waterY + 8) return Integer.MAX_VALUE; // 不挖高地
            if (h >= s.waterY && ++k % 7 == 0 && busy(plan, s.x(u, v), s.z(u, v), 7)) return Integer.MAX_VALUE;
        }
        for (int u = -QUAY; u <= QUAY; u++) for (int v = 0; v <= DEPTH; v++) {
            int h = g.at(cx + u, cz + v);
            if (h > s.deckY() + 2) return Integer.MAX_VALUE;
            n += Math.max(0, h - s.deckY());
        }
        return n;
    }

    private static boolean quayFree(Plan plan, Site s) {
        for (int u = -QUAY; u <= QUAY; u += 6) for (int v = 0; v <= DEPTH; v += DEPTH) if (busy(plan, s.x(u, v), s.z(u, v), 6)) return false;
        return true;
    }

    /** 棧橋要多長才接上陸地（低 8 位）與接岸處比路面高幾格（高位）；太長或會撞到東西回 -1。 */
    private static int walkLength(Plan plan, Ground g, int cx, int cz, Site s) {
        for (int n = 1; n <= MAX_WALK; n++) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (int u = -WALK_HALF; u <= WALK_HALF; u++) {
                int h = g.at(cx + u, cz - n);
                lo = Math.min(lo, h);
                hi = Math.max(hi, h);
            }
            if (busy(plan, s.x(0, -n), s.z(0, -n), 5)) return -1;
            if (lo >= s.waterY + 1 && mainland(g, cx, cz - n, s.waterY)) { // 陸地比路面最多低一格；比較高就用階梯接上去
                int rise = Math.max(0, hi - s.deckY());
                return rise <= MAX_RISE && rise <= n - 1 && hi - lo <= 2 ? (n - 1) | rise << 8 : -1;
            }
            if (hi > s.deckY() + 3) return -1;
        }
        return -1;
    }

    /** 往內陸 24 格內大多是陸地（不是接到小沙洲）。 */
    private static boolean mainland(Ground g, int cx, int cz, int water) {
        int land = 0;
        for (int d = 0; d < 24; d += 2) if (g.at(cx, cz - d) > water) land++;
        return land >= 10;
    }

    /** 附近有建築、小房區、祭壇、據點、掩體。 */
    private static boolean busy(Plan plan, int x, int z, int m) {
        for (BRMapLayout.PlacedBuilding b : plan.buildings) if (x >= b.minX() - m && x <= b.maxX() + m && z >= b.minZ() - m && z <= b.maxZ() + m) return true;
        for (BRMapLayout.SmallBuilding b : plan.smallBuildings) if (x >= b.minX() - m && x <= b.maxX() + m && z >= b.minZ() - m && z <= b.maxZ() + m) return true;
        for (BRMapLayout.CompoundBox b : plan.compounds) if (x >= b.minX() - m && x <= b.maxX() + m && z >= b.minZ() - m && z <= b.maxZ() + m) return true;
        for (BlockPos a : plan.altars) if (Math.hypot(a.getX() - x, a.getZ() - z) < m + 5) return true;
        for (BRMapLayout.MicroPoi p : plan.microPois) if (Math.hypot(p.x() - x, p.z() - z) < m + 9) return true;
        for (BRMapLayout.CoverSpot c : plan.covers) if (Math.hypot(c.x() - x, c.z() - z) < m + 3) return true;
        return false;
    }
}
