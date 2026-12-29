package com.provinggrounds.modes.arena;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: ObsidianBunkerBlueprint.java
 * 目的: 內建團隊競技場地圖「黑曜地堡」(obsidian_bunker) 的純資料 3D 藍圖生成器。
 *
 * 第 32 批整個重排（平面圖經使用者同意）：由走廊、轉角與小房間組成的室內近戰地圖。
 * 尺寸 85(X 東西) × 14(Y 高度) × 65(Z 南北)，完全封閉；東半是西半的鏡射，兩隊到 A／B／C 的距離完全相同。
 *  - 一樓站 y=1、淨高 3；二樓站 y=5、淨高 4；A／B／C 三個目標房挑高兩層（y=1～8）。
 *  - 北路（白牆，冷光）：消毒室、樣本室、試劑庫 → A 實驗室；中路：前廳、監控室 → B 反應爐；
 *    南路（磚牆，暖光）：裝卸間、貨櫃間、泵浦間 → C 貨倉。
 *  - 二樓只有連通走廊、控制室與俯瞰目標房的看台；四座樓梯間與目標房內的樓梯上下，沒有電梯。
 *  - 使用者的建築通則：室內不限寬度，但越寬的地方掩體要越多，不可以有大空間沒掩體；
 *    玩家碰得到的地方只能放掩體式擺設，美化只能放在碰不到的地方。
 *  - 走道至少 2 格寬（門口可以 1 格，這張圖都是 2～3）；掩體有半身（1 格）與全身（2 格），旁邊至少留 2 格寬的路，
 *    寬敞處任何位置 3 格內都有掩體（ObsidianBunkerBlueprintTest 會檢查）。
 *
 * 注意：嚴禁出現任何木頭儲物箱／陷阱箱／木桶。
 */
public final class ObsidianBunkerBlueprint {

    public static final String MAP_ID = "obsidian_bunker";
    public static final String MAP_NAME = "黑曜地堡";

    public static final int WIDTH = 85;
    public static final int HEIGHT = 14;
    public static final int DEPTH = 65;

    public static final int BASE_RADIUS = 10;
    public static final int ANTI_CAMP_RADIUS = 14;

    public enum Cell {
        AIR,
        WALL_OUTER,
        WALL_INNER,
        WALL_RED,
        WALL_BLUE,
        WALL_LAB,
        WALL_CARGO,
        FLOOR_MAIN,
        FLOOR_CORRIDOR,
        FLOOR_METAL,
        FLOOR_RED,
        FLOOR_BLUE,
        FLOOR_UPPER,
        FLOOR_LAB,
        FLOOR_CARGO,
        POINT_FLOOR_A,
        POINT_FLOOR_B,
        POINT_FLOOR_C,
        LIGHT,
        LIGHT_WARM,
        REACTOR_CORE,
        REACTOR_GLASS,
        REACTOR_SHELL,
        IRON_BARS,
        /** 掩體：基地沙包、北區實驗桌與機櫃、中區鋼板、南區貨箱。同一種往上疊 2 格就是全身掩體。 */
        COVER_SANDBAG,
        COVER_LAB,
        COVER_STEEL,
        COVER_CRATE,
        STAIR_E,
        STAIR_W,
        STAIR_N,
        STAIR_S;

        public boolean isWalkableFloor() {
            return switch (this) {
                case FLOOR_MAIN, FLOOR_CORRIDOR, FLOOR_METAL, FLOOR_RED, FLOOR_BLUE, FLOOR_UPPER,
                     FLOOR_LAB, FLOOR_CARGO, POINT_FLOOR_A, POINT_FLOOR_B, POINT_FLOOR_C,
                     LIGHT, LIGHT_WARM, STAIR_E, STAIR_W, STAIR_N, STAIR_S -> true;
                default -> false;
            };
        }

        public boolean isPassable() {
            return this == AIR || isStair();
        }

        public boolean isStair() {
            return this == STAIR_E || this == STAIR_W || this == STAIR_N || this == STAIR_S;
        }

