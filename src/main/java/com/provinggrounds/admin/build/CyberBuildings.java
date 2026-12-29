package com.provinggrounds.admin.build;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.provinggrounds.admin.build.BuildingStyle.CYBER;

/**
 * 檔案: CyberBuildings.java
 * 目的: 霓虹深城（賽博龐克）的高樓：8 種結構 × 4 種霓虹色系 ＝ 32 棟可進入的大樓。
 *   結構規則（所有樓共用，天橋與樓梯測試都靠這個）：
 *   - 局部座標：lx 左右（中心 0，半寬 hw）、lz 前後（0 是正面外牆、depth-1 是背面外牆）、ly 往上；
 *   - 每層高 5（地板 1＋淨高 4），第 k 層地板在 ly = 5k，最上面一層 floors 是屋頂地板；
 *   - 十字廳：寬 5 的主通道貫穿前後與左右（x∈[-2,2]、z∈[zm-2,zm+2]），一樓四面外牆各開一道門，
 *     各層十字廳永遠淨空、不放任何家具，天橋就接在這四個「門位」（見 {@link Geo}）；
 *   - 兩座樓梯在對角的兩個象限（雙跑折返、每層 5 階，兩條梯段中間有玻璃欄杆，通到屋頂）；
 *   - 另外兩個象限是房間，依樓層類型擺掩體與物資點。
 *   不使用木頭儲物箱與門（全部開放門洞），AI 與玩家都走得過。
 *   電梯：每棟兩部封閉式升降梯（第 32 批），各在一個房間象限靠十字廳的角落（見 shaft()），門開向主通道，不佔通道寬度。
 */
final class CyberBuildings {

    private CyberBuildings() {}

    static final int FLOOR_H = 5;

    /** 一棟樓的幾何資料（給天橋用）：寬、深、層數。門位在四面外牆正中央，寬 5。 */
    record Geo(int width, int depth, int floors) {
        int hw() { return (width - 1) / 2; }
        int zm() { return (depth - 1) / 2; }
        int height() { return floors * FLOOR_H; }
    }

    private static final Map<String, Geo> GEO = new HashMap<>();

    /** 這個藍圖 ID 是不是霓虹高樓，是的話回傳幾何資料。 */
    static Geo geoOf(String id) {
        return GEO.get(id);
    }

    enum Kind { LOBBY, OFFICE, SHOPS, SERVER, FLATS, CLINIC, ARCADE, MARKET }

    enum Roof { HELIPAD, ANTENNA, BILLBOARD, GARDEN }

    /** 霓虹色系。 */
    record Colorway(String key, String name, Block wall, Block trim, Block neonA, Block neonB, Block pane, Block glass,
                    Block floor, Block cover, Block coverTop) {}

    /** 方塊表放在內部類別：註冊藍圖（測試環境沒有方塊登錄）時不會碰到 Blocks。 */
    private static final class Pal {
    static final Colorway[] COLORS = {
        new Colorway("m", "洋紅", Blocks.GRAY_CONCRETE, Blocks.BLACK_CONCRETE, Blocks.PEARLESCENT_FROGLIGHT, Blocks.SEA_LANTERN,
            Blocks.MAGENTA_STAINED_GLASS_PANE, Blocks.MAGENTA_STAINED_GLASS, Blocks.POLISHED_BLACKSTONE, Blocks.GRAY_CONCRETE, Blocks.SMOOTH_STONE_SLAB),
        new Colorway("c", "藍青", Blocks.BLACK_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.SEA_LANTERN, Blocks.PEARLESCENT_FROGLIGHT,
            Blocks.CYAN_STAINED_GLASS_PANE, Blocks.CYAN_STAINED_GLASS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.LIGHT_GRAY_CONCRETE, Blocks.SMOOTH_STONE_SLAB),
        new Colorway("a", "琥珀", Blocks.GRAY_CONCRETE, Blocks.BLACK_CONCRETE, Blocks.OCHRE_FROGLIGHT, Blocks.SHROOMLIGHT,
            Blocks.ORANGE_STAINED_GLASS_PANE, Blocks.ORANGE_STAINED_GLASS, Blocks.POLISHED_BLACKSTONE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.SMOOTH_STONE_SLAB),
        new Colorway("g", "翠綠", Blocks.BLACK_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.VERDANT_FROGLIGHT, Blocks.SEA_LANTERN,
            Blocks.LIME_STAINED_GLASS_PANE, Blocks.LIME_STAINED_GLASS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.GRAY_CONCRETE, Blocks.SMOOTH_STONE_SLAB),
    };
    }

