package com.provinggrounds.lift;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: Lift.java（第 28 批）
 * 目的: 一部電梯現在的樣子：相連成一片的底座格、停靠高度、平台表面高度與速度。
 *   伺服器那份還有呼叫排程；客戶端那份由主格（座標最小的底座）的方塊實體封包更新，兩邊各自推進同一條速度曲線。
 */
public final class Lift {

    public enum Status { OK, BLOCKED, BELOW }

    final Level level;
    BlockPos master;
    /** 底座格（同一高度、四向相連）。 */
    List<BlockPos> cells = List.of();
    final Set<Long> columns = new HashSet<>();
    int baseY;
    int[] stops = new int[0];
    double y, prevY, v, goal;
    double maxSpeed = 0.3;
    Status status = Status.OK;
    int[] pending = new int[0];
    int snap;
    boolean removed;
    /** 樓層面板所在的底座格與它靠的那一側。 */
    @Nullable BlockPos panelCell;
    Direction panelSide = Direction.NORTH;

    /** 一道門（同一層、同一面、左右相連）：從走道看最左邊的最下面那格、朝外的方向、寬、高。 */
    public static final class Row {
        public final BlockPos start;
        public final Direction facing;
        public final int width, height;
        /** 客戶端動畫：0＝全關、1＝全開；shutTicks＝全關後過了幾 tick。 */
        float open, prevOpen;
        int shutTicks = 100;
        boolean fresh = true;

        Row(BlockPos start, Direction facing, int width, int height) {
            this.start = start;
            this.facing = facing;
            this.width = width;
            this.height = height;
        }

        /** 從左邊數第 i 格、第 h 層的位置。 */
        public BlockPos cell(int i, int h) { return start.relative(facing.getCounterClockWise(), i).above(h); }
        public float open(float partial) { return prevOpen + (open - prevOpen) * partial; }
        /** 方塊模型沒在畫、要另外畫門板的時候（剛關好多畫幾 tick，等區塊重建）。 */
        public boolean animated() { return open < 1 && (shutTicks < 4 || open > 0 || prevOpen > 0); }

        boolean same(Row o) { return start.equals(o.start) && facing == o.facing && width == o.width && height == o.height; }
    }

    /** 伺服器：一個停靠高度的所有門一起開關。 */
    static final class Gate {
        final int stop;
        final List<BlockPos> cells = new java.util.ArrayList<>();
        final List<Row> rows = new java.util.ArrayList<>();
        LiftDoor door = new LiftDoor();
        long shutAt = Long.MIN_VALUE / 2;
        boolean opened;
        /** 上次寫進世界的門方塊狀態。 */
        LiftDoor.Phase written = LiftDoor.Phase.SHUT;

        Gate(int stop) { this.stop = stop; }
    }

    List<Row> rows = List.of();

    // ── 只有伺服器用 ──
    final java.util.Map<Integer, Gate> gates = new java.util.TreeMap<>();
    final LiftQueue queue = new LiftQueue();
    final Set<Integer> riders = new HashSet<>();
    int dwell, idle, stuck, ready, sinceCheck;
    boolean blocked;
    long epoch;
    double sentGoal = Double.NaN;

    Lift(Level level, BlockPos master) {
        this.level = level;
        this.master = master;
        this.baseY = master.getY();
        this.y = this.prevY = this.goal = restY();
    }

    void setCells(List<BlockPos> list) {
        cells = List.copyOf(list);
        columns.clear();
        for (BlockPos c : cells) columns.add(column(c.getX(), c.getZ()));
        baseY = master.getY();
    }