        public boolean isCover() {
            return this == COVER_SANDBAG || this == COVER_LAB || this == COVER_STEEL || this == COVER_CRATE;
        }

        /** 東西鏡射後的方塊。 */
        Cell mirrored() {
            return switch (this) {
                case STAIR_E -> STAIR_W;
                case STAIR_W -> STAIR_E;
                case WALL_RED -> WALL_BLUE;
                case FLOOR_RED -> FLOOR_BLUE;
                default -> this;
            };
        }
    }

    public record LocalSpawn(double x, double y, double z) {}
    public record LocalBox(int x0, int y0, int z0, int x1, int y1, int z1) {}
    public record LocalPoint(String name, double cx, int cy, double cz, int radius,
                             int fx0, int fy0, int fz0, int fx1, int fy1, int fz1) {}

    public static final class Built {
        public final Cell[][][] grid;
        public final List<LocalSpawn> redSpawns;
        public final List<LocalSpawn> blueSpawns;
        public final List<LocalBox> barriers;
        public final List<LocalPoint> domPoints;
        public final List<LocalSpawn> gkSpawns;

        Built(Cell[][][] grid, List<LocalSpawn> redSpawns, List<LocalSpawn> blueSpawns,
              List<LocalBox> barriers, List<LocalPoint> domPoints, List<LocalSpawn> gkSpawns) {
            this.grid = grid;
            this.redSpawns = List.copyOf(redSpawns);
            this.blueSpawns = List.copyOf(blueSpawns);
            this.barriers = List.copyOf(barriers);
            this.domPoints = List.copyOf(domPoints);
            this.gkSpawns = List.copyOf(gkSpawns);
        }

        public ArenaMapRegistry.ArenaMapDef toMapDef(BlockPos origin) {
            List<Vec3> red = new ArrayList<>(redSpawns.size());
            for (LocalSpawn s : redSpawns) {
                red.add(new Vec3(origin.getX() + s.x(), origin.getY() + s.y(), origin.getZ() + s.z()));
            }
            List<Vec3> blue = new ArrayList<>(blueSpawns.size());
            for (LocalSpawn s : blueSpawns) {
                blue.add(new Vec3(origin.getX() + s.x(), origin.getY() + s.y(), origin.getZ() + s.z()));
            }
            List<BlockPos[]> bar = new ArrayList<>(barriers.size());
            for (LocalBox b : barriers) {
                bar.add(new BlockPos[] {
                    origin.offset(b.x0(), b.y0(), b.z0()),
                    origin.offset(b.x1(), b.y1(), b.z1())
                });
            }
            List<ArenaMapRegistry.DomPointDef> pts = new ArrayList<>(domPoints.size());
            for (LocalPoint p : domPoints) {
                pts.add(new ArenaMapRegistry.DomPointDef(
                    p.name(),
                    new Vec3(origin.getX() + p.cx(), origin.getY() + p.cy(), origin.getZ() + p.cz()),
                    p.radius(),
                    new BlockPos[] {
                        origin.offset(p.fx0(), p.fy0(), p.fz0()),
                        origin.offset(p.fx1(), p.fy1(), p.fz1())
                    }
                ));
            }
            List<Vec3> gk = new ArrayList<>(gkSpawns.size());
            for (LocalSpawn s : gkSpawns) {
                gk.add(new Vec3(origin.getX() + s.x(), origin.getY() + s.y(), origin.getZ() + s.z()));
            }
            return new ArenaMapRegistry.ArenaMapDef(
                MAP_ID, MAP_NAME, origin, WIDTH, HEIGHT, DEPTH,
                BASE_RADIUS, ANTI_CAMP_RADIUS, true,
                List.copyOf(red), List.copyOf(blue), List.copyOf(bar),
                List.of(), List.copyOf(pts), List.copyOf(gk)
            );
        }
    }

    private ObsidianBunkerBlueprint() {}