    private static final String[] COLOR_KEYS = { "m", "c", "a", "g" };
    private static final String[] COLOR_NAMES = { "洋紅", "藍青", "琥珀", "翠綠" };

    /** 一種樓的結構（顏色另外套）。kinds 長度＝層數，kinds[k] 是第 k 層（0＝一樓）的房間類型。 */
    private record Spec(String key, String name, String desc, int w, int d, Kind[] kinds, Roof roof, int loot, int variant) {
        int floors() { return kinds.length; }
    }

    private static Kind[] floors(Kind ground, Kind... rest) {
        Kind[] k = new Kind[rest.length + 1];
        k[0] = ground;
        System.arraycopy(rest, 0, k, 1, rest.length);
        return k;
    }

    private static Kind[] repeat(Kind ground, int n, Kind... cycle) {
        Kind[] k = new Kind[n];
        k[0] = ground;
        for (int i = 1; i < n; i++) k[i] = cycle[(i - 1) % cycle.length];
        return k;
    }

    private static final Spec[] SPECS = {
        new Spec("nexus", "聚合中心大廈", "13 層企業總部：挑高大廳、辦公層與伺服器層交錯、天台停機坪；十字廳通道、對角雙樓梯，四面各有天橋門位", 27, 27,
            repeat(Kind.LOBBY, 13, Kind.OFFICE, Kind.OFFICE, Kind.SERVER), Roof.HELIPAD, 22, 0),
        new Spec("spire", "企業尖塔", "16 層細長高塔：辦公與商務層、屋頂通訊天線；最高的視野據點", 25, 25,
            repeat(Kind.LOBBY, 16, Kind.OFFICE, Kind.SHOPS, Kind.OFFICE), Roof.ANTENNA, 20, 1),
        new Spec("vault", "數據金庫", "8 層資料中心：每層一排排伺服器機櫃當掩體，天台大型霓虹看板", 31, 25,
            repeat(Kind.LOBBY, 8, Kind.SERVER, Kind.SERVER, Kind.OFFICE), Roof.BILLBOARD, 20, 2),
        new Spec("market", "空中夜市", "5 層立體夜市：一樓攤販街、二到四樓層層商鋪與霓虹招牌、頂樓綠化平台", 35, 29,
            floors(Kind.MARKET, Kind.SHOPS, Kind.MARKET, Kind.SHOPS, Kind.MARKET), Roof.GARDEN, 26, 3),
        new Spec("arcade", "霓虹遊樂城", "6 層電玩城：街機與夾娃娃機排成的掩體迷宮、頂樓看板", 29, 29,
            floors(Kind.LOBBY, Kind.ARCADE, Kind.ARCADE, Kind.SHOPS, Kind.ARCADE, Kind.OFFICE), Roof.BILLBOARD, 22, 4),
        new Spec("clinic", "再生醫療中心", "9 層義體診所：病床區與無菌實驗層、屋頂停機坪", 27, 27,
            repeat(Kind.LOBBY, 9, Kind.CLINIC, Kind.CLINIC, Kind.SERVER), Roof.HELIPAD, 20, 5),
        new Spec("capsule", "膠囊旅館塔", "12 層膠囊旅館：一格一格的睡眠艙就是掩體，屋頂小花園", 25, 25,
            repeat(Kind.LOBBY, 12, Kind.FLATS, Kind.FLATS, Kind.OFFICE), Roof.GARDEN, 20, 6),
        new Spec("block", "巨構公寓", "11 層高密度住宅：走廊與一格格住戶，天台天線與水塔", 33, 25,
            repeat(Kind.SHOPS, 11, Kind.FLATS, Kind.FLATS, Kind.MARKET), Roof.ANTENNA, 22, 7),
    };