    static long column(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    /** 平台收在底座裡時的表面高度（與底座方塊頂面齊平）。 */
    public double restY() { return baseY + 1.0; }

    public BlockPos master() { return master; }
    public List<BlockPos> cells() { return cells; }
    public int baseY() { return baseY; }
    public int[] stops() { return stops; }
    public double surface() { return y; }
    public double surface(float partial) { return prevY + (y - prevY) * partial; }
    public double speed() { return v; }
    public boolean moving() { return v != 0 || y != prevY; }
    public Status status() { return status; }
    @Nullable public BlockPos panelCell() { return panelCell; }
    public Direction panelSide() { return panelSide; }
    public boolean removed() { return removed; }
    /** 每一層的門（客戶端與伺服器都有）。 */
    public List<Row> rows() { return rows; }
    public boolean hasDoor(int stop) {
        for (Row r : rows) if (r.start.getY() == stop) return true;
        return false;
    }
    public int heading() { return goal > y + 1.0e-6 ? 1 : goal < y - 1.0e-6 ? -1 : 0; }

    public boolean lit(int stop) {
        for (int p : pending) if (p == stop) return true;
        return false;
    }

    boolean atStop() {
        if (stops.length == 0) return y == restY();
        for (int s : stops) if (s == y) return true;
        return false;
    }

    boolean hasStop(int stop) {
        for (int s : stops) if (s == stop) return true;
        return false;
    }

    public int topStop() { return stops.length == 0 ? baseY + 1 : stops[stops.length - 1]; }

    public boolean overColumn(int x, int z) { return columns.contains(column(x, z)); }

    /** 這個範圍的水平投影有沒有壓到平台。 */
    public boolean overlaps(AABB box) {
        for (BlockPos c : cells) {
            if (box.maxX > c.getX() + 1.0e-4 && box.minX < c.getX() + 1 - 1.0e-4
                && box.maxZ > c.getZ() + 1.0e-4 && box.minZ < c.getZ() + 1 - 1.0e-4) return true;
        }
        return false;
    }

    public boolean overlaps(Entity e) { return overlaps(e.getBoundingBox()); }

    /** 平台水平範圍，高度 y0～y1。 */
    public AABB bounds(double y0, double y1) {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (BlockPos c : cells) {
            x0 = Math.min(x0, c.getX());
            x1 = Math.max(x1, c.getX() + 1);
            z0 = Math.min(z0, c.getZ());
            z1 = Math.max(z1, c.getZ() + 1);
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }

    /** 樓層面板的範圍（貼著 panelSide 那一側的內緣，表面上方 0.95～1.45 格）。 */
    @Nullable
    public AABB panelBox(double surface) {
        if (panelCell == null) return null;
        double cx = panelCell.getX() + 0.5 + panelSide.getStepX() * 0.42, cz = panelCell.getZ() + 0.5 + panelSide.getStepZ() * 0.42;
        boolean onX = panelSide.getAxis() == Direction.Axis.X;
        double hx = onX ? 0.06 : 0.22, hz = onX ? 0.22 : 0.06;
        return new AABB(cx - hx, surface + 0.95, cz - hz, cx + hx, surface + 1.45, cz + hz);
    }

    CompoundTag write() {
        CompoundTag t = new CompoundTag();
        t.putLongArray("cells", cells.stream().map(BlockPos::asLong).toList());
        t.putIntArray("stops", stops);
        t.putIntArray("req", queue.pending());
        t.putDouble("y", y);
        t.putDouble("goal", goal);
        t.putDouble("speed", maxSpeed);
        t.putInt("snap", snap);
        t.putByte("status", (byte) status.ordinal());
        if (!rows.isEmpty()) {
            int[] d = new int[rows.size() * 6];
            int i = 0;
            for (Row r : rows) {
                d[i++] = r.start.getX();
                d[i++] = r.start.getY();
                d[i++] = r.start.getZ();
                d[i++] = r.facing.get2DDataValue();
                d[i++] = r.width;
                d[i++] = r.height;
            }
            t.putIntArray("doors", d);
        }
        if (panelCell != null) {
            t.putLong("panel", panelCell.asLong());
            t.putByte("side", (byte) panelSide.get2DDataValue());
        }
        return t;
    }

    /** 客戶端收到更新：只改目標，平台自己走過去；第一次收到、換場或差太遠才直接對齊。 */
    void read(CompoundTag t, boolean fresh) {
        java.util.ArrayList<BlockPos> list = new java.util.ArrayList<>();
        for (long c : t.getLongArray("cells")) list.add(BlockPos.of(c));
        setCells(list);
        stops = t.getIntArray("stops");
        pending = t.getIntArray("req");
        maxSpeed = t.getDouble("speed");
        status = Status.values()[Math.floorMod(t.getByte("status"), Status.values().length)];
        panelCell = t.contains("panel") ? BlockPos.of(t.getLong("panel")) : null;
        panelSide = Direction.from2DDataValue(t.getByte("side"));
        int[] d = t.getIntArray("doors");
        java.util.ArrayList<Row> doors = new java.util.ArrayList<>();
        for (int i = 0; i + 5 < d.length; i += 6) {
            Row r = new Row(new BlockPos(d[i], d[i + 1], d[i + 2]), Direction.from2DDataValue(d[i + 3]), d[i + 4], d[i + 5]);
            for (Row old : rows) if (old.same(r)) { r = old; break; } // 動到一半的門接著動
            doors.add(r);
        }
        rows = List.copyOf(doors);
        goal = t.getDouble("goal");
        double sy = t.getDouble("y");
        int s = t.getInt("snap");
        if (fresh || s != snap || Math.abs(sy - y) > 4) {
            y = prevY = sy;
            v = 0;
        }
        snap = s;
    }
}