    /** 一樓站 y=1、二樓站 y=5。 */
    static final int LOWER = 1, UPPER = 5;
    /** 走得到的地方最低亮度（方塊光）。 */
    static final int MIN_LIGHT = 8;

    public static Built build() {
        Cell[][][] g = new Cell[WIDTH][HEIGHT][DEPTH];
        for (int x = 0; x < WIDTH; x++) for (int y = 0; y < HEIGHT; y++) for (int z = 0; z < DEPTH; z++)
            g[x][y][z] = y == 0 ? Cell.FLOOR_MAIN : z <= 24 ? Cell.WALL_LAB : z >= 40 ? Cell.WALL_CARGO : Cell.WALL_INNER;

        buildBases(g);
        buildLowerFloor(g);
        buildUpperFloor(g);
        buildStairs(g);
        buildReactorCore(g);
        buildRails(g);
        placeCovers(g);

        // 佔點範圍的地板（只換地板，掩體與樓梯照舊）
        pointFloor(g, 39, 9, 45, 15, Cell.POINT_FLOOR_A);
        pointFloor(g, 38, 28, 46, 36, Cell.POINT_FLOOR_B);
        pointFloor(g, 39, 50, 45, 56, Cell.POINT_FLOOR_C);

        sealOuterShell(g);
        placeLighting(g);

        List<LocalSpawn> redSpawns = List.of(
            new LocalSpawn(6.5, 1, 32.5), new LocalSpawn(4.5, 1, 27.5), new LocalSpawn(4.5, 1, 37.5));
        List<LocalSpawn> blueSpawns = List.of(
            new LocalSpawn(78.5, 1, 32.5), new LocalSpawn(80.5, 1, 27.5), new LocalSpawn(80.5, 1, 37.5));
        // 基地三個出口（跟 buildBases 的門洞一致）
        List<LocalBox> barriers = List.of(
            new LocalBox(5, 1, 25, 7, 3, 25), new LocalBox(12, 1, 31, 12, 3, 33), new LocalBox(5, 1, 39, 7, 3, 39),
            new LocalBox(77, 1, 25, 79, 3, 25), new LocalBox(72, 1, 31, 72, 3, 33), new LocalBox(77, 1, 39, 79, 3, 39));
        List<LocalPoint> domPoints = List.of(
            new LocalPoint("A", 42.5, 0, 12.5, 3, 39, 0, 9, 45, 0, 15),
            new LocalPoint("B", 42.5, 0, 32.5, 4, 38, 0, 28, 46, 0, 36),
            new LocalPoint("C", 42.5, 0, 53.5, 3, 39, 0, 50, 45, 0, 56));
        return new Built(g, redSpawns, blueSpawns, barriers, domPoints, collectGkSpawns());
    }

    // ── 房間與走廊（座標都是西半，自動鏡射到東半） ───────────────────────────

    private static void buildBases(Cell[][][] g) {
        fill(g, 1, 0, 25, 12, 5, 39, Cell.WALL_RED); // 隊色牆，門框也是隊色
        room(g, 2, 26, 11, 38, LOWER, 4, Cell.FLOOR_RED);
        room(g, 5, 25, 7, 25, LOWER, 3, Cell.FLOOR_RED);
        room(g, 12, 31, 12, 33, LOWER, 3, Cell.FLOOR_RED);
        room(g, 5, 39, 7, 39, LOWER, 3, Cell.FLOOR_RED);
    }

