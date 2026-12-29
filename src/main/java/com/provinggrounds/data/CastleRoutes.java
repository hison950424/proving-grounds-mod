package com.provinggrounds.data;

import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.CastleGorge.Geo;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntToDoubleFunction;

/**
 * 檔案: CastleRoutes.java
 * 目的: 山吹城（機關城）的大範圍走法（純函式，可單元測試）：把地圖看成幾個區塊與連接它們的通道（三橋、淺灘、山道、兩座城門），
 *   算出從這裡到目標下一個該去的通道口。AI 的逐格尋路節點有限，看不到這麼遠的繞路，所以由這裡先給中繼點（modes/br/ai/AiCastle）。
 */
public final class CastleRoutes {

    private CastleRoutes() {}

    /** 永遠能走的淺灘。 */
    public static final int FORD = -1;

    /** 一條通道：兩端所在區塊與站立點（標準方位）。 */
    public record Passage(int mechanism, int regionA, int ax, int az, int regionB, int bx, int bz) {}

    /**
     * 下一步：往相對座標 (x, z)、腳的高度 y 走。
     * mechanism＝接下來要通過的機關（FORD 或機關編號）；entering＝已經在通道口、下一步就是穿過去；sideB＝目前在 B 側。
     */
    public record Step(int mechanism, double x, double y, double z, boolean entering, boolean sideB) {}

