package com.provinggrounds.data;

import com.provinggrounds.block.CastleBlocks;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.CastleGorge.Geo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: CastleWorks.java
 * 目的: 山吹城（機關城，第 27 批）的人工結構：城牆、城門、山道關門、三座橋、斷橋、碼頭與機關台。
 *   位置由 CastleGorge 決定性算出（同一個預設＋種子＋中心永遠一樣），所以執行期（modes/br/CastleMechanisms）不必存檔就找得到每個機關的方塊。
 *   蓋的時候全部機關是「開」的狀態；開關只改 Mechanism.rows 裡的格子。
 */
public final class CastleWorks {

    private CastleWorks() {}

    public enum Kind { BRIDGE, GATE }

    /** 機關格子的種類：橋面、橋欄杆、門板。 */
    public enum Part { DECK, RAIL, GATE }

    public record Cell(BlockPos pos, Part part) {}

    /**
     * 一座機關。
     * @param rows 逐排動作的順序：橋＝由兩岸往河中央（伸出時照順序、收回時倒過來），門＝由上往下（落下時照順序、升起時倒過來）
     * @param consoles 機關台（兩側各一個）
     * @param across 穿過機關的方向（世界方位），關門時把人推開用
     */
    public record Mechanism(int id, String name, Kind kind, List<List<Cell>> rows, List<BlockPos> consoles, BlockPos center,
                            Direction.Axis across) {
        /** 這座機關在「開」的時候格子上有沒有方塊（橋有、門沒有）。 */
        public boolean solidWhenOpen() { return kind == Kind.BRIDGE; }
    }

    public interface Sink { void set(int x, int y, int z, BlockState state); }

    public static final int TRAIL = 3, BIG_GATE = 4, SMALL_GATE = 5;
    static final int BIG_HALF = 3, BIG_HIGH = 6, SMALL_HALF = 1, SMALL_HIGH = 4, TRAIL_OPEN = 2, TRAIL_HIGH = 5;

    // ── 座標 ──────────────────────────────────────────────────────────────────

    /** 標準方位 → 世界座標。 */
    private record Frame(Preset p, int cx, int cz) {
        BlockPos at(int x, int y, int z) {
            return new BlockPos(cx + CastleGorge.worldX(p, x, z), y, cz + CastleGorge.worldZ(p, x, z));
        }

        Direction dir(int dx, int dz) {
            return Direction.getNearest(CastleGorge.worldX(p, dx, dz), 0, CastleGorge.worldZ(p, dx, dz));
        }
    }

    /** 標準方位某格的地面高度（屏障旁不受城區、院落接坡影響，跟 Plan.surfaceY 一致）。 */
    public static int groundY(Preset p, int cx, int cz) {
        return (int) Math.round(CastleGorge.height(p, CastleGorge.worldX(p, cx, cz), CastleGorge.worldZ(p, cx, cz)));
    }

    /** 河谷在這個 x 的南岸第一格陸地 z；北岸用 northBank。 */
    static int southBank(Geo g, int cx) {
        return (int) Math.floor(CastleGorge.riverZ(g, cx) + CastleGorge.riverHalf(g, cx)) + 1;
    }

    static int northBank(Geo g, int cx) {
        return (int) Math.ceil(CastleGorge.riverZ(g, cx) - CastleGorge.riverHalf(g, cx)) - 1;
    }

    // ── 機關 ──────────────────────────────────────────────────────────────────

    public static List<Mechanism> mechanisms(Preset p, int mapCx, int mapCz) {
        Geo g = CastleGorge.geo(p);
        Frame f = new Frame(p, mapCx, mapCz);
        List<Mechanism> out = new ArrayList<>();
        String[] names = { "西橋", "中橋", "高橋" };
        for (int i = 0; i < 3; i++) out.add(bridge(g, f, i, names[i]));

        int gz = CastleGorge.trailGateZ(g), gy = groundY(p, g.trailX(), gz);
        out.add(new Mechanism(TRAIL, "山道關門", Kind.GATE, gateRows(f, g.trailX(), gz, TRAIL_OPEN, gy, TRAIL_HIGH, true),
            List.of(f.at(g.trailX() + 3, groundY(p, g.trailX() + 3, g.trailZ() + 2) + 1, g.trailZ() + 2),
                f.at(g.trailX() + 3, groundY(p, g.trailX() + 3, gz - 3) + 1, gz - 3)),
            f.at(g.trailX(), gy + 1, gz), f.dir(0, 1).getAxis()));

        int cy = CastleGorge.CASTLE_Y;
        out.add(new Mechanism(BIG_GATE, "大城門", Kind.GATE, gateRows(f, g.gateX(), g.castleZ1() - 1, BIG_HALF, cy, BIG_HIGH, true),
            List.of(f.at(g.gateX() + 5, cy + 1, g.castleZ1() + 1), f.at(g.gateX() + 5, cy + 1, g.castleZ1() - CastleGorge.WALL_THICK)),
            f.at(g.gateX(), cy + 1, g.castleZ1() - 1), f.dir(0, 1).getAxis()));
        out.add(new Mechanism(SMALL_GATE, "小城門", Kind.GATE, gateRows(f, g.castleX0() + 1, g.smallGateZ(), SMALL_HALF, cy, SMALL_HIGH, false),
            List.of(f.at(g.castleX0() - 1, cy + 1, g.smallGateZ() + 3), f.at(g.castleX0() + CastleGorge.WALL_THICK, cy + 1, g.smallGateZ() + 3)),
            f.at(g.castleX0() + 1, cy + 1, g.smallGateZ()), f.dir(1, 0).getAxis()));
        return List.copyOf(out);
    }