    private static void buildLowerFloor(Cell[][][] g) {
        // 北路
        hall(g, 3, 19, 7, 24);
        hall(g, 3, 18, 4, 18);
        hall(g, 3, 11, 10, 17);   // 消毒室
        hall(g, 11, 15, 11, 16);
        hall(g, 8, 10, 9, 10);
        hall(g, 8, 6, 10, 9);
        hall(g, 8, 3, 24, 5);     // 北後巷
        hall(g, 12, 15, 24, 17);  // 實驗走廊
        hall(g, 25, 3, 27, 17);
        hall(g, 16, 8, 23, 12);   // 樣本室
        hall(g, 18, 6, 19, 7);
        hall(g, 20, 13, 21, 14);
        hall(g, 24, 10, 24, 11);
        hall(g, 29, 9, 32, 14);   // A 前室
        hall(g, 28, 13, 28, 14);
        hall(g, 33, 9, 33, 10);
        hall(g, 29, 2, 38, 4);    // 試劑庫
        hall(g, 28, 3, 28, 4);
        hall(g, 36, 5, 37, 6);
        room(g, 34, 7, 50, 17, LOWER, 8, Cell.FLOOR_LAB); // A 實驗室
        hall(g, 41, 18, 43, 19);
        hall(g, 21, 18, 23, 25);
        hall(g, 24, 20, 31, 23);
        hall(g, 32, 20, 52, 23);  // 北連通廊
        stub(g, 29, 20, 29, 21, LOWER);
        stub(g, 33, 22, 33, 23, LOWER);
        stub(g, 41, 22, 43, 23, LOWER);
        hall(g, 37, 24, 38, 25);
        hall(g, 8, 20, 13, 21);
        room(g, 14, 19, 19, 24, LOWER, 8, Cell.FLOOR_LAB); // 北樓梯間
        hall(g, 20, 23, 20, 24);
        // 中路
        hall(g, 13, 26, 17, 38);  // 中路前廳
        hall(g, 18, 26, 28, 28);
        hall(g, 18, 36, 28, 38);
        hall(g, 29, 26, 31, 38);
        hall(g, 20, 30, 27, 34);  // 監控室
        hall(g, 18, 30, 19, 31);
        hall(g, 28, 33, 28, 34);
        hall(g, 22, 29, 23, 29);
        hall(g, 24, 35, 25, 35);
        room(g, 34, 26, 50, 38, LOWER, 8, Cell.FLOOR_METAL); // B 反應爐
        hall(g, 32, 29, 33, 30);
        hall(g, 32, 34, 33, 35);
        // 南路
        hall(g, 3, 40, 7, 45);
        hall(g, 3, 46, 4, 46);
        hall(g, 3, 47, 10, 54);   // 裝卸間
        hall(g, 11, 47, 11, 48);
        hall(g, 8, 55, 9, 56);
        hall(g, 8, 57, 10, 58);
        hall(g, 8, 59, 24, 61);   // 南後巷
        hall(g, 12, 46, 24, 48);  // 貨運走廊
        hall(g, 25, 46, 27, 61);
        hall(g, 14, 50, 23, 57);  // 貨櫃間
        hall(g, 15, 49, 16, 49);
        hall(g, 21, 58, 22, 58);
        hall(g, 24, 53, 24, 54);
        stub(g, 17, 52, 20, 54, LOWER);
        hall(g, 29, 50, 32, 55);  // C 前室
        hall(g, 28, 50, 28, 51);
        hall(g, 33, 54, 33, 55);
        hall(g, 29, 60, 38, 62);  // 泵浦間
        hall(g, 28, 60, 28, 61);
        hall(g, 35, 59, 36, 59);
        room(g, 34, 47, 50, 58, LOWER, 8, Cell.FLOOR_CARGO); // C 貨倉
        hall(g, 41, 45, 43, 46);
        hall(g, 21, 39, 23, 45);
        hall(g, 24, 41, 31, 44);
        hall(g, 32, 41, 52, 44);  // 南連通廊
        stub(g, 29, 43, 29, 44, LOWER);
        stub(g, 33, 41, 33, 42, LOWER);
        stub(g, 41, 41, 43, 42, LOWER);
        hall(g, 38, 39, 39, 40);
        hall(g, 8, 43, 13, 44);
        room(g, 14, 40, 19, 45, LOWER, 8, Cell.FLOOR_CARGO); // 南樓梯間
        hall(g, 20, 40, 20, 41);
    }

