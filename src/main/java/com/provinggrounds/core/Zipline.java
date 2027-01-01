package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.ZiplineAnchorBlockEntity;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ZiplineStatePacket;
import com.provinggrounds.network.ZiplineSyncPacket;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.ServerStoppingEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 檔案: Zipline.java（第 26 批）
 * 目的: 滑索（霓虹深城）的共用規則與伺服器邏輯。
 *   - 滑索＝兩個馬達座方塊（ZiplineAnchorBlock）之間的直線；馬達座載入時登記在這裡（每個 Level 物件各一份，伺服器與客戶端分開）。
 *   - 上索（2027-01-01 改版）：站在固定架（馬達座）正下方按互動鍵（預設 F）。客戶端先用 {@link #boardable} 檢查才送 ZiplineBoardPacket，
 *     伺服器再驗一次；上索從馬達座那一端開始、方向固定往另一端。騎乘中再按一次互動鍵（ZiplineInputPacket 0）就下索，
 *     下索與到站都保留前進方向的衝量（{@link #exitVelocity}）。AI 走原本的 {@link #board}（手搆得到線就上索，地面或空中都行）。
 *   - 騎乘：電動、等速 {@link #SPEED} 格／tick，方向依上索時的視線（看向哪一端就往哪一端，上下都行）；
 *     人掛在線下 {@link #HANG} 格、雙手舉過頭（姿勢同步給所有人），雙手視為空手（DiveLock.locked 為真，所有物品與武器都不能用）；
 *     S 鍵＝反向、跳或蹲＝放手（ZiplineInputPacket）；到端點自動放手。
 *   - 位置由客戶端算（ui/ClientZipline，與伺服器同一條公式），伺服器只做驗證：每 tick 檢查實際位置離應有位置不超過 {@link #DESYNC} 格，
 *     並在騎乘中設 noPhysics、清除墜落距離與飛行踢出計時（否則原版會把人拉回去或判定飛行）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Zipline {

    /** 每 tick 前進的格數（12 格／秒）。 */
    public static final double SPEED = 0.6;
    /** 腳在線下幾格：固定架的馬達座在地板上第 3 格、線中心在 3.5，腳剛好站在地板面上（第 1 格底）。 */
    public static final double HANG = 2.5;
    /** 站立的地板方塊在馬達座下方幾格（馬達座 y − 2 ＝ 腳所在的那一格）。 */
    public static final int STAND_BELOW = 2;
    /** 上索：站在馬達座正下方水平幾格內、腳離站立面的高度誤差。 */
    public static final double BOARD_RADIUS = 2.2, BOARD_Y_BELOW = 0.6, BOARD_Y_ABOVE = 0.9;
    /** 上索：手（腳上 2.2 格）離線的最大距離。 */
    public static final double GRAB = 1.8;
    public static final double HAND = 2.2;
    /** 上索後至少過幾 tick 才能放手／反向（避免同一下按鍵立刻放掉）。 */
    public static final int MIN_RIDE_TICKS = 6;
    /** 放手後幾 tick 內不能再上索。 */
    public static final int REGRAB_COOLDOWN = 12;
    /** 實際位置離應有位置超過這麼遠就當作不同步，放手。 */
    private static final double DESYNC = 12.0;

    private Zipline() {}

    // ── 馬達座登記（每個 Level 物件各一份） ──────────────────────────────

    private static final Map<Level, Set<BlockPos>> ANCHORS = Collections.synchronizedMap(new WeakHashMap<>());

    public static void register(Level level, BlockPos pos) {
        ANCHORS.computeIfAbsent(level, l -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregister(Level level, BlockPos pos) {
        Set<BlockPos> s = ANCHORS.get(level);
        if (s != null) s.remove(pos);
    }

    /** 一條線（a 是座標較小的那端，只由 a 回報，避免兩端各回報一次）。 */
    public record Line(BlockPos a, BlockPos b) {
        public Vec3 pa() { return Vec3.atCenterOf(a); }

        public Vec3 pb() { return Vec3.atCenterOf(b); }

        public double length() { return pa().distanceTo(pb()); }

        /** 離 a 端 t 格處的線上一點。 */
        public Vec3 at(double t) {
            Vec3 d = pb().subtract(pa());
            double len = d.length();
            return len < 1.0e-6 ? pa() : pa().add(d.scale(t / len));
        }

        public Vec3 dir() {
            Vec3 d = pb().subtract(pa());
            return d.lengthSqr() < 1.0e-9 ? Vec3.ZERO : d.normalize();
        }

        public boolean sameAs(Line o) { return a.equals(o.a) && b.equals(o.b); }
    }

    /** 這個 Level 裡中心離 center 不遠、兩端都有效的所有滑索。 */
    public static List<Line> linesNear(Level level, Vec3 center, double range) {
        Set<BlockPos> set = ANCHORS.get(level);
        if (set == null) return List.of();
        List<BlockPos> copy;
        synchronized (set) { copy = new ArrayList<>(set); }
        List<Line> out = new ArrayList<>();
        for (BlockPos pos : copy) {
            if (Vec3.atCenterOf(pos).distanceToSqr(center) > (range + 160.0) * (range + 160.0)) continue;
            Line l = lineOf(level, pos);
            if (l == null || !l.a().equals(pos)) continue; // 只由座標較小的那端回報
            // 離線段夠近才算
            if (distToSegment(center, l.pa(), l.pb()) <= range) out.add(l);
        }
        return out;
    }

    /** 以這個馬達座為起點的線（另一端不存在、沒載入、不是馬達座就是 null；回傳的 a 一定是座標較小的那端）。 */
    @Nullable
    public static Line lineOf(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        if (!(level.getBlockEntity(pos) instanceof ZiplineAnchorBlockEntity be)) return null;
        BlockPos other = be.partner();
        if (other == null || other.equals(pos) || !level.isLoaded(other)) return null;
        if (!level.getBlockState(other).is(PGBlocks.ZIPLINE_ANCHOR.get())) return null;
        return pos.asLong() <= other.asLong() ? new Line(pos, other) : new Line(other, pos);
    }

    static double distToSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double l2 = ab.lengthSqr();
        if (l2 < 1.0e-9) return p.distanceTo(a);
        double t = Math.max(0.0, Math.min(1.0, p.subtract(a).dot(ab) / l2));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    /** 離 a 端幾格（線上最近點）。 */
    static double projection(Vec3 p, Line l) {
        Vec3 ab = l.pb().subtract(l.pa());
        double len = ab.length();
        if (len < 1.0e-6) return 0.0;
        return Math.max(0.0, Math.min(len, p.subtract(l.pa()).dot(ab) / len));
    }

    /** 這個 Level 有沒有任何馬達座（AI 每 tick 先問這個，沒有滑索的地圖不花時間）。 */
    public static boolean any(Level level) {
        Set<BlockPos> s = ANCHORS.get(level);
        return s != null && !s.isEmpty();
    }

    /** 這條線還在（兩端都載入、都是馬達座）。 */
    public static boolean valid(Level level, Line line) {
        Line now = lineOf(level, line.a());
        return now != null && now.sameAs(line);
    }

    /** 玩家手的位置離哪條線最近且夠近（伺服器與客戶端共用）；沒有就 null。 */
    @Nullable
    public static Line grabbable(Level level, Vec3 feet) {
        Vec3 hand = feet.add(0.0, HAND, 0.0);
        Line best = null;
        double bestD = GRAB;
        for (Line l : linesNear(level, hand, GRAB)) {
            double d = distToSegment(hand, l.pa(), l.pb());
            if (d <= bestD) {
                bestD = d;
                best = l;
            }
        }
        return best;
    }

    /** 腳的位置：線上 t 格處往下掛 HANG。 */
    public static Vec3 feetAt(Line l, double t) {
        return l.at(t).subtract(0.0, HANG, 0.0);
    }

    // ── 伺服器：騎乘狀態 ─────────────────────────────────────────────────

    private static final class Ride {
        final Line line;
        final double len;
        double t;
        int dir;
        int age;
        /** 為了不被原版當成飛行踢出，騎乘期間暫時給 mayfly（只改伺服器端，不通知客戶端；結束時還原）。 */
        boolean grantedFly;
        /** AI 沒有客戶端：由伺服器每 tick 推進位置。from＝上索時的位置、land＝到站後站的位置；真人都是 null。 */
        @Nullable Vec3 from, land;

        Ride(Line line, double t, int dir) {
            this.line = line;
            this.len = line.length();
            this.t = t;
            this.dir = dir;
        }
    }

    private static final Map<UUID, Ride> RIDES = new HashMap<>();
    private static final Map<UUID, Integer> COOLDOWN_UNTIL = new HashMap<>();
    private static Set<Integer> lastSynced = Set.of();

    /** 這個人現在是不是掛在滑索上（只在伺服器端問；客戶端問 ClientZipline）。 */
    public static boolean isRiding(@Nullable net.minecraft.world.entity.Entity e) {
        if (e == null) return false;
        if (e.level().isClientSide()) return visualRiding(e);
        return e instanceof ServerPlayer sp && RIDES.containsKey(sp.getUUID());
    }

    /** 客戶端：自己正在騎乘（由 ui/ClientZipline 設定）。 */
    public static volatile boolean clientRiding;

    /** 客戶端：這個人看起來掛在滑索上（自己看本機狀態，別人看伺服器同步的清單）。 */
    public static boolean visualRiding(net.minecraft.world.entity.Entity e) {
        if (e instanceof net.minecraft.world.entity.player.Player p && p.isLocalPlayer() && clientRiding) return true;
        return ZiplineSyncPacket.isRiding(e.getId());
    }

    /** 固定架上可以上索的位置：這條線、從哪一端出發（fromA）。 */
    public record Station(Line line, boolean fromA) {}

    /**
     * 腳的位置在哪個固定架底下（水平 {@link #BOARD_RADIUS} 格內、高度對得上站立面）；沒有就 null。伺服器與客戶端共用。
     * 走到馬達座正下方或旁邊一點都行，不需要精準站位。
     */
    @Nullable
    public static Station boardable(Level level, Vec3 feet) {
        Station best = null;
        double bestD = Double.MAX_VALUE;
        for (Line l : linesNear(level, feet.add(0.0, HAND, 0.0), BOARD_RADIUS + HAND)) {
            for (int side = 0; side < 2; side++) {
                BlockPos anchor = side == 0 ? l.a() : l.b();
                double dy = feet.y - (anchor.getY() - STAND_BELOW);
                if (dy < -BOARD_Y_BELOW || dy > BOARD_Y_ABOVE) continue;
                double d = Math.hypot(feet.x - (anchor.getX() + 0.5), feet.z - (anchor.getZ() + 0.5));
                if (d > BOARD_RADIUS || d >= bestD) continue;
                bestD = d;
                best = new Station(l, side == 0);
            }
        }
        return best;
    }

    /** 客戶端按了互動鍵：站在固定架下就上索（從這一端往另一端）。 */
    public static void tryBoard(ServerPlayer p) {
        if (!canAttach(p, true) || !p.onGround()) return;
        Station st = boardable(p.level(), p.position());
        if (st == null || st.line().length() < 2.0) return;
        p.stopUsingItem();
        attachAt(p, st.line(), st.fromA() ? 0.0 : st.line().length(), st.fromA() ? 1 : -1, null);
    }

    /** AI 上索（條件與真人相同：在空中、手搆得到這條線）；toB＝往 b 端，land＝到站後站的位置。回傳有沒有掛上。 */
    public static boolean board(ServerPlayer p, Line l, boolean toB, Vec3 land) {
        if (!canAttach(p, true) || !valid(p.level(), l) || l.length() < 2.0
            || distToSegment(p.position().add(0.0, HAND, 0.0), l.pa(), l.pb()) > GRAB) return false;
        p.stopUsingItem();
        attach(p, l, toB ? 1 : -1, land);
        return true;
    }

    /** AI 騎乘中的前進方向；沒在騎乘是零向量。 */
    public static Vec3 heading(ServerPlayer p) {
        Ride r = RIDES.get(p.getUUID());
        return r == null ? Vec3.ZERO : r.line.dir().scale(r.dir);
    }

    /** AI：已騎乘的進度（0＝剛上索、1＝到站，以上索那一端為起點）；沒在騎乘回 -1。 */
    public static double aiProgress(ServerPlayer p) {
        Ride r = RIDES.get(p.getUUID());
        if (r == null || r.land == null || r.len < 1.0e-6) return -1.0;
        return r.dir > 0 ? r.t / r.len : 1.0 - r.t / r.len;
    }

    /** AI：腳下 {@link #SAFE_DROP} 格內有實心方塊（放手落下不會摔傷）。 */
    public static boolean aiGroundNear(ServerPlayer p) {
        return p.level().getBlockCollisions(p, p.getBoundingBox().expandTowards(0.0, -SAFE_DROP, 0.0)).iterator().hasNext();
    }

    /** 放手落下的安全高度（不會受摔落傷害的最大落差要 3 格，留一點餘裕）。 */
    public static final double SAFE_DROP = 2.5;

    /** AI：掉頭往回騎，改成回到原本那端（newLand＝那端站的位置）。只有 AI 的騎乘、已過最短騎乘時間才會成功。 */
    public static boolean aiReverse(ServerPlayer p, Vec3 newLand) {
        Ride r = RIDES.get(p.getUUID());
        if (r == null || r.land == null || r.age < MIN_RIDE_TICKS) return false;
        r.dir = -r.dir;
        r.land = newLand;
        return true;
    }

    /** AI：中途放手，只在腳下不高時才成功（高空放手會摔死，不做）。 */
    public static boolean aiDismount(ServerPlayer p) {
        Ride r = RIDES.get(p.getUUID());
        if (r == null || r.land == null || r.age < MIN_RIDE_TICKS || !aiGroundNear(p)) return false;
        end(p, false);
        return true;
    }

    /** 強制放手（AI 在線上被擊倒）。 */
    public static void release(ServerPlayer p) { end(p, false); }

    private static boolean canAttach(ServerPlayer p, boolean allowGround) {
        if (RIDES.containsKey(p.getUUID()) || !p.isAlive() || p.isSpectator() || p.isPassenger() || p.isSleeping()
            || (!allowGround && p.onGround()) || p.isInWater() || p.onClimbable() || p.isFallFlying() || p.getAbilities().flying) return false;
        Integer until = COOLDOWN_UNTIL.get(p.getUUID());
        if (until != null && p.serverLevel().getServer().getTickCount() < until) return false;
        return !DiveLock.locked(p) && !com.provinggrounds.special.ActionLock.piloting(p)
            && !com.provinggrounds.modes.br.BRDowned.isDowned(p);
    }

    private static void attach(ServerPlayer p, Line l, int dir, @Nullable Vec3 land) {
        attachAt(p, l, Math.max(1.0, Math.min(l.length() - 1.0, projection(p.position().add(0.0, HAND, 0.0), l))), dir, land);
    }

    private static void attachAt(ServerPlayer p, Line l, double t, int dir, @Nullable Vec3 land) {
        Ride ride = new Ride(l, t, dir);
        if (land != null) {
            ride.from = p.position();
            ride.land = land;
        }
        if (!p.getAbilities().mayfly) {
            p.getAbilities().mayfly = true;
            ride.grantedFly = true;
        }
        RIDES.put(p.getUUID(), ride);
        p.fallDistance = 0.0f;
        PGNetwork.sendTo(p, new ZiplineStatePacket(true, l.pa(), l.pb(), t, dir, Vec3.ZERO));
        p.level().playSound(null, p.getX(), p.getY() + 2.0, p.getZ(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.9f, 1.4f);
    }

    /** 客戶端的輸入：0＝放手、1＝反向。 */
    public static void onInput(ServerPlayer p, int action) {
        Ride r = RIDES.get(p.getUUID());
        if (r == null || r.age < MIN_RIDE_TICKS) return;
        if (action == 0) end(p, false);
        else if (action == 1) r.dir = -r.dir;
    }

    /** 下索（放手或到站）的速度：保留前進方向的衝量＝水平速度維持滑索速度，垂直限制在 −0.3～0.42（不會被線的斜率甩上天或砸下地）。 */
    public static Vec3 exitVelocity(Vec3 travelDir) {
        Vec3 v = travelDir.scale(SPEED);
        return new Vec3(v.x, Math.max(-0.3, Math.min(0.42, v.y)), v.z);
    }

    /** 結束騎乘；arrived＝到了端點。 */
    private static void end(ServerPlayer p, boolean arrived) {
        Ride r = RIDES.remove(p.getUUID());
        if (r == null) return;
        Vec3 vel = exitVelocity(r.line.dir().scale(r.dir));
        if (r.land != null) p.setDeltaMovement(arrived ? Vec3.ZERO : vel); // AI 沒有客戶端套用放手速度；AI 到站直接站定
        p.fallDistance = 0.0f;
        p.noPhysics = false;
        restoreFly(p, r);
        if (r.land == null && !arrived) relocateIfBlocked(p, r); // 到站腳正好在站立面上，不用搬
        COOLDOWN_UNTIL.put(p.getUUID(), p.serverLevel().getServer().getTickCount() + REGRAB_COOLDOWN);
        PGNetwork.sendTo(p, new ZiplineStatePacket(false, Vec3.ZERO, Vec3.ZERO, 0, 0, vel));
        p.level().playSound(null, p.getX(), p.getY() + 2.0, p.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.9f, 1.2f);
    }

    /**
     * 中途放手時身體萬一卡在方塊裡（例如貼著固定架的柱子）才搬到旁邊的落腳點；到站停在固定架正下方，本來就是空的。
     */
    private static void relocateIfBlocked(ServerPlayer p, Ride r) {
        net.minecraft.server.level.ServerLevel level = p.serverLevel();
        Vec3 travel = r.line.dir().scale(r.dir);
        BlockPos anchor;
        {
            if (level.noCollision(p)) return;
            BlockPos a = r.line.a(), b = r.line.b();
            anchor = p.position().distanceToSqr(Vec3.atCenterOf(a)) <= p.position().distanceToSqr(Vec3.atCenterOf(b)) ? a : b;
            if (p.position().distanceToSqr(Vec3.atCenterOf(anchor)) > 4.0 * 4.0) return;
        }
        Vec3 land = landingBeside(level, anchor, travel);
        if (land == null) return;
        p.connection.teleport(land.x, land.y, land.z, p.getYRot(), p.getXRot());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0f;
    }

    /**
     * 固定架旁邊的落腳點（站立那一層、四個方向挑最順著前進方向、腳下實心、身體兩格淨空的一個）；找不到回 null。
     */
    @Nullable
    public static Vec3 landingBeside(Level level, BlockPos anchor, Vec3 travel) {
        BlockPos base = anchor.below(STAND_BELOW);
        net.minecraft.core.Direction[] dirs = net.minecraft.core.Direction.Plane.HORIZONTAL.stream()
            .sorted(java.util.Comparator.comparingDouble(
                (net.minecraft.core.Direction d) -> -(d.getStepX() * travel.x + d.getStepZ() * travel.z)))
            .toArray(net.minecraft.core.Direction[]::new);
        for (net.minecraft.core.Direction d : dirs) {
            BlockPos at = base.relative(d);
            if (!level.isLoaded(at)) continue;
            if (WallSurface.collision(level, at.below()).isEmpty()) continue;
            if (!WallSurface.collision(level, at).isEmpty()
                || !WallSurface.collision(level, at.above()).isEmpty()) continue;
            return Vec3.atBottomCenterOf(at);
        }
        return null;
    }

    private static void restoreFly(ServerPlayer p, Ride r) {
        if (r.grantedFly) {
            p.getAbilities().mayfly = p.isCreative() || p.isSpectator();
            r.grantedFly = false;
        }
    }

    /** 結束但不通知（登出、換維度、死亡）。 */
    private static void forget(net.minecraft.world.entity.player.Player pl) {
        Ride r = RIDES.remove(pl.getUUID());
        COOLDOWN_UNTIL.remove(pl.getUUID());
        if (r != null && pl instanceof ServerPlayer sp) {
            sp.noPhysics = false;
            restoreFly(sp, r);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        Ride r = RIDES.get(p.getUUID());
        if (r == null) return;
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || p.isSleeping() || p.isInWater()
            || p.level() != null && !p.level().isLoaded(BlockPos.containing(r.line.pa()))
            || lineOf(p.level(), r.line.a()) == null || !lineOf(p.level(), r.line.a()).sameAs(r.line)) {
            end(p, false);
            return;
        }
        r.age++;
        r.t += r.dir * SPEED;
        boolean arrived = false;
        if (r.t <= 0.0) { r.t = 0.0; arrived = true; }
        if (r.t >= r.len) { r.t = r.len; arrived = true; }
        if (r.land != null) drive(p, r);
        // 驗證：實際位置不能離應有位置太遠（不同步就放手，不把人拉回去）
        double drift = p.position().distanceTo(feetAt(r.line, r.t));
        if (r.age > 20 && drift > DESYNC) { end(p, false); return; }
        p.noPhysics = true;
        p.fallDistance = 0.0f;
        if (r.age % 5 == 0) {
            p.level().playSound(null, p.getX(), p.getY() + 2.0, p.getZ(), SoundEvents.MINECART_RIDING, SoundSource.PLAYERS, 0.5f, 1.3f);
        }
        if (arrived) end(p, true);
    }

    /** 上下索各用幾 tick 銜接（與 ui/ClientZipline 上索相同）。 */
    private static final double BLEND = 6.0;

    /** 騎乘位置（AI）：開頭從起跳點靠到線下，最後一小段從線下靠到落腳點，兩端都不會突然瞬移。left＝離終點還有幾格。 */
    static Vec3 driven(Line line, double t, double left, int age, Vec3 from, Vec3 land) {
        Vec3 at = from.lerp(feetAt(line, t), Math.min(1.0, age / BLEND));
        return at.lerp(land, Math.max(0.0, Math.min(1.0, 1.0 - left / (BLEND * SPEED))));
    }

    /** AI：伺服器直接設定位置。 */
    private static void drive(ServerPlayer p, Ride r) {
        Vec3 at = driven(r.line, r.t, r.dir > 0 ? r.len - r.t : r.t, r.age, r.from, r.land);
        p.setPos(at.x, at.y, at.z);
        p.setDeltaMovement(Vec3.ZERO);
    }

    /** 掛在滑索上的人（實體編號）有變化就同步給所有人（舉手姿勢）。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Set<Integer> now = new HashSet<>();
        if (!RIDES.isEmpty() && event.getServer() != null) {
            for (UUID id : RIDES.keySet()) {
                ServerPlayer sp = event.getServer().getPlayerList().getPlayer(id);
                if (sp != null) now.add(sp.getId());
            }
        }
        if (!now.equals(lastSynced)) {
            lastSynced = now;
            PGNetwork.sendToAll(new ZiplineSyncPacket(now.stream().mapToInt(Integer::intValue).toArray()));
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) forget(p);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void onChangeDim(PlayerEvent.PlayerChangedDimensionEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        RIDES.clear();
        COOLDOWN_UNTIL.clear();
        lastSynced = Set.of();
    }
}
