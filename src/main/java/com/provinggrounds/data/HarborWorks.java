package com.provinggrounds.data;

import com.provinggrounds.block.PortBlocks.Part;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: HarborWorks.java
 * 目的: 鐵灣港城碼頭、龍門吊、貨輪的方塊清單與吊臂時間表（第 29 批）。純資料，伺服器放方塊與客戶端畫船共用同一份。
 *   座標：u、v 見 {@link HarborPort}；y 是相對水面方塊的高度（0＝水面那格）；f＝沿船身（正＝船頭），停靠時 u = -side × f。
 */
public final class HarborWorks {

    private HarborWorks() {}

    public record Cell(int u, int y, int v, Part part) {}

    /** 貨櫃（3×3×3）在船上與碼頭上的位置：沿船身 f、船上中心 v、碼頭中心 v、中心高度。 */
    private static final int[] SLOT_F = { -1, 5, -7, 11 };
    public static final int MAX_CONTAINERS = SLOT_F.length, DROP_V = 4, BOX_Y = HarborPort.DECK + 2;
    /** 吊臂橫樑高度、貨櫃吊起時的中心高度、每個貨櫃的作業時間（tick）。 */
    public static final int BEAM_Y = 13, HIGH_Y = 8, CYCLE = 160;
    static final int PICK = 60, DROP = 155;

    public static int slotU(int side, int i) { return -side * SLOT_F[i]; }

    // 支柱與燈避開貨櫃吊運經過的 u（slotU ±1）
    // ── 碼頭與吊車骨架 ──────────────────────────────────────────────────────

    /** 平台、樁柱（往下 6 格，只放在水裡）、吊車支架與軌道、照明。棧橋另外由 {@link #walkway} 給。 */
    public static List<Cell> quay() {
        List<Cell> out = new ArrayList<>();
        int q = HarborPort.QUAY, d = HarborPort.DECK;
        for (int u = -q; u <= q; u++) {
            for (int v = 0; v <= HarborPort.DEPTH; v++) {
                out.add(new Cell(u, d, v, Part.CONCRETE));
                if (v == HarborPort.DEPTH || Math.abs(u) == q) out.add(new Cell(u, d - 1, v, Part.CONCRETE)); // 外緣加厚，擋住從船邊往下看的縫
            }
        }
        for (int u = -q + 1; u < q; u += 6) for (int v : new int[] { 1, 8 }) for (int y = -6; y < d; y++) out.add(new Cell(u, y, v, Part.CONCRETE));
        for (int u : new int[] { -18, -9, 9, 18 }) for (int v : new int[] { 1, 8 }) for (int y = d + 1; y < BEAM_Y - 1; y++) out.add(new Cell(u, y, v, Part.STEEL));
        for (int u = -18; u <= 18; u++) for (int v : new int[] { 1, 8 }) out.add(new Cell(u, BEAM_Y - 1, v, Part.STEEL));
        for (int u : new int[] { -18, 18 }) for (int v = 2; v < 8; v++) out.add(new Cell(u, BEAM_Y - 1, v, Part.STEEL));
        for (int u : new int[] { -3, 3 }) for (int v : new int[] { 1, 8 }) out.add(new Cell(u, BEAM_Y - 2, v, Part.LAMP));
        for (Rung r : ladders()) if (r.y < d - 1 || r.v < 0 && r.y < d) out.add(new Cell(r.u - r.du, r.y, r.v - r.dv, Part.CONCRETE)); // 爬梯背後要有東西可掛
        return out;
    }

    /** 爬梯的一格：(du, dv)＝背對碼頭的方向。 */
    public record Rung(int u, int y, int v, int du, int dv) {}