    private static void buildUpperFloor(Cell[][][] g) {
        upper(g, 19, 19, 31, 22);
        upper(g, 32, 19, 52, 22); // 北上廊
        stub(g, 28, 19, 28, 20, UPPER);
        stub(g, 34, 21, 34, 22, UPPER);
        stub(g, 41, 19, 43, 20, UPPER);
        upper(g, 34, 15, 50, 17); // A 看台
        upperDoor(g, 36, 18, 37, 18);
        upperDoor(g, 39, 23, 40, 25);
        upper(g, 19, 42, 31, 45);
        upper(g, 32, 42, 52, 45); // 南上廊
        stub(g, 28, 44, 28, 45, UPPER);
        stub(g, 34, 42, 34, 43, UPPER);
        stub(g, 41, 44, 43, 45, UPPER);
        upper(g, 34, 47, 50, 49); // C 看台
        upperDoor(g, 36, 46, 37, 46);
        upperDoor(g, 39, 39, 40, 41);
        upper(g, 20, 28, 28, 36); // 上層控制室
        upperDoor(g, 24, 23, 26, 27);
        upperDoor(g, 24, 37, 26, 41);
        upperDoor(g, 29, 31, 33, 33);
        upper(g, 34, 26, 50, 28); // B 環廊
        upper(g, 34, 36, 50, 38);
        upper(g, 34, 29, 36, 35);
    }

    private static void buildStairs(Cell[][][] g) {
        for (int k = 0; k < 4; k++) {
            stair(g, 15 + k, 19, 15 + k, 21, k + 1, Cell.STAIR_E); // 北樓梯間
            stair(g, 15 + k, 43, 15 + k, 45, k + 1, Cell.STAIR_E); // 南樓梯間
            stair(g, 34, 11 + k, 35, 11 + k, k + 1, Cell.STAIR_S); // A 看台
            stair(g, 34, 53 - k, 35, 53 - k, k + 1, Cell.STAIR_N); // C 看台
            stair(g, 37, 32 - k, 38, 32 - k, k + 1, Cell.STAIR_N); // B 環廊
        }
        fill(g, 19, 1, 19, 19, 3, 21, Cell.WALL_LAB);   // 樓梯頂端平台下方
        fill(g, 19, 1, 43, 19, 3, 45, Cell.WALL_CARGO);
    }

    /** 反應爐：B 點正中央 3×3 的爐心，也是這間最大的掩體。 */
    private static void buildReactorCore(Cell[][][] g) {
        for (int y = 1; y <= 8; y++) for (int x = 41; x <= 43; x++) for (int z = 31; z <= 33; z++) {
            boolean corner = x != 42 && z != 32, mid = x == 42 && z == 32;
            g[x][y][z] = mid ? Cell.REACTOR_CORE : corner || y == 1 || y == 8 ? Cell.REACTOR_SHELL : Cell.REACTOR_GLASS;
        }
    }

    /** 看台邊緣的矮欄杆：防失足，跳得過去（可以直接跳下一樓）。 */
    private static void buildRails(Cell[][][] g) {
        for (int x = 36; x < 40; x++) {
            pair(g, x, UPPER, 15, Cell.IRON_BARS);
            pair(g, x, UPPER, 49, Cell.IRON_BARS);
        }
        pair(g, 39, UPPER, 28, Cell.IRON_BARS);
        for (int x = 37; x < 40; x++) pair(g, x, UPPER, 36, Cell.IRON_BARS);
        for (int z = 29; z <= 35; z += 6) pair(g, 36, UPPER, z, Cell.IRON_BARS);
    }

    // ── 掩體 ────────────────────────────────────────────────────────────────