    private static Mechanism bridge(Geo g, Frame f, int i, String name) {
        int b = g.bridges()[i], y = CastleGorge.deckY(i), z0 = northBank(g, b) + 1, z1 = southBank(g, b) - 1;
        List<List<Cell>> rows = new ArrayList<>();
        for (int a = z0, c = z1; a <= c; a++, c--) {
            List<Cell> row = new ArrayList<>();
            for (int z : a == c ? new int[] { a } : new int[] { a, c }) {
                for (int dx = -CastleGorge.BRIDGE_HALF; dx <= CastleGorge.BRIDGE_HALF; dx++) {
                    row.add(new Cell(f.at(b + dx, y, z), Part.DECK));
                    if (Math.abs(dx) == CastleGorge.BRIDGE_HALF) row.add(new Cell(f.at(b + dx, y + 1, z), Part.RAIL));
                }
            }
            rows.add(List.copyOf(row));
        }
        return new Mechanism(i, name, Kind.BRIDGE, List.copyOf(rows),
            List.of(f.at(b + 6, y + 1, z1 + 4), f.at(b + 6, y + 1, z0 - 4)), f.at(b, y + 1, (z0 + z1) / 2), f.dir(0, 1).getAxis());
    }

    /** 門板格子（中間那層牆）；alongX＝門面沿標準方位的 X 展開。 */
    private static List<List<Cell>> gateRows(Frame f, int cx, int cz, int half, int groundY, int high, boolean alongX) {
        List<List<Cell>> rows = new ArrayList<>();
        for (int dy = high; dy >= 1; dy--) {
            List<Cell> row = new ArrayList<>();
            for (int k = -half; k <= half; k++) row.add(new Cell(f.at(alongX ? cx + k : cx, groundY + dy, alongX ? cz : cz + k), Part.GATE));
            rows.add(List.copyOf(row));
        }
        return List.copyOf(rows);
    }

    /** 機關格子在「有方塊」時的樣子。 */
    public static BlockState solid(Mechanism m, Part part) {
        return switch (part) {
            case DECK -> CastleBlocks.deck();
            case GATE -> CastleBlocks.gate();
            case RAIL -> Blocks.DARK_OAK_FENCE.defaultBlockState()
                .setValue(CrossCollisionBlock.NORTH, m.across() == Direction.Axis.Z).setValue(CrossCollisionBlock.SOUTH, m.across() == Direction.Axis.Z)
                .setValue(CrossCollisionBlock.EAST, m.across() == Direction.Axis.X).setValue(CrossCollisionBlock.WEST, m.across() == Direction.Axis.X);
        };
    }

    // ── 施工 ──────────────────────────────────────────────────────────────────

