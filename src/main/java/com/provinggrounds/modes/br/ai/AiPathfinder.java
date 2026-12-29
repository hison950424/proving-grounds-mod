package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.data.BlockLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * 檔案: AiPathfinder.java
 * 目的: 自製的 AI 3D 尋路（A* 演算法），照「玩家能做的動作」找路：
 *       走路、斜走、跳上一格、往下跳（關閉摔落傷害時任意高度，否則 3 格內）、翻爬 1.5～3 格高的牆、爬梯子、
 *       從站姿爬進 1～3 格高、上方只剩 1～1.5 格的開口（窗戶、矮洞），再從開口另一側落下、
 *       開木門與柵欄門（正對門框直走）、游泳；
 *       1.5 格高的通道要蹲下、1 格高的通道要趴下；樓梯是 45 度斜坡（腳底高度算在中央、順著樓梯方向走）。
 *       高度差的權重很高，目標在別的樓層時會先找通往那一層的路，不會停在正上方打轉。
 *       避開岩漿、火、仙人掌，落水的路比較貴。到不了目標時回傳「最接近目標」的一段路。
 *       可以打破的玻璃（玩家也打得破的地方）算成「多花一點時間的通道」：比繞路划算才會走那裡。
 */
final class AiPathfinder {

    enum Move { WALK, JUMP, DROP, CLIMB, LADDER }

    /** 通過這一步需要的姿勢。 */
    enum Posture { STAND, CROUCH, PRONE }

    /**
     * 路徑上的一步：pos = 要站到的位置（方塊正中央、腳底高度）。stair = 這一步踩在樓梯斜坡上。
     * precise = 樓梯、半磚上下坡與緊鄰的轉角：必須走到正中心才能換下一步，不能切角。
     */
    record Step(Vec3 pos, Move move, Posture posture, boolean stair, boolean precise) {}

    /** reached = 有走到目標範圍；否則是最接近的一段。enclosed = 能走的地方全部找完了還到不了（被封住）。 */
    record Result(List<Step> steps, boolean reached, boolean enclosed) {}

    /** 能走的格子少於這個數、又到不了目標，才算被封住。 */
    private static final int ENCLOSED_CELLS = 700;

    private record Cell(double floor, Posture posture, boolean stair) {}

    /** 打破一格玻璃的代價（約等於多走幾格）。 */
    private static final double GLASS_COST = 4;
    /** 高度每差 1 格，估計成本等於水平走幾格。 */
    private static final double HEIGHT_WEIGHT = 4.5;
    /** 卡住過的區域的額外代價。 */
    private static final double PENALTY_COST = 8;
    private static final int[][] DIRS = { {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1} };
    private static final Cell NONE = new Cell(Double.NaN, Posture.STAND, false);

    private static final class Node {
        final BlockPos pos;
        final Cell cell;
        Node parent;
        Move move = Move.WALK;
        double cost;
        double score;
        boolean closed;

        Node(BlockPos pos, Cell cell) {
            this.pos = pos;
            this.cell = cell;
        }
    }