    /** 走廊的掩體靠牆放；寬敞的房間分散放在中間。每個掩體四周不是緊貼牆，就是留 2 格以上，不留 1 格窄縫。 */
    private static void placeCovers(Cell[][][] g) {
        // 半身（1 格高：站著能射擊、蹲下能躲、跳得過去）
        covers(g, LOWER, 1,
            4, 29, 4, 35, 9, 29, 9, 35,                             // 基地
            5, 22, 3, 14, 10, 14, 13, 5, 21, 5, 17, 17, 29, 11, 34, 2, 27, 8, 26, 20, 36, 20, 14, 24, // 北路
            34, 7, 42, 9, 39, 14, 42, 15, 36, 17,                   // A 實驗室
            15, 28, 15, 36, 24, 26, 23, 38, 31, 32,                 // 中路
            34, 26, 34, 32, 40, 28, 38, 35, 34, 38,                 // B 反應爐
            5, 42, 5, 49, 5, 52, 18, 48, 14, 61, 19, 61, 23, 57, 32, 52, 33, 62, 27, 53, 26, 44, 36, 44, 14, 40, // 南路
            36, 47, 42, 50, 39, 51, 42, 56, 34, 58);                // C 貨倉
        // 全身（2 格高：切斷視線）
        covers(g, LOWER, 2,
            9, 32,
            6, 14, 7, 14, 17, 3, 19, 10, 20, 10, 25, 13, 35, 2, 38, 10, 38, 11, 42, 12,
            15, 32, 23, 32, 24, 32, 42, 36,
            8, 50, 8, 51, 17, 59, 25, 57, 37, 55, 38, 55, 37, 56, 38, 56, 42, 53);
        covers(g, UPPER, 1, 21, 22, 38, 19, 21, 42, 38, 45, 31, 19, 31, 45, 42, 17, 42, 47, 22, 30, 22, 34, 28, 28, 28, 36, 34, 26, 34, 38,
            34, 17, 34, 47, 36, 30, 36, 34, 40, 28, 40, 36);        // 最後四個代替欄杆，從環廊往下看反應爐
        covers(g, UPPER, 2, 24, 32, 25, 32);
    }

    private static void covers(Cell[][][] g, int y, int height, int... xz) {
        for (int i = 0; i < xz.length; i += 2) {
            int x = xz[i], z = xz[i + 1];
            if (!g[x][y - 1][z].isWalkableFloor() || g[x][y][z] != Cell.AIR)
                throw new IllegalStateException("掩體沒放在地板上 " + x + "," + y + "," + z);
            Cell c = x <= 11 && z >= 26 && z <= 38 ? Cell.COVER_SANDBAG : z <= 24 ? Cell.COVER_LAB : z >= 40 ? Cell.COVER_CRATE : Cell.COVER_STEEL;
            for (int h = 0; h < height; h++) pair(g, x, y + h, z, c);
        }
    }

    // ── 照明：全部嵌在天花板與牆裡，不占走道 ─────────────────────────────────

    private static void placeLighting(Cell[][][] g) {
        for (int y : new int[] { LOWER, UPPER }) for (int x = 3; x <= 42; x += 6) for (int z = 4; z <= DEPTH - 3; z += 6) lamp(g, x, y, z);
        // 補到每個走得到的地方都夠亮；中軸左右各補一盞，維持鏡射
        for (int guard = 0; guard < 400; guard++) {
            int[][][] light = blockLight(g);
            int[] dark = null;
            for (int y : new int[] { LOWER, UPPER }) for (int x = 1; x <= 42; x++) for (int z = 1; z < DEPTH - 1; z++)
                if (g[x][y - 1][z].isWalkableFloor() && g[x][y][z] == Cell.AIR && light[x][y][z] < MIN_LIGHT
                    && (dark == null || light[x][y][z] < light[dark[0]][dark[1]][dark[2]])) dark = new int[] { x, y, z };
            if (dark == null) return;
            if (!lampNear(g, dark[0], dark[1], dark[2])) throw new IllegalStateException("照不亮 " + java.util.Arrays.toString(dark));
        }
        throw new IllegalStateException("燈補不完");
    }

    /** 在這一格正上方的天花板嵌一盞燈；上方不是牆就不放。 */
    private static boolean lamp(Cell[][][] g, int x, int y, int z) {
        if (g[x][y][z] != Cell.AIR) return false;
        int up = y;
        while (up < HEIGHT - 2 && g[x][up][z] == Cell.AIR) up++;
        return embed(g, x, up, z);
    }

