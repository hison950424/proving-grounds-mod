package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingStyle;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: CyberSkybridges.java
 * 目的: 霓虹深城高樓之間的玻璃天橋。完全由「已擺好的大建築位置」算出來（不存進佈局紀錄，同一份計畫永遠算出同一批天橋）：
 *   - 每棟樓四面外牆正中央各有一個寬 5 的門位（十字廳通道的盡頭），一面最多接一條橋；
 *   - 兩棟樓的門位在直線上相對、相距 7～36 格就拉一條橋（兩門不在同一條線上時中間折一次，Z 字形）；
 *   - 橋面高度分三層（第 26 批）：第 3 層地板（建築基準 +15，所有樓）、第 6 層（+30，兩端都有 7 層以上）、第 9 層（+45，兩端都有 10 層以上），
 *     5 格寬、玻璃牆、頂棚，與樓內地板同高，兩端各把外牆打通 3 格高；同一面外牆每個高度各可接一條橋；
 *   - 橋不穿過任何大建築，也不與別條橋相疊；太長的橋中間加支柱落地，成為地面的掩體。
 * 所有規則是純資料（{@link #plan}），施工用 {@link Sink} 抽象，測試不需要 Minecraft 世界。
 */
public final class CyberSkybridges {

    private CyberSkybridges() {}

    /** 橋面在建築基準以上第幾格（第 3 層地板）。 */
    public static final int DECK_LEVEL = 15;
    /** 橋面可用的高度（建築基準以上的格數）：第 3、6、9 層地板，每層樓高 5。 */
    public static final int[] LEVELS = { DECK_LEVEL, 30, 45 };
    private static final int MIN_GAP = 5, MAX_GAP = 36, MAX_JOG = 28;

    /** 一條橋：中心線格子（依序，含兩端緊貼外牆的格）、橋面方塊 y、地面 y，以及兩端的開口位置。 */
    public record Bridge(List<int[]> center, int deckY, int groundY, List<Gate> gates) {}

    /** 外牆開口：真正外牆上的中心格，alongX＝橋沿 X 方向走（開口沿 Z 展開 5 格）；out＝往外的方向（±1）、gap＝外牆到佔地盒外緣隔幾格（橋面要補到牆邊）。 */
    public record Gate(int wallX, int wallZ, boolean alongX, int out, int gap) {}

    /**
     * 大樓真正外牆的座標 { minX, maxX, minZ, maxZ }：佔地盒（PlacedBuilding.min／max）比外牆大，
     * 前後各多 1 格、左右各多 2 格（見 BRMapLayout.footprint）。
     */
    static int[] walls(PlacedBuilding b) {
        int mx = b.facing().getStepX() != 0 ? 1 : 2, mz = b.facing().getStepX() != 0 ? 2 : 1;
        return new int[] { b.minX() + mx, b.maxX() - mx, b.minZ() + mz, b.maxZ() - mz };
    }

    private static Gate gate(PlacedBuilding b, boolean alongX, int out) {
        int[] w = walls(b);
        return alongX ? new Gate(out > 0 ? w[1] : w[0], midZ(b), true, out, w[0] - b.minX())
            : new Gate(midX(b), out > 0 ? w[3] : w[2], false, out, w[2] - b.minZ());
    }

    /** 方塊寫入介面。 */
    public interface Sink {
        void set(int x, int y, int z, Block block);
    }

    private record Cand(PlacedBuilding a, PlacedBuilding b, boolean alongX, int len, int level) {}

    /** 這個高度的地板存在於該棟樓（地板第 k 層在 5k，要比屋頂低至少一層）。 */
    private static boolean hasFloor(PlacedBuilding b, int level) {
        int floors = (b.bp().height() - 8) / 5; // 藍圖高度＝層數×5＋8（CyberBuildings.register）
        return floors > level / 5;
    }

    private static boolean isCyber(PlacedBuilding b) {
        return b.bp().style() == BuildingStyle.CYBER;
    }

    private static int midX(PlacedBuilding b) { return (b.minX() + b.maxX()) / 2; }

    private static int midZ(PlacedBuilding b) { return (b.minZ() + b.maxZ()) / 2; }

    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

    /** 依已擺放的大建築算出所有天橋。cx、cz、maxDist：地圖中心與橋面可到的最遠距離。 */
    public static List<Bridge> plan(List<PlacedBuilding> all, double cx, double cz, double maxDist) {
        List<PlacedBuilding> cy = new ArrayList<>();
        for (PlacedBuilding b : all) if (isCyber(b)) cy.add(b);
        List<Cand> cands = new ArrayList<>();
        for (PlacedBuilding a : cy) {
            for (PlacedBuilding b : cy) {
                if (a == b || a.y() != b.y()) continue;
                for (int level : LEVELS) {
                    if (!hasFloor(a, level) || !hasFloor(b, level)) continue;
                    if (a.maxX() < b.minX()) {
                        int gap = b.minX() - a.maxX() - 1, dz = Math.abs(midZ(a) - midZ(b));
                        if (gap >= (dz == 0 ? 3 : MIN_GAP) && gap <= MAX_GAP && dz <= MAX_JOG) cands.add(new Cand(a, b, true, gap + dz, level));
                    }
                    if (a.maxZ() < b.minZ()) {
                        int gap = b.minZ() - a.maxZ() - 1, dx = Math.abs(midX(a) - midX(b));
                        if (gap >= (dx == 0 ? 3 : MIN_GAP) && gap <= MAX_GAP && dx <= MAX_JOG) cands.add(new Cand(a, b, false, gap + dx, level));
                    }
                }
            }
        }
        cands.sort(Comparator.comparingInt(Cand::len)
            .thenComparingInt(Cand::level).thenComparingInt(c -> c.a().originX()).thenComparingInt(c -> c.a().originZ())
            .thenComparingInt(c -> c.b().originX()).thenComparingInt(c -> c.b().originZ()));

        List<Bridge> out = new ArrayList<>();
        // 每個高度各自記橋面佔地與已用外牆面（不同高度的橋可以上下疊在同一條走廊）
        java.util.Map<Integer, Set<Long>> usedByLevel = new java.util.HashMap<>();
        Set<String> faces = new HashSet<>();
        for (Cand c : cands) {
            Set<Long> used = usedByLevel.computeIfAbsent(c.level(), l -> new HashSet<>());
            String fa = faceKey(c.a(), c.alongX() ? 'E' : 'S') + "@" + c.level(), fb = faceKey(c.b(), c.alongX() ? 'W' : 'N') + "@" + c.level();
            if (faces.contains(fa) || faces.contains(fb)) continue;
            List<int[]> center = path(c);
            Set<Long> deck = deckCells(center, all);
            Set<Long> foot = new HashSet<>();
            boolean ok = true;
            for (long k : deck) {
                int x = (int) (k >> 32), z = (int) k;
                if (Math.hypot(x - cx, z - cz) > maxDist) { ok = false; break; }
                for (int dx = -1; dx <= 1 && ok; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long kk = key(x + dx, z + dz);
                        if (used.contains(kk)) { ok = false; break; }
                        foot.add(kk);
                    }
                }
                if (!ok) break;
                for (PlacedBuilding o : all) {
                    if (o == c.a() || o == c.b()) continue;
                    if (x >= o.minX() - 1 && x <= o.maxX() + 1 && z >= o.minZ() - 1 && z <= o.maxZ() + 1) { ok = false; break; }
                }
                if (!ok) break;
            }
            if (!ok) continue;
            used.addAll(foot);
            faces.add(fa);
            faces.add(fb);
            List<Gate> gates = List.of(gate(c.a(), c.alongX(), 1), gate(c.b(), c.alongX(), -1));
            out.add(new Bridge(center, c.a().y() + c.level(), c.a().y(), gates));
        }
        // 低的先蓋：高橋的落地支柱穿過低橋走廊時，要由高橋最後把柱子補滿
        out.sort(Comparator.comparingInt(br -> br.deckY() - br.groundY()));
        return out;
    }

    private static String faceKey(PlacedBuilding b, char face) {
        return b.originX() + "," + b.originZ() + face;
    }

    /** 中心線：A 的門位出來，到中間折到 B 的高度（座標），再接到 B 的門位。 */
    private static List<int[]> path(Cand c) {
        List<int[]> p = new ArrayList<>();
        if (c.alongX()) {
            int x0 = c.a().maxX() + 1, x1 = c.b().minX() - 1, za = midZ(c.a()), zb = midZ(c.b());
            int xm = (x0 + x1) / 2;
            for (int x = x0; x <= xm; x++) p.add(new int[] { x, za });
            int step = Integer.signum(zb - za);
            for (int z = za + step; step != 0 && z != zb + step; z += step) p.add(new int[] { xm, z });
            for (int x = xm + 1; x <= x1; x++) p.add(new int[] { x, zb });
        } else {
            int z0 = c.a().maxZ() + 1, z1 = c.b().minZ() - 1, xa = midX(c.a()), xb = midX(c.b());
            int zm = (z0 + z1) / 2;
            for (int z = z0; z <= zm; z++) p.add(new int[] { xa, z });
            int step = Integer.signum(xb - xa);
            for (int x = xa + step; step != 0 && x != xb + step; x += step) p.add(new int[] { x, zm });
            for (int z = zm + 1; z <= z1; z++) p.add(new int[] { xb, z });
        }
        return p;
    }

    private static boolean inAny(List<PlacedBuilding> all, int x, int z) {
        for (PlacedBuilding b : all) if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ()) return true;
        return false;
    }

    /** 橋面格子：中心線每格左右各 2 格（5 寬），不含任何建築佔地。 */
    static Set<Long> deckCells(List<int[]> center, List<PlacedBuilding> all) {
        Set<Long> deck = new HashSet<>();
        for (int[] c : center) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    int x = c[0] + dx, z = c[1] + dz;
                    if (!inAny(all, x, z)) deck.add(key(x, z));
                }
            }
        }
        return deck;
    }

    /** 這根柱子（2×2）會不會穿過另一條較低橋的走廊（橋面與頭頂 4 格）。 */
    private static boolean pillarHitsLowerBridge(Bridge br, int[] c, List<Bridge> bridges, java.util.Map<Bridge, Set<Long>> decks) {
        for (Bridge o : bridges) {
            if (o == br || o.deckY() >= br.deckY() || o.deckY() + 4 < br.groundY()) continue;
            Set<Long> d = decks.get(o);
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) if (d.contains(key(c[0] + dx, c[1] + dz))) return true;
            }
        }
        return false;
    }

    /** 施工：橋面、玻璃牆、頂棚、燈、落地支柱，最後打通兩端外牆。 */
    public static void build(Sink s, List<Bridge> bridges, List<PlacedBuilding> all) {
        // 每條橋的橋面格子（高橋的落地支柱不能穿進低橋的走廊，要先知道別條橋佔哪裡）
        java.util.Map<Bridge, Set<Long>> decks = new java.util.IdentityHashMap<>();
        for (Bridge br : bridges) decks.put(br, deckCells(br.center(), all));
        for (Bridge br : bridges) {
            Set<Long> deck = decks.get(br);
            int yd = br.deckY();
            for (long k : deck) {
                int x = (int) (k >> 32), z = (int) k;
                s.set(x, yd, z, ((x + z) & 3) == 0 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.POLISHED_BLACKSTONE);
                for (int y = yd + 1; y <= yd + 3; y++) s.set(x, y, z, Blocks.AIR);
                boolean lamp = ((x * 3 + z * 5) & 7) == 0;
                s.set(x, yd + 4, z, lamp ? Blocks.SEA_LANTERN : Blocks.BLACK_CONCRETE);
                if (((x + z) & 7) == 3) s.set(x, yd - 1, z, Blocks.PEARLESCENT_FROGLIGHT);
                // 邊緣：八鄰有不是橋面又不是建築的格子，就立玻璃牆（立柱每 4 格）
                boolean edge = false;
                for (int dx = -1; dx <= 1 && !edge; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        int nx = x + dx, nz = z + dz;
                        if (!deck.contains(key(nx, nz)) && !inAny(all, nx, nz)) { edge = true; break; }
                    }
                }
                if (edge) {
                    boolean post = ((x + z) & 3) == 0;
                    for (int y = yd + 1; y <= yd + 3; y++) {
                        s.set(x, y, z, post ? Blocks.BLACK_CONCRETE : Blocks.CYAN_STAINED_GLASS_PANE);
                    }
                    s.set(x, yd + 3, z, post ? Blocks.SEA_LANTERN : Blocks.MAGENTA_STAINED_GLASS_PANE);
                }
            }
            // 落地支柱：長橋每 12 格一組 2×2，從地面一路到橋面下
            for (int i = 6; i < br.center().size() - 6; i += 12) {
                int[] c = br.center().get(i);
                if (pillarHitsLowerBridge(br, c, bridges, decks)) continue;
                for (int dx = 0; dx <= 1; dx++) {
                    for (int dz = 0; dz <= 1; dz++) {
                        for (int y = br.groundY(); y < yd; y++) s.set(c[0] + dx, y, c[1] + dz, Blocks.BLACK_CONCRETE);
                    }
                }
                s.set(c[0], br.groundY() + 1, c[1], Blocks.SEA_LANTERN);
            }
            // 兩端：橋面補到真正的外牆邊（兩側玻璃牆），再把外牆打通 5 寬 3 高
            for (Gate g : br.gates()) {
                for (int k = 1; k <= g.gap(); k++) {
                    for (int d = -2; d <= 2; d++) {
                        int x = g.wallX() + (g.alongX() ? g.out() * k : d), z = g.wallZ() + (g.alongX() ? d : g.out() * k);
                        s.set(x, yd, z, Blocks.POLISHED_BLACKSTONE);
                        for (int y = yd + 1; y <= yd + 3; y++) s.set(x, y, z, Math.abs(d) == 2 ? Blocks.CYAN_STAINED_GLASS_PANE : Blocks.AIR);
                        s.set(x, yd + 4, z, Blocks.BLACK_CONCRETE);
                    }
                }
                for (int d = -2; d <= 2; d++) {
                    int x = g.alongX() ? g.wallX() : g.wallX() + d, z = g.alongX() ? g.wallZ() + d : g.wallZ();
                    for (int y = yd + 1; y <= yd + 3; y++) s.set(x, y, z, Blocks.AIR);
                }
            }
        }
    }
}
