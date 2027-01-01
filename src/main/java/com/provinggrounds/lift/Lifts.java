package com.provinggrounds.lift;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.ElevatorBlock;
import com.provinggrounds.block.ElevatorBlockEntity;
import com.provinggrounds.block.ElevatorButtonBlockEntity;
import com.provinggrounds.block.ElevatorDoorBlock;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 檔案: Lifts.java（第 28 批）
 * 目的: 電梯總管。
 *   - 底座（ElevatorBlock）與呼叫按鈕（ElevatorButtonBlock）的方塊實體載入時登記到這裡，四向相連的底座組成一部電梯，
 *     水平 2 格內的按鈕各決定一層（停靠高度＝按鈕 y − 1）。
 *   - 平台不是實體也不是方塊：碰撞由 {@link #slab} 提供（BlockCollisionMixin 與 ElevatorBlock 呼叫）。
 *   - 真人的移動由自己的客戶端計算，所以伺服器端的平台對真人沒有碰撞（只有 AI、生物、掉落物有），
 *     真人站在平台上由客戶端的 {@link #carry} 帶著走；伺服器只負責不誤判飛行與摔落。
 *   - 每層的滑門（ElevatorDoorBlock，第 32 批）：平台停在那層才開，開一段時間自動關，關好才會開走；
 *     關門後平台還在這層時再按一次呼叫按鈕（或面板選目前樓層、從井道內側按門）就會再開。沒有門的電梯照舊。
 *   - 井道（底座頂到最高停靠層上方 2 格）有任何障礙物就不運行；下方有人就停在他頭上，不往下壓。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Lifts {

    /** 相連平台的格數上限（超過就不組成電梯）。 */
    private static final int MAX_CELLS = 64;
    /** 下方一直有人，等多久就放棄這次呼叫。 */
    private static final int STUCK_TICKS = 100;
    private static final int IDLE_HOME_TICKS = 40;

    /** 一個世界裡的電梯。columns 整份換新，不在原地改。 */
    static final class World {
        final Set<BlockPos> bases = new LinkedHashSet<>(), buttons = new LinkedHashSet<>();
        final Map<BlockPos, Lift> lifts = new HashMap<>();
        final Map<BlockPos, Lift> byButton = new HashMap<>();
        volatile Map<Long, Lift[]> columns = Map.of();
        boolean dirty, incomplete;

        void index() {
            Map<Long, List<Lift>> m = new HashMap<>();
            for (Lift l : lifts.values()) for (long c : l.columns) m.computeIfAbsent(c, k -> new ArrayList<>()).add(l);
            Map<Long, Lift[]> out = new HashMap<>();
            m.forEach((k, v) -> out.put(k, v.toArray(new Lift[0])));
            columns = out;
        }
    }

    private static final Map<ResourceKey<Level>, World> SERVER = new ConcurrentHashMap<>();
    private static World client = new World();
    @Nullable private static Level clientLevel;

    private Lifts() {}

    @Nullable
    private static World world(Level level) {
        if (level.isClientSide) return level == clientLevel ? client : null;
        return SERVER.get(level.dimension());
    }

    // ── 查詢 ────────────────────────────────────────────────────────────────

    private static final Lift[] NONE = new Lift[0];

    private static Lift[] at(@Nullable BlockGetter g, int x, int z) {
        if (!(g instanceof Level level)) return NONE;
        World w = world(level);
        if (w == null) return NONE;
        Map<Long, Lift[]> m = w.columns;
        if (m.isEmpty()) return NONE;
        Lift[] l = m.get(Lift.column(x, z));
        return l == null ? NONE : l;
    }

    public static Collection<Lift> all(Level level) {
        World w = world(level);
        return w == null ? List.of() : w.lifts.values();
    }

    @Nullable
    public static Lift byMaster(Level level, BlockPos master) {
        World w = world(level);
        return w == null ? null : w.lifts.get(master);
    }

    /** 這一格裡平台板佔的形狀；沒有平台回傳空形狀。 */
    public static VoxelShape slab(@Nullable BlockGetter g, BlockPos pos) {
        for (Lift l : at(g, pos.getX(), pos.getZ())) {
            double lo = Math.max(0, l.y - LiftMath.SLAB - pos.getY()), hi = Math.min(1, l.y - pos.getY());
            if (hi - lo > 1.0e-5) return Shapes.box(0, lo, 0, 1, hi, 1);
        }
        return Shapes.empty();
    }

    /** 平台對這個實體有沒有碰撞：伺服器端的真人沒有（移動由他自己的客戶端算）。 */
    public static boolean solidFor(@Nullable Entity e) {
        return e != null && !(e instanceof ServerPlayer && !(e instanceof AiPlayer));
    }

    /** 給攀爬用：平台表面所在的那一格才算牆緣（跨兩格時下面那格不算）。 */
    public static VoxelShape ledge(Level level, BlockPos pos) {
        Lift l = ledgeLift(level, pos);
        return l == null ? Shapes.empty() : slab(level, pos);
    }

    @Nullable
    public static Lift ledgeLift(Level level, BlockPos pos) {
        for (Lift l : at(level, pos.getX(), pos.getZ())) if (topCell(l) == pos.getY() && topCell(l) > l.baseY) return l;
        return null;
    }

    private static int topCell(Lift l) { return Mth.ceil(l.y - 1.0e-4) - 1; }

    /** 對方看到的平台高度跟這裡差一點（網路延遲）：把牆格換成平台現在所在的那格。 */
    public static BlockPos remapLedge(Level level, BlockPos pos) {
        Lift best = null;
        for (Lift l : at(level, pos.getX(), pos.getZ())) {
            if (Math.abs(topCell(l) - pos.getY()) > 4 || topCell(l) <= l.baseY) continue;
            if (best == null || Math.abs(l.y - pos.getY()) < Math.abs(best.y - pos.getY())) best = l;
        }
        return best == null || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
            ? pos : new BlockPos(pos.getX(), topCell(best), pos.getZ());
    }

    /** 這一格在某部電梯的井道裡（底座上方到最高停靠層上方 2 格）。 */
    public static boolean inShaft(Level level, BlockPos pos) {
        for (Lift l : at(level, pos.getX(), pos.getZ())) if (pos.getY() > l.baseY && pos.getY() <= l.topStop() + 1) return true;
        return false;
    }

    /** 站在（或剛跳離）平台上的電梯；沒有回傳 null。 */
    @Nullable
    public static Lift standingOn(Entity e) {
        BlockPos p = e.blockPosition();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            for (Lift l : at(e.level(), p.getX() + dx, p.getZ() + dz)) {
                double rel = e.getY() - l.y;
                if (rel >= -LiftMath.SLAB && rel <= 1.6 && l.overlaps(e)) return l;
            }
        }
        return null;
    }

    /** 平台正在往下、而且就在這個實體的頭上。 */
    public static boolean descendingOnto(Entity e) {
        BlockPos p = e.blockPosition();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            for (Lift l : at(e.level(), p.getX() + dx, p.getZ() + dz)) {
                if ((l.status == Lift.Status.BELOW || l.heading() < 0) && beneath(l, e)) return true;
            }
        }
        return false;
    }

    /** 井道裡會擋住電梯的方塊：有碰撞，或不能直接被取代（火把、按鈕等）。 */
    public static boolean obstacle(Level level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return !st.isAir() && (!st.canBeReplaced() || !st.getCollisionShape(level, pos).isEmpty());
    }

    /** 整個井道的障礙物（limit 個就停）。 */
    public static List<BlockPos> obstacles(Lift l, int limit) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : l.cells) {
            for (int y = l.baseY + 1; y <= l.topStop() + 1; y++) {
                BlockPos p = new BlockPos(c.getX(), y, c.getZ());
                if (!obstacle(l.level, p)) continue;
                out.add(p);
                if (out.size() >= limit) return out;
            }
        }
        return out;
    }

    /** 這顆按鈕（或打算放按鈕的位置）屬於哪部電梯：水平 1～2 格、不低於底座，最近的優先。 */
    @Nullable
    public static Lift forButton(Level level, BlockPos button) {
        Lift best = null;
        int bestD = Integer.MAX_VALUE;
        int stop = LiftMath.stopOfButton(button.getY());
        for (Lift l : all(level)) {
            int rise = stop - (l.baseY + 1);
            if (rise < 0 || rise > LiftMath.MAX_RISE) continue;
            int near = Integer.MAX_VALUE;
            for (BlockPos c : l.cells) {
                int dx = Math.abs(c.getX() - button.getX()), dz = Math.abs(c.getZ() - button.getZ());
                if (dx == 0 && dz == 0) { near = Integer.MAX_VALUE; break; } // 在井道裡：是障礙物，不是按鈕
                if (Math.max(dx, dz) <= LiftMath.BUTTON_REACH) near = Math.min(near, dx * dx + dz * dz);
            }
            if (near == Integer.MAX_VALUE) continue;
            if (near < bestD || near == bestD && l.baseY > best.baseY) {
                best = l;
                bestD = near;
            }
        }
        return best;
    }

    // ── 登記與組成（伺服器）──────────────────────────────────────────────────

    public static void addBase(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        World w = SERVER.computeIfAbsent(level.dimension(), k -> new World());
        if (w.bases.add(pos.immutable())) w.dirty = true;
    }

    public static void removeBase(Level level, BlockPos pos) {
        World w = world(level);
        if (w == null) return;
        if (level.isClientSide) clientUpdate(level, pos, null);
        else if (w.bases.remove(pos)) w.dirty = true;
    }

    public static void addButton(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        World w = SERVER.computeIfAbsent(level.dimension(), k -> new World());
        if (w.buttons.add(pos.immutable())) w.dirty = true;
    }

    public static void removeButton(Level level, BlockPos pos) {
        World w = level.isClientSide ? null : world(level);
        if (w != null && w.buttons.remove(pos)) w.dirty = true;
    }

    private static void rebuild(ServerLevel level, World w) {
        w.dirty = false;
        w.incomplete = false;
        Map<BlockPos, Lift> oldByCell = new HashMap<>();
        for (Lift l : w.lifts.values()) for (BlockPos c : l.cells) oldByCell.put(c, l);
        Set<Lift> kept = new HashSet<>();
        Map<BlockPos, Lift> next = new HashMap<>();
        Set<BlockPos> seen = new HashSet<>();
        Set<Lift> changed = new HashSet<>();
        for (BlockPos start : w.bases) {
            if (!seen.add(start)) continue;
            List<BlockPos> cells = new ArrayList<>();
            ArrayDeque<BlockPos> q = new ArrayDeque<>();
            q.add(start);
            boolean whole = true;
            while (!q.isEmpty()) {
                BlockPos c = q.poll();
                cells.add(c);
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = c.relative(d);
                    if (!level.hasChunk(n.getX() >> 4, n.getZ() >> 4)) whole = false; // 旁邊的區塊還沒載入：先不組成
                    else if (w.bases.contains(n) && seen.add(n)) q.add(n);
                }
            }
            if (!whole) { w.incomplete = true; continue; }
            if (cells.size() > MAX_CELLS) continue;
            cells.sort(java.util.Comparator.comparingInt((BlockPos c) -> c.getX()).thenComparingInt(c -> c.getZ()));
            BlockPos master = cells.get(0);
            Lift l = oldByCell.get(master);
            if (l == null || kept.contains(l)) {
                l = null;
                for (BlockPos c : cells) {
                    Lift o = oldByCell.get(c);
                    if (o != null && !kept.contains(o)) { l = o; break; }
                }
            }
            if (l == null) {
                l = new Lift(level, master);
                if (level.getBlockEntity(master) instanceof ElevatorBlockEntity be) {
                    if (!Double.isNaN(be.savedY) && be.savedY >= l.restY() && be.savedY <= l.restY() + LiftMath.MAX_RISE) l.y = l.prevY = l.goal = be.savedY;
                    l.epoch = be.savedEpoch;
                }
                changed.add(l);
            }
            kept.add(l);
            if (!l.master.equals(master) || !cells.equals(l.cells)) {
                if (!l.master.equals(master)) resend(level, l.master); // 舊主格不再代表這部電梯
                l.master = master;
                l.setCells(cells);
                changed.add(l);
            }
            next.put(master, l);
        }
        for (Lift l : w.lifts.values()) {
            if (kept.contains(l)) continue;
            l.removed = true;
            for (Lift.Gate g : l.gates.values()) setCells(level, g, LiftDoor.Phase.SHUT); // 沒有電梯了：門留在關著
            resend(level, l.master);
        }
        w.lifts.clear();
        w.lifts.putAll(next);
        w.index();
        // 按鈕 → 樓層
        w.byButton.clear();
        Map<Lift, List<Integer>> stops = new HashMap<>();
        for (BlockPos b : w.buttons) {
            Lift l = forButton(level, b);
            if (level.getBlockEntity(b) instanceof ElevatorButtonBlockEntity be) be.setLift(l == null ? null : l.master);
            if (l == null) continue;
            w.byButton.put(b, l);
            stops.computeIfAbsent(l, k -> new ArrayList<>()).add(LiftMath.stopOfButton(b.getY()));
        }
        for (Lift l : next.values()) {
            int[] s = LiftMath.sorted(stops.getOrDefault(l, List.of()));
            if (stops.getOrDefault(l, List.of()).stream().distinct().count() > s.length) { // 超過 15 層：多的按鈕不算（只留最低的 15 層）
                for (BlockPos b : w.buttons) {
                    if (w.byButton.get(b) != l || java.util.Arrays.binarySearch(s, LiftMath.stopOfButton(b.getY())) >= 0) continue;
                    w.byButton.remove(b);
                    if (level.getBlockEntity(b) instanceof ElevatorButtonBlockEntity be) be.setLift(null);
                }
            }
            if (!java.util.Arrays.equals(s, l.stops)) {
                l.stops = s;
                l.queue.retain(s);
                changed.add(l);
            }
            l.ready = 0;
            l.idle = 0;
        }
        for (Lift l : changed) {
            choosePanel(l);
            sync(l);
        }
    }

    private static void resend(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return;
        BlockState st = level.getBlockState(pos);
        if (st.getBlock() instanceof ElevatorBlock) level.sendBlockUpdated(pos, st, st, 2);
    }

    /** 面板靠在最多樓層有牆的那一側（才不會擋住進出）。 */
    private static void choosePanel(Lift l) {
        int best = -1;
        for (BlockPos c : l.cells) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = c.relative(d);
                if (l.overColumn(n.getX(), n.getZ())) continue;
                int walls = 0;
                for (int s : l.stops) {
                    BlockPos eye = new BlockPos(n.getX(), s + 1, n.getZ());
                    if (l.level.isLoaded(eye) && l.level.getBlockState(eye).isCollisionShapeFullBlock(l.level, eye)) walls++;
                }
                if (walls > best) {
                    best = walls;
                    l.panelCell = c;
                    l.panelSide = d;
                }
            }
        }
    }

    // ── 伺服器推進 ──────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        World w = SERVER.get(level.dimension());
        if (w == null) return;
        if (w.incomplete && level.getGameTime() % 20 == 0) w.dirty = true;
        if (w.dirty) rebuild(level, w);
        for (Lift l : w.lifts.values()) tick(level, l);
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        SERVER.clear();
        area = null;
        matchEpoch = 0;
    }

    private static void tick(ServerLevel level, Lift l) {
        l.prevY = l.y;
        if (l.ready < 5) {
            if (!surroundingsLoaded(level, l)) { l.ready = 0; return; }
            l.ready++;
            if (l.ready < 5) return;
            scanDoors(level, l);
        }
        randomize(l);
        if (l.dwell > 0) l.dwell--;
        if (level.getGameTime() % 10 == 0) keepSteady(level, l);
        boolean held = tickDoors(level, l);
        if (l.v == 0 && l.queue.isEmpty() && l.atStop()) {
            l.riders.clear();
            l.idle = 0;
            l.stuck = 0;
            WallClimb.onLiftMoved(l, level, 0);
            if (l.status != Lift.Status.OK || l.goal != l.y) {
                l.status = Lift.Status.OK;
                l.goal = l.y;
                sync(l);
            }
            return;
        }
        l.maxSpeed = PGConfig.SERVER.elevatorSpeed.get() / 20.0;
        updateRiders(level, l); // 只用來帶著乘客走與防夾，排程不看車上有沒有人
        Lift.Status status = Lift.Status.OK;
        Integer want = (l.dwell > 0 || held) && l.v == 0 ? null : l.queue.next(l.y, l.v);
        double goal = l.y;
        if (want != null) {
            goal = want;
            l.idle = 0;
        } else if (l.queue.isEmpty()) { // 沒人叫，卻停在兩層中間：回最近的樓層
            if (l.v != 0 || l.goal != l.y || ++l.idle > IDLE_HOME_TICKS) goal = home(l);
        }
        // 井道障礙：每 10 tick 全查，另外每 tick 查平台即將碰到的那一格
        if (--l.sinceCheck <= 0 || l.v == 0 && goal != l.y && !l.blocked) {
            l.sinceCheck = 10;
            l.blocked = !obstacles(l, 1).isEmpty();
        }
        boolean hard = false;
        if (l.blocked) {
            status = Lift.Status.BLOCKED;
            goal = l.y + Math.signum(l.v) * Math.max(0, LiftMath.brakeDistance(l.v));
            if (Math.abs(l.v) <= 2 * LiftMath.ACCEL) { goal = l.y; hard = true; }
        }
        // 下方有人：停在他頭上，不往下壓
        double floor = goal < l.y || l.v < 0 ? lowest(level, l) : Double.NEGATIVE_INFINITY;
        boolean waiting = false;
        if (floor > goal) {
            waiting = !l.blocked;
            goal = Math.min(l.y, floor);
            if (waiting) status = Lift.Status.BELOW;
        }
        double old = l.y;
        LiftMath.Motion m = hard ? new LiftMath.Motion(l.y, 0) : LiftMath.step(l.y, l.v, goal, l.maxSpeed);
        double ny = m.y(), nv = m.v();
        if (ny < old && ny < floor) {
            ny = Math.min(old, floor);
            nv = 0;
        }
        if (ny != old && nextCellBlocked(l, old, ny)) {
            ny = old;
            nv = 0;
            goal = old;
            l.blocked = true;
            status = Lift.Status.BLOCKED;
        }
        boolean started = l.v == 0 && nv != 0;
        l.y = ny;
        l.v = nv;
        if (ny != old) moved(level, l, old);
        WallClimb.onLiftMoved(l, level, ny - old);
        if (started) sound(l, SoundEvents.PISTON_EXTEND, 0.6f, 0.8f);
        else if (nv != 0 && level.getGameTime() % 16 == 0) sound(l, SoundEvents.MINECART_RIDING, 0.12f, 0.7f);
        if (waiting && nv == 0) {
            if (level.getGameTime() % CRUSH_INTERVAL == 0) crushHurt(level, l);
            if (++l.stuck > STUCK_TICKS) { // 一直有人不走：放棄這一層，改做下一個
                l.stuck = 0;
                if (want != null) l.queue.served(want);
                l.idle = 0;
            }
        } else if (!waiting) l.stuck = 0;
        if (want != null && l.y == want && l.v == 0) {
            l.queue.served(want);
            l.dwell = (int) Math.round(PGConfig.SERVER.elevatorStopSeconds.get() * 20);
            sound(l, SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 1.3f);
            Lift.Gate g = l.gates.get(want);
            if (g != null) g.door.open(l.dwell);
            save(level, l);
        }
        if (status != Lift.Status.OK && status != l.status) tellRiders(level, l, status);
        boolean dirty = status != l.status || Math.abs(goal - l.sentGoal) > 0.02 || goal == l.y && l.sentGoal != goal
            || !java.util.Arrays.equals(l.pending, l.queue.pending());
        l.status = status;
        l.goal = goal;
        if (dirty) sync(l);
    }

    /** 站在平台上或掛在平台邊的真人：四周可能都是空氣，定期重設防飛行計時（停著的時候也要）。 */
    private static void keepSteady(ServerLevel level, Lift l) {
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, l.bounds(l.y - 3, l.y + 3).inflate(1, 0, 1))) {
            if (p instanceof AiPlayer) continue;
            boolean standing = l.overlaps(p) && Math.abs(p.getY() - l.y) < 1.6 && p.onGround();
            if (standing || WallClimb.onLift(p, l)) steady(p);
        }
    }

    private static boolean surroundingsLoaded(ServerLevel level, Lift l) {
        AABB b = l.bounds(l.baseY, l.baseY + 1).inflate(LiftMath.BUTTON_REACH, 0, LiftMath.BUTTON_REACH);
        for (int cx = Mth.floor(b.minX) >> 4; cx <= Mth.floor(b.maxX) >> 4; cx++)
            for (int cz = Mth.floor(b.minZ) >> 4; cz <= Mth.floor(b.maxZ) >> 4; cz++)
                if (!level.hasChunk(cx, cz)) return false;
        return true;
    }

    private static double home(Lift l) {
        if (l.stops.length == 0) return l.restY();
        double best = Double.NaN;
        for (int s : l.stops) {
            if (l.status == Lift.Status.BELOW && s < l.y) continue; // 下面有人：先往上找
            if (Double.isNaN(best) || Math.abs(s - l.y) < Math.abs(best - l.y)) best = s;
        }
        return Double.isNaN(best) ? l.stops[LiftMath.nearest(l.stops, l.y)] : best;
    }

    private static boolean nextCellBlocked(Lift l, double old, double now) {
        int from = now > old ? Mth.floor(old + 1.8) : Mth.floor(now - LiftMath.SLAB);
        int to = now > old ? Mth.floor(now + 1.8) : Mth.floor(old - LiftMath.SLAB);
        for (int y = Math.max(from, l.baseY + 1); y <= Math.min(to, l.topStop() + 1); y++)
            for (BlockPos c : l.cells) if (obstacle(l.level, new BlockPos(c.getX(), y, c.getZ()))) return true;
        return false;
    }

    /** 下方的人會讓平台最低停在哪個高度。 */
    private static double lowest(ServerLevel level, Lift l) {
        double out = Double.NEGATIVE_INFINITY;
        AABB zone = l.bounds(l.baseY + 0.5, l.y);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, zone)) {
            if (!e.isAlive() || e.isSpectator() || e.noPhysics || l.riders.contains(e.getId()) || WallClimb.onLift(e, l) || !beneath(l, e)) continue;
            out = Math.max(out, e.getBoundingBox().maxY + LiftMath.SLAB + LiftMath.CRUSH_GAP);
        }
        return out;
    }

    /** 平台壓在頭上時的傷害：每 CRUSH_INTERVAL tick 一次，不會一下致死；人要自己從井內開門逃出去。 */
    private static final int CRUSH_INTERVAL = 10;
    private static final float CRUSH_DAMAGE = 1.0f; // 每秒 2 點（1 顆心），約 5 秒後平台放棄該呼叫並升起

    /** 平台停在人頭上、貼著他時，對下方的人造成持續傷害（平台本身不會往下擠，所以不會把人壓進方塊）。 */
    private static void crushHurt(ServerLevel level, Lift l) {
        AABB zone = l.bounds(l.baseY + 0.5, l.y);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, zone)) {
            if (!e.isAlive() || e.isSpectator() || e.noPhysics || l.riders.contains(e.getId()) || WallClimb.onLift(e, l) || !beneath(l, e)) continue;
            if (e.getBoundingBox().maxY + LiftMath.SLAB + LiftMath.CRUSH_GAP < l.y - 0.1) continue; // 還沒碰到
            e.hurt(level.damageSources().generic(), CRUSH_DAMAGE);
        }
    }

    private static boolean beneath(Lift l, Entity e) {
        return e.getY() < l.y - 0.6 && l.overlaps(e);
    }

    /**
     * 更新平台上的乘客。真人的位置是他的客戶端送來的，比伺服器的平台慢一點，速度越快差越多，所以放寬到移動方向的後方。
     */
    private static void updateRiders(ServerLevel level, Lift l) {
        double lag = Math.abs(l.v) * 5;
        double lo = l.y - 0.6 - (l.v > 0 ? lag : 0), hi = l.y + 0.6 + (l.v < 0 ? lag : 0);
        Set<Integer> now = new HashSet<>();
        for (Entity e : level.getEntities((Entity) null, l.bounds(l.y - 3.5, l.y + 3.5), Lifts::carriable)) {
            if (!l.overlaps(e)) continue;
            boolean was = l.riders.contains(e.getId());
            boolean on = e.onGround() && e.getY() >= lo && e.getY() <= hi;
            if (!on && !(was && Math.abs(e.getY() - l.y) <= 3)) continue;
            now.add(e.getId());
        }
        l.riders.clear();
        l.riders.addAll(now);
    }

    /** 會跟著平台走的東西。 */
    public static boolean carriable(Entity e) {
        if (!e.isAlive() || e.isSpectator() || e.noPhysics || e.isPassenger()) return false;
        if (e instanceof net.minecraft.world.entity.Display || e instanceof net.minecraft.world.entity.Marker
            || e instanceof net.minecraft.world.entity.decoration.HangingEntity || e instanceof net.minecraft.world.entity.AreaEffectCloud
            || e instanceof com.provinggrounds.item.SmokeCloudEntity || e instanceof com.provinggrounds.item.FireFieldEntity) return false;
        if (e instanceof LivingEntity le && le.isFallFlying()) return false;
        if (e instanceof Player p && p.getAbilities().flying) return false;
        return !com.provinggrounds.core.Zipline.isRiding(e);
    }

    private static void moved(ServerLevel level, Lift l, double old) {
        double lo = Math.min(old, l.y) - LiftMath.SLAB - 0.05, hi = Math.max(old, l.y) + 3;
        for (Entity e : level.getEntities((Entity) null, l.bounds(lo, hi), Lifts::carriable)) {
            if (!l.overlaps(e)) continue;
            if (e instanceof ServerPlayer p && !(p instanceof AiPlayer)) {
                if (l.riders.contains(p.getId())) steady(p);
                continue;
            }
            if (e instanceof ServerPlayer p && WallClimb.isClimbing(p)) {
                if (!pushedOff(l, p, old)) continue;
                WallClimb.cancelServer(p);
            }
            carry(l, e, old, l.riders.contains(e.getId()));
        }
        for (int id : l.riders) if (level.getEntity(id) instanceof ServerPlayer p && !(p instanceof AiPlayer)) steady(p);
    }

    /** 掛在別的牆上的人，被從下面升上來的平台頂到腳。 */
    public static boolean pushedOff(Lift l, Entity e, double old) {
        return l.y > old && !WallClimb.onLift(e, l) && e.getY() >= old - LiftMath.SLAB && e.getY() < l.y && l.overlaps(e);
    }

    @Nullable private static Field floatTicks;
    private static boolean floatLooked;

    /** 真人站在平台上：伺服器看他腳下是空氣，不可當成飛行踢出，也不累積摔落。 */
    public static void steady(ServerPlayer p) {
        p.fallDistance = 0;
        if (!floatLooked) {
            floatLooked = true;
            try {
                floatTicks = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(net.minecraft.server.network.ServerGamePacketListenerImpl.class, "f_9737_");
            } catch (RuntimeException e) {
                ProvingGroundsMod.LOGGER.error("找不到防飛行計時欄位，電梯乘客可能被誤判飛行", e);
            }
        }
        if (floatTicks == null || p.connection == null) return;
        try {
            floatTicks.setInt(p.connection, 0);
        } catch (IllegalAccessException e) {
            floatTicks = null;
        }
    }

    /**
     * 平台從 old 移到 l.y 之後，把一個實體帶過去（客戶端的自己、掉落物；伺服器端的 AI、生物、掉落物）。
     * @param riding 之前就在平台上（跳起來的人也跟著平台動）
     * @return 有沒有帶著走
     */
    public static boolean carry(Lift l, Entity e, double old, boolean riding) {
        double dy = l.y - old, rel = e.getY() - old;
        boolean contact = rel >= -LiftMath.SLAB - 0.02 && (rel <= 0.06 && (e.onGround() || e.getDeltaMovement().y <= 0.05) || dy > 0 && e.getY() < l.y);
        double to;
        if (contact) to = l.y;
        else if (riding && rel > 0 && rel <= 3) to = e.getY() + dy;
        else return false;
        double x = e.getX(), z = e.getZ();
        AABB box = e.getBoundingBox().move(0, to - e.getY(), 0).deflate(1.0E-4);
        if (!blocksFree(e, box)) {
            if (dy < 0) return false; // 腳下還有別的地板撐著：留在原地
            Vec3 in = inside(l, e);   // 站在邊緣、上面是樓板：往平台裡挪一點
            AABB moved = box.move(in.x - x, 0, in.z - z);
            if (!blocksFree(e, moved)) return false; // 還是放不下：讓他掉下去
            x = in.x;
            z = in.z;
        }
        e.setPos(x, to, z);
        if (contact) {
            Vec3 m = e.getDeltaMovement();
            if (m.y < 0) e.setDeltaMovement(m.x, 0, m.z);
            e.setOnGround(true);
        }
        e.fallDistance = 0;
        if (e instanceof Player p) WallClimb.shiftHeights(p, dy);
        return true;
    }

    private static Vec3 inside(Lift l, Entity e) {
        double half = Math.min(0.5, e.getBbWidth() / 2 + 0.001);
        Vec3 best = e.position();
        double bestD = Double.MAX_VALUE;
        for (BlockPos c : l.cells) {
            double x = Mth.clamp(e.getX(), c.getX() + half, c.getX() + 1 - half), z = Mth.clamp(e.getZ(), c.getZ() + half, c.getZ() + 1 - half);
            double d = (x - e.getX()) * (x - e.getX()) + (z - e.getZ()) * (z - e.getZ());
            if (d < bestD) {
                bestD = d;
                best = new Vec3(x, e.getY(), z);
            }
        }
        return best;
    }

    /** 只看真正的方塊（不算電梯平台）有沒有撞到。 */
    public static boolean blocksFree(Entity e, AABB box) {
        Level level = e.level();
        CollisionContext ctx = CollisionContext.of(e);
        VoxelShape body = Shapes.create(box);
        for (BlockPos p : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY) - 1, Mth.floor(box.minZ),
            Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
            BlockState st = level.getBlockState(p);
            if (st.isAir() || st.canBeReplaced()) continue;
            VoxelShape sh = st.getCollisionShape(level, p, ctx);
            if (sh.isEmpty()) continue;
            if (Shapes.joinIsNotEmpty(sh.move(p.getX(), p.getY(), p.getZ()), body, net.minecraft.world.phys.shapes.BooleanOp.AND)) return false;
        }
        return true;
    }

    private static void sound(Lift l, SoundEvent s, float volume, float pitch) {
        Vec3 c = l.bounds(l.y, l.y).getCenter();
        l.level.playSound(null, c.x, l.y + 0.5, c.z, s, SoundSource.BLOCKS, volume, pitch);
    }

    private static void tellRiders(ServerLevel level, Lift l, Lift.Status status) {
        for (int id : l.riders) if (level.getEntity(id) instanceof ServerPlayer p)
            p.displayClientMessage(Component.literal(status == Lift.Status.BLOCKED ? "電梯井裡有東西擋住，電梯停止運行" : "電梯下方有人，暫停下降").withStyle(ChatFormatting.YELLOW), true);
    }

    /** 主格同步給客戶端的內容。 */
    public static CompoundTag write(Lift l) { return l.write(); }

    static void sync(Lift l) {
        l.pending = l.queue.pending();
        l.sentGoal = l.goal;
        if (l.level instanceof ServerLevel sl) {
            save(sl, l);
            resend(sl, l.master);
        }
    }

    private static void save(ServerLevel level, Lift l) {
        for (BlockPos c : l.cells) {
            if (!level.isLoaded(c) || !(level.getBlockEntity(c) instanceof ElevatorBlockEntity be)) continue;
            be.savedY = l.y;
            be.savedEpoch = l.epoch;
            be.setChanged();
        }
    }

    // ── 樓層的門（第 32 批）──────────────────────────────────────────────────

    /** 從井道內側把門打開後開多久。 */
    private static final int INSIDE_TICKS = 60;
    private static final int MAX_DOOR_HEIGHT = 4;

    /** 有門放下或拆掉：重新組成。 */
    public static void doorsChanged(Level level) {
        World w = level.isClientSide ? null : world(level);
        if (w != null) w.dirty = true;
    }

    /** 找出每一層貼著井道、朝外的門；已經在動的門接著動。 */
    private static void scanDoors(ServerLevel level, Lift l) {
        Map<Integer, Lift.Gate> old = new HashMap<>(l.gates);
        l.gates.clear();
        List<Lift.Row> rows = new ArrayList<>();
        for (int stop : l.stops) {
            Lift.Gate g = new Lift.Gate(stop);
            for (BlockPos c : l.cells) for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = new BlockPos(c.getX() + d.getStepX(), stop, c.getZ() + d.getStepZ());
                if (l.overColumn(p.getX(), p.getZ()) || !door(level, p, d)) continue;
                BlockPos left = p.relative(d.getClockWise());
                if (door(level, left, d) && l.overColumn(left.getX() - d.getStepX(), left.getZ() - d.getStepZ())) continue; // 從最左邊那格開始算
                int width = 1, height = 1;
                for (BlockPos n = p.relative(d.getCounterClockWise()); door(level, n, d) && l.overColumn(n.getX() - d.getStepX(), n.getZ() - d.getStepZ()); n = n.relative(d.getCounterClockWise())) width++;
                while (height < MAX_DOOR_HEIGHT && door(level, p.above(height), d)) height++;
                Lift.Row r = new Lift.Row(p, d, width, height);
                g.rows.add(r);
                for (int i = 0; i < width; i++) for (int h = 0; h < height; h++) if (door(level, r.cell(i, h), d)) g.cells.add(r.cell(i, h));
            }
            if (g.rows.isEmpty()) continue;
            Lift.Gate before = old.remove(stop);
            if (before != null) {
                g.door = before.door;
                g.shutAt = before.shutAt;
            } else g.door.resume(level.getBlockState(g.cells.get(0)).getValue(ElevatorDoorBlock.PHASE));
            setCells(level, g, g.door.cells());
            l.gates.put(stop, g);
            rows.addAll(g.rows);
        }
        for (Lift.Gate g : old.values()) setCells(level, g, LiftDoor.Phase.SHUT); // 這一層的按鈕拆掉了
        boolean same = rows.size() == l.rows.size();
        for (int i = 0; same && i < rows.size(); i++) same = rows.get(i).same(l.rows.get(i));
        l.rows = List.copyOf(rows);
        if (!same) {
            choosePanel(l);
            sync(l);
        }
    }

    private static boolean door(Level level, BlockPos p, Direction facing) {
        BlockState st = level.getBlockState(p);
        return st.getBlock() instanceof ElevatorDoorBlock && st.getValue(ElevatorDoorBlock.FACING) == facing;
    }

    private static void setCells(ServerLevel level, Lift.Gate g, LiftDoor.Phase phase) {
        g.written = phase;
        for (BlockPos p : g.cells) {
            if (!level.hasChunk(p.getX() >> 4, p.getZ() >> 4)) continue;
            BlockState st = level.getBlockState(p);
            if (st.getBlock() instanceof ElevatorDoorBlock && st.getValue(ElevatorDoorBlock.PHASE) != phase)
                level.setBlock(p, st.setValue(ElevatorDoorBlock.PHASE, phase), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** 推進每一層的門。回傳 true＝平台所在這層的門還沒關好，不能開走。 */
    private static boolean tickDoors(ServerLevel level, Lift l) {
        if (l.gates.isEmpty()) return false;
        boolean recheck = level.getGameTime() % 20 == 0; // 賽後復原等外力改過門的狀態：改回來
        for (Lift.Gate g : l.gates.values()) {
            if (g.door.shut()) {
                if (recheck) setCells(level, g, LiftDoor.Phase.SHUT);
                continue;
            }
            LiftDoor.Phase phase = g.door.phase();
            boolean again = g.door.tick((phase == LiftDoor.Phase.OPEN || phase == LiftDoor.Phase.CLOSING) && doorwayBusy(level, g));
            if (g.door.cells() != g.written || recheck) setCells(level, g, g.door.cells());
            if (g.door.shut()) g.shutAt = level.getGameTime();
            if (g.door.phase() == LiftDoor.Phase.CLOSING && phase != LiftDoor.Phase.CLOSING) doorSound(level, g, SoundEvents.IRON_DOOR_CLOSE);
            else if (again) doorSound(level, g, SoundEvents.IRON_DOOR_OPEN);
        }
        Lift.Gate here = l.v == 0 && l.atStop() ? l.gates.get((int) l.y) : null;
        if (here != null && here.door.phase() == LiftDoor.Phase.OPENING && !here.opened) doorSound(level, here, SoundEvents.IRON_DOOR_OPEN);
        for (Lift.Gate g : l.gates.values()) g.opened = !g.door.shut();
        return here != null && !here.door.shut();
    }

    private static void doorSound(ServerLevel level, Lift.Gate g, SoundEvent s) {
        Vec3 c = Vec3.atCenterOf(g.cells.get(0));
        level.playSound(null, c.x, c.y, c.z, s, SoundSource.BLOCKS, 0.35f, 0.7f);
    }

    /** 有活人（含倒地、AI、生物）壓在門板會關上的位置。 */
    private static boolean doorwayBusy(ServerLevel level, Lift.Gate g) {
        for (Lift.Row r : g.rows) {
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, doorway(r))) if (e.isAlive() && !e.isSpectator() && !e.noPhysics) return true;
        }
        return false;
    }

    /** 門板全關時佔的範圍（走道側多留一點）。 */
    static AABB doorway(Lift.Row r) {
        AABB all = new AABB(r.cell(0, 0)).minmax(new AABB(r.cell(r.width - 1, r.height - 1)));
        double in = 1e-4, deep = 0.4; // 從井道那一面往走道算
        return switch (r.facing) {
            case NORTH -> new AABB(all.minX, all.minY, all.maxZ - deep, all.maxX, all.maxY, all.maxZ - in);
            case SOUTH -> new AABB(all.minX, all.minY, all.minZ + in, all.maxX, all.maxY, all.minZ + deep);
            case WEST -> new AABB(all.maxX - deep, all.minY, all.minZ, all.maxX - in, all.maxY, all.maxZ);
            default -> new AABB(all.minX + in, all.minY, all.minZ, all.minX + deep, all.maxY, all.maxZ);
        };
    }

    /** 這格門剛關上不到 1 秒。 */
    public static boolean justShut(BlockGetter getter, BlockPos pos) {
        if (!(getter instanceof ServerLevel level)) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) for (Lift l : at(level, pos.getX() + d.getStepX(), pos.getZ() + d.getStepZ())) {
            for (Lift.Gate g : l.gates.values()) if (level.getGameTime() - g.shutAt < 20 && g.cells.contains(pos)) return true;
        }
        return false;
    }

    /** 這格門屬於哪部電梯（門背後那格就是井道）；沒有回傳 null。 */
    @Nullable
    private static Lift doorLift(Level level, BlockPos pos, BlockState door) {
        BlockPos in = pos.relative(door.getValue(ElevatorDoorBlock.FACING).getOpposite());
        for (Lift l : at(level, in.getX(), in.getZ())) if (pos.getY() > l.baseY && pos.getY() <= l.topStop() + MAX_DOOR_HEIGHT) return l;
        return null;
    }

    /** 人在井道裡、電梯沒在動：可以直接從內側把門打開（不會被關在井裡）。 */
    public static boolean canOpenFromInside(Player p, BlockPos pos, BlockState door) {
        Lift l = doorLift(p.level(), pos, door);
        return l != null && !l.moving() && l.overColumn(p.getBlockX(), p.getBlockZ()) && p.isAlive() && !p.isSpectator() && !p.hasEffect(SpecialRegistry.DOWNED_MARK.get());
    }

    public static void openFromInside(ServerPlayer p, BlockPos pos, BlockState door) {
        Lift l = doorLift(p.level(), pos, door);
        if (l == null) return;
        for (Lift.Gate g : l.gates.values()) {
            if (!g.cells.contains(pos)) continue;
            if (!g.door.phase().wide()) {
                click(p);
                if (l.y != g.stop) doorSound(p.serverLevel(), g, SoundEvents.IRON_DOOR_OPEN);
            }
            g.door.open(INSIDE_TICKS);
        }
    }

    /** 人在有門的井道裡（平台上、井底，或還站在門框裡沒走出去）：回傳那部電梯，否則 null。給 AI 用。 */
    @Nullable
    public static Lift enclosing(Entity e) {
        for (Lift l : at(e.level(), e.getBlockX(), e.getBlockZ()))
            if (!l.gates.isEmpty() && e.getY() > l.baseY + 0.5 && e.getY() < l.topStop() + 2) return l;
        // 門框那一格：停在這裡會擋著門關不上，要一路走到門外
        for (Direction d : Direction.Plane.HORIZONTAL) for (Lift l : at(e.level(), e.getBlockX() + d.getStepX(), e.getBlockZ() + d.getStepZ()))
            for (Lift.Gate g : l.gates.values()) if (g.cells.contains(e.blockPosition())) return l;
        return null;
    }

    /** AI 在井道裡：把同高度的門打開，門可以通過後回傳門外的位置；還不能走回傳 null。 */
    @Nullable
    public static Vec3 letOut(Lift l, Entity e) {
        if (l.moving()) return null;
        for (Lift.Gate g : l.gates.values()) {
            if (Math.abs(g.stop - e.getY()) > 1.2) continue;
            g.door.open(20);
            if (g.door.cells().solid()) return null;
            Lift.Row r = g.rows.get(0);
            return Vec3.atBottomCenterOf(r.cell(0, 0)).add(Vec3.atBottomCenterOf(r.cell(r.width - 1, 0))).scale(0.5)
                .add(r.facing.getStepX() * 1.3, 0, r.facing.getStepZ() * 1.3);
        }
        return null;
    }

    // ── AI 搭乘（AiLift 用，不送訊息、不需要真人封包）────────────────────────

    /** 一道門外側的資料：mid＝門板正中間的地面，facing＝朝走道的方向。 */
    public record AiDoor(Vec3 mid, Direction facing) {}

    public enum AiCall { OK, HERE, BLOCKED, FAILED }

    /** 這部電梯載入完成、沒被擋住、兩層都有滑門：AI 才會考慮搭（沒門的舊開放井不搭）。 */
    public static boolean aiUsable(Lift l, int from, int to) {
        return !l.removed && l.ready >= 5 && l.status != Lift.Status.BLOCKED && from != to
            && l.hasStop(from) && l.hasStop(to) && l.gates.containsKey(from) && l.gates.containsKey(to);
    }

    /** 這層的門（每道一筆）。 */
    public static List<AiDoor> aiDoors(Lift l, int stop) {
        Lift.Gate g = l.gates.get(stop);
        if (g == null) return List.of();
        List<AiDoor> out = new ArrayList<>();
        for (Lift.Row r : g.rows) {
            Vec3 mid = Vec3.atBottomCenterOf(r.cell(0, 0)).add(Vec3.atBottomCenterOf(r.cell(r.width - 1, 0))).scale(0.5);
            out.add(new AiDoor(mid, r.facing));
        }
        return out;
    }

    /** 平台停在這一層（靜止）。 */
    public static boolean aiParked(Lift l, int stop) {
        return l.v == 0 && l.y == stop;
    }

    /** 這層的門正開著（或開到可通過）；關門途中不算，免得人走到一半被關。 */
    public static boolean aiDoorOpen(Lift l, int stop) {
        Lift.Gate g = l.gates.get(stop);
        return g != null && g.door.phase().wide() && !g.door.cells().solid();
    }

    /** 這個實體站在平台上（身體中心在井道範圍內、腳在平台高度附近）。 */
    public static boolean aiAboard(Lift l, Entity e) {
        return l.overColumn(Mth.floor(e.getX()), Mth.floor(e.getZ())) && Math.abs(e.getY() - l.y) <= 1.5;
    }

    /** 平台正中心（水平）。 */
    public static Vec3 aiCenter(Lift l) {
        return l.bounds(l.y, l.y).getCenter();
    }

    /** 這層已經有人按過（排在排程裡）。 */
    public static boolean aiQueued(Lift l, int stop) {
        return l.queue.has(stop);
    }

    /**
     * 叫電梯到某層（car＝在車內選樓層）。平台正好停在那層就把門打開並多等一下；否則排進排程。
     * 井道裡有障礙物回 BLOCKED，不存在或沒這一層回 FAILED。
     */
    public static AiCall aiCall(Lift l, int stop, boolean car) {
        if (l.removed || !l.hasStop(stop)) return AiCall.FAILED;
        if (l.v == 0 && l.y == stop) {
            l.dwell = Math.max(l.dwell, (int) Math.round(PGConfig.SERVER.elevatorStopSeconds.get() * 20));
            Lift.Gate g = l.gates.get(stop);
            if (g != null) g.door.open(l.dwell);
            return AiCall.HERE;
        }
        if (!obstacles(l, 1).isEmpty()) return AiCall.BLOCKED;
        if (l.queue.add(stop, car)) sync(l);
        return AiCall.OK;
    }

    /** 卡在井道裡（平台停在兩層之間）的人：回傳最近一層的門外位置，沒有門回 null。 */
    @Nullable
    public static Vec3 aiRescue(Lift l, Entity e) {
        Lift.Gate best = null;
        for (Lift.Gate g : l.gates.values()) if (best == null || Math.abs(g.stop - e.getY()) < Math.abs(best.stop - e.getY())) best = g;
        if (best == null || best.rows.isEmpty()) return null;
        Lift.Row r = best.rows.get(0);
        return Vec3.atBottomCenterOf(r.cell(0, 0)).add(Vec3.atBottomCenterOf(r.cell(r.width - 1, 0))).scale(0.5)
            .add(r.facing.getStepX() * 1.3, 0, r.facing.getStepZ() * 1.3);
    }

    // ── 呼叫 ────────────────────────────────────────────────────────────────

    /** 按下樓層旁的呼叫按鈕。 */
    public static void call(ServerPlayer p, BlockPos button) {
        World w = SERVER.get(p.level().dimension());
        Lift l = w == null ? null : w.byButton.get(button);
        if (l == null) {
            boolean over = forButton(p.level(), button) != null; // 有電梯，但這顆已超過 15 層上限（只算最低的 15 層）
            tell(p, over ? "這部電梯最多 15 層，這顆按鈕不算" : "這顆按鈕水平 2 格內沒有電梯平台", ChatFormatting.YELLOW);
            return;
        }
        request(p, l, LiftMath.stopOfButton(button.getY()), false);
    }

    /** 在這裡放呼叫按鈕會不會超過一部電梯 15 層的上限（這一層本來就有按鈕不算超過）。 */
    public static boolean atStopLimit(Level level, BlockPos button) {
        Lift l = forButton(level, button);
        return l != null && l.stops.length >= LiftMath.MAX_STOPS && !l.hasStop(LiftMath.stopOfButton(button.getY()));
    }

    /** 在平台的面板上選樓層。 */
    public static void select(ServerPlayer p, BlockPos master, int stop) {
        Lift l = byMaster(p.level(), master);
        boolean doorKey = stop == DOOR_OPEN || stop == DOOR_CLOSE;
        if (l == null || !doorKey && !l.hasStop(stop) || !p.isAlive() || p.isSpectator() || p.hasEffect(SpecialRegistry.DOWNED_MARK.get())
            || com.provinggrounds.special.ActionLock.brainwashed(p) || com.provinggrounds.special.ActionLock.piloting(p)) return;
        if (!l.overlaps(p.getBoundingBox().inflate(0.3, 0, 0.3)) || Math.abs(p.getY() - l.y) > 3) {
            tell(p, "要站在電梯平台上才能選樓層", ChatFormatting.YELLOW);
            return;
        }
        if (doorKey) doorButton(p, l, stop == DOOR_OPEN);
        else request(p, l, stop, true);
    }

    /** 面板封包的 stop 欄位用這兩個值代表「開門」「關門」鈕（封包格式不變）。 */
    public static final int DOOR_OPEN = -1_000_001, DOOR_CLOSE = -1_000_002;

    /** 車內開關門鈕（比照現實）：只在停靠中有效；開門＝重新打開並延長等待，關門＝不等倒數直接關；關門被擋住仍由防夾重新打開。 */
    private static void doorButton(ServerPlayer p, Lift l, boolean open) {
        Lift.Gate g = l.v == 0 && l.atStop() ? l.gates.get((int) l.y) : null;
        if (g == null) {
            if (l.v == 0 && l.atStop()) tell(p, "這一層沒有電梯門", ChatFormatting.GRAY);
            else tell(p, "電梯行進中，無法開關門", ChatFormatting.GRAY);
            return;
        }
        click(p);
        if (open) {
            l.dwell = Math.max(l.dwell, (int) Math.round(PGConfig.SERVER.elevatorStopSeconds.get() * 20));
            g.door.open(l.dwell);
        } else {
            l.dwell = 0;
            g.door.closeNow();
        }
    }

    private static void request(ServerPlayer p, Lift l, int stop, boolean car) {
        if (l.v == 0 && l.y == stop) { // 要在檢查井道之前：井道有東西時裡面的人才出得來
            l.dwell = Math.max(l.dwell, (int) Math.round(PGConfig.SERVER.elevatorStopSeconds.get() * 20)); // 人還在進出，多等一下
            Lift.Gate g = l.gates.get(stop);
            boolean closed = g != null && !g.door.phase().wide();
            if (g != null) g.door.open(l.dwell);
            if (closed) click(p);
            tell(p, closed ? "電梯門打開" : "電梯就在這一層", closed ? ChatFormatting.AQUA : ChatFormatting.GRAY);
            return;
        }
        if (!obstacles(l, 1).isEmpty()) {
            tell(p, "電梯井裡有東西擋住，電梯停止運行", ChatFormatting.RED);
            return;
        }
        int floor = LiftMath.nearest(l.stops, stop);
        if (!l.queue.add(stop, car)) {
            tell(p, "已經按過了，電梯會到 " + LiftMath.label(floor), ChatFormatting.GRAY);
            return;
        }
        click(p);
        tell(p, (car ? "前往 " : "已呼叫電梯到 ") + LiftMath.label(floor), ChatFormatting.AQUA);
        sync(l);
    }

    private static void click(ServerPlayer p) {
        p.level().playSound(null, p.getX(), p.getY() + 1, p.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.5f, 1.2f);
    }

    private static void tell(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    // ── 開局隨機樓層 ────────────────────────────────────────────────────────

    private static long matchEpoch;
    @Nullable private static Predicate<BlockPos> area;
    @Nullable private static ResourceKey<Level> areaLevel;

    /** 對局開始：範圍內每部電梯停到隨機樓層（還沒載入的等載入時套用，同一場結果固定）。 */
    public static void beginMatch(ServerLevel level, Predicate<BlockPos> inArea) {
        matchEpoch = level.getRandom().nextLong() | 1L;
        area = inArea;
        areaLevel = level.dimension();
    }

    /** 對局結束：之後才載入的電梯不再隨機。 */
    public static void endMatch() { area = null; }

    private static void randomize(Lift l) {
        if (area == null || l.epoch == matchEpoch || l.stops.length == 0 || !l.level.dimension().equals(areaLevel) || !area.test(l.master)) return;
        l.epoch = matchEpoch;
        l.y = l.prevY = l.goal = l.stops[LiftMath.randomFloor(matchEpoch, l.master.asLong(), l.stops.length)];
        l.v = 0;
        l.dwell = 0;
        l.queue.clear();
        l.riders.clear();
        l.snap++;
        sync(l);
    }

    // ── 客戶端 ──────────────────────────────────────────────────────────────

    /** 主格的更新封包；tag 為 null 或空＝這個位置已經不是主格。 */
    public static void clientUpdate(Level level, BlockPos master, @Nullable CompoundTag tag) {
        if (level != clientLevel) {
            clientLevel = level;
            client = new World();
        }
        if (tag == null || !tag.contains("cells")) {
            Lift gone = client.lifts.remove(master);
            if (gone == null) return;
            gone.removed = true;
        } else {
            Lift l = client.lifts.get(master);
            boolean fresh = l == null;
            if (fresh) client.lifts.put(master.immutable(), l = new Lift(level, master.immutable()));
            l.read(tag, fresh);
        }
        client.index();
    }

    /** 客戶端每 tick（在玩家移動之後）推進所有平台。step 收到（電梯、移動前高度）。 */
    public static void tickClient(Level level, java.util.function.BiConsumer<Lift, Double> step) {
        if (level != clientLevel) return;
        for (Lift l : client.lifts.values()) {
            double old = l.y;
            l.prevY = old;
            if (l.v != 0 || l.y != l.goal) {
                LiftMath.Motion m = LiftMath.step(l.y, l.v, l.goal, l.maxSpeed);
                l.y = m.y();
                l.v = m.v();
            }
            step.accept(l, old);
            for (Lift.Row r : l.rows) tickRow(level, r);
        }
    }

    private static void tickRow(Level level, Lift.Row r) {
        r.prevOpen = r.open;
        BlockState st = level.getBlockState(r.start);
        if (!(st.getBlock() instanceof ElevatorDoorBlock)) { // 區塊還沒載入
            r.fresh = true;
            return;
        }
        LiftDoor.Phase phase = st.getValue(ElevatorDoorBlock.PHASE);
        if (r.fresh) { // 第一次看到：直接擺到該有的位置，不從頭播
            r.fresh = false;
            r.open = r.prevOpen = phase == LiftDoor.Phase.OPEN || phase == LiftDoor.Phase.CLOSING ? 1 : 0;
        }
        if (phase == LiftDoor.Phase.SHUT) {
            r.open = 0;
            if (r.shutTicks < 100) r.shutTicks++;
            return;
        }
        r.shutTicks = 0;
        r.open = phase.wide() ? Math.min(1, r.open + 1f / LiftDoor.OPEN_TICKS) : Math.max(0, r.open - 1f / LiftDoor.CLOSE_TICKS);
    }

    /** 別人的攀爬同步封包：判斷他是不是掛在（翻上）電梯平台。 */
    @Nullable
    public static Lift clientLedge(Vec3 target, float yaw, boolean peek) {
        if (clientLevel == null || client.lifts.isEmpty()) return null;
        double rad = Math.toRadians(yaw), reach = peek ? 0.6 : 0;
        int x = Mth.floor(target.x - Math.sin(rad) * reach), z = Mth.floor(target.z + Math.cos(rad) * reach);
        double top = peek ? target.y + 1.62 - WallClimb.PEEK_EYE_ABOVE : target.y;
        for (Lift l : at(clientLevel, x, z)) if (Math.abs(l.y - top) < 1.5 && topCell(l) > l.baseY) return l;
        return null;
    }

    public static void clearClient() {
        client = new World();
        clientLevel = null;
    }
}