    private static boolean embed(Cell[][][] g, int x, int y, int z) {
        Cell c = g[x][y][z];
        if (c != Cell.WALL_LAB && c != Cell.WALL_CARGO && c != Cell.WALL_INNER && c != Cell.WALL_RED && c != Cell.WALL_BLUE && c != Cell.FLOOR_UPPER) return false;
        pair(g, x, y, z, z >= 40 ? Cell.LIGHT_WARM : Cell.LIGHT);
        return true;
    }

    /** 由近到遠：低天花板裝頂燈，挑高的房間改在旁邊牆面 y+2 裝壁燈（嵌平）。 */
    private static boolean lampNear(Cell[][][] g, int x, int y, int z) {
        for (int r = 0; r <= 5; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
            int px = x + dx, pz = z + dz;
            if (px < 1 || px > 42 || pz < 1 || pz >= DEPTH - 1) continue;
            if (g[px][y][pz] == Cell.AIR && g[px][y + 2][pz] == Cell.AIR && g[px][y + 3][pz] != Cell.AIR && embed(g, px, y + 3, pz)) return true;
            if (g[px][y + 2][pz] == Cell.AIR) continue;
            boolean faces = g[px - 1][y + 2][pz] == Cell.AIR || g[px + 1][y + 2][pz] == Cell.AIR || g[px][y + 2][pz - 1] == Cell.AIR || g[px][y + 2][pz + 1] == Cell.AIR;
            if (faces && embed(g, px, y + 2, pz)) return true;
        }
        for (int r = 0; r <= 5; r++) for (int dx = -r; dx <= r; dx++) if (x + dx >= 1 && x + dx <= 42 && lamp(g, x + dx, y, z)) return true;
        return false;
    }

    /** 方塊光（15 往外每格減 1，牆擋住）。 */
    static int[][][] blockLight(Cell[][][] g) {
        int[][][] l = new int[WIDTH][HEIGHT][DEPTH];
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        for (int x = 0; x < WIDTH; x++) for (int y = 0; y < HEIGHT; y++) for (int z = 0; z < DEPTH; z++)
            if (g[x][y][z] == Cell.LIGHT || g[x][y][z] == Cell.LIGHT_WARM) {
                l[x][y][z] = 15;
                q.add(new int[] { x, y, z });
            }
        int[][] dirs = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        while (!q.isEmpty()) {
            int[] c = q.poll();
            int next = l[c[0]][c[1]][c[2]] - 1;
            if (next <= 0) continue;
            for (int[] d : dirs) {
                int x = c[0] + d[0], y = c[1] + d[1], z = c[2] + d[2];
                if (x < 0 || y < 0 || z < 0 || x >= WIDTH || y >= HEIGHT || z >= DEPTH || l[x][y][z] >= next) continue;
                if (g[x][y][z] != Cell.AIR && g[x][y][z] != Cell.IRON_BARS) continue;
                l[x][y][z] = next;
                q.add(new int[] { x, y, z });
            }
        }
        return l;
    }

    // ── 幾何輔助（都會同時寫東半的鏡射位置） ─────────────────────────────────

    private static void pair(Cell[][][] g, int x, int y, int z, Cell c) {
        g[x][y][z] = c;
        if (x != WIDTH - 1 - x) g[WIDTH - 1 - x][y][z] = c.mirrored();
    }