    public static List<Passage> passages(Preset p) {
        Geo g = CastleGorge.geo(p);
        List<Passage> out = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            int b = g.bridges()[i];
            out.add(new Passage(i, CastleGorge.SOUTH, b, CastleWorks.southBank(g, b) + 5,
                i == 2 ? CastleGorge.NORTH_HIGH : CastleGorge.NORTH_LOW, b, CastleWorks.northBank(g, b) - 5));
        }
        out.add(new Passage(CastleWorks.TRAIL, CastleGorge.NORTH_LOW, g.trailX(), g.trailZ() + 4,
            CastleGorge.NORTH_HIGH, g.trailX(), CastleGorge.trailGateZ(g) - 6));
        out.add(new Passage(CastleWorks.BIG_GATE, CastleGorge.NORTH_HIGH, g.gateX(), g.castleZ1() + 5,
            CastleGorge.CASTLE, g.gateX(), g.castleZ1() - 7));
        out.add(new Passage(CastleWorks.SMALL_GATE, CastleGorge.NORTH_HIGH, g.castleX0() - 5, g.smallGateZ(),
            CastleGorge.CASTLE, g.castleX0() + 7, g.smallGateZ()));
        out.add(new Passage(FORD, CastleGorge.SOUTH, g.fordX(), CastleWorks.southBank(g, g.fordX()) + 5,
            CastleGorge.NORTH_LOW, g.fordX(), CastleWorks.northBank(g, g.fordX()) - 5));
        return out;
    }

    /**
     * 關上這座機關能不能擋住敵人：自己在通道的一側，敵人在另一側（或正在這座橋上），而且他過來最短的路就是走這裡。
     * 座標都是相對地圖中心；ey＝敵人腳的高度；closed 同 {@link #next}。
     */
    public static boolean cuts(Preset p, int mechanism, double mx, double mz, double ex, double ey, double ez, IntToDoubleFunction closed) {
        Geo g = CastleGorge.geo(p);
        int mine = CastleGorge.region(p, mx, mz), theirs = CastleGorge.region(p, ex, ez);
        for (Passage q : passages(p)) {
            if (q.mechanism() != mechanism) continue;
            if (mine != q.regionA() && mine != q.regionB()) return false;
            if (theirs == CastleGorge.RIVER) {
                return mechanism >= 0 && mechanism < CastleWorks.TRAIL && ey >= CastleGorge.deckY(mechanism) - 1
                    && Math.abs(p.canonX(ex, ez) - g.bridges()[mechanism]) <= CastleGorge.BRIDGE_HALF + 1;
            }
            if (theirs != (mine == q.regionA() ? q.regionB() : q.regionA())) return false;
            Step s = next(p, ex, ey, ez, mx, mz, closed);
            return s != null && s.mechanism() == mechanism;
        }
        return false;
    }

    /**
     * 同一區塊、或不需要中繼點時回傳 null。
     * @param closed 機關目前的代價（格數）：0＝通行，大於 0＝關著但等得到或打得開，無限大＝不考慮
     */
    @Nullable
    public static Step next(Preset p, double sx, double sy, double sz, double gx, double gz, IntToDoubleFunction closed) {
        Geo g = CastleGorge.geo(p);
        double cx = p.canonX(sx, sz), cz = p.canonZ(sx, sz), tx = p.canonX(gx, gz), tz = p.canonZ(gx, gz);
        int from = CastleGorge.region(g, cx, cz), to = CastleGorge.region(g, tx, tz);
        if (from == to || to == CastleGorge.RIVER) return null;
        List<Passage> ps = passages(p);
        int onBridge = -1;
        if (from == CastleGorge.RIVER) {
            for (int i = 0; i < 3; i++) if (Math.abs(cx - g.bridges()[i]) <= CastleGorge.BRIDGE_HALF + 1 && sy >= CastleGorge.deckY(i) - 1) onBridge = i;
        }
        int n = ps.size() * 2 + 2, start = n - 2, goal = n - 1;
        double[] nx = new double[n], nz = new double[n];
        int[] reg = new int[n];
        for (int i = 0; i < ps.size(); i++) {
            Passage q = ps.get(i);
            nx[2 * i] = q.ax(); nz[2 * i] = q.az(); reg[2 * i] = q.regionA();
            nx[2 * i + 1] = q.bx(); nz[2 * i + 1] = q.bz(); reg[2 * i + 1] = q.regionB();
        }
        nx[start] = cx; nz[start] = cz; reg[start] = from;
        nx[goal] = tx; nz[goal] = tz; reg[goal] = to;
        double[] dist = new double[n];
        int[] prev = new int[n];
        boolean[] done = new boolean[n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dist[start] = 0;
        while (true) {
            int u = -1;
            for (int i = 0; i < n; i++) if (!done[i] && dist[i] < Double.POSITIVE_INFINITY && (u < 0 || dist[i] < dist[u])) u = i;
            if (u < 0 || u == goal) break;
            done[u] = true;
            for (int v = 0; v < n; v++) {
                if (done[v] || v == start) continue;
                double w = Math.hypot(nx[u] - nx[v], nz[u] - nz[v]);
                if (u != start && v != goal && (u ^ 1) == v) {
                    int m = ps.get(u / 2).mechanism();
                    if (m != FORD) w += closed.applyAsDouble(m);
                } else if (u == start && from == CastleGorge.RIVER) {
                    // 橋上：只能走到這座橋的兩端；在水裡：只有淺灘上得了岸
                    if (v == goal || (onBridge >= 0 ? v / 2 != onBridge : ps.get(v / 2).mechanism() != FORD)) continue;
                } else if (reg[u] != reg[v]) continue;
                if (dist[u] + w < dist[v]) {
                    dist[v] = dist[u] + w;
                    prev[v] = u;
                }
            }
        }
        if (prev[goal] < 0) return null;
        List<Integer> path = new ArrayList<>();
        for (int v = goal; v != start; v = prev[v]) path.add(0, v);
        int k = 0;
        // 已經站在通道口：下一個目的地是通道的另一端
        if (path.size() > 1 && (path.get(0) ^ 1) == path.get(1) && Math.hypot(nx[path.get(0)] - cx, nz[path.get(0)] - cz) < 3.0) k = 1;
        int v = path.get(k);
        if (v == goal) return null;
        boolean enter = k == 1;
        int px = (int) nx[v], pz = (int) nz[v];
        return new Step(ps.get(v / 2).mechanism(), CastleGorge.worldX(p, px, pz) + 0.5, CastleWorks.groundY(p, px, pz) + 1.0,
            CastleGorge.worldZ(p, px, pz) + 0.5, enter, enter == ((v & 1) == 0));
    }
}
