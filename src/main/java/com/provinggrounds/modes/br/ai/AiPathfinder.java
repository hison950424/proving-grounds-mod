package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.data.BlockLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 檔案: AiPathfinder.java
 * 目的: 自製的 AI 尋路（A* 演算法），照「玩家能做的動作」找路：
 *       走路、斜走、跳上一格、往下跳（3 格內不摔傷）、翻爬 1.5～3 格高的牆、爬梯子、開木門與柵欄門、游泳；
 *       避開岩漿、火、仙人掌，落水的路比較貴。到不了目標時回傳「最接近目標」的一段路。
 *       可以打破的玻璃（玩家也打得破的地方）算成「多花一點時間的通道」：比繞路划算才會走那裡。
 */
final class AiPathfinder {

    enum Move { WALK, JUMP, DROP, CLIMB, LADDER }

    /** 路徑上的一步：pos = 要站到的位置（腳底中心）。 */
    record Step(Vec3 pos, Move move) {}

    private static final int MAX_NODES = 2000;
    /** 打破一格玻璃的代價（約等於多走幾格）。 */
    private static final double GLASS_COST = 4;
    private static final int[][] DIRS = { {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1} };
    private static final double NONE = Double.NaN;

    private static final class Node {
        final BlockPos pos;
        final double floor;
        Node parent;
        Move move = Move.WALK;
        double cost;
        double score;
        boolean closed;

        Node(BlockPos pos, double floor) {
            this.pos = pos;
            this.floor = floor;
        }
    }