    private static void fill(Cell[][][] g, int x0, int y0, int z0, int x1, int y1, int z1, Cell c) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) pair(g, x, y, z, c);
    }

    private static void room(Cell[][][] g, int x0, int z0, int x1, int z1, int y, int height, Cell floor) {
        fill(g, x0, y - 1, z0, x1, y - 1, z1, floor);
        fill(g, x0, y, z0, x1, y + height - 1, z1, Cell.AIR);
    }

    /** 一樓淨高 3 的走廊、門洞與小房間；地板依北中南三路換材質。 */
    private static void hall(Cell[][][] g, int x0, int z0, int x1, int z1) {
        room(g, x0, z0, x1, z1, LOWER, 3, z1 <= 24 ? Cell.FLOOR_LAB : z0 >= 40 ? Cell.FLOOR_CARGO : Cell.FLOOR_CORRIDOR);
    }

    private static void upper(Cell[][][] g, int x0, int z0, int x1, int z1) {
        room(g, x0, z0, x1, z1, UPPER, 4, Cell.FLOOR_UPPER);
    }

    private static void upperDoor(Cell[][][] g, int x0, int z0, int x1, int z1) {
        room(g, x0, z0, x1, z1, UPPER, 3, Cell.FLOOR_UPPER);
    }

    /** 走廊裡凸出來的牆，把長視線切斷。 */
    private static void stub(Cell[][][] g, int x0, int z0, int x1, int z1, int y) {
        fill(g, x0, y, z0, x1, y == UPPER ? y + 3 : y + 2, z1, z0 <= 24 ? Cell.WALL_LAB : Cell.WALL_CARGO);
    }

    private static void stair(Cell[][][] g, int x0, int z0, int x1, int z1, int y, Cell c) {
        if (y > 1) fill(g, x0, 1, z0, x1, y - 1, z1, z0 <= 24 ? Cell.WALL_LAB : z0 >= 40 ? Cell.WALL_CARGO : Cell.WALL_INNER);
        fill(g, x0, y, z0, x1, y, z1, c);
        fill(g, x0, y + 1, z0, x1, 8, z1, Cell.AIR);
    }

    private static void pointFloor(Cell[][][] g, int x0, int z0, int x1, int z1, Cell c) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) if (g[x][0][z].isWalkableFloor()) g[x][0][z] = c;
    }

    private static void sealOuterShell(Cell[][][] g) {
        for (int x = 0; x < WIDTH; x++) for (int y = 0; y < HEIGHT; y++) for (int z = 0; z < DEPTH; z++)
            if (x == 0 || z == 0 || x == WIDTH - 1 || z == DEPTH - 1 || y == HEIGHT - 1) g[x][y][z] = Cell.WALL_OUTER;
    }

    /** 槍王重生點：西半逐點列出、東半鏡射，再加中軸上的幾個。 */
    private static List<LocalSpawn> collectGkSpawns() {
        int[][] west = {
            { 6, 1, 28 }, { 6, 1, 36 },
            // 北路與南路一樓
            { 5, 1, 21 }, { 5, 1, 16 }, { 11, 1, 4 }, { 22, 1, 9 }, { 26, 1, 5 }, { 31, 1, 13 }, { 31, 1, 3 }, { 36, 1, 16 },
            { 5, 1, 43 }, { 4, 1, 53 }, { 11, 1, 60 }, { 22, 1, 51 }, { 26, 1, 59 }, { 31, 1, 54 }, { 31, 1, 61 }, { 36, 1, 57 },
            // 中路
            { 16, 1, 28 }, { 16, 1, 36 }, { 26, 1, 31 }, { 35, 1, 37 },
            // 二樓
            { 22, 5, 20 }, { 22, 5, 44 }, { 21, 5, 29 }, { 27, 5, 35 }
        };
        int[][] axis = { { 42, 1, 21 }, { 42, 1, 43 }, { 42, 5, 21 }, { 42, 5, 43 } };
        List<LocalSpawn> out = new ArrayList<>();
        for (int[] c : west) {
            out.add(new LocalSpawn(c[0] + 0.5, c[1], c[2] + 0.5));
            out.add(new LocalSpawn(WIDTH - 1 - c[0] + 0.5, c[1], c[2] + 0.5));
        }
        for (int[] c : axis) out.add(new LocalSpawn(c[0] + 0.5, c[1], c[2] + 0.5));
        return out;
    }
}
