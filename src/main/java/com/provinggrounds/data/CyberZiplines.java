package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingStyle;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

/**
 * 檔案: CyberZiplines.java（第 26 批）
 * 目的: 霓虹深城的滑索（電動，往上往下都行）規劃與施工。完全由「已擺好的大建築與天橋」決定性算出，不存進佈局紀錄：
 *   - 每棟樓屋頂四面外牆正中央各有一個「吊臂」位置：屋頂地板往外伸 3 格（3 格寬），盡頭是一座「門型固定架」：
 *     左右各一根 3 格高的柱子（相隔 5 格）、頂上橫樑，橫樑正中央是滑索馬達座（方塊）；柱子之間淨空 3 格寬 × 2 格高，
 *     玩家站在馬達座正下方按互動鍵上索，下索也落在同一個位置，身體不會進到方塊裡。
 *     在屋頂邊緣把女兒牆開一個 3 格寬的口，人可以走出去；吊臂完全在大樓外面，所以滑索往外走時人不會碰到屋簷與牆。
 *   - 第一種：樓頂對樓頂（兩棟樓互相面對、水平距離 16～90 格，高度差不限，電動所以往高往低都行）。
 *   - 第二種：樓頂對地面（吊臂往外 16～32 格的地面固定架：5×3 小平台加同樣的門型架，避開道路）。
 *   - 線的兩端是兩個馬達座方塊，各自記著對方的位置（ZiplineAnchorBlockEntity）；線本身是畫出來的，沒有碰撞。
 *   - 檢查：線上每個取樣點的「吊掛人體」（線下 2.6 格到線上 0.7 格、半徑 0.6）不碰任何大樓（含屋頂天線／看板）與天橋走廊；
 *     地面立柱離大樓、天橋、祭壇、其他立柱夠遠。
 * 所有規則是純資料（{@link #plan}），施工用 {@link Sink} 抽象，測試不需要 Minecraft 世界。
 */
public final class CyberZiplines {

    private CyberZiplines() {}

    /** 馬達座在佔地盒外幾格；吊臂從真正的外牆（比佔地盒內縮 1～2 格）一路接過去。 */
    public static final int BOOM = 3;
    /** 馬達座在站立面（地板方塊）以上第幾格：柱高 3、橫樑與馬達座在第 3 格，腳站第 1 格，頭頂與橫樑之間留 0.2 格。 */
    public static final int POLE = 3;
    /** 固定架左右柱子離中線幾格（柱子相隔 5 格，中間淨空 3 格寬）。 */
    public static final int POST = 2;
    /** 吊掛的人：腳在線下幾格（與 Zipline.HANG 一致）。 */
    private static final double BODY_BELOW = 2.6, BODY_ABOVE = 0.7, BODY_R = 0.6;
    private static final int MIN_LEN = 16, MAX_LEN = 90, MAX_ROOF_LINES = 12, MAX_GROUND_LINES = 10;

    /**
     * 滑索的一端。roof＝屋頂吊臂：edgeX／edgeZ 是屋頂邊緣的女兒牆格、baseY 是屋頂地板 y；
     * 地面立柱：edgeX／edgeZ 不用、baseY 是地面方塊 y。x,y,z 是馬達座方塊本身，nx,nz 是吊臂往外的方向。
     */
    public record End(boolean roof, int x, int y, int z, int nx, int nz, int baseY, int edgeX, int edgeZ) {
        public BlockPos pos() { return new BlockPos(x, y, z); }

        /** 吊臂長度：從女兒牆格外側到馬達座柱子。 */
        public int boom() { return Math.abs(x - edgeX) + Math.abs(z - edgeZ); }
    }

    public record Line(End a, End b) {}

    /** 方塊寫入介面。 */
    public interface Sink {
        void set(int x, int y, int z, Block block);
    }

    // ── 幾何 ───────────────────────────────────────────────────────────────