    public static void build(Preset p, int mapCx, int mapCz, Sink out) {
        Geo g = CastleGorge.geo(p);
        Frame f = new Frame(p, mapCx, mapCz);
        castleWall(p, g, f, out);
        trailGate(p, g, f, out);
        for (int i = 0; i < 3; i++) torii(g, f, i, out);
        brokenBridge(p, g, f, out);
        pier(p, g, f, out);
        for (Mechanism m : mechanisms(p, mapCx, mapCz)) {
            for (List<Cell> row : m.rows()) {
                for (Cell c : row) put(out, c.pos(), m.solidWhenOpen() ? solid(m, c.part()) : Blocks.AIR.defaultBlockState());
            }
            for (BlockPos c : m.consoles()) {
                put(out, c.below(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
                put(out, c, CastleBlocks.console());
                put(out, c.above(), Blocks.AIR.defaultBlockState());
                put(out, c.above(2), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void put(Sink out, BlockPos at, BlockState s) { out.set(at.getX(), at.getY(), at.getZ(), s); }

    private static void put(Sink out, Frame f, int x, int y, int z, BlockState s) { put(out, f.at(x, y, z), s); }

    private static void put(Sink out, Frame f, int x, int y, int z, Block b) { put(out, f, x, y, z, b.defaultBlockState()); }

    /** 城牆：下半石垣、上半白灰泥，牆頂走道與女兒牆、四角櫓；大小城門的門洞；大城門兩側往牆頂的石階。 */
    private static void castleWall(Preset p, Geo g, Frame f, Sink out) {
        int y0 = CastleGorge.CASTLE_Y, top = y0 + CastleGorge.WALL_HEIGHT;
        for (int x = g.castleX0(); x <= g.castleX1(); x++) {
            for (int z = g.castleZ0(); z <= g.castleZ1(); z++) {
                int e = Math.min(Math.min(x - g.castleX0(), g.castleX1() - x), Math.min(z - g.castleZ0(), g.castleZ1() - z));
                if (e >= CastleGorge.WALL_THICK) continue;
                boolean big = z > g.castleZ1() - CastleGorge.WALL_THICK && Math.abs(x - g.gateX()) <= BIG_HALF;
                boolean small = x < g.castleX0() + CastleGorge.WALL_THICK && Math.abs(z - g.smallGateZ()) <= SMALL_HALF;
                int open = big ? BIG_HIGH : small ? SMALL_HIGH : 0;
                for (int y = y0 - 3; y <= top; y++) {
                    if (open > 0 && y > y0 && y <= y0 + open) put(out, f, x, y, z, Blocks.AIR);
                    else if (open > 0 && y == y0) put(out, f, x, y, z, Blocks.POLISHED_ANDESITE);
                    else put(out, f, x, y, z, y > y0 + 8 && y < top ? CastleBlocks.plaster() : CastleBlocks.wall());
                }
                // 女兒牆：外緣每 4 格留 2 格射口
                if (e == 0) put(out, f, x, top + 1, z, Math.floorMod(x + z, 4) < 2 ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_TILE_SLAB);
            }
        }
        // 四角櫓：7×7 屋頂、四柱，牆頂走道可以穿過
        for (int sx = 0; sx < 2; sx++) {
            for (int sz = 0; sz < 2; sz++) {
                int cx = sx == 0 ? g.castleX0() + 1 : g.castleX1() - 1, cz = sz == 0 ? g.castleZ0() + 1 : g.castleZ1() - 1;
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        int r = Math.max(Math.abs(dx), Math.abs(dz));
                        put(out, f, cx + dx, top + 6, cz + dz, Blocks.DEEPSLATE_TILES);
                        if (r <= 2) put(out, f, cx + dx, top + 7, cz + dz, Blocks.DEEPSLATE_TILES);
                        if (r <= 1) put(out, f, cx + dx, top + 8, cz + dz, Blocks.DEEPSLATE_TILE_SLAB);
                    }
                }
                for (int dx = -1; dx <= 1; dx += 2) {
                    for (int dz = -1; dz <= 1; dz += 2) for (int y = top + 1; y <= top + 5; y++) put(out, f, cx + dx, y, cz + dz, Blocks.DARK_OAK_LOG);
                }
            }
        }
        // 大城門上方的門樓
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -4; dz <= 2; dz++) {
                int z = g.castleZ1() - 1 + dz + 1;
                put(out, f, g.gateX() + dx, top + 6, z, Blocks.DEEPSLATE_TILES);
                if (Math.abs(dx) <= 5 && dz > -4 && dz < 2) put(out, f, g.gateX() + dx, top + 7, z, Blocks.DEEPSLATE_TILES);
                if (Math.abs(dx) <= 4 && dz > -3 && dz < 1) put(out, f, g.gateX() + dx, top + 8, z, Blocks.DEEPSLATE_TILE_SLAB);
            }
        }
        for (int dx = -5; dx <= 5; dx += 10) {
            for (int z = g.castleZ1() - 2; z <= g.castleZ1(); z += 2) for (int y = top + 1; y <= top + 5; y++) put(out, f, g.gateX() + dx, y, z, Blocks.DARK_OAK_LOG);
        }
        // 往牆頂的石階（大城門左右各一座，寬 2 格）
        for (int side = -1; side <= 1; side += 2) {
            BlockState stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, f.dir(side, 0));
            for (int i = 0; i < CastleGorge.WALL_HEIGHT; i++) {
                int x = g.gateX() + side * (8 + i), y = y0 + 1 + i;
                for (int w = 0; w < 2; w++) {
                    int z = g.castleZ1() - CastleGorge.WALL_THICK - w;
                    for (int fill = y0; fill < y; fill++) put(out, f, x, fill, z, Blocks.STONE_BRICKS);
                    put(out, f, x, y, z, stair);
                    for (int c = 1; c <= 3; c++) put(out, f, x, y + c, z, Blocks.AIR);
                }
            }
        }
    }

    /** 山道關門：把 9 格寬的山道塹溝整個封住，中間留 5 格寬的門洞。 */
    private static void trailGate(Preset p, Geo g, Frame f, Sink out) {
        int gz = CastleGorge.trailGateZ(g), gy = groundY(p, g.trailX(), gz), top = CastleGorge.HIGH_Y + 1;
        for (int dx = -CastleGorge.TRAIL_HALF; dx <= CastleGorge.TRAIL_HALF; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = gy - 2; y <= top; y++) {
                    boolean open = Math.abs(dx) <= TRAIL_OPEN && y > gy && y <= gy + TRAIL_HIGH;
                    if (open) put(out, f, g.trailX() + dx, y, gz + dz, Blocks.AIR);
                    else if (y <= gy && Math.abs(dx) <= TRAIL_OPEN) put(out, f, g.trailX() + dx, y, gz + dz, Blocks.COBBLESTONE);
                    else put(out, f, g.trailX() + dx, y, gz + dz, CastleBlocks.wall());
                }
                put(out, f, g.trailX() + dx, top + 1, gz + dz, dz == 0 ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_TILE_SLAB);
            }
        }
    }

    /** 橋頭鳥居（兩岸各一座，柱在橋面外側，不擋路）。 */
    private static void torii(Geo g, Frame f, int i, Sink out) {
        int b = g.bridges()[i], y = CastleGorge.deckY(i);
        for (int z : new int[] { southBank(g, b) + 1, northBank(g, b) - 1 }) {
            for (int dx = -4; dx <= 4; dx += 8) for (int h = 1; h <= 6; h++) put(out, f, b + dx, y + h, z, Blocks.STRIPPED_MANGROVE_LOG);
            for (int dx = -4; dx <= 4; dx++) put(out, f, b + dx, y + 5, z, Blocks.MANGROVE_PLANKS);
            for (int dx = -6; dx <= 6; dx++) put(out, f, b + dx, y + 7, z, Blocks.DARK_OAK_PLANKS);
        }
    }

    /** 斷橋：西橋與中橋之間只剩兩截橋頭，中間斷開過不去。 */
    private static void brokenBridge(Preset p, Geo g, Frame f, Sink out) {
        int x = (g.bridges()[0] + g.bridges()[1]) / 2;
        int[] bank = { southBank(g, x), northBank(g, x) };
        for (int k = 0; k < 2; k++) {
            int s = k == 0 ? -1 : 1, y = groundY(p, x, bank[k]);
            for (int dx = -2; dx <= 2; dx++) {
                int reach = 3 + Math.floorMod(dx * 7 + k * 3, 3);
                for (int d = -1; d <= reach; d++) put(out, f, x + dx, y, bank[k] + s * d, Math.floorMod(dx + d, 3) == 0 ? Blocks.SPRUCE_PLANKS : Blocks.DARK_OAK_PLANKS);
            }
        }
    }

    /** 南岸低地的小碼頭：伸進河裡 9 格，離對岸岩壁還很遠。 */
    private static void pier(Preset p, Geo g, Frame f, Sink out) {
        int x = g.fordX() + 62, bank = southBank(g, x), y = CastleGorge.WATER_TOP + 1;
        for (int d = -2; d <= 9; d++) {
            for (int dx = -1; dx <= 1; dx++) {
                put(out, f, x + dx, y, bank - d, Blocks.SPRUCE_PLANKS);
                if (d > 1 && d % 4 == 1 && dx != 0) for (int h = CastleGorge.RIVER_BED - 1; h < y; h++) put(out, f, x + dx, h, bank - d, Blocks.STRIPPED_SPRUCE_LOG);
            }
        }
        put(out, f, x - 1, y + 1, bank - 9, Blocks.SPRUCE_FENCE);
        put(out, f, x - 1, y + 2, bank - 9, Blocks.LANTERN);
    }
}