    /** 碼頭兩端與靠岸側的爬梯，從水面下一格到路面：從船上或碼頭掉進水裡的人要爬得回來（離港時靠船那面會空出來，但船在的時候不能放）。 */
    public static List<Rung> ladders() {
        List<Rung> out = new ArrayList<>();
        int q = HarborPort.QUAY;
        for (int y = -1; y <= HarborPort.DECK; y++) {
            for (int side = -1; side <= 1; side += 2) {
                for (int v : new int[] { 3, 6 }) out.add(new Rung(side * (q + 1), y, v, side, 0));
                out.add(new Rung(side * 12, y, -1, 0, -1));
            }
        }
        return out;
    }

    /** 棧橋每一格的路面高度（世界 Y）與所在的 v（負值）；寬度 -WALK_HALF～WALK_HALF。 */
    public record Step(int v, int y, boolean stair) {}

    public static List<Step> walkway(HarborPort.Site s) {
        List<Step> out = new ArrayList<>();
        for (int n = 1; n <= s.walk(); n++) out.add(new Step(-n, s.walkY(n), n > 1 ? s.walkY(n) > s.walkY(n - 1) : s.walkY(1) > s.deckY()));
        return out;
    }

    // ── 貨輪 ────────────────────────────────────────────────────────────────

    /** 船在 f 處的半寬（船尾方、船頭尖）；船外回 -1。 */
    static int halfWidth(int f) {
        if (f < -19 || f > 18) return -1;
        return f <= 12 ? 4 : f <= 14 ? 3 : f <= 16 ? 2 : f == 17 ? 1 : 0;
    }

    /** 整艘船（不含要卸下的貨櫃）。side＝進港側（決定船頭方向）。 */
    public static List<Cell> ship(int side) {
        Map<Long, Cell> m = new HashMap<>();
        for (int f = -19; f <= 18; f++) {
            int w = halfWidth(f);
            for (int b = -w; b <= w; b++) {
                boolean edge = Math.abs(b) == w || f == -19 || halfWidth(f + 1) < Math.abs(b);
                put(m, side, f, -2, b, Part.HULL_RED);                                   // 船底
                if (edge) for (int y = -1; y <= 1; y++) put(m, side, f, y, b, y < 0 ? Part.HULL_RED : Part.HULL_DARK);
                put(m, side, f, HarborPort.DECK, b, edge ? Part.HULL_DARK : Part.DECK);
                // 舷牆：靠碼頭那側（b=-4）中段留空讓人上下船
                boolean open = b == -4 && f > -11 && f <= 12;
                if (edge && !open) put(m, side, f, 3, b, f >= 14 ? Part.HULL_DARK : Part.WHITE);
            }
        }
        // 船艛：一樓可進入（門朝船頭），上面是封閉的駕駛臺與煙囪
        for (int f = -18; f <= -12; f++) for (int b = -3; b <= 3; b++) {
            boolean wall = f == -18 || f == -12 || Math.abs(b) == 3;
            for (int y = 3; y <= 5; y++) if (wall && !(f == -12 && b == 0 && y < 5)) put(m, side, f, y, b, y == 4 && Math.abs(b) != 3 && f == -12 || y == 4 && f % 2 == 0 && Math.abs(b) == 3 ? Part.WINDOW : Part.WHITE);
            put(m, side, f, 6, b, Part.WHITE);
            if (f >= -17 && f <= -13) for (int y = 7; y <= 9; y++) {
                boolean out = f == -17 || f == -13 || Math.abs(b) == 3;
                if (y == 9 || out) put(m, side, f, y, b, y == 8 && out ? Part.WINDOW : Part.WHITE);
            }
        }
        for (int y = 10; y <= 11; y++) put(m, side, -16, y, 0, y == 11 ? Part.HULL_RED : Part.HULL_DARK);
        put(m, side, -13, 10, 0, Part.LAMP);
        // 船頭桅燈
        put(m, side, 15, 3, 0, Part.WHITE);
        put(m, side, 15, 4, 0, Part.WHITE);
        put(m, side, 15, 5, 0, Part.LAMP);
        // 靠外海那側的裝飾貨櫃（掩體）
        stack(m, side, -9, -5, 4, Part.CARGO_RED);
        stack(m, side, -3, 1, 4, Part.CARGO_BLUE);
        stack(m, side, 3, 7, 4, Part.CARGO_GREEN);
        return new ArrayList<>(m.values());
    }