    static void register(Consumer<BuildingBlueprint> out) {
        for (Spec s : SPECS) {
            for (int ci = 0; ci < COLOR_KEYS.length; ci++) {
                final int idx = ci;
                String id = "cy_" + s.key + "_" + COLOR_KEYS[ci];
                int floors = s.floors();
                GEO.put(id, new Geo(s.w, s.d, floors));
                out.accept(new BuildingBlueprint(id, CYBER, s.name + "（" + COLOR_NAMES[ci] + "）", s.desc + "（物資點 " + s.loot + " 個）",
                    s.w, s.d, floors * FLOOR_H + 8, s.loot, c -> tower(c, s, Pal.COLORS[idx])));
            }
        }
    }

    // ── 本體 ───────────────────────────────────────────────────────────────

    private static int y(int floor) {
        return floor * FLOOR_H;
    }

    private static long hash(long a, long b, long c) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xBF58476D1CE4E5B9L ^ c * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        h *= 0xD6E8FEB86659FD93L;
        return h ^ (h >>> 32);
    }

    private static boolean roll(long h, int salt, double p) {
        return ((hash(h, salt, 7) >>> 11) & 0xFFFFF) / (double) 0x100000 < p;
    }

    private static void tower(BuildingCanvas c, Spec s, Colorway cw) {
        Geo g = new Geo(s.w, s.d, s.floors());
        int hw = g.hw(), D = s.d, F = s.floors(), zm = g.zm();
        c.foundation(Blocks.DEEPSLATE_BRICKS);

        // 地板與天花板（第 k 層地板同時是第 k-1 層的天花板）
        c.floor(-hw, 0, 0, hw, D - 1, cw.floor);
        for (int k = 1; k < F; k++) c.box(-hw, y(k), 0, hw, y(k), D - 1, cw.floor);
        c.box(-hw, y(F), 0, hw, y(F), D - 1, Blocks.GRAY_CONCRETE);

        for (int k = 0; k < F; k++) facade(c, g, cw, k);
        // 一樓四個門位（寬 5、高 3）與正門雨棚、霓虹門框
        c.box(-2, 1, 0, 2, 3, 0, Blocks.AIR);
        c.box(-2, 1, D - 1, 2, 3, D - 1, Blocks.AIR);
        c.box(-hw, 1, zm - 2, -hw, 3, zm + 2, Blocks.AIR);
        c.box(hw, 1, zm - 2, hw, 3, zm + 2, Blocks.AIR);
        c.box(-3, 4, -1, 3, 4, -1, cw.trim);
        c.box(-3, 3, -1, -3, 3, -1, cw.neonA);
        c.box(3, 3, -1, 3, 3, -1, cw.neonA);
        for (int x = -2; x <= 2; x++) c.set(x, 4, 0, cw.neonB);

        // 對角兩個象限放樓梯（variant 決定哪一組對角）
        boolean diag = (s.variant & 1) == 0;
        int[][] banks = diag
            ? new int[][] { { 1, 0 }, { -1, 1 } }   // 右前、左後
            : new int[][] { { -1, 0 }, { 1, 1 } };  // 左前、右後
        List<int[]> rooms = new ArrayList<>();
        for (int[] q : new int[][] { { 1, 0 }, { -1, 0 }, { 1, 1 }, { -1, 1 } }) {
            boolean bank = false;
            for (int[] b : banks) bank |= b[0] == q[0] && b[1] == q[1];
            if (!bank) rooms.add(q);
        }

        // 房間內裝：每層兩個象限，收集物資點候選
        List<int[]> lootCandidates = new ArrayList<>();
        for (int k = 0; k < F; k++) {
            for (int[] q : rooms) {
                int[] r = quadrant(g, q[0], q[1]);
                furnish(c, s.kinds[k], y(k) + 1, r, shaft(g, q[0], q[1]), cw, hash(s.variant, k, q[0] * 2 + q[1]), lootCandidates, k);
            }
            // 有樓梯的象限：樓梯旁剩下的窄條放綠植或矮牆，當掩體
            for (int[] b : banks) {
                int[] r = quadrant(g, b[0], b[1]);
                int sx0 = b[0] > 0 ? r[0] : r[0] + 7, sx1 = b[0] > 0 ? r[1] - 7 : r[1];
                if (sx1 - sx0 >= 0) strip(c, y(k) + 1, sx0, sx1, r[2], r[3], cw, hash(s.variant, k, 91 + b[0]), lootCandidates, k);
            }
        }

        // 樓梯（雙跑折返、每層 5 階）：要在樓板鋪完之後蓋
        for (int[] b : banks) bank(c, g, cw, b[0], b[1]);

        // 室內燈光：頂排嵌燈，避開樓梯
        for (int k = 0; k < F; k++) {
            Block light = k % 2 == 0 ? cw.neonB : cw.neonA;
            c.ceilingLights(-hw + 2, hw - 2, y(k) + FLOOR_H - 1, 2, D - 3, 6, 6, light);
        }

        roof(c, g, cw, s);

        // 電梯：兩部，一樓放底座，每層（含屋頂）一道滑門與一顆呼叫按鈕（lift/Lifts）
        int[] floorYs = new int[F + 1];
        for (int k = 0; k <= F; k++) floorYs[k] = y(k);
        for (int[] q : rooms) {
            int[] a = shaft(g, q[0], q[1]);
            c.elevator(a[0], a[2], a[1], a[3], q[0] > 0 ? Direction.WEST : Direction.EAST, cw.wall, cw.neonB, floorYs);
        }

        // 物資點：依序分配（一樓與頂層、中間各層平均），每層至少抽到一個
        placeLoot(c, lootCandidates, s.loot, F, hash(s.variant, 5, 5));
    }

    private static void placeLoot(BuildingCanvas c, List<int[]> cand, int target, int floors, long seed) {
        // 每個候選 {lx, ly, lz, floor}；用雜湊排序後輪流挑樓層，樓層分佈平均
        List<List<int[]>> byFloor = new ArrayList<>();
        for (int i = 0; i < floors; i++) byFloor.add(new ArrayList<>());
        for (int[] p : cand) byFloor.get(p[3]).add(p);
        for (List<int[]> l : byFloor) l.sort((a, b) -> Long.compare(hash(seed, a[0], a[2] + a[3] * 131L), hash(seed, b[0], b[2] + b[3] * 131L)));
        int placed = 0;
        int[] idx = new int[floors];
        // 先挑一樓，之後輪流往上，讓物資不是只擠在前幾層
        int floor = 0;
        int stall = 0;
        while (placed < target - 2 && stall < floors * 2) {
            List<int[]> l = byFloor.get(floor);
            if (idx[floor] < l.size()) {
                int[] p = l.get(idx[floor]++);
                c.loot(p[0], p[1], p[2]);
                placed++;
                stall = 0;
            } else {
                stall++;
            }
            floor = (floor + 5) % floors; // 跳著走：樓層間隔分散
            if (floors % 5 == 0) floor = (floor + 1) % floors;
        }
    }

    // ── 外牆 ───────────────────────────────────────────────────────────────

    private static void facade(BuildingCanvas c, Geo g, Colorway cw, int k) {
        int hw = g.hw(), D = g.depth(), y0 = y(k);
        for (int row = 1; row <= 4; row++) {
            int y = y0 + row;
            boolean window = row == 2 || row == 3;
            for (int x = -hw; x <= hw; x++) {
                boolean pillar = Math.floorMod(x + hw, 4) == 0 || x == -hw || x == hw;
                Block b = pillar ? cw.trim : window ? cw.pane : cw.wall;
                if (row == 4 && !pillar && k % 2 == 0 && ((x + hw) % 6) < 4) b = cw.neonB; // 窗上緣的霓虹線
                c.set(x, y, 0, b);
                c.set(x, y, D - 1, b);
            }
            for (int z = 1; z <= D - 2; z++) {
                boolean pillar = Math.floorMod(z, 4) == 0;
                Block b = pillar ? cw.trim : window ? cw.pane : cw.wall;
                if (row == 4 && !pillar && k % 2 == 1 && (z % 6) < 4) b = cw.neonA;
                c.set(-hw, y, z, b);
                c.set(hw, y, z, b);
            }
        }
    }

    // ── 象限與房間 ─────────────────────────────────────────────────────────

    /** 象限範圍 {x0, x1, z0, z1}：sx 是左右（+1 右、-1 左），back 是 0 前半、1 後半。十字廳在外。 */
    private static int[] quadrant(Geo g, int sx, int back) {
        int hw = g.hw(), D = g.depth(), zm = g.zm();
        int x0 = sx > 0 ? 3 : -(hw - 1), x1 = sx > 0 ? hw - 1 : -3;
        int z0 = back == 0 ? 1 : zm + 3, z1 = back == 0 ? zm - 3 : D - 2;
        return new int[] { x0, x1, z0, z1 };
    }

    /** 房間象限裡的電梯井內部 {x0, x1, z0, z1}（2x2）：外牆一圈後，門那面剛好在十字廳邊上（|x|=3）。 */
    private static int[] shaft(Geo g, int sx, int back) {
        int z0 = back == 0 ? g.zm() - 5 : g.zm() + 4;
        return new int[] { sx > 0 ? 4 : -5, sx > 0 ? 5 : -4, z0, z0 + 1 };
    }

    private static void furnish(BuildingCanvas c, Kind kind, int y, int[] r, int[] lift, Colorway cw, long h,
                                List<int[]> loot, int floor) {
        // 以 4 格為間距的格點，每格放一個 2x2 的擺設，中間留 2 寬的通道
        int pieces = 0;
        for (int px = r[0] + 1; px + 1 <= r[1]; px += 4) {
            for (int pz = r[2] + 1; pz + 1 <= r[3]; pz += 4) {
                if (px + 1 >= lift[0] - 2 && px <= lift[1] + 2 && pz + 1 >= lift[2] - 2 && pz <= lift[3] + 2) continue; // 電梯井外留 1 格走道
                if (roll(h, px * 31 + pz, 0.22)) continue;
                piece(c, kind, y, px, pz, cw, hash(h, px, pz));
                pieces++;
                int[] at = roll(h, px * 17 + pz, 0.5) ? new int[] { px - 1, y, pz, floor } : new int[] { px, y, pz + 2, floor };
                if (at[0] < lift[0] - 1 || at[0] > lift[1] + 1 || at[2] < lift[2] - 1 || at[2] > lift[3] + 1) loot.add(at);
            }
        }
    }

    /** 樓梯旁邊的窄條：幾個矮牆或花圃。 */
    private static void strip(BuildingCanvas c, int y, int x0, int x1, int z0, int z1, Colorway cw, long h,
                              List<int[]> loot, int floor) {
        if (x1 - x0 < 1) return;
        int zMid = (z0 + z1) / 2;
        if (roll(h, 1, 0.7)) c.tallCover(x0, zMid - 2, x1, zMid - 2, y, cw.cover, cw.coverTop);
        if (roll(h, 2, 0.6)) c.counter(x0, zMid + 2, x1, zMid + 2, y, cw.trim);
        loot.add(new int[] { x0, y, zMid - 3, floor });
    }

    private static void piece(BuildingCanvas c, Kind kind, int y, int px, int pz, Colorway cw, long h) {
        switch (kind) {
            case OFFICE -> {
                c.counter(px, pz, px + 1, pz, y, Blocks.POLISHED_ANDESITE);
                c.stair(px, y, pz + 1, Blocks.POLISHED_BLACKSTONE_STAIRS, Direction.SOUTH);
                if (roll(h, 1, 0.5)) c.set(px + 1, y + 1, pz, Blocks.GLASS_PANE);
            }
            case SHOPS -> {
                c.tallCover(px, pz, px + 1, pz, y, cw.cover, cw.coverTop);
                c.set(px, y + 2, pz, cw.neonA);
                c.set(px + 1, y + 2, pz, cw.neonB);
                c.set(px, y, pz + 1, Blocks.RED_CARPET);
            }
            case SERVER -> {
                c.serverRack(px, y, pz, 3, Blocks.DEEPSLATE_TILES, cw.neonB);
                c.serverRack(px + 1, y, pz, 3, Blocks.BLAST_FURNACE, cw.neonA);
                c.counter(px, pz + 1, px + 1, pz + 1, y, Blocks.IRON_BLOCK);
            }
            case FLATS -> {
                // 睡眠艙：兩格高的黑色方塊盒，頂上一格霓虹
                c.box(px, y, pz, px + 1, y + 1, pz + 1, cw.trim);
                c.set(px, y + 1, pz, cw.pane);
                c.set(px + 1, y + 2, pz + 1, cw.neonA);
            }
            case CLINIC -> {
                c.bedUnit(px, pz, px, pz + 1, y, Blocks.WHITE_WOOL, Blocks.CYAN_WOOL);
                c.counter(px + 1, pz, px + 1, pz + 1, y, Blocks.QUARTZ_BLOCK);
                c.set(px + 1, y + 1, pz, Blocks.SEA_LANTERN);
            }
            case ARCADE -> {
                c.box(px, y, pz, px + 1, y + 1, pz, cw.trim);
                c.set(px, y + 1, pz, cw.glass);
                c.set(px + 1, y + 1, pz, cw.neonA);
                c.set(px, y + 2, pz, cw.neonB);
                c.counter(px, pz + 1, px + 1, pz + 1, y, Blocks.DEEPSLATE_BRICKS);
            }
            case MARKET -> {
                c.counter(px, pz, px + 1, pz, y, Blocks.SPRUCE_PLANKS);
                c.pillar(px, y + 1, y + 2, pz, Blocks.SPRUCE_FENCE);
                c.pillar(px + 1, y + 1, y + 2, pz, Blocks.SPRUCE_FENCE);
                c.box(px, y + 3, pz, px + 1, y + 3, pz, cw.neonA == Blocks.SEA_LANTERN ? Blocks.CYAN_WOOL : Blocks.RED_WOOL);
            }
            default -> { // LOBBY：圓角花圃與柱子
                c.planter(px, pz, px + 1, pz + 1, y, cw.trim, Blocks.COARSE_DIRT, Blocks.AZALEA);
            }
        }
    }

    // ── 樓梯 ───────────────────────────────────────────────────────────────

    /** 一組雙跑折返樓梯（所有樓層疊在同一處）。sx：+1 右側象限、-1 左側；back：0 前半、1 後半。 */
    private static void bank(BuildingCanvas c, Geo g, Colorway cw, int sx, int back) {
        int hw = g.hw(), D = g.depth(), F = g.floors();
        int xa = sx > 0 ? hw - 6 : -(hw - 2); // 第一條梯道的最左欄，兩條梯道各寬 2，中間隔 1 欄
        int zS = back == 0 ? 3 : D - 8;        // 梯段起點列（前象限最前面一排是 z=1，後象限最後一排是 z=D-2）
        Block stair = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS;
        Block landing = Blocks.POLISHED_BLACKSTONE_BRICKS;
        Block under = Blocks.BLACKSTONE;
        for (int k = 0; k < F; k++) {
            if (k % 2 == 0) c.staircaseZ(xa, xa + 1, y(k), y(k + 1), zS, 1, stair, landing, under);
            else c.staircaseZ(xa + 3, xa + 4, y(k), y(k + 1), zS + 4, -1, stair, landing, under);
        }
        // 樓梯井護欄：兩條梯道中間與兩側，每一層地板高度各一排（只擋樓梯段那五列，進出口列保持開放）
        for (int k = 1; k <= F; k++) {
            int yy = y(k) + 1;
            for (int z = zS; z <= zS + 4; z++) {
                c.set(xa + 2, yy, z, cw.pane);
                c.set(xa - 1, yy, z, cw.pane);
                c.set(xa + 5, yy, z, cw.pane);
            }
        }
    }

    // ── 屋頂 ───────────────────────────────────────────────────────────────

    private static void roof(BuildingCanvas c, Geo g, Colorway cw, Spec s) {
        int hw = g.hw(), D = g.depth(), F = g.floors(), top = y(F), zm = g.zm();
        c.parapet(-hw, top + 1, 0, hw, D - 1, cw.trim, true);
        // 四角霓虹柱
        for (int[] p : new int[][] { { -hw, 0 }, { hw, 0 }, { -hw, D - 1 }, { hw, D - 1 } }) c.set(p[0], top + 3, p[1], cw.neonA);
        switch (s.roof) {
            case HELIPAD -> {
                c.box(-4, top, zm - 4, 4, top, zm + 4, Blocks.BLACK_CONCRETE);
                c.box(-3, top, zm - 3, -3, top, zm + 3, Blocks.WHITE_CONCRETE);
                c.box(3, top, zm - 3, 3, top, zm + 3, Blocks.WHITE_CONCRETE);
                c.box(-3, top, zm, 3, top, zm, Blocks.WHITE_CONCRETE);
                for (int[] p : new int[][] { { -4, -4 }, { 4, -4 }, { -4, 4 }, { 4, 4 } }) c.set(p[0], top + 1, zm + p[1], cw.neonB);
            }
            case ANTENNA -> {
                c.pillar(0, top + 1, top + 14, zm, Blocks.IRON_BARS);
                c.set(0, top + 15, zm, cw.neonA);
                c.box(-2, top + 1, zm - 2, 2, top + 2, zm + 2, cw.trim);
                c.box(-1, top + 3, zm - 1, 1, top + 3, zm + 1, cw.neonB);
            }
            case BILLBOARD -> {
                // 立在天台後側的大看板：黑框、彩色玻璃與霓虹圖案
                int z = D - 4;
                c.box(-5, top + 1, z, 5, top + 1, z, cw.trim);
                c.box(-5, top + 2, z, 5, top + 8, z, cw.trim);
                for (int x = -4; x <= 4; x++) {
                    for (int yy = top + 3; yy <= top + 7; yy++) {
                        long hh = hash(s.variant, x, yy);
                        c.set(x, yy, z, roll(hh, 3, 0.25) ? cw.neonA : roll(hh, 4, 0.3) ? cw.neonB : cw.glass);
                    }
                }
                c.box(-5, top + 1, z - 1, -5, top + 3, z - 1, cw.trim);
                c.box(5, top + 1, z - 1, 5, top + 3, z - 1, cw.trim);
            }
            case GARDEN -> {
                // 花圃放在沒有電梯井的那兩個象限（有樓梯的，寬 3 才不會壓到樓梯護欄）
                int m = (s.variant & 1) == 0 ? 1 : -1;
                c.planter(m > 0 ? 2 : -4, zm - 5, m > 0 ? 4 : -2, zm - 3, top + 1, cw.trim, Blocks.COARSE_DIRT, Blocks.AZALEA);
                c.planter(m > 0 ? -4 : 2, zm + 3, m > 0 ? -2 : 4, zm + 5, top + 1, cw.trim, Blocks.COARSE_DIRT, Blocks.FLOWERING_AZALEA);
                c.tallCover(-1, zm + 6, 1, zm + 6, top + 1, cw.cover, cw.coverTop);
            }
        }
        // 冷氣室外機掩體
        c.box(-hw + 9, top + 1, 2, -hw + 11, top + 2, 3, Blocks.IRON_BLOCK);
        c.box(hw - 11, top + 1, D - 4, hw - 9, top + 2, D - 3, Blocks.IRON_BLOCK);
        c.set(-hw + 10, top + 3, 2, cw.neonB);
        // 屋頂燈
        c.set(-hw + 1, top + 1, zm, cw.neonB);
        c.set(hw - 1, top + 1, zm, cw.neonB);
        // 屋頂物資點：兩個
        c.loot(-hw + 10, top + 1, 5);
        c.loot(hw - 10, top + 1, D - 6);
    }
}
