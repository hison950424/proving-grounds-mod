package com.provinggrounds.lift;

/**
 * 檔案: LiftPanel.java（純規則，有單測）
 * 目的: 電梯車廂內的大面板版面：17 顆按鈕（1～15 樓、開門、關門）的位置，以及「準心落在面板上哪個座標」對應到哪一顆。
 *   版面單位是 1/16 格（像素，與貼圖同密度）；原點在面板左下角，x 向右（從車廂內面對面板看）、y 向上。
 *   貼圖與預覽圖由 tools/make_elevator_assets.py 產生，裡面的版面數字要與這裡一致（改這裡就要同步改腳本）。
 */
public final class LiftPanel {

    /** 按鈕編號：0～14＝由下往上、由左往右的第 1～15 樓，15＝開門、16＝關門。 */
    public static final int OPEN = 15, CLOSE = 16, COUNT = 17;
    /** 面板寬、高（像素）、離平台表面的高度（格）、面板厚度（像素）。 */
    public static final double WIDTH = 15, HEIGHT = 30, BOTTOM = 0.08, DEPTH = 1.5;
    /** 一排幾顆、幾排（樓層鈕）。 */
    public static final int COLS = 3, ROWS = 5;
    /** 準心到面板最遠幾格。 */
    public static final double REACH = 2.5;

    /** 面板上的一塊矩形（像素，左下角到右上角）。 */
    public record Rect(double x0, double y0, double x1, double y1) {
        public double cx() { return (x0 + x1) / 2; }
        public double cy() { return (y0 + y1) / 2; }
    }

    /** 樓層顯示窗（頂端那一塊）。 */
    public static final Rect HEADER = new Rect(2, 26, 13, 29);

    private static final Rect[] RECTS = new Rect[COUNT];

    static {
        for (int i = 0; i < LiftMath.MAX_STOPS; i++) {
            int col = i % COLS, row = i / COLS;
            double x = 2 + col * 4, y = 6 + row * 4;
            RECTS[i] = new Rect(x, y, x + 3, y + 3);
        }
        RECTS[OPEN] = new Rect(2, 1, 7, 4);
        RECTS[CLOSE] = new Rect(8, 1, 13, 4);
    }

    private LiftPanel() {}

    public static Rect rect(int button) { return RECTS[button]; }

    public static boolean isFloor(int button) { return button >= 0 && button < OPEN; }

    /** 樓層按鈕上的字（只有數字，樓層名稱寫在顯示窗）。 */
    public static String label(int button) { return Integer.toString(button + 1); }

    /**
     * 準心落在面板上 (x, y)（像素）時按到哪一顆；沒有回傳 -1。
     * 每顆按鈕向外多算半個像素，剛好蓋住 1 像素寬的縫，所以縫上不會按空、也不會同時按到兩顆。
     */
    public static int hit(double x, double y) {
        for (int i = 0; i < COUNT; i++) {
            Rect r = RECTS[i];
            if (x >= r.x0 - 0.5 && x < r.x1 + 0.5 && y >= r.y0 - 0.5 && y < r.y1 + 0.5) return i;
        }
        return -1;
    }

    /** 面板朝車廂內的那一面離所在底座格中心有幾格（背貼牆、厚 DEPTH 像素）。 */
    public static double faceOffset() { return 0.5 - DEPTH / 16.0; }

    /**
     * 視線打到面板上的位置。面板在 (cx, cz)（底座格中心）靠 (sx, sz) 那一側的牆上，下緣在 surface + BOTTOM。
     * 回傳 {面板上的 x 像素, y 像素, 視線距離}；沒打到面板（背對、太遠、超出面板範圍）回傳 null。dir 要是單位向量。
     */
    public static double[] project(double cx, double cz, int sx, int sz, double surface,
                                   double ex, double ey, double ez, double dx, double dy, double dz) {
        double facing = dx * sx + dz * sz;
        if (facing <= 1.0e-6) return null;
        double off = faceOffset(), px = cx + sx * off, pz = cz + sz * off;
        double t = ((px - ex) * sx + (pz - ez) * sz) / facing;
        if (t < 0 || t > REACH) return null;
        double hx = ex + dx * t, hy = ey + dy * t, hz = ez + dz * t;
        double u = (hx - px) * -sz + (hz - pz) * sx; // 面向牆時的右手邊（北牆：+x）
        double x = u * 16 + WIDTH / 2, y = (hy - (surface + BOTTOM)) * 16;
        if (x < 0 || x > WIDTH || y < 0 || y > HEIGHT) return null;
        return new double[] { x, y, t };
    }

    /** 這顆樓層鈕對應的停靠樓層索引（沒有那一層回傳 -1，門鈕也回傳 -1）。 */
    public static int floorIndex(int button, int stopCount) { return isFloor(button) && button < stopCount ? button : -1; }
}