    private static boolean isCyber(PlacedBuilding b) { return b.bp().style() == BuildingStyle.CYBER; }

    private static int floors(PlacedBuilding b) { return (b.bp().height() - 8) / 5; }

    /** 屋頂地板方塊的 y。 */
    static int roofY(PlacedBuilding b) { return b.y() + floors(b) * 5; }

    private static int midX(PlacedBuilding b) { return (b.minX() + b.maxX()) / 2; }

    private static int midZ(PlacedBuilding b) { return (b.minZ() + b.maxZ()) / 2; }

    /** 屋頂上的天線、看板、停機坪燈柱會長多高（淨空判斷要避開）。 */
    private static int propsHeight(PlacedBuilding b) {
        String id = b.bp().id();
        if (id.startsWith("cy_spire_") || id.startsWith("cy_block_")) return 17;
        if (id.startsWith("cy_vault_") || id.startsWith("cy_arcade_")) return 10;
        return 5;
    }

    /** 四個面：0 北(-Z)、1 南(+Z)、2 西(-X)、3 東(+X)。 */
    private static final int[][] N = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };

    private static End roofEnd(PlacedBuilding b, int face) {
        int ex, ez;
        switch (face) {
            case 0 -> { ex = midX(b); ez = b.minZ(); }
            case 1 -> { ex = midX(b); ez = b.maxZ(); }
            case 2 -> { ex = b.minX(); ez = midZ(b); }
            default -> { ex = b.maxX(); ez = midZ(b); }
        }
        int top = roofY(b);
        int x = ex + N[face][0] * BOOM, z = ez + N[face][1] * BOOM;
        int[] w = CyberSkybridges.walls(b);
        if (face == 0) ez = w[2]; else if (face == 1) ez = w[3]; else if (face == 2) ex = w[0]; else ex = w[1];
        return new End(true, x, top + POLE, z, N[face][0], N[face][1], top, ex, ez);
    }

    private static double[] center(End e) { return new double[] { e.x() + 0.5, e.y() + 0.5, e.z() + 0.5 }; }

    /** 一條橋的包圍盒（含走廊 ±3），用來快速排除。 */
    private record BridgeBox(int minX, int maxX, int minZ, int maxZ, int deckY, List<int[]> center) {}

    private static List<BridgeBox> boxes(List<CyberSkybridges.Bridge> bridges) {
        List<BridgeBox> out = new ArrayList<>();
        for (CyberSkybridges.Bridge br : bridges) {
            int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
            for (int[] c : br.center()) {
                x0 = Math.min(x0, c[0]); x1 = Math.max(x1, c[0]);
                z0 = Math.min(z0, c[1]); z1 = Math.max(z1, c[1]);
            }
            out.add(new BridgeBox(x0 - 4, x1 + 4, z0 - 4, z1 + 4, br.deckY(), br.center()));
        }
        return out;
    }

    /** 吊掛的人沿線走一遍有沒有碰到大樓或天橋。ignore 是兩端的大樓（吊臂在它外面，只需要檢查屋頂以上）。 */
    private static boolean clear(double[] a, double[] b, List<PlacedBuilding> cy, List<BridgeBox> bridges) {
        double len = Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]));
        int steps = Math.max(2, (int) Math.ceil(len / 0.5));
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double x = a[0] + (b[0] - a[0]) * t, y = a[1] + (b[1] - a[1]) * t, z = a[2] + (b[2] - a[2]) * t;
            double feet = y - BODY_BELOW, head = y + BODY_ABOVE;
            for (PlacedBuilding o : cy) {
                if (x < o.minX() - BODY_R || x > o.maxX() + 1 + BODY_R || z < o.minZ() - BODY_R || z > o.maxZ() + 1 + BODY_R) continue;
                if (head >= o.y() && feet <= roofY(o) + propsHeight(o)) return false;
            }
            for (BridgeBox bb : bridges) {
                if (x < bb.minX() || x > bb.maxX() || z < bb.minZ() || z > bb.maxZ()) continue;
                if (head < bb.deckY() || feet > bb.deckY() + 5) continue;
                for (int[] c : bb.center()) {
                    if (Math.abs(x - (c[0] + 0.5)) <= 2.5 + BODY_R && Math.abs(z - (c[1] + 0.5)) <= 2.5 + BODY_R) return false;
                }
            }
        }
        return true;
    }

    private static double sq(double v) { return v * v; }

    /** 吊臂的格子（屋頂外側 3 格＋柱子）會不會撞到別棟樓。 */
    private static boolean boomFree(End e, PlacedBuilding self, List<PlacedBuilding> cy) {
        for (PlacedBuilding o : cy) {
            if (o == self) continue;
            if (e.x() >= o.minX() - 1 && e.x() <= o.maxX() + 1 && e.z() >= o.minZ() - 1 && e.z() <= o.maxZ() + 1
                && e.baseY() <= roofY(o) + propsHeight(o)) return false;
            // 吊臂中間幾格（3 格寬）與尾端固定架（5 格寬）
            for (int k = 1; k <= e.boom(); k++) {
                int reach = k == e.boom() ? POST : 1;
                for (int lat = -reach; lat <= reach; lat++) {
                    int x = e.edgeX() + e.nx() * k - e.nz() * lat, z = e.edgeZ() + e.nz() * k + e.nx() * lat;
                    if (x >= o.minX() - 1 && x <= o.maxX() + 1 && z >= o.minZ() - 1 && z <= o.maxZ() + 1) return false;
                }
            }
        }
        return true;
    }

    private static boolean groundFree(int x, int z, List<PlacedBuilding> cy, List<BridgeBox> bridges, List<BlockPos> altars,
                                      List<End> groundEnds, double cx, double cz, double maxDist, BiPredicate<Integer, Integer> onRoad) {
        if (Math.hypot(x - cx, z - cz) > maxDist - 2) return false; // 5 格寬的平台要整個在範圍內
        for (int dx = -3; dx <= 3; dx += 3) for (int dz = -3; dz <= 3; dz += 3) if (onRoad.test(x + dx, z + dz)) return false;
        for (PlacedBuilding o : cy) {
            if (x >= o.minX() - 4 && x <= o.maxX() + 4 && z >= o.minZ() - 4 && z <= o.maxZ() + 4) return false;
        }
        for (BridgeBox bb : bridges) {
            if (x >= bb.minX() - 1 && x <= bb.maxX() + 1 && z >= bb.minZ() - 1 && z <= bb.maxZ() + 1) return false;
        }
        for (BlockPos a : altars) if (Math.hypot(a.getX() - x, a.getZ() - z) < 11) return false;
        for (End g : groundEnds) if (Math.hypot(g.x() - x, g.z() - z) < 8) return false;
        return true;
    }

    // ── 規劃 ───────────────────────────────────────────────────────────────

    /**
     * 依已擺放的大建築與天橋算出所有滑索。cx、cz、maxDist：地圖中心與最遠可到的距離；
     * groundY：地面方塊的 y（取地形高度；純資料測試傳入固定值）；altars：祭壇位置（立柱要離開）。
     */
    public static List<Line> plan(List<PlacedBuilding> all, List<CyberSkybridges.Bridge> bridges, List<BlockPos> altars,
                                  double cx, double cz, double maxDist, BiFunction<Integer, Integer, Integer> groundY) {
        return plan(all, bridges, altars, cx, cz, maxDist, groundY, (x, z) -> false);
    }

    /** onRoad：這一格是不是道路（地面固定架不蓋在路上）。 */
    public static List<Line> plan(List<PlacedBuilding> all, List<CyberSkybridges.Bridge> bridges, List<BlockPos> altars,
                                  double cx, double cz, double maxDist, BiFunction<Integer, Integer, Integer> groundY,
                                  BiPredicate<Integer, Integer> onRoad) {
        List<PlacedBuilding> cy = new ArrayList<>();
        for (PlacedBuilding b : all) if (isCyber(b)) cy.add(b);
        cy.sort(Comparator.comparingInt(PlacedBuilding::originX).thenComparingInt(PlacedBuilding::originZ));
        List<BridgeBox> bb = boxes(bridges);
        List<Line> out = new ArrayList<>();
        Set<Integer> used = new HashSet<>(); // building index * 4 + face

        // 樓頂對樓頂
        record Cand(int ai, int fa, int bi, int fb, End ea, End eb, double h, double dy) {}
        List<Cand> cands = new ArrayList<>();
        for (int i = 0; i < cy.size(); i++) {
            for (int j = i + 1; j < cy.size(); j++) {
                PlacedBuilding a = cy.get(i), b = cy.get(j);
                double dx = midX(b) - midX(a), dz = midZ(b) - midZ(a), d = Math.hypot(dx, dz);
                if (d < 1) continue;
                int fa = bestFace(dx, dz), fb = bestFace(-dx, -dz);
                if (N[fa][0] * dx + N[fa][1] * dz < 0.5 * d || N[fb][0] * -dx + N[fb][1] * -dz < 0.5 * d) continue;
                End ea = roofEnd(a, fa), eb = roofEnd(b, fb);
                double h = Math.hypot(eb.x() - ea.x(), eb.z() - ea.z());
                if (h < MIN_LEN || h > MAX_LEN) continue;
                // 兩端吊臂都要在對方外面、彼此方向也要朝外（水平分量為正）
                double ux = (eb.x() - ea.x()) / h, uz = (eb.z() - ea.z()) / h;
                if (ux * ea.nx() + uz * ea.nz() < 0.5 || -ux * eb.nx() - uz * eb.nz() < 0.5) continue;
                cands.add(new Cand(i, fa, j, fb, ea, eb, h, Math.abs(eb.y() - ea.y())));
            }
        }
        cands.sort(Comparator.comparingDouble((Cand c) -> -c.dy()).thenComparingDouble(Cand::h)
            .thenComparingInt(Cand::ai).thenComparingInt(Cand::bi));
        int roofLines = 0;
        for (Cand c : cands) {
            if (roofLines >= MAX_ROOF_LINES) break;
            int ka = c.ai() * 4 + c.fa(), kb = c.bi() * 4 + c.fb();
            if (used.contains(ka) || used.contains(kb)) continue;
            if (Math.hypot(c.ea().x() - cx, c.ea().z() - cz) > maxDist || Math.hypot(c.eb().x() - cx, c.eb().z() - cz) > maxDist) continue;
            if (!boomFree(c.ea(), cy.get(c.ai()), cy) || !boomFree(c.eb(), cy.get(c.bi()), cy)) continue;
            if (!clear(center(c.ea()), center(c.eb()), cy, bb)) continue;
            used.add(ka);
            used.add(kb);
            out.add(new Line(c.ea(), c.eb()));
            roofLines++;
        }

        // 樓頂對地面：高樓優先，每棟最多一條
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < cy.size(); i++) if (floors(cy.get(i)) >= 5) order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> -floors(cy.get(i))).thenComparingInt(i -> i));
        List<End> groundEnds = new ArrayList<>();
        int groundLines = 0;
        int[] lens = { 20, 26, 16, 32 };
        int[] lats = { 0, -5, 5 };
        for (int bi : order) {
            if (groundLines >= MAX_GROUND_LINES) break;
            PlacedBuilding b = cy.get(bi);
            boolean placed = false;
            for (int f = 0; f < 4 && !placed; f++) {
                if (used.contains(bi * 4 + f)) continue;
                End re = roofEnd(b, f);
                if (Math.hypot(re.x() - cx, re.z() - cz) > maxDist || !boomFree(re, b, cy)) continue;
                for (int len : lens) {
                    for (int lat : lats) {
                        int gx = re.x() + re.nx() * len + (-re.nz()) * lat, gz = re.z() + re.nz() * len + re.nx() * lat;
                        if (!groundFree(gx, gz, cy, bb, altars, groundEnds, cx, cz, maxDist, onRoad)) continue;
                        int gy = groundY.apply(gx, gz);
                        End ge = new End(false, gx, gy + POLE, gz, re.nx(), re.nz(), gy, gx, gz);
                        if (!clear(center(re), center(ge), cy, bb)) continue;
                        used.add(bi * 4 + f);
                        groundEnds.add(ge);
                        out.add(new Line(re, ge));
                        groundLines++;
                        placed = true;
                        break;
                    }
                    if (placed) break;
                }
            }
        }
        return out;
    }

    private static int bestFace(double dx, double dz) {
        return Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? 3 : 2) : (dz > 0 ? 1 : 0);
    }

    // ── 施工 ───────────────────────────────────────────────────────────────

    /** 施工：吊臂、柱子、地面小平台與馬達座方塊本身（anchor）。兩端互相記錄位置由呼叫端用 {@link Line} 設定。 */
    public static void build(Sink s, List<Line> lines, Block anchor) {
        for (Line l : lines) {
            buildEnd(s, l.a(), anchor);
            buildEnd(s, l.b(), anchor);
        }
    }

    /** 往外方向 (nx,nz)、側向位移 lat 之後，相對 (x,z) 的位置。側向軸＝(-nz, nx)。 */
    private static int lx(int x, int nz, int lat) { return x - nz * lat; }

    private static int lz(int z, int nx, int lat) { return z + nx * lat; }

    private static void buildEnd(Sink s, End e, Block anchor) {
        int nx = e.nx(), nz = e.nz();
        int top = e.baseY();
        if (e.roof()) {
            // 女兒牆在吊臂這一段（3 格寬）打開，走得出去
            for (int lat = -1; lat <= 1; lat++) {
                for (int y = top + 1; y <= top + 3; y++) s.set(lx(e.edgeX(), nz, lat), y, lz(e.edgeZ(), nx, lat), Blocks.AIR);
            }
            for (int k = 1; k <= e.boom(); k++) {
                int reach = k == e.boom() ? POST : 1;
                int x = e.edgeX() + nx * k, z = e.edgeZ() + nz * k;
                for (int lat = -reach; lat <= reach; lat++) {
                    s.set(lx(x, nz, lat), top, lz(z, nx, lat), k == e.boom() && lat == 0 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.POLISHED_BLACKSTONE);
                    for (int y = top + 1; y <= top + 3; y++) s.set(lx(x, nz, lat), y, lz(z, nx, lat), Blocks.AIR);
                }
            }
        } else {
            int x = e.x(), z = e.z();
            for (int along = -1; along <= 1; along++) {
                for (int lat = -POST; lat <= POST; lat++) {
                    int px = x + nx * along - nz * lat, pz = z + nz * along + nx * lat;
                    s.set(px, top, pz, along == 0 && lat == 0 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.POLISHED_BLACKSTONE);
                    for (int y = top + 1; y <= top + 3; y++) s.set(px, y, pz, Blocks.AIR);
                }
            }
        }
        // 門型固定架：左右柱子＋橫樑，橫樑正中央是馬達座
        int x = e.x(), z = e.z();
        for (int side = -1; side <= 1; side += 2) {
            for (int y = top + 1; y <= top + POLE; y++) s.set(lx(x, nz, side * POST), y, lz(z, nx, side * POST), Blocks.BLACK_CONCRETE);
            s.set(lx(x, nz, side * POST), top + POLE, lz(z, nx, side * POST), Blocks.SEA_LANTERN); // 柱頂燈，遠處也認得出入口
        }
        for (int lat = -1; lat <= 1; lat++) s.set(lx(x, nz, lat), top + POLE, lz(z, nx, lat), Blocks.BLACK_CONCRETE);
        s.set(x, e.y(), z, anchor);
    }
}