    private final ServerLevel level;
    /** 世界關閉摔落傷害時：多高都可以直接跳下去。 */
    private final boolean freeFall;
    private final boolean breakGlass;
    private final boolean canProne;
    private final Map<BlockPos, Long> penalties;
    /** 交戰熱區中心：穿過的節點成本很高。 */
    private List<Vec3> dangers = List.of();
    /** 最高翻得過幾格高的牆（弱級 AI 較低）。 */
    private double maxClimb = 3.0;
    private static final double DANGER_COST = 5;
    /** 暴露代價權重（計畫書 46）：每步暴露度×權重×步長；0＝不啟用。權重＝繞路上限比例。 */
    private double exposure;
    /** 矮入口離地不到這個高度：站在地上直接爬，不用先跳。 */
    static final double JUMP_FREE_LOW = 1.06;
    private final Map<BlockPos, Cell> cells = new HashMap<>();
    private final Map<BlockPos, Node> nodes = new HashMap<>();
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));

    private AiPathfinder(ServerLevel level, boolean breakGlass, boolean canProne, Map<BlockPos, Long> penalties) {
        this.level = level;
        this.freeFall = !level.getGameRules().getBoolean(GameRules.RULE_FALL_DAMAGE);
        this.breakGlass = breakGlass;
        this.canProne = canProne;
        this.penalties = penalties;
    }

    /**
     * 找從 from 走到 goal 附近（水平 near 格內；anyHeight = 高度不限）的路。
     * maxNodes = 最多展開幾個節點（跨樓層時給多一點）。回傳空清單 = 完全走不動。
     */
    static Result find(ServerLevel level, Vec3 from, Vec3 goal, double near, boolean anyHeight, boolean breakGlass,
                       boolean canProne, Map<BlockPos, Long> penalties, int maxNodes, List<Vec3> dangers) {
        return find(level, from, goal, near, anyHeight, breakGlass, canProne, penalties, maxNodes, dangers, 3.0);
    }

    static Result find(ServerLevel level, Vec3 from, Vec3 goal, double near, boolean anyHeight, boolean breakGlass,
                       boolean canProne, Map<BlockPos, Long> penalties, int maxNodes, List<Vec3> dangers, double maxClimb) {
        return find(level, from, goal, near, anyHeight, breakGlass, canProne, penalties, maxNodes, dangers, maxClimb, 0);
    }

    static Result find(ServerLevel level, Vec3 from, Vec3 goal, double near, boolean anyHeight, boolean breakGlass,
                       boolean canProne, Map<BlockPos, Long> penalties, int maxNodes, List<Vec3> dangers, double maxClimb, double exposure) {
        AiPathfinder finder = new AiPathfinder(level, breakGlass, canProne, penalties);
        finder.dangers = dangers;
        finder.maxClimb = maxClimb;
        finder.exposure = exposure;
        return finder.search(from, goal, Math.max(0.8, near), anyHeight, maxNodes);
    }

    /** 出口搜尋結果：路線與中繼點。 */
    record Exit(List<Step> steps, Vec3 pos) {}

    /** 這一格頭上完全沒有遮蓋（玻璃屋頂也算有遮蓋，樹葉不算）。 */
    static boolean openSky(ServerLevel level, BlockPos p) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) <= p.getY() + 1;
    }

    /**
     * 找走出建築的路：從腳下照路程由近到遠展開，第一個走得到的露天位置就是出口；
     * 都沒有就回傳走得到、比自己高至少 2 格的樓梯或門（往上一層走）。只考慮水平 radius 格內、高度 -2～+up、allowed 同意的位置。
     */
    @Nullable
    static Exit findExit(ServerLevel level, Vec3 from, boolean breakGlass, boolean canProne, Map<BlockPos, Long> penalties,
                         int maxNodes, int radius, int up, Predicate<Vec3> allowed, List<Vec3> dangers, double maxClimb) {
        AiPathfinder finder = new AiPathfinder(level, breakGlass, canProne, penalties);
        finder.dangers = dangers;
        finder.maxClimb = maxClimb;
        Node start = finder.startNode(from);
        if (start == null) return null;
        finder.nodes.put(start.pos, start);
        finder.open.add(start);
        Node end = null;
        double upperValue = -Double.MAX_VALUE;
        int expanded = 0;
        while (!finder.open.isEmpty() && expanded < maxNodes) {
            Node n = finder.open.poll();
            if (n.closed) continue;
            n.closed = true;
            expanded++;
            double dx = n.pos.getX() + 0.5 - from.x, dz = n.pos.getZ() + 0.5 - from.z;
            if (dx * dx + dz * dz > (double) radius * radius) continue;
            double rise = n.cell.floor() - start.cell.floor();
            if (n != start && rise >= -2 && rise <= up && allowed.test(new Vec3(n.pos.getX() + 0.5, n.cell.floor(), n.pos.getZ() + 0.5))) {
                if (openSky(level, n.pos)) {
                    end = n;
                    break;
                }
                double value = rise * 10 - n.cost * 0.1;
                if (rise >= 2 && value > upperValue && (n.cell.stair() || openable(level.getBlockState(n.pos)))) {
                    upperValue = value;
                    end = n;
                }
            }
            finder.expand(n, null, true); // 沒有目標點：估計值一律 0
        }
        if (end == null) return null;
        return new Exit(finder.steps(start, end), new Vec3(end.pos.getX() + 0.5, end.cell.floor(), end.pos.getZ() + 0.5));
    }

    /** 這格是不是 AI 打得破的玻璃（玻璃、玻璃片，且這個位置允許破壞）。鐵欄杆一律當作打不破。 */
    static boolean breakable(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return BlockLedger.isMeleeBreakable(s) && s.getDestroySpeed(level, p) >= 0
            && BlockProtection.allowsGlassDamage(level, p);
    }

    /** 正放的樓梯（有斜坡碰撞的那種）。 */
    static boolean isStair(BlockState s) {
        return s.getBlock() instanceof StairBlock && s.getValue(StairBlock.HALF) == Half.BOTTOM;
    }

    private Result search(Vec3 from, Vec3 goal, double near, boolean anyHeight, int maxNodes) {
        Node start = startNode(from);
        if (start == null) return new Result(List.of(), false, false);
        nodes.put(start.pos, start);
        start.score = heuristic(start, goal, anyHeight);
        open.add(start);
        Node best = start;
        double bestH = start.score;
        boolean reached = false;
        int expanded = 0;
        while (!open.isEmpty() && expanded < maxNodes) {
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
            if (dx * dx + dz * dz <= near * near && (anyHeight || Math.abs(n.cell.floor() - goal.y) < 1.6)) {
                best = n;
                reached = true;
                break;
            }
            expand(n, goal, anyHeight);
        }
        boolean enclosed = !reached && open.isEmpty() && expanded < Math.min(maxNodes, ENCLOSED_CELLS);
        return new Result(steps(start, best), reached, enclosed);
    }

    /** 把 start 到 end 的節點鏈整理成路線。 */
    private List<Step> steps(Node start, Node end) {
        List<Node> chain = new ArrayList<>();
        for (Node n = end; n != null && n != start; n = n.parent) chain.add(n);
        Collections.reverse(chain);
        // 樓梯格、半磚類的上下坡
        boolean[] slope = new boolean[chain.size()];
        for (int i = 0; i < chain.size(); i++) {
            Node n = chain.get(i);
            slope[i] = n.cell.stair()
                || (n.move == Move.WALK && Math.abs(n.cell.floor() - n.parent.cell.floor()) >= 0.3);
        }
        List<Step> out = new ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            Node n = chain.get(i);
            boolean precise = slope[i] || (i > 0 && slope[i - 1]) || (i + 1 < slope.length && slope[i + 1])
                || (i == 0 && start.cell.stair());
            Vec3 at = new Vec3(n.pos.getX() + 0.5, n.cell.floor(), n.pos.getZ() + 0.5);
            if (!precise && n.move == Move.WALK && !openable(level.getBlockState(n.pos))) {
                at = at.add(awayFromWall(n.pos, 1, 0), 0, awayFromWall(n.pos, 0, 1)); // 路線稍微離開實心牆
            }
            out.add(new Step(at, n.move, n.cell.posture(), n.cell.stair(), precise));
        }
        return out;
    }

    private static double heuristic(Node n, @Nullable Vec3 goal, boolean anyHeight) {
        if (goal == null) return 0;
        double dx = Math.abs(n.pos.getX() + 0.5 - goal.x), dz = Math.abs(n.pos.getZ() + 0.5 - goal.z);
        double flat = Math.max(dx, dz) + 0.414 * Math.min(dx, dz);
        return (flat + (anyHeight ? 0 : Math.abs(n.cell.floor() - goal.y) * HEIGHT_WEIGHT)) * 1.05;
    }

    private Node startNode(Vec3 from) {
        BlockPos base = BlockPos.containing(from.x, from.y + 0.01, from.z);
        for (int dy : new int[] { 0, -1, 1, -2 }) {
            BlockPos p = base.above(dy);
            Cell c = cell(p);
            if (c != NONE) return new Node(p, c);
        }
        // 站在方塊邊緣時，腳下那格不一定可站：看四周
        for (int[] d : DIRS) {
            BlockPos p = base.offset(d[0], 0, d[1]);
            Cell c = cell(p);
            if (c != NONE) return new Node(p, c);
        }
        return null;
    }

    private void expand(Node n, @Nullable Vec3 goal, boolean anyHeight) {
        boolean fromLow = n.cell.posture() != Posture.STAND;
        for (int[] d : DIRS) {
            boolean diagonal = d[0] != 0 && d[1] != 0;
            if (diagonal && (fromLow || n.cell.stair()
                || !passableColumn(n.pos.getX() + d[0], n.cell.floor(), n.pos.getZ())
                || !passableColumn(n.pos.getX(), n.cell.floor(), n.pos.getZ() + d[1])
                || cutsLedge(n.pos.offset(d[0], 0, 0)) || cutsLedge(n.pos.offset(0, 0, d[1])))) continue; // 不切牆角與懸空轉角、樓梯與矮通道不斜走
            int x = n.pos.getX() + d[0], z = n.pos.getZ() + d[1];
            boolean found = false; // 這個方向有沒有走得到或跳得下去的位置
            for (int dy = 3; dy >= -4; dy--) {
                BlockPos p = new BlockPos(x, n.pos.getY() + dy, z);
                Cell c = cell(p);
                if (c == NONE) continue;
                double diff = c.floor() - n.cell.floor();
                boolean low = fromLow || c.posture() != Posture.STAND;
                boolean stairs = n.cell.stair() || c.stair();
                if (diagonal && (low || c.stair())) continue;
                if (stairs && !diagonal && !stairLink(n.pos, n.cell, p, c, d)) continue; // 樓梯只能從正面入口、上方出口進出
                double cost = diagonal ? 1.414 : 1.0;
                if (isDoorway(n.pos) || isDoorway(p)) {
                    if (diagonal) continue; // 門口只能正著走，避免擦到門框
                    if (!alongDoor(n.pos, d) || !alongDoor(p, d)) cost += 4;
                }
                int glass = glassIn(p);
                if (glass > 0) {
                    if (diagonal || Math.abs(diff) > 0.6) continue; // 只從正面、平地打穿
                    cost += GLASS_COST * glass;
                }
                Move move;
                if (Math.abs(diff) <= (stairs ? 1.1 : 0.6)) {
                    move = Move.WALK;
                } else if (!fromLow && low && !diagonal && !stairs && lowClimb(diff, maxClimb)) {
                    // 頭頂要讓得開：高處的開口要先跳起來抓，一格高的直接爬
                    double head = diff < JUMP_FREE_LOW ? c.floor() + 1.0 : c.floor() + 1.8;
                    if (!clear(n.pos.getX(), n.cell.floor() + 1.8, head, n.pos.getZ())) continue;
                    move = Move.CLIMB;
                    cost += 5;
                } else if (fromLow && !diagonal && !stairs && c.posture() == Posture.STAND && diff < -0.6 && (freeFall || diff >= -3.2)) {
                    if (!clear(x, c.floor() + 1.8, n.cell.floor() + 0.9, z)) continue; // 從窗洞、矮洞邊緣落下
                    move = Move.DROP;
                    cost += dropCost(diff);
                } else if (low) {
                    continue; // 矮通道裡不能跳、不能往上爬
                } else if (diff > 0.6 && diff <= 1.25) {
                    if (!clear(n.pos.getX(), n.cell.floor() + 1.8, c.floor() + 1.8, n.pos.getZ())) continue; // 起跳要有頭頂空間
                    move = Move.JUMP;
                    cost += 0.8;
                } else if (diff < -0.6 && (freeFall || diff >= -3.2)) {
                    if (!clear(x, c.floor() + 1.8, n.cell.floor() + 1.8, z)) continue; // 往下跳的那一柱不能有東西擋
                    move = Move.DROP;
                    cost += dropCost(diff);
                } else if (!diagonal && diff >= 1.5 && diff <= maxClimb) {
                    if (!clear(n.pos.getX(), n.cell.floor() + 1.8, c.floor() + 1.8, n.pos.getZ())) {
                        // 頭上是外凸屋簷：退後一格起跳翻得上去才算
                        if (!clear(n.pos.getX() - d[0], n.cell.floor() + 1.8, c.floor() + 1.8, n.pos.getZ() - d[1])
                            || cell(n.pos.offset(-d[0], 0, -d[1])) == NONE) continue;
                        cost += 3;
                    }
                    move = Move.CLIMB;
                    cost += level.getFluidState(n.pos).is(FluidTags.WATER) ? 40 : 5; // 人在水裡抓不到牆緣，幾乎翻不上去：附近有斜坡或爬梯就走那邊
                } else {
                    continue;
                }
                if (c.posture() == Posture.CROUCH) cost += 1;
                else if (c.posture() == Posture.PRONE) cost += 2.5;
                if (level.getFluidState(p).is(FluidTags.WATER)) cost += com.provinggrounds.modes.br.MapHazards.toxicWaterOn() ? 60 : 2; // 焦土廢城的水有毒：寧可繞遠路（不直接禁止，免得人在水裡時找不到路出來）
                if (com.provinggrounds.modes.br.MapHazards.quicksandOn() && level.getBlockState(p.below()).is(com.provinggrounds.data.BRQuicksand.block())) cost += 5; // 赤砂帝國的流沙會減速，能繞就繞
                relax(n, p, c, move, cost, goal, anyHeight);
                if (move == Move.WALK || move == Move.DROP) { // 同一直行只取最高的可到位置
                    found = true;
                    break;
                }
            }
            if (!found && freeFall && !diagonal && !fromLow) deepDrop(n, x, z, goal, anyHeight);
        }
        // 梯子、藤蔓：原地上下
        for (int dy : new int[] { 1, -1 }) {
            BlockPos p = n.pos.above(dy);
            boolean ladder = level.getBlockState(p).is(BlockTags.CLIMBABLE) || level.getBlockState(n.pos).is(BlockTags.CLIMBABLE);
            if (!ladder || glassIn(p) > 0 || !clear(p.getX(), p.getY() + 0.05, p.getY() + 1.8, p.getZ())) continue;
            Cell c = level.getBlockState(p).is(BlockTags.CLIMBABLE) ? new Cell(p.getY(), Posture.STAND, false) : cell(p);
            if (c != NONE) relax(n, p, c, Move.LADDER, 1.6, goal, anyHeight);
        }
    }

    /** 這個軸向只有一側貼牆時，往另一側偏 0.12 格。 */
    private double awayFromWall(BlockPos p, int dx, int dz) {
        BlockPos plus = p.offset(dx, 1, dz), minus = p.offset(-dx, 1, -dz);
        boolean a = !AiPathfinder.shape(level.getBlockState(plus), level, plus).isEmpty();
        boolean b = !AiPathfinder.shape(level.getBlockState(minus), level, minus).isEmpty();
        return a == b ? 0 : a ? -0.12 : 0.12;
    }

    /** 斜走時旁邊那一格是樓梯、或底下懸空：切過去會滑落。 */
    private boolean cutsLedge(BlockPos side) {
        BlockState here = level.getBlockState(side), under = level.getBlockState(side.below());
        if (isStair(here) || isStair(under)) return true;
        return AiPathfinder.shape(here, level, side).isEmpty() && AiPathfinder.shape(under, level, side.below()).isEmpty();
    }

    /** 從站姿爬得進「上方只剩 1～1.5 格」的開口：至少接近一格高（更矮的用走的），最高同翻牆上限。 */
    static boolean lowClimb(double diff, double maxClimb) { return diff >= 0.9 && diff <= maxClimb; }

    private double dropCost(double diff) {
        return freeFall ? 0.2 + Math.min(1.5, -diff * 0.05) : 0.35 * -diff;
    }

    /** 往前一步是懸空：一路往下找落腳點（屋頂、陽台、懸崖直接跳）。岩漿、虛空不算。 */
    private void deepDrop(Node n, int x, int z, Vec3 goal, boolean anyHeight) {
        // 站在樓梯上不能從側面跳下去
        if (n.cell.stair() && !alongStair(n.pos, new int[] { x - n.pos.getX(), z - n.pos.getZ() })) return;
        double from = n.cell.floor();
        if (!clear(x, from + 0.05, from + 1.8, z)) return; // 走不出去
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int bottom = Math.max(level.getMinBuildHeight(), n.pos.getY() - 160);
        for (int y = n.pos.getY() - 1; y > bottom; y--) {
            p.set(x, y, z);
            Cell c = cell(p.immutable());
            if (c != NONE) {
                if (c.floor() < from - 0.6 && clear(x, c.floor() + 1.8, from + 1.8, z)) {
                    relax(n, p.immutable(), c, Move.DROP, 1 + dropCost(c.floor() - from), goal, anyHeight);
                }
                return;
            }
            BlockState s = level.getBlockState(p);
            if (hazard(s) || !AiPathfinder.shape(s, level, p).isEmpty()) return; // 落點不能站
        }
    }

    private boolean isDoorway(BlockPos p) {
        return openable(level.getBlockState(p));
    }

    /** 是不是正對著門走（門朝向的軸＝穿過的方向）。 */
    private boolean alongDoor(BlockPos p, int[] d) {
        BlockState s = level.getBlockState(p);
        if (!openable(s)) return true;
        Direction.Axis axis = s.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis();
        return axis == Direction.Axis.X ? d[1] == 0 : d[0] == 0;
    }

    /**
     * 樓梯格的連通規則（封死從側面抄捷徑）：
     *   樓梯↔樓梯：順著任一階的方向，或同方向、同高度的並排寬樓梯。
     *   樓梯↔其他：只能順著樓梯方向；正面（低側）從低處進出，背面（高側）從高處進出。
     */
    private boolean stairLink(BlockPos fromPos, Cell from, BlockPos toPos, Cell to, int[] d) {
        if (from.stair() && to.stair()) {
            if (alongStair(fromPos, d) || alongStair(toPos, d)) return true;
            BlockState a = level.getBlockState(fromPos), b = level.getBlockState(toPos);
            return a.getValue(StairBlock.FACING) == b.getValue(StairBlock.FACING) && Math.abs(from.floor() - to.floor()) < 0.1;
        }
        BlockPos stairPos = from.stair() ? fromPos : toPos;
        if (!alongStair(stairPos, d)) return false;
        BlockState s = level.getBlockState(stairPos);
        if (s.getValue(StairBlock.SHAPE) != StairsShape.STRAIGHT) return true;
        Direction facing = s.getValue(StairBlock.FACING);
        boolean ascending = d[0] == facing.getStepX() && d[1] == facing.getStepZ();
        double stairFloor = from.stair() ? from.floor() : to.floor();
        double other = from.stair() ? to.floor() : from.floor();
        // 另一格在低側還是高側：從樓梯往上離開、或往下走進樓梯，都代表另一格在高側
        boolean highSide = from.stair() == ascending;
        return highSide ? other >= stairFloor + 0.3 : other <= stairFloor + 0.1;
    }

    /** 這個方向是不是順著這格樓梯（不是直樓梯的格子一律可以）。 */
    private boolean alongStair(BlockPos p, int[] d) {
        BlockState s = level.getBlockState(p);
        if (!isStair(s) || s.getValue(StairBlock.SHAPE) != StairsShape.STRAIGHT) return true;
        Direction facing = s.getValue(StairBlock.FACING);
        return facing.getAxis() == Direction.Axis.X ? d[1] == 0 : d[0] == 0;
    }

    private void relax(Node from, BlockPos pos, Cell cell, Move move, double stepCost, Vec3 goal, boolean anyHeight) {
        Node n = nodes.get(pos);
        if (n == null) {
            n = new Node(pos, cell);
            n.cost = Double.MAX_VALUE;
            nodes.put(pos, n);
        }
        double cost = from.cost + stepCost + (penalties.containsKey(pos) ? PENALTY_COST : 0);
        for (Vec3 d : dangers) {
            double dx = pos.getX() + 0.5 - d.x, dz = pos.getZ() + 0.5 - d.z;
            if (dx * dx + dz * dz <= TeamDangerZoneMap.RADIUS * TeamDangerZoneMap.RADIUS) {
                cost += DANGER_COST * stepCost;
                break;
            }
        }
        if (exposure > 0 && move == Move.WALK) cost += exposure * stepCost * AiExposure.of(level, pos);
        if (n.closed || cost >= n.cost) return;
        open.remove(n);
        n.cost = cost;
        n.parent = from;
        n.move = move;
        n.score = cost + heuristic(n, goal, anyHeight);
        open.add(n);
    }

    private Cell cell(BlockPos p) {
        Cell cached = cells.get(p);
        if (cached != null) return cached;
        Cell result = computeCell(p);
        cells.put(p.immutable(), result);
        return result;
    }

    /** 站到這格要打破幾塊玻璃（腳與頭的高度）。 */
    private int glassIn(BlockPos p) {
        if (!breakGlass) return 0;
        return (breakable(level, p) ? 1 : 0) + (breakable(level, p.above()) ? 1 : 0);
    }

    /** 這一格能不能站、腳底高度與需要的姿勢；不能站回傳 NONE。 */
    private Cell computeCell(BlockPos p) {
        if (!level.isLoaded(p)) return NONE;
        BlockState here = level.getBlockState(p);
        BlockState under = level.getBlockState(p.below());
        if (hazard(here) || hazard(under)) return NONE;
        if (isStair(here)) { // 樓梯斜坡：中央的腳底高度是半格，頭上空間從樓梯上面那一格算起
            double f = p.getY() + 0.5;
            Posture posture = posture(p, p.getY() + 1.02, f);
            return posture == null ? NONE : new Cell(f, posture, true);
        }
        if (isStair(under)) return NONE; // 樓梯正上方由樓梯那一格代表
        boolean wetLadder = here.is(BlockTags.CLIMBABLE) && here.getFluidState().is(FluidTags.WATER); // 泡在水裡的爬梯只有薄薄一片，游得進去（碼頭邊爬回岸上用）
        VoxelShape shape = wetLadder || openable(here) || (breakGlass && breakable(level, p)) ? null : AiPathfinder.shape(here, level, p);
        double f;
        if (shape != null && !shape.isEmpty()) {
            double top = shape.bounds().maxY;
            if (top > 0.75) return NONE; // 整格方塊：站在上面屬於上一格
            f = p.getY() + top;
        } else if (!openable(under) && !AiPathfinder.shape(under, level, p.below()).isEmpty()) {
            double top = p.getY() - 1 + AiPathfinder.shape(under, level, p.below()).bounds().maxY;
            if (top < p.getY() - 0.01) return NONE; // 半磚類：屬於下一格
            f = top;
        } else if (here.getFluidState().is(FluidTags.WATER) || here.is(BlockTags.CLIMBABLE)) {
            f = p.getY();
        } else {
            return NONE;
        }
        Posture posture = posture(p, f + 0.02, f);
        return posture == null ? NONE : new Cell(f, posture, false);
    }

    /** 依頭頂淨空決定姿勢：2 格高站著走、1.5 格蹲下、1 格趴下；再矮回傳 null。 */
    private Posture posture(BlockPos p, double from, double floor) {
        if (clear(p.getX(), from, floor + 1.8, p.getZ(), breakGlass)) return Posture.STAND;
        if (clear(p.getX(), from, floor + 1.5, p.getZ(), breakGlass)) return Posture.CROUCH;
        // 趴下時身高 0.6：一格高的洞鑽得過去（樓梯上不趴）
        if (canProne && from < floor + 0.5 && clear(p.getX(), from, floor + 0.6, p.getZ(), breakGlass)) return Posture.PRONE;
        return null;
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
            VoxelShape shape = AiPathfinder.shape(s, level, p);
            if (shape.isEmpty()) continue;
            for (AABB part : shape.toAabbs()) {
                if (part.move(p).intersects(box)) return false;
            }
        }
        return true;
    }

    /** 碰撞形狀（AI 規劃用）：原版樹葉對生物沒有碰撞（BlockCollisionMixin），但方塊狀態的預設形狀仍是整格，AI 必須當成空氣，否則身在樹葉裡或旁邊有樹葉時找不到路而卡住。
     *  樹葉不能站（會緩降穿過）也不能當牆攀爬；迷宮樹葉不在樹葉標籤內，維持實心。 */
    static VoxelShape shape(BlockState s, net.minecraft.world.level.BlockGetter level, BlockPos p) {
        if (s.getBlock() instanceof com.provinggrounds.block.ElevatorDoorBlock) return net.minecraft.world.phys.shapes.Shapes.block(); // 電梯門開著也不走進去（AI 不搭電梯）
        return s.is(BlockTags.LEAVES) ? net.minecraft.world.phys.shapes.Shapes.empty() : s.getCollisionShape(level, p);
    }

    static boolean openable(BlockState s) {
        return (s.getBlock() instanceof DoorBlock && DoorBlock.isWoodenDoor(s)) || s.getBlock() instanceof FenceGateBlock;
    }

    private static boolean hazard(BlockState s) {
        return s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.MAGMA_BLOCK)
            || s.is(Blocks.SWEET_BERRY_BUSH);
    }
}