    private static void stack(Map<Long, Cell> m, int side, int f0, int f1, int top, Part part) {
        for (int f = f0; f <= f1; f++) for (int b = 2; b <= 3; b++) for (int y = 3; y <= top; y++) put(m, side, f, y, b, part);
    }

    private static void put(Map<Long, Cell> m, int side, int f, int y, int b, Part part) {
        Cell c = new Cell(-side * f, y, HarborPort.SHIP_V + b, part);
        m.put(((long) (c.u + 100) << 20) | ((c.y + 100) << 10) | c.v, c);
    }

    /** 第 i 個貨櫃還在船上時的 27 格。 */
    public static List<Cell> supply(int side, int i) {
        List<Cell> out = new ArrayList<>(27);
        int u = slotU(side, i);
        for (int du = -1; du <= 1; du++) for (int dv = -1; dv <= 1; dv++) for (int dy = -1; dy <= 1; dy++) {
            out.add(new Cell(u + du, BOX_Y + dy, HarborPort.SHIP_V + dv, Part.SUPPLY));
        }
        return out;
    }

    // ── 吊臂 ────────────────────────────────────────────────────────────────

    /** 吊臂狀態：橫樑的 u、滑車的 v、吊鉤夾著的貨櫃中心高度 y；box＝正吊著貨櫃。 */
    public record Crane(double u, double v, double y, boolean box) {}

    public static final Crane IDLE = new Crane(0, DROP_V, HIGH_Y, false);

    /** 開始卸貨後第 t tick 的吊臂狀態（共 n 個貨櫃）。 */
    public static Crane crane(int side, int n, double t) {
        if (n <= 0 || t <= 0) return IDLE;
        int i = (int) (t / CYCLE);
        if (i >= n) { // 收工：回到中間
            double k = ease(Math.min(1, (t - n * CYCLE) / 60.0));
            return new Crane(slotU(side, n - 1) * (1 - k), DROP_V, BOX_Y + (HIGH_Y - BOX_Y) * k, false);
        }
        double c = t - i * CYCLE, u = slotU(side, i), from = i == 0 ? 0 : slotU(side, i - 1);
        double startY = i == 0 ? HIGH_Y : BOX_Y;
        if (c < 30) {
            double k = ease(c / 30);
            return new Crane(from + (u - from) * k, DROP_V + (HarborPort.SHIP_V - DROP_V) * k, startY + (HIGH_Y - startY) * Math.min(1, k * 2), false);
        }
        if (c < PICK) return new Crane(u, HarborPort.SHIP_V, HIGH_Y + (BOX_Y - HIGH_Y) * ease((c - 30) / 30), false);
        if (c < 90) return new Crane(u, HarborPort.SHIP_V, BOX_Y + (HIGH_Y - BOX_Y) * ease((c - PICK) / 30), true);
        if (c < 125) return new Crane(u, HarborPort.SHIP_V + (DROP_V - HarborPort.SHIP_V) * ease((c - 90) / 35), HIGH_Y, true);
        return new Crane(u, DROP_V, HIGH_Y + (BOX_Y - HIGH_Y) * ease(Math.min(1, (c - 125) / (DROP - 125.0))), c < DROP);
    }

    private static double ease(double k) { return k * k * (3 - 2 * k); }

    /** 第 t tick 剛好吊起／放下第幾個貨櫃（沒有回 -1）。 */
    public static int picksAt(int t, int n) { return t % CYCLE == PICK && t / CYCLE < n ? t / CYCLE : -1; }
    public static int dropsAt(int t, int n) { return t % CYCLE == DROP && t / CYCLE < n ? t / CYCLE : -1; }
}
