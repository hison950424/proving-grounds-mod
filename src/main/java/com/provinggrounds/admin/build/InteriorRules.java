package com.provinggrounds.admin.build;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * 檔案: InteriorRules.java
 * 目的: 建築通則（使用者定案，所有生成建築共用），由 BuildingCanvas.finalizeShapes 自動套用，單元測試用同一套判斷檢查：
 *   1. 室內越寬掩體越多：寬敞處（5×5 沒有牆）任何可站位置 {@link #COVER_RANGE} 格內都要有掩體，不夠就補。
 *   2. 走道至少 2 格寬（家具旁的縫也算），門口可以 1 格；家具造成的窄縫會補滿或移開家具。
 *   3. 走得到的地方只放掩體式擺設：椅子、地毯、柱狀柵欄、火堆等換成整格方塊或拿掉；會開介面的方塊換成外觀相近的方塊。
 * 只看畫布自己放過的方塊，沒放過的當成平地，所以同一張藍圖在任何地形、任何朝向結果都一樣。
 * 座標全部是藍圖的局部座標（ly 0 是一樓地板）。
 */
final class InteriorRules {

    static final int COVER_RANGE = 3;
    private static final int WIDE = 5, MARGIN = 3, CEILING = 16, WALL_RUN = 4, TOP_CELLS = 16;

    private static final byte OPEN = 0, SOFT = 1, DOOR = 2, CLIMB = 3, PART = 4, FULL = 5;

    record Issue(String kind, int x, int y, int z, String what) {
        @Override public String toString() { return kind + " (" + x + "," + y + "," + z + ") " + what; }
    }

    private final BuildingCanvas c;
    private int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE, maxY = 0;
    private final int w, h, d;
    private final BlockState[] state;
    private final byte[] cls;
    private final boolean[] mine, keep, tread, loot, slim;
    /** 同一高度的牆（往上連續 4 格以上都擋住）；小塊的算柱子＝掩體。 */
    private byte[] solid;
    private static final byte NONE = 0, FURNITURE = 1, PILLAR = 2, WALL = 3;

    InteriorRules(BuildingCanvas canvas) {
        c = canvas;
        List<int[]> cells = new ArrayList<>();
        for (BlockPos p : c.previousBlocks().keySet()) {
            int[] l = c.toLocal(p);
            if (l[1] < 0) continue;
            cells.add(new int[] { l[0], l[1], l[2], 0 });
            minX = Math.min(minX, l[0]); maxX = Math.max(maxX, l[0]);
            minZ = Math.min(minZ, l[2]); maxZ = Math.max(maxZ, l[2]);
            maxY = Math.max(maxY, l[1]);
        }
        if (cells.isEmpty()) { minX = maxX = minZ = maxZ = 0; }
        minX -= MARGIN; minZ -= MARGIN; maxX += MARGIN; maxZ += MARGIN;
        w = maxX - minX + 1;
        d = maxZ - minZ + 1;
        h = maxY + 5;
        int n = w * h * d;
        state = new BlockState[n];
        cls = new byte[n];
        mine = new boolean[n];
        keep = new boolean[n];
        tread = new boolean[n];
        loot = new boolean[n];
        slim = new boolean[n];
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) cls[at(x, 0, z)] = FULL;
        for (int[] l : cells) {
            int i = at(l[0], l[1], l[2]);
            mine[i] = true;
            BlockPos wp = c.toWorld(l[0], l[1], l[2]);
            put(i, c.level().getBlockState(wp), wp);
        }
        for (BlockPos p : c.keepOpen()) mark(keep, p);
        for (BuildingCanvas.Flight f : c.flights()) {
            for (BlockPos p : f.treads) mark(tread, p);
            for (BlockPos p : f.platforms) mark(tread, p);
            for (BlockPos p : f.exit) for (Direction dir : Direction.Plane.HORIZONTAL) mark(keep, p.relative(dir)); // 樓梯出口四周留路
        }
        for (BlockPos p : c.narrowAllowed()) mark(slim, p);
        for (BlockPos p : c.rawLoot()) mark(loot, p);
        classify();
    }

    private void mark(boolean[] set, BlockPos p) {
        int[] l = c.toLocal(p);
        if (in(l[0], l[1], l[2])) set[at(l[0], l[1], l[2])] = true;
    }

    private int at(int x, int y, int z) { return ((y * d) + z - minZ) * w + x - minX; }
    private boolean in(int x, int y, int z) { return x >= minX && x <= maxX && z >= minZ && z <= maxZ && y >= 0 && y < h; }

    private void put(int i, BlockState st, BlockPos wp) {
        state[i] = st;
        Block b = st.getBlock();
        if (st.isAir()) cls[i] = OPEN;
        else if (b instanceof DoorBlock) cls[i] = DOOR;
        else if (b instanceof LadderBlock || b instanceof VineBlock) cls[i] = CLIMB;
        else if (b instanceof LiquidBlock) cls[i] = OPEN;
        else if (b instanceof LeavesBlock || !st.blocksMotion()) cls[i] = SOFT;
        else cls[i] = st.isCollisionShapeFullBlock(c.level(), wp) ? FULL : PART;
    }

    /** 換掉一格（同步寫回世界）。 */
    private void change(int x, int y, int z, BlockState st) {
        c.set(x, y, z, st);
        int i = at(x, y, z);
        mine[i] = true;
        put(i, st, c.toWorld(x, y, z));
    }

    private static boolean passes(byte k) { return k <= CLIMB; }
    private boolean open(int x, int y, int z) { return !in(x, y, z) ? y > 0 : passes(cls[at(x, y, z)]); }
    private boolean blocked(int x, int y, int z) { return !open(x, y, z); }

    private static boolean railing(BlockState st) {
        return st != null && (st.getBlock() instanceof CrossCollisionBlock || st.getBlock() instanceof WallBlock || st.getBlock() instanceof FenceGateBlock);
    }

    private boolean floor(int x, int y, int z) {
        return in(x, y, z) && cls[at(x, y, z)] >= PART && !railing(state[at(x, y, z)]);
    }

    /** 站在桌子、箱子、矮櫃上（不是真正的地板，也不是夠大的平台）。 */
    private boolean onFurniture(int x, int y, int z) {
        if (y <= 1 || open(x, y - 2, z)) return false;
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { x, z });
        seen.add(at(x, y, z));
        while (!q.isEmpty()) {
            int[] p = q.poll();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                if (stand(nx, y, nz) && seen.add(at(nx, y, nz))) q.add(new int[] { nx, nz });
            }
            if (seen.size() > TOP_CELLS) return false;
        }
        return true;
    }

    /** 腳在這格可以站（高 2 格的人）。 */
    private boolean stand(int x, int y, int z) {
        return y >= 1 && in(x, y, z) && in(x, y + 1, z) && open(x, y, z) && open(x, y + 1, z) && floor(x, y - 1, z);
    }

    private boolean roofed(int x, int y, int z) {
        for (int k = y + 2; k < Math.min(h, y + CEILING); k++) if (cls[at(x, k, z)] >= PART) return true;
        return false;
    }

    /** 室內：頭上有屋頂，而且不是只在屋簷下（2 格內就走到露天）。 */
    private boolean indoor(int x, int y, int z) {
        if (!roofed(x, y, z)) return false;
        for (Direction dir : Direction.Plane.HORIZONTAL) for (int k = 1; k <= 2; k++) {
            int nx = x + dir.getStepX() * k, nz = z + dir.getStepZ() * k;
            if (!in(nx, y, nz) || !roofed(nx, y, nz) && open(nx, y + 1, nz)) return false; // 屋簷下、門口
            if (blocked(nx, y + 1, nz)) break;
        }
        return true;
    }

    /** 每格往上連續擋住幾格，決定是家具還是牆；相連不超過 4 格的牆是柱子。 */
    private void classify() {
        int n = w * h * d, layer = w * d;
        byte[] run = new byte[n];
        for (int i = n - 1; i >= 0; i--) if (cls[i] >= PART) run[i] = (byte) (i + layer < n ? Math.min(100, run[i + layer] + 1) : 1);
        solid = new byte[n];
        for (int i = 0; i < n; i++) solid[i] = run[i] == 0 ? NONE : run[i] >= WALL_RUN ? WALL : FURNITURE;
        boolean[] seen = new boolean[n];
        ArrayDeque<int[]> q = new ArrayDeque<>();
        for (int y = 1; y < h; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            int i = at(x, y, z);
            if (solid[i] != WALL || seen[i]) continue;
            List<Integer> comp = new ArrayList<>();
            boolean full = true;
            seen[i] = true;
            q.add(new int[] { x, z });
            while (!q.isEmpty()) {
                int[] p = q.poll();
                int j = at(p[0], y, p[1]);
                comp.add(j);
                full &= cls[j] == FULL;
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                    if (!in(nx, y, nz)) continue;
                    int m = at(nx, y, nz);
                    if (solid[m] == WALL && !seen[m]) { seen[m] = true; q.add(new int[] { nx, nz }); }
                }
            }
            if (comp.size() <= 4 && full) for (int j : comp) solid[j] = PILLAR;
        }
    }

    private boolean wall(int x, int y, int z) { return in(x, y, z) && solid[at(x, y, z)] == WALL; }

    /** 掩體：腳的高度是整格方塊（玻璃不算）、不是牆的一部分。 */
    private boolean cover(int x, int y, int z) {
        if (!in(x, y, z)) return false;
        int i = at(x, y, z);
        return cls[i] == FULL && (solid[i] == FURNITURE || solid[i] == PILLAR) && !tread[i] && !(state[i] != null && state[i].getBlock() instanceof AbstractGlassBlock);
    }

    // ── 通則 2：寬度 ────────────────────────────────────────────────────────

    private boolean lane(int x, int y, int z) {
        return open(x, y, z) && open(x, y + 1, z) || in(x, y, z) && tread[at(x, y, z)] || in(x, y - 1, z) && tread[at(x, y - 1, z)];
    }

    /** 這格屬於某個 2×2 淨空。 */
    private boolean wideEnough(int x, int y, int z) {
        for (int i = 0; i < 4; i++) {
            int ax = x - i % 2, az = z - i / 2;
            if (lane(ax, y, az) && lane(ax + 1, y, az) && lane(ax, y, az + 1) && lane(ax + 1, y, az + 1)) return true;
        }
        return false;
    }

    /** 門洞：兩側是牆，而且沿通行方向最多 2 格深。 */
    private boolean doorway(int x, int y, int z) {
        if (!open(x, y, z)) return false;
        for (int axis = 0; axis < 2; axis++) {
            int sx = axis == 0 ? 1 : 0, sz = 1 - sx, len = 1;
            if (!jambs(x, y, z, sx, sz)) continue;
            for (int s = -1; s <= 1; s += 2)
                for (int k = 1; k <= 2 && jambs(x + sz * s * k, y, z + sx * s * k, sx, sz) && open(x + sz * s * k, y, z + sx * s * k); k++) len++;
            if (len <= 2) return true;
        }
        return false;
    }

    private boolean jambs(int x, int y, int z, int sx, int sz) {
        return in(x, y, z) && jamb(x + sx, y, z + sz) && jamb(x - sx, y, z - sz);
    }

    private boolean jamb(int x, int y, int z) { return in(x, y, z) && solid[at(x, y, z)] >= PILLAR && blocked(x, y + 1, z); }

    private boolean onMine(int x, int y, int z) { return mine[at(x, y - 1, z)] || mine[at(x, y, z)]; }

    private boolean narrow(int x, int y, int z) {
        if (!stand(x, y, z) || !onMine(x, y, z) || onFurniture(x, y, z)) return false;
        int i = at(x, y, z);
        if (slim[i] || tread[at(x, y - 1, z)] || cls[i] == CLIMB || cls[i] == DOOR || cls[at(x, y - 1, z)] == PART && keep[i]) return false;
        return !wideEnough(x, y, z) && !stairMouth(x, y, z) && !doorway(x, y, z);
    }

    /** 1 格寬樓梯的起點與出口。 */
    private boolean stairMouth(int x, int y, int z) {
        for (Direction dir : Direction.Plane.HORIZONTAL) for (int dy = -1; dy <= 0; dy++) {
            int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
            if (in(nx, y + dy, nz) && tread[at(nx, y + dy, nz)]) return true;
        }
        return false;
    }

    // ── 通則 1：掩體距離 ────────────────────────────────────────────────────

    private boolean coverNear(int x, int y, int z) {
        for (int dx = -COVER_RANGE; dx <= COVER_RANGE; dx++) for (int dz = -COVER_RANGE; dz <= COVER_RANGE; dz++) if (cover(x + dx, y, z + dz)) return true;
        return false;
    }

    /** 地板上的家具或柱子（穹頂、斜屋頂伸下來的不算）。 */
    private boolean prop(int x, int y, int z) {
        return in(x, y, z) && (solid[at(x, y, z)] == FURNITURE || solid[at(x, y, z)] == PILLAR) && !glass(x, y, z) && floor(x, y - 1, z);
    }

    private boolean glass(int x, int y, int z) {
        return in(x, y, z) && state[at(x, y, z)] != null && state[at(x, y, z)].getBlock() instanceof AbstractGlassBlock;
    }

    private boolean spacious(int x, int y, int z) {
        for (int ax = x - WIDE + 1; ax <= x; ax++) for (int az = z - WIDE + 1; az <= z; az++) {
            boolean clear = true;
            int ground = 0;
            for (int i = 0; i < WIDE * WIDE && clear; i++) {
                clear = !wall(ax + i % WIDE, y + 1, az + i / WIDE) && !glass(ax + i % WIDE, y + 1, az + i / WIDE);
                if (stand(ax + i % WIDE, y, az + i / WIDE) || prop(ax + i % WIDE, y, az + i / WIDE)) ground++;
            }
            if (clear && ground > WIDE * WIDE - 3) return true; // 挑高天井旁 2 格寬的迴廊不算寬敞
        }
        return false;
    }

    private boolean bare(int x, int y, int z) {
        return stand(x, y, z) && onMine(x, y, z) && !tread[at(x, y - 1, z)] && indoor(x, y, z) && !coverNear(x, y, z) && !onFurniture(x, y, z) && spacious(x, y, z);
    }

    // ── 通則 3：擺設 ────────────────────────────────────────────────────────

    /** 走得到的站位：從建築外圍與電梯門口出發，可以跳、攀 2 格、往下跳、爬梯子。 */
    private boolean[] reach() {
        boolean[] seen = new boolean[w * h * d];
        ArrayDeque<int[]> q = new ArrayDeque<>();
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            if (x == minX || x == maxX || z == minZ || z == maxZ) { seen[at(x, 1, z)] = true; q.add(new int[] { x, 1, z }); }
        for (BuildingCanvas.Well well : c.wells()) for (int f : well.floorYs())
            for (int x = well.x0() - 2; x <= well.x1() + 2; x++) for (int z = well.z0() - 2; z <= well.z1() + 2; z++)
                if (well.front(x, z) && stand(x, f + 1, z) && !seen[at(x, f + 1, z)]) { seen[at(x, f + 1, z)] = true; q.add(new int[] { x, f + 1, z }); }
        while (!q.isEmpty()) {
            int[] p = q.poll();
            int x = p[0], y = p[1], z = p[2];
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
                for (int dy = 2; dy >= -6; dy--) {
                    if (dy > 0 && !open(x, y + 1 + dy, z) || dy == 2 && !open(x, y + 2, z)) continue;
                    if (dy < 0 && !(open(nx, y, nz) && open(nx, y + 1, nz))) break;
                    if (stand(nx, y + dy, nz)) visit(seen, q, nx, y + dy, nz);
                }
            }
            for (int dy = -1; dy <= 1; dy += 2) if (in(x, y + dy, z) && (cls[at(x, y, z)] == CLIMB || cls[at(x, y + dy, z)] == CLIMB) && open(x, y + dy, z)) visit(seen, q, x, y + dy, z);
        }
        return seen;
    }

    private void visit(boolean[] seen, ArrayDeque<int[]> q, int x, int y, int z) {
        if (!in(x, y, z) || seen[at(x, y, z)]) return;
        seen[at(x, y, z)] = true;
        q.add(new int[] { x, y, z });
    }

    /** 這格是不是碰得到、又不能當掩體的裝飾。fy 是碰到它的人腳的高度。 */
    private boolean decoration(int x, int y, int z, int fy) {
        if (!in(x, y, z)) return false;
        int i = at(x, y, z);
        byte k = cls[i];
        if (!mine[i] || k == OPEN || k == DOOR || k == CLIMB || k == FULL || tread[i]) return false;
        BlockState st = state[i];
        if (st.getBlock() instanceof ButtonBlock) return false; // 電梯呼叫鈕
        if (y > fy) return false; // 頭的高度：下面有東西就由下面那格決定（檯面、欄杆頂），沒有就是門楣、吊燈
        if (solid[i] == WALL) return false;
        if (railing(st)) return isolated(x, y, z);
        if (st.getBlock() instanceof StairBlock || st.getBlock() instanceof SlabBlock) {
            if (!indoor(x, fy, z) && groupSize(x, y, z) > 8) return false; // 屋頂斜面
            return !step(x, y, z);
        }
        return true;
    }

    /** 沒有連到任何東西的柵欄、玻璃片柱。 */
    private boolean isolated(int x, int y, int z) {
        for (Direction dir : Direction.Plane.HORIZONTAL) if (blocked(x + dir.getStepX(), y, z + dir.getStepZ())) return false;
        return true;
    }

    private int groupSize(int x, int y, int z) {
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { x, z });
        seen.add(at(x, y, z));
        while (!q.isEmpty() && seen.size() <= 12) {
            int[] p = q.poll();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                if (!in(nx, y, nz)) continue;
                int j = at(nx, y, nz);
                if (cls[j] == PART && (state[j].getBlock() instanceof StairBlock || state[j].getBlock() instanceof SlabBlock) && seen.add(j)) q.add(new int[] { nx, nz });
            }
        }
        return seen.size();
    }

    /** 當踏階用：一側走得到，另一側是高一格的平台。 */
    private boolean step(int x, int y, int z) {
        if (!stand(x, y + 1, z)) return false;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int hx = x + dir.getStepX(), hz = z + dir.getStepZ(), lx = x - dir.getStepX(), lz = z - dir.getStepZ();
            if (stand(hx, y + 1, hz) && !(in(hx, y, hz) && cls[at(hx, y, hz)] == PART) && stand(lx, y, lz) && platform(hx, y, hz)) return true;
            if (stand(hx, y + 2, hz) && stand(lx, y, lz)) return true;
        }
        return false;
    }

    /** 高一格的是平台（夠大），不是一張桌子。 */
    private boolean platform(int x, int y, int z) {
        int n = 0;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if (stand(x + dx, y + 1, z + dz) && blocked(x + dx, y, z + dz)) n++;
        return n >= 9;
    }

    // ── 自動修正 ────────────────────────────────────────────────────────────

    private record Edit(int x, int y, int z, byte cls, byte solid) {}

    /** 依序：換掉裝飾、處理窄縫、補掩體。同一張藍圖每次結果相同。 */
    void apply() {
        for (int pass = 0; pass < 4; pass++) {
            bold = pass >= 2;
            tidy();
            for (int round = 0; round < 3 && widen(); round++) { }
            furnish();
            if (issues().isEmpty()) return;
        }
    }

    private void tidy() {
        for (int round = 0; round < 2; round++) {
            boolean[] reach = reach();
            boolean changed = false;
            for (int y = 1; y < h - 1; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
                if (!reach[at(x, y, z)] || onFurniture(x, y, z)) continue;
                for (int[] t : touched(x, y, z)) {
                    if (!decoration(t[0], t[1], t[2], y)) continue;
                    replaceDecoration(t[0], t[1], t[2]);
                    changed = true;
                }
            }
            classify();
            if (!changed) return;
        }
    }

    private void replaceDecoration(int x, int y, int z) {
        BlockState st = state[at(x, y, z)];
        if (cls[at(x, y, z)] == SOFT && !(st.getBlock() instanceof CampfireBlock)) {
            change(x, y, z, Blocks.AIR.defaultBlockState());
            return;
        }
        Block full = fullOf(st.getBlock());
        boolean post = railing(st);
        change(x, y, z, full.defaultBlockState());
        for (int k = y + 1; post && in(x, k, z) && state[at(x, k, z)] != null && state[at(x, k, z)].getBlock() == st.getBlock(); k++) change(x, k, z, full.defaultBlockState());
        if (in(x, y + 1, z) && cls[at(x, y + 1, z)] == SOFT) change(x, y + 1, z, Blocks.AIR.defaultBlockState());
    }

    /** 這格不可以放東西：樓梯口、門口、梯子旁、踏階旁。 */
    private boolean busy(int x, int y, int z, boolean filling) {
        if (loot[at(x, y, z)] || keep[at(x, y, z)] || keep[at(x, y + 1, z)] || !floor(x, y - 1, z) || tread[at(x, y - 1, z)] || cls[at(x, y - 1, z)] != FULL || cls[at(x, y, z)] != OPEN || cls[at(x, y + 1, z)] != OPEN) return true;
        if (state[at(x, y, z)] != null && !state[at(x, y, z)].getFluidState().isEmpty()) return true;
        if (doorway(x, y, z)) return true;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
            if (!in(nx, y, nz)) return true;
            int j = at(nx, y, nz);
            if (cls[j] == CLIMB || cls[j] == DOOR || !filling && (tread[j] || tread[at(nx, y - 1, nz)]) || doorway(nx, y, nz)) return true;
            if (cls[j] == PART && !tread[j] && state[j] != null && state[j].getBlock() instanceof StairBlock) return true;
            if (state[j] != null && state[j].getBlock() instanceof ButtonBlock || state[at(nx, y + 1, nz)] != null && state[at(nx, y + 1, nz)].getBlock() instanceof ButtonBlock) return true;
        }
        return false;
    }

    /** 前兩輪處理不掉的窄處，允許移開樓板邊緣的家具（欄杆仍然不動）。 */
    private boolean bold;

    /** 移開這件家具後不會讓人摔下去、也不會動到欄杆。 */
    private boolean removable(int x, int y, int z) {
        if (!in(x, y, z) || !mine[at(x, y, z)] || solid[at(x, y, z)] != FURNITURE || !floor(x, y - 1, z) || tread[at(x, y, z)]) return false;
        if (railing(state[at(x, y, z)])) return false;
        for (int k = y; k < h && cls[at(x, k, z)] >= PART; k++) if (tread[at(x, k, z)] || !mine[at(x, k, z)] || keep[at(x, k, z)]) return false;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
            if (!in(nx, y, nz) || !bold && open(nx, y, nz) && open(nx, y - 1, nz) || tread[at(nx, y, nz)]) return false;
        }
        return true;
    }

    private List<Edit> place(List<int[]> cells, int y, int height) {
        List<Edit> old = new ArrayList<>();
        for (int[] p : cells) for (int k = y; k < y + height; k++) edit(old, p[0], k, p[1], FULL, FURNITURE);
        return old;
    }

    private List<Edit> lift(List<int[]> cells, int y) {
        List<Edit> old = new ArrayList<>();
        for (int[] p : cells) for (int k = y; k < h && cls[at(p[0], k, p[1])] >= SOFT; k++) edit(old, p[0], k, p[1], OPEN, NONE);
        return old;
    }

    private void edit(List<Edit> old, int x, int y, int z, byte k, byte s) {
        int i = at(x, y, z);
        old.add(new Edit(x, y, z, cls[i], solid[i]));
        cls[i] = k;
        solid[i] = s;
    }

    private void undo(List<Edit> old) {
        for (int i = old.size() - 1; i >= 0; i--) {
            Edit e = old.get(i);
            cls[at(e.x, e.y, e.z)] = e.cls;
            solid[at(e.x, e.y, e.z)] = e.solid;
        }
    }

    private int narrowIn(int x0, int z0, int x1, int z1, int y) {
        int n = 0;
        for (int x = x0 - 3; x <= x1 + 3; x++) for (int z = z0 - 3; z <= z1 + 3; z++) if (in(x, y, z) && narrow(x, y, z)) n++;
        return n;
    }

    private static final int POCKET = 8;

    /**
     * 把範圍（外加 margin 格）裡站得到的格子分成幾個互通的區塊；ignore 是會被占掉的格子。
     * pockets 為真時不算小死角（最多 POCKET 格，裡面沒有物資點、樓梯口、門、梯子）。
     */
    private int regions(int x0, int z0, int x1, int z1, int y, int margin, Set<Integer> ignore, boolean pockets) {
        x0 = Math.max(minX, x0 - margin); z0 = Math.max(minZ, z0 - margin);
        x1 = Math.min(maxX, x1 + margin); z1 = Math.min(maxZ, z1 + margin);
        Set<Integer> seen = new HashSet<>();
        int n = 0;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (!stand(x, y, z) || ignore.contains(at(x, y, z)) || !seen.add(at(x, y, z))) continue;
            int size = 0;
            boolean needed = false;
            ArrayDeque<int[]> q = new ArrayDeque<>();
            q.add(new int[] { x, z });
            while (!q.isEmpty()) {
                int[] p = q.poll();
                size++;
                needed |= useful(p[0], y, p[1]);
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                    if (nx < x0 || nx > x1 || nz < z0 || nz > z1 || !stand(nx, y, nz) || ignore.contains(at(nx, y, nz))) continue;
                    if (seen.add(at(nx, y, nz))) q.add(new int[] { nx, nz });
                }
            }
            if (!pockets || size > POCKET || needed) n++;
        }
        return n;
    }

    /** 站在這格有事可做：物資點、樓梯口、門洞、梯子。 */
    private boolean useful(int x, int y, int z) {
        if (loot[at(x, y, z)] || keep[at(x, y, z)] || cls[at(x, y, z)] == CLIMB || cls[at(x, y, z)] == DOOR || stairMouth(x, y, z) || doorway(x, y, z)) return true;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
            if (in(nx, y, nz) && (cls[at(nx, y, nz)] == CLIMB || cls[at(nx, y, nz)] == DOOR || doorway(nx, y, nz))) return true;
        }
        return false;
    }

    /** 占掉這些格子會不會把原本相通的地方切開：附近沒切開就好，附近切開了再看整層繞不繞得過去。 */
    private boolean splits(int x0, int z0, int x1, int z1, int y, Set<Integer> ids) {
        if (regions(x0, z0, x1, z1, y, 3, ids, false) <= regions(x0, z0, x1, z1, y, 3, Set.of(), false)) return false;
        return regions(x0, z0, x1, z1, y, w + d, ids, true) > regions(x0, z0, x1, z1, y, w + d, Set.of(), true);
    }

    /** 一段窄縫：試著補滿或移開其中一側的家具，選剩下窄處最少、改動最小的做法。 */
    private boolean widen() {
        boolean any = false;
        boolean[] reach = reach();
        for (int y = 1; y < h - 2; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            for (int guard = 0; guard < 6 && reach[at(x, y, z)] && narrow(x, y, z) && widenAt(x, y, z); guard++) any = true;
        }
        return any;
    }

    private boolean widenAt(int x, int y, int z) {
        List<int[]> gap = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { x, z });
        seen.add(at(x, y, z));
        while (!q.isEmpty() && gap.size() < 24) {
            int[] p = q.poll();
            gap.add(p);
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                if (in(nx, y, nz) && narrow(nx, y, nz) && seen.add(at(nx, y, nz))) q.add(new int[] { nx, nz });
            }
        }
        List<List<int[]>> fills = new ArrayList<>(), lifts = new ArrayList<>();
        fills.add(gap);
        fills.add(List.of(new int[] { x, z }));
        for (Direction dir : Direction.Plane.HORIZONTAL) for (int len = 0; len < 2; len++) {
            LinkedHashMap<Integer, int[]> side = new LinkedHashMap<>();
            for (int[] p : len == 0 ? gap : List.of(new int[] { x, z })) {
                int fx = p[0] + dir.getStepX(), fz = p[1] + dir.getStepZ();
                if (removable(fx, y, fz)) side.put(at(fx, y, fz), new int[] { fx, fz });
            }
            if (!side.isEmpty()) lifts.add(new ArrayList<>(side.values()));
        }
        // 整件一起移開
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            List<int[]> piece = piece(x + dir.getStepX(), y, z + dir.getStepZ());
            if (!piece.isEmpty()) lifts.add(piece);
        }
        int best = Integer.MAX_VALUE;
        List<int[]> pick = null;
        boolean fill = false;
        for (int t = 0; t < fills.size() + lifts.size(); t++) {
            boolean f = t < fills.size();
            List<int[]> cells = f ? fills.get(t) : lifts.get(t - fills.size());
            int x0 = x, x1 = x, z0 = z, z1 = z;
            boolean ok = true;
            Set<Integer> ids = new HashSet<>();
            for (int[] p : cells) {
                x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]); z0 = Math.min(z0, p[1]); z1 = Math.max(z1, p[1]);
                ids.add(at(p[0], y, p[1]));
                if (f && busy(p[0], y, p[1], true)) ok = false;
            }
            if (!ok) continue;
            int before = narrowIn(x0, z0, x1, z1, y);
            List<Edit> old = f ? place(cells, y, 1) : lift(cells, y);
            int after = narrowIn(x0, z0, x1, z1, y);
            undo(old);
            if (after >= before || f && splits(x0, z0, x1, z1, y, ids)) continue;
            int score = (after - before) * 10 + cells.size() * 3 + (f ? 0 : 2);
            if (score < best) { best = score; pick = cells; fill = f; }
        }
        if (pick == null) return false;
        Block same = fill ? neighbourBlock(pick, y) : null;
        int height = fill ? seal(pick, y) : 0;
        for (int[] p : pick) {
            if (fill) build(p[0], y, p[1], height, same);
            else for (int k = y; k < h && cls[at(p[0], k, p[1])] >= SOFT; k++) { change(p[0], k, p[1], Blocks.AIR.defaultBlockState()); solid[at(p[0], k, p[1])] = NONE; }
        }
        return true;
    }

    /** 補滿的高度：夾在牆與牆之間的死巷整段封到 3 格高（不然跳上去還是 1 格寬的巷子），其他 1 格。 */
    private int seal(List<int[]> cells, int y) {
        int walls = 0;
        for (int[] p : cells) {
            if (wall(p[0] + 1, y, p[1]) && wall(p[0] - 1, y, p[1]) || wall(p[0], y, p[1] + 1) && wall(p[0], y, p[1] - 1)) walls++;
            for (int k = y; k < y + 3; k++) if (blocked(p[0], k, p[1]) || keep[at(p[0], k, p[1])]) return 1;
        }
        return walls * 2 > cells.size() ? 3 : 1;
    }

    /** 同一件家具（同高度相連、最多 12 格）；有任何一格不能動就整件不動。 */
    private List<int[]> piece(int x, int y, int z) {
        List<int[]> out = new ArrayList<>();
        if (!removable(x, y, z)) return out;
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { x, z });
        seen.add(at(x, y, z));
        while (!q.isEmpty()) {
            int[] p = q.poll();
            out.add(p);
            if (out.size() > 12) return List.of();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
                if (!in(nx, y, nz) || solid[at(nx, y, nz)] != FURNITURE || !seen.add(at(nx, y, nz))) continue;
                if (!removable(nx, y, nz)) return List.of();
                q.add(new int[] { nx, nz });
            }
        }
        return out;
    }

    private void build(int x, int y, int z, int height, Block b) {
        for (int k = y; k < y + height; k++) {
            change(x, k, z, b.defaultBlockState());
            solid[at(x, k, z)] = FURNITURE;
        }
    }

    private Block neighbourBlock(List<int[]> cells, int y) {
        for (int[] p : cells) for (Direction dir : Direction.Plane.HORIZONTAL) {
            int nx = p[0] + dir.getStepX(), nz = p[1] + dir.getStepZ();
            if (cover(nx, y, nz) && usable(state[at(nx, y, nz)])) return state[at(nx, y, nz)].getBlock();
        }
        return palette(y).get(0);
    }

    private boolean usable(BlockState st) {
        if (st == null) return false;
        Block b = st.getBlock();
        return st.getLightEmission() == 0 && !(b instanceof FallingBlock) && !(b instanceof AbstractGlassBlock) && !(b instanceof EntityBlock) && !(b instanceof StairBlock) && !(b instanceof SlabBlock)
            && !(b instanceof ObserverBlock) && !(b instanceof IceBlock) && !(b instanceof SpreadingSnowyDirtBlock) && b != Blocks.COARSE_DIRT && b != Blocks.MAGMA_BLOCK && b != Blocks.TNT
            && b.defaultBlockState().isCollisionShapeFullBlock(c.level(), c.origin());
    }

    private final Map<Integer, List<Block>> palettes = new HashMap<>();

    /** 這一層掩體常用的建材（最多 3 種）；這層沒有就用整棟的，再沒有就用牆的。 */
    private List<Block> palette(int y) {
        return palettes.computeIfAbsent(y, k -> {
            for (int pass = 0; pass < 3; pass++) {
                Map<Block, Integer> n = new TreeMap<>(Comparator.comparing(b -> BuiltInRegistries.BLOCK.getKey(b).toString()));
                for (int yy = pass == 0 ? y : 1; yy <= (pass == 0 ? y : h - 1); yy++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
                    int i = at(x, yy, z);
                    if (mine[i] && usable(state[i]) && cls[i] == FULL && (pass < 2 ? cover(x, yy, z) && stand(x, yy + 1, z) : solid[i] == WALL)) n.merge(state[i].getBlock(), 1, Integer::sum);
                }
                if (n.values().stream().mapToInt(v -> v).sum() < 3) continue;
                return n.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3).map(Map.Entry::getKey).toList();
            }
            return List.of(Blocks.STONE_BRICKS);
        });
    }

    /** 補的掩體形狀（局部座標偏移）：兩格、三格長、L 形、單格柱。 */
    private static final int[][][] SHAPES = {
        { { 0, 0 }, { 1, 0 } }, { { 0, 0 }, { 0, 1 } }, { { 0, 0 }, { 1, 0 }, { 0, 1 } }, { { 0, 0 }, { 1, 0 }, { 1, 1 } },
        { { 0, 0 }, { 1, 0 }, { 2, 0 } }, { { 0, 0 }, { 0, 1 }, { 0, 2 } }, { { 0, 0 } },
    };

    private static long mix(long a, long b, long s) {
        long v = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ s * 0x165667B19E3779F9L;
        v ^= v >>> 32;
        v *= 0xD6E8FEB86659FD93L;
        return (v ^ v >>> 32) & 0x7FFFFFFF;
    }

    /** 寬敞又沒有掩體的地方，每次挑能照顧最多空處的位置補一組，直到沒有空處或放不下。 */
    private void furnish() {
        boolean[] reach = reach();
        for (int y = 1; y < h - 2; y++) {
            Set<Integer> empty = new LinkedHashSet<>();
            for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) if (reach[at(x, y, z)] && bare(x, y, z)) empty.add(at(x, y, z));
            Set<Long> failed = new HashSet<>();
            while (!empty.isEmpty()) {
                long bestScore = 0;
                int bx = 0, bz = 0, bs = -1;
                for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
                    if (!reach[at(x, y, z)] || !stand(x, y, z)) continue;
                    int cover = 0;
                    for (int dx = -COVER_RANGE; dx <= COVER_RANGE; dx++) for (int dz = -COVER_RANGE; dz <= COVER_RANGE; dz++) if (in(x + dx, y, z + dz) && empty.contains(at(x + dx, y, z + dz))) cover++;
                    if (cover == 0) continue;
                    for (int s = 0; s < SHAPES.length; s++) {
                        if (failed.contains((long) at(x, y, z) * 16 + s)) continue;
                        long score = cover * 1000L - (s == SHAPES.length - 1 ? 3500 : 0) + mix(x * 31L + y, z, s) % 900;
                        if (score > bestScore || bs < 0) { bestScore = score; bx = x; bz = z; bs = s; }
                    }
                }
                if (bs < 0) break;
                failed.add((long) at(bx, y, bz) * 16 + bs);
                List<int[]> cells = new ArrayList<>();
                for (int[] o : SHAPES[bs]) cells.add(new int[] { bx + o[0], bz + o[1] });
                int tall = mix(bx, bz, y + 7) % 100 < 45 && fits(cells, y, true) ? 2 : 1;
                if (!fits(cells, y, tall == 2)) continue;
                List<Block> blocks = palette(y);
                Block b = blocks.get((int) (mix(bx, bz, y) % blocks.size()));
                for (int i = 0; i < cells.size(); i++) build(cells.get(i)[0], y, cells.get(i)[1], i == 0 || cells.size() < 3 ? tall : 1, b);
                empty.removeIf(i -> !bare(i % w + minX, i / (w * d), i / w % d + minZ));
            }
        }
    }

    private boolean fits(List<int[]> cells, int y, boolean tall) {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        Set<Integer> ids = new HashSet<>();
        for (int[] p : cells) {
            if (!in(p[0], y, p[1]) || !stand(p[0], y, p[1]) || !indoor(p[0], y, p[1]) || busy(p[0], y, p[1], false) || loot[at(p[0], y, p[1])] || onFurniture(p[0], y, p[1])) return false;
            if (tall && blocked(p[0], y + 2, p[1])) return false;
            x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]); z0 = Math.min(z0, p[1]); z1 = Math.max(z1, p[1]);
            ids.add(at(p[0], y, p[1]));
        }
        int before = narrowIn(x0, z0, x1, z1, y);
        if (splits(x0, z0, x1, z1, y, ids)) return false;
        List<Edit> old = place(cells, y, tall ? 2 : 1);
        int after = narrowIn(x0, z0, x1, z1, y);
        undo(old);
        return after <= before;
    }

    // ── 物資箱（第 34 批熱點加密） ──────────────────────────────────────────

    /** 物資箱的位置（世界座標已轉成局部座標）；檢查寬度時當成實心方塊。 */
    private final List<int[]> crates = new ArrayList<>();

    /** 登記建築原有的物資點。 */
    void crates(Collection<BlockPos> points) {
        for (BlockPos p : points) crate(c.toLocal(p));
    }

    private void crate(int[] l) {
        if (!in(l[0], l[1], l[2])) return;
        crates.add(l);
        loot[at(l[0], l[1], l[2])] = true; // 之後的箱子不可以把通往這裡的路切斷
    }

    /** 這格能不能再放一個物資箱；可以就登記並回傳 true。 */
    boolean addCrate(BlockPos p) {
        int[] l = c.toLocal(p);
        int x = l[0], y = l[1], z = l[2];
        if (!in(x, y, z) || !in(x, y + 1, z) || !stand(x, y, z) || busy(x, y, z, false) || onFurniture(x, y, z)) return false;
        if (splits(x, z, x, z, y, Set.of(at(x, y, z)))) return false;
        List<int[]> near = new ArrayList<>();
        for (int[] q : crates) if (q[1] == y && Math.abs(q[0] - x) <= 6 && Math.abs(q[2] - z) <= 6 && cls[at(q[0], y, q[2])] < PART) near.add(new int[] { q[0], q[2] });
        List<Edit> others = place(near, y, 1);
        int before = narrowIn(x, z, x, z, y) + narrowIn(x, z, x, z, y + 1); // 箱頂也站得上去，上面那層一起看
        List<Edit> self = place(List.of(new int[] { x, z }), y, 1);
        int after = narrowIn(x, z, x, z, y) + narrowIn(x, z, x, z, y + 1);
        undo(self);
        undo(others);
        if (after > before) return false;
        crate(l);
        return true;
    }

    // ── 檢查（單元測試用） ──────────────────────────────────────────────────

    List<Issue> issues() {
        List<Issue> out = new ArrayList<>();
        boolean[] reach = reach();
        Set<Integer> told = new HashSet<>();
        for (int y = 1; y < h - 1; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            if (!reach[at(x, y, z)]) continue;
            if (narrow(x, y, z)) out.add(new Issue("窄", x, y, z, around(x, y, z)));
            if (bare(x, y, z)) out.add(new Issue("空", x, y, z, ""));
            if (!onFurniture(x, y, z)) for (int[] t : touched(x, y, z)) if (decoration(t[0], t[1], t[2], y) && told.add(at(t[0], t[1], t[2])))
                out.add(new Issue("飾", t[0], t[1], t[2], name(state[at(t[0], t[1], t[2])])));
        }
        for (int i = 0; i < state.length; i++) if (state[i] != null && mine[i] && opensScreen(state[i].getBlock()))
            out.add(new Issue("介面", i % w + minX, i / (w * d), i / w % d + minZ, name(state[i])));
        return out;
    }

    /** 除錯用：每一層有問題的樓層平面圖（往上是建築內部，X＝窄、B＝空、D＝裝飾）。 */
    String plan() {
        Map<Integer, Map<Integer, Character>> marks = new TreeMap<>();
        for (Issue i : issues()) marks.computeIfAbsent(i.y, k -> new HashMap<>()).put(at(i.x, i.y, i.z), i.kind.equals("窄") ? 'X' : i.kind.equals("空") ? 'B' : 'D');
        StringBuilder sb = new StringBuilder();
        marks.forEach((y, m) -> {
            sb.append("y=").append(y).append(" x=").append(minX).append("..").append(maxX).append('\n');
            for (int z = maxZ; z >= minZ; z--) {
                sb.append(String.format("%3d ", z));
                for (int x = minX; x <= maxX; x++) {
                    int i = at(x, y, z);
                    sb.append(m.containsKey(i) ? m.get(i) : tread[i] ? '/' : solid[i] == WALL ? cls[i] == FULL ? '#' : '=' : solid[i] == PILLAR ? 'P' : cls[i] == FULL ? 'o' : cls[i] == PART ? '+'
                        : cls[i] == CLIMB ? 'H' : cls[i] == DOOR ? 'd' : blocked(x, y + 1, z) ? '^' : !stand(x, y, z) ? ' ' : keep[i] ? ',' : loot[i] ? '$' : '.');
                }
                sb.append('\n');
            }
        });
        return sb.toString();
    }

    private String around(int x, int y, int z) {
        StringBuilder sb = new StringBuilder();
        for (int dz = 2; dz >= -2; dz--) {
            for (int dx = -2; dx <= 2; dx++) {
                if (!in(x + dx, y, z + dz)) { sb.append(' '); continue; }
                int i = at(x + dx, y, z + dz);
                sb.append(dx == 0 && dz == 0 ? '@' : tread[i] ? '/' : solid[i] == WALL ? '#' : solid[i] == PILLAR ? 'P' : cls[i] == FULL ? 'o' : cls[i] == PART ? '+'
                    : blocked(x + dx, y + 1, z + dz) ? '^' : keep[i] ? ',' : '.');
            }
            sb.append('|');
        }
        return sb.toString();
    }

    private static int[][] touched(int x, int y, int z) {
        return new int[][] { { x, y, z }, { x, y + 1, z }, { x + 1, y, z }, { x + 1, y + 1, z }, { x - 1, y, z }, { x - 1, y + 1, z },
            { x, y, z + 1 }, { x, y + 1, z + 1 }, { x, y, z - 1 }, { x, y + 1, z - 1 } };
    }

    private static String name(BlockState st) { return BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath(); }

    static boolean opensScreen(Block b) { return replacement(b) != b; }

    /** 會開介面、會掉落或會發聲的方塊換成外觀相近的整格方塊。 */
    static Block replacement(Block b) {
        if (b instanceof AnvilBlock) return Blocks.IRON_BLOCK;
        if (b == Blocks.SMITHING_TABLE) return Blocks.POLISHED_DEEPSLATE;
        if (b == Blocks.BLAST_FURNACE) return Blocks.POLISHED_BASALT;
        if (b == Blocks.FURNACE || b == Blocks.SMOKER) return Blocks.SMOOTH_STONE;
        if (b == Blocks.CRAFTING_TABLE || b == Blocks.CARTOGRAPHY_TABLE || b == Blocks.FLETCHING_TABLE || b == Blocks.LOOM || b instanceof BarrelBlock) return Blocks.STRIPPED_OAK_WOOD;
        return b;
    }

    /** 椅子、半磚、柵欄對應的整格方塊。 */
    static Block fullOf(Block b) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
        String base = id.getPath().replaceAll("_(stairs|slab|fence_gate|fence|wall)$", "");
        for (String tail : new String[] { "", "s", "_planks", "_block" }) {
            Optional<Block> hit = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(id.getNamespace(), base + tail));
            if (hit.isPresent() && hit.get() != b && hit.get() != Blocks.AIR) return hit.get();
        }
        if (b instanceof CampfireBlock) return Blocks.OAK_LOG;
        return b instanceof IronBarsBlock ? Blocks.IRON_BLOCK : Blocks.STONE_BRICKS;
    }
}