    private final ServerLevel level;
    private final Map<BlockPos, Double> floors = new HashMap<>();
    private final Map<BlockPos, Node> nodes = new HashMap<>();
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));

    private final boolean breakGlass;

    private AiPathfinder(ServerLevel level, boolean breakGlass) {
        this.level = level;
        this.breakGlass = breakGlass;
    }

    /**
     * 找從 from 走到 goal 附近（水平 near 格內；anyHeight = 高度不限）的路。
     * 回傳空清單 = 完全走不動。
     */
    static List<Step> find(ServerLevel level, Vec3 from, Vec3 goal, double near, boolean anyHeight, boolean canClimb, boolean breakGlass) {
        return new AiPathfinder(level, breakGlass).search(from, goal, Math.max(0.8, near), anyHeight, canClimb);
    }

    /** 這格是不是 AI 打得破的玻璃（玻璃、玻璃片，且這個位置允許破壞）。鐵欄杆一律當作打不破。 */
    static boolean breakable(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return BlockLedger.isGlass(s) && !ironBars(s) && s.getDestroySpeed(level, p) >= 0
            && BlockProtection.allowsGlassDamage(level, p);
    }

    /** 鐵欄杆（含其他模組的欄杆）。玻璃片在遊戲裡也是同一種欄杆類別，所以用名稱分辨。 */
    private static boolean ironBars(BlockState s) {
        return s.getBlock() instanceof IronBarsBlock
            && !BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().contains("glass");
    }

    private List<Step> search(Vec3 from, Vec3 goal, double near, boolean anyHeight, boolean canClimb) {
        Node start = startNode(from);
        if (start == null) return List.of();
        nodes.put(start.pos, start);
        start.score = heuristic(start, goal, anyHeight);
        open.add(start);
        Node best = start;
        double bestH = start.score;
        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_NODES) {
            Node n = open.poll();
            if (n.closed) continue;
            n.closed = true;
            expanded++;
            double h = heuristic(n, goal, anyHeight);
            if (h < bestH) {
                bestH = h;
                best = n;
            }
            double dx = n.pos.getX() + 0.5 - goal.x, dz = n.pos.getZ() + 0.5 - goal.z;
            if (dx * dx + dz * dz <= near * near && (anyHeight || Math.abs(n.floor - goal.y) < 1.6)) {
                best = n;
                break;
            }
            expand(n, goal, anyHeight, canClimb);
        }
        List<Step> out = new ArrayList<>();
        for (Node n = best; n != null && n != start; n = n.parent) {
            out.add(new Step(new Vec3(n.pos.getX() + 0.5, n.floor, n.pos.getZ() + 0.5), n.move));
        }
        Collections.reverse(out);
        return out;
    }

    private static double heuristic(Node n, Vec3 goal, boolean anyHeight) {
        double dx = Math.abs(n.pos.getX() + 0.5 - goal.x), dz = Math.abs(n.pos.getZ() + 0.5 - goal.z);
        double flat = Math.max(dx, dz) + 0.414 * Math.min(dx, dz);
        return (flat + (anyHeight ? 0 : Math.abs(n.floor - goal.y) * 1.2)) * 1.15; // 稍微偏向目標，搜得比較快
    }

    private Node startNode(Vec3 from) {
        BlockPos base = BlockPos.containing(from.x, from.y + 0.01, from.z);
        for (int dy : new int[] { 0, 1, -1, -2 }) {
            BlockPos p = base.above(dy);
            double f = floor(p);
            if (!Double.isNaN(f)) return new Node(p, f);
        }
        // 站在方塊邊緣時，腳下那格不一定可站：看四周
        for (int[] d : DIRS) {
            BlockPos p = base.offset(d[0], 0, d[1]);
            double f = floor(p);
            if (!Double.isNaN(f)) return new Node(p, f);
        }
        return null;
    }

    private void expand(Node n, Vec3 goal, boolean anyHeight, boolean canClimb) {
        for (int[] d : DIRS) {
            boolean diagonal = d[0] != 0 && d[1] != 0;
            if (diagonal && (!passableColumn(n.pos.getX() + d[0], n.floor, n.pos.getZ())
                || !passableColumn(n.pos.getX(), n.floor, n.pos.getZ() + d[1]))) continue; // 不切牆角
            int x = n.pos.getX() + d[0], z = n.pos.getZ() + d[1];
            for (int dy = 3; dy >= -4; dy--) {
                BlockPos p = new BlockPos(x, n.pos.getY() + dy, z);
                double f = floor(p);
                if (Double.isNaN(f)) continue;
                double diff = f - n.floor;
                double cost = diagonal ? 1.414 : 1.0;
                int glass = glassIn(p);
                if (glass > 0) {
                    if (diagonal || Math.abs(diff) > 0.6) continue; // 只從正面、平地打穿
                    cost += GLASS_COST * glass;
                }
                Move move;
                if (diff >= -0.6 && diff <= 0.6) {
                    move = Move.WALK;
                } else if (diff > 0.6 && diff <= 1.25) {
                    if (!clear(n.pos.getX(), n.floor + 1.8, f + 1.8, n.pos.getZ())) continue; // 起跳要有頭頂空間
                    boolean stair = level.getBlockState(p.below()).getBlock() instanceof StairBlock;
                    move = stair ? Move.WALK : Move.JUMP;
                    cost += stair ? 0.2 : 0.8;
                } else if (diff < -0.6 && diff >= -3.2) {
                    if (!clear(x, f + 1.8, n.floor + 1.8, z)) continue; // 往下跳的那一柱不能有東西擋
                    move = Move.DROP;
                    cost += 0.35 * -diff;
                } else if (canClimb && !diagonal && diff >= 1.5 && diff <= 3.0) {
                    if (!clear(n.pos.getX(), n.floor + 1.8, f + 1.8, n.pos.getZ())) continue;
                    move = Move.CLIMB;
                    cost += 5;
                } else {
                    continue;
                }
                if (level.getFluidState(p).is(FluidTags.WATER)) cost += 2;
                relax(n, p, f, move, cost, goal, anyHeight);
                if (move == Move.WALK || move == Move.DROP) break; // 同一直行只取最高的可到位置
            }
        }
        // 梯子、藤蔓：原地上下
        for (int dy : new int[] { 1, -1 }) {
            BlockPos p = n.pos.above(dy);
            boolean ladder = level.getBlockState(p).is(BlockTags.CLIMBABLE) || level.getBlockState(n.pos).is(BlockTags.CLIMBABLE);
            if (!ladder || glassIn(p) > 0 || !clear(p.getX(), p.getY() + 0.05, p.getY() + 1.8, p.getZ())) continue;
            double f = level.getBlockState(p).is(BlockTags.CLIMBABLE) ? p.getY() : floor(p);
            if (!Double.isNaN(f)) relax(n, p, f, Move.LADDER, 1.6, goal, anyHeight);
        }
    }

    private void relax(Node from, BlockPos pos, double floor, Move move, double stepCost, Vec3 goal, boolean anyHeight) {
        Node n = nodes.get(pos);
        if (n == null) {
            n = new Node(pos, floor);
            n.cost = Double.MAX_VALUE;
            nodes.put(pos, n);
        }
        double cost = from.cost + stepCost;
        if (n.closed || cost >= n.cost) return;
        n.cost = cost;
        n.parent = from;
        n.move = move;
        n.score = cost + heuristic(n, goal, anyHeight);
        open.remove(n);
        open.add(n);
    }

    /** 這一格能不能站：能的話回傳腳底高度，否則 NaN。 */
    private double floor(BlockPos p) {
        Double cached = floors.get(p);
        if (cached != null) return cached;
        double result = computeFloor(p);
        floors.put(p.immutable(), result);
        return result;
    }

    /** 站到這格要打破幾塊玻璃（腳與頭的高度）。 */
    private int glassIn(BlockPos p) {
        if (!breakGlass) return 0;
        return (breakable(level, p) ? 1 : 0) + (breakable(level, p.above()) ? 1 : 0);
    }

    private double computeFloor(BlockPos p) {
        if (!level.isLoaded(p)) return NONE;
        BlockState here = level.getBlockState(p);
        BlockState under = level.getBlockState(p.below());
        if (hazard(here) || hazard(under)) return NONE;
        VoxelShape shape = openable(here) || (breakGlass && breakable(level, p)) ? null : here.getCollisionShape(level, p);
        double f;
        if (shape != null && !shape.isEmpty()) {
            double top = shape.bounds().maxY;
            if (top > 0.75) return NONE; // 整格方塊：站在上面屬於上一格
            f = p.getY() + top;
        } else if (!openable(under) && !under.getCollisionShape(level, p.below()).isEmpty()) {
            double top = p.getY() - 1 + under.getCollisionShape(level, p.below()).bounds().maxY;
            if (top < p.getY() - 0.01) return NONE; // 半磚類：屬於下一格
            f = top;
        } else if (here.getFluidState().is(FluidTags.WATER) || here.is(BlockTags.CLIMBABLE)) {
            f = p.getY();
        } else {
            return NONE;
        }
        return clear(p.getX(), f + 0.02, f + 1.8, p.getZ(), breakGlass) ? f : NONE;
    }

    private boolean passableColumn(int x, double floor, int z) {
        return clear(x, floor + 0.62, floor + 1.8, z);
    }

    private boolean clear(int x, double y0, double y1, int z) {
        return clear(x, y0, y1, z, false);
    }

    /** (x, z) 這一柱從 y0 到 y1 玩家身體寬度內沒有碰撞方塊（木門、柵欄門當作可通過，走到時會打開）。 */
    private boolean clear(int x, double y0, double y1, int z, boolean throughGlass) {
        AABB box = new AABB(x + 0.2, y0, z + 0.2, x + 0.8, Math.max(y1, y0 + 0.05), z + 0.8);
        // 從下面一格開始檢查：柵欄、牆的碰撞箱會高出自己那一格
        for (int y = (int) Math.floor(y0) - 1; y <= (int) Math.floor(box.maxY); y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir() || openable(s) || (throughGlass && y >= (int) Math.floor(y0) && breakable(level, p))) continue;
            if (hazard(s) && y >= (int) Math.floor(y0)) return false;
            VoxelShape shape = s.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            for (AABB part : shape.toAabbs()) {
                if (part.move(p).intersects(box)) return false;
            }
        }
        return true;
    }

    static boolean openable(BlockState s) {
        return (s.getBlock() instanceof DoorBlock && DoorBlock.isWoodenDoor(s)) || s.getBlock() instanceof FenceGateBlock;
    }

    private static boolean hazard(BlockState s) {
        return s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.MAGMA_BLOCK)
            || s.is(Blocks.SWEET_BERRY_BUSH);
    }
}
