package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AiNavigator.java
 * 目的: 沿著 AiPathfinder 找到的路走：決定這 tick 往哪走、要不要跳、翻爬、蹲下或趴下，順手開門與打玻璃。
 *       走樓梯與矮通道時對準方塊中央直線通過。目標在別的樓層又找不到路時，先找附近的樓梯、梯子或門當中繼點。
 *       連續 1.5 秒都在 2 格內打轉（淨位移不到 2 格）就清掉路徑、把那一帶標成高成本再重找；
 *       蹲下、趴下、使用物品時本來就走得慢，改用 0.5 格判定。
 *       樓梯與轉角逐格走到正中心、只用步行速度，腳邊懸空時拉回中心；爬樓梯中途摔落超過 1.5 格，
 *       那座樓梯 8 秒內算成高成本，改走別條路。
 *       完整尋路要向 AiPathScheduler 排隊拿額度；同一個目標連續兩次走不到就列入黑板黑名單 30 秒。
 *       被矮門楣擋住時先蹲、還過不去就趴；門口與低天花板下不跳；室內原地打轉 2 秒就找通往室外的門、樓梯或玻璃脫困。
 *       跑圈、撤退或長途轉點而人在封閉室內、直接找路又到不了時（呼叫端設 leaveBuilding），先走到走得到的露天位置
 *       （或往上一層的樓梯、門）；貼牆磨 1 秒就把那個方向暫時封掉、改找反方向。
 */
final class AiNavigator {

    private static final int NODES = 2000, NODES_MULTI_FLOOR = 5000;
    private static final int STUCK_TICKS = 20;
    /** 摔落超過這個高度就算從樓梯上掉下來；那座樓梯懲罰多久。 */
    private static final double FALL_LIMIT = 1.5;
    private static final int STAIR_BAN_TICKS = 160;

    private final AiPlayer self;
    private final AIBlackboard board;
    /** 尋路排隊優先級（2 緊急、1 一般）。 */
    int priority = 1;
    /** 目前的目標在黑名單裡，拒絕前往。 */
    private boolean refused;
    /** 目前的目標只看水平位置（不列入黑名單）。 */
    private boolean flatGoal;
    @Nullable private List<AiPathfinder.Step> path;
    private int index;
    private Vec3 stepFrom = Vec3.ZERO;
    @Nullable private Vec3 goal;
    private long nextRepath;
    private long lastSearch;
    private long lastCall;
    private Vec3 checkPos = Vec3.ZERO;
    private long checkTick;
    private int stuck;
    private int unstickTicks;
    private double unstickSide = 1;
    private int climbJumpTicks;
    /** 正要爬進一格高的矮洞：貼到牆也不要跳（會撞頭或跳過抓取高度）。 */
    private boolean noHop;
    private int wallTicks, slideTicks;
    private Vec3 slideDir = Vec3.ZERO;
    // 屋簷下退後起跳：0 沒有、1 後退中、2 起跳前衝
    private int eave, eaveTicks;
    private Vec3 eaveStart = Vec3.ZERO;
    /** 翻爬需要暫時改走的方向（退後或前衝）。 */
    @Nullable private Vec3 climbMove;
    @Nullable private BlockPos glass;
    private long glassSince;
    /** 卡住過的位置（位置 → 失效時間）。 */
    private final Map<BlockPos, Long> penalties = new HashMap<>();
    /** 跨樓層的中繼點（樓梯、梯子、門）。 */
    @Nullable private Vec3 waypoint;
    private long waypointUntil;
    private final List<Vec3> usedWaypoints = new ArrayList<>();
    // 受阻自動降姿
    private AiPathfinder.Posture forced = AiPathfinder.Posture.STAND;
    private long forcedUntil;
    private Vec3 progressPos = Vec3.ZERO;
    private long progressTick;
    private int collideTicks;
    // 室內脫困
    private Vec3 indoorPos = Vec3.ZERO;
    private long indoorTick;
    @Nullable private Vec3 escape;
    private long escapeUntil;
    /** 目前可不可以插入脫困路線（交戰中不要）。 */
    boolean allowEscape = true;
    // 原地繞圈偵測
    private Vec3 spinPos = Vec3.ZERO;
    private long spinTick;
    private float spinYaw, spinSum;
    // 樓梯摔落偵測
    private final java.util.ArrayDeque<BlockPos> stairTrail = new java.util.ArrayDeque<>();
    private long trappedSince = -1;
    private double stairPeak;
    private long stairTick = -1000;
    /** 摔過的樓梯（位置 → 失效時間）；跟卡點懲罰分開，脫困時不會被清掉。 */
    private final Map<BlockPos, Long> stairBans = new HashMap<>();

    /** 這 tick 想前進的水平方向（零向量 = 不動）。 */
    Vec3 move = Vec3.ZERO;
    boolean jump;
    /** 翻爬需要正對牆壁時指定的朝向；不需要時為 null。 */
    @Nullable Float forceYaw;
    /** 正在翻爬的落腳點。 */
    @Nullable Vec3 climbEnd;
    /** 擋在路上、這 tick 要打破的玻璃。 */
    @Nullable BlockPos breaking;
    /** 眼前的路需要的姿勢。 */
    AiPathfinder.Posture posture = AiPathfinder.Posture.STAND;
    /** 正在走樓梯（不衝刺、不亂跳）；descending = 往下走。 */
    boolean onStairs, descending;
    /** 正在走樓梯或轉角節點：只能用步行速度。 */
    boolean walkOnly;

    // 室內找出口
    /** 剛從建築走出來後這段時間照常尋路（路線可能本來就要穿過房子，避免進進出出）。 */
    private static final int EXIT_GRACE = 300;
    /** 呼叫端：這次移動如果人在封閉室內又找不到路，要先走出去。 */
    boolean leaveBuilding;
    /** 最近一次朝目標找路沒有走到底。 */
    private boolean routeFailed;
    /** 目前的出屋中繼點。 */
    @Nullable private Vec3 exit;
    private long exitUntil, exitSearchAt, exitRequestUntil, exitGraceUntil, enclosedAt = -100;
    private boolean enclosedNow;
    /** 走過的中繼點（避免上了樓又走回頭）。 */
    private final List<Vec3> visitedExits = new ArrayList<>();
    /** 貼牆磨不動的方向。 */
    @Nullable private Vec3 deadEnd;
    private long deadEndUntil, lastBreaking = -100;
    private int scrapeTicks;
    private Vec3 scrapeFrom = Vec3.ZERO, lastDir = Vec3.ZERO;

    AiNavigator(AiPlayer self, AIBlackboard board) {
        this.self = self;
        this.board = board;
    }

    @Nullable private AiMovementTacticsEvaluator movement;

    void bindMovement(AiMovementTacticsEvaluator value) { movement = value; }

    /** 依強度與戰況，現在最多翻幾格高的牆。 */
    private double climbLimit(long now) {
        return movement == null ? AiMovementTacticsEvaluator.FULL_CLIMB : movement.climbLimit(trappedFor(now));
    }

    /** 正在走出屋中繼點。 */
    boolean exiting() { return exit != null; }

    /** 這一兩 tick 正站著打破擋路的玻璃。 */
    boolean breakingGlass(long now) { return now - lastBreaking <= 2; }

    /** 看門狗：10 秒內的移動一律先找出口。 */
    void requestExit(long now) {
        exitRequestUntil = now + 200;
        exitSearchAt = now;
        path = null;
    }

    /** 封閉室內：頭上看不到天空，而且（6 格內有天花板、兩面以上實心牆）或位置低於周圍露天地面。每 10 tick 算一次。 */
    boolean enclosed(long now) {
        if (now - enclosedAt < 10) return enclosedNow;
        enclosedAt = now;
        ServerLevel level = self.serverLevel();
        BlockPos head = BlockPos.containing(self.getX(), self.getY() + 1.5, self.getZ());
        if (AiPathfinder.openSky(level, head)) return enclosedNow = false;
        boolean ceiling = false;
        for (int dy = 1; dy <= 6 && !ceiling; dy++) {
            BlockPos p = head.above(dy);
            ceiling = !AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty();
        }
        int walls = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int d = 1; d <= 6; d++) {
                BlockPos p = head.relative(side, d);
                if (level.getBlockState(p).isCollisionShapeFullBlock(level, p)) {
                    walls++;
                    break;
                }
            }
        }
        if (ceiling && walls >= 2) return enclosedNow = true;
        int surface = Integer.MAX_VALUE; // 四周 24 格外最低的露天高度
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos p = head.relative(side, 24);
            if (level.isLoaded(p)) surface = Math.min(surface,
                level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()));
        }
        return enclosedNow = surface != Integer.MAX_VALUE && self.getY() < surface - 2;
    }

    /** 直接朝目標找路到不了，呼叫端又要求先走出建築。 */
    private boolean mustLeave(long now) { return leaveBuilding && routeFailed && now >= exitGraceUntil; }

    /** NONE 照常走；WAIT 等尋路額度、先站著；GO 改走出屋中繼點。 */
    private enum Detour { NONE, WAIT, GO }

    private void leftBuilding(long now) {
        if (exit != null) path = null;
        exit = null;
        exitGraceUntil = now + EXIT_GRACE;
        exitRequestUntil = 0;
        visitedExits.clear();
        scrapeTicks = 0;
    }

    private Detour exitDetour(long now) {
        if (!mustLeave(now) && now >= exitRequestUntil) {
            if (exit != null) path = null;
            exit = null;
            scrapeTicks = 0;
            return Detour.NONE;
        }
        if (!enclosed(now)) {
            if (exit != null || exitRequestUntil > now) leftBuilding(now); // 到露天了：切回正常路線
            return Detour.NONE;
        }
        if (!self.horizontalCollision) {
            scrapeTicks = 0;
        } else {
            if (scrapeTicks++ == 0) scrapeFrom = self.position();
            if (scrapeTicks >= 20) { // 連續 1 秒貼著牆、幾乎沒移動：這個方向是死胡同
                double sx = self.getX() - scrapeFrom.x, sz = self.getZ() - scrapeFrom.z;
                if (sx * sx + sz * sz < 0.4 * 0.4 && lastDir.lengthSqr() > 0.01) {
                    deadEnd = lastDir.normalize();
                    deadEndUntil = now + AiConfig.deadEndTicks();
                    exit = null;
                    path = null;
                    exitSearchAt = now;
                }
                scrapeTicks = 0;
            }
        }
        if (exit != null) {
            double ex = exit.x - self.getX(), ez = exit.z - self.getZ();
            if ((ex * ex + ez * ez < 1.0 && Math.abs(exit.y - self.getY()) < 1.5) || now > exitUntil) {
                visitedExits.add(exit);
                if (visitedExits.size() > 8) visitedExits.remove(0);
                exit = null;
                path = null;
                exitSearchAt = now;
                enclosedAt = -100; // 到點了：立刻重看是不是已經在戶外
                if (!enclosed(now)) {
                    leftBuilding(now);
                    return Detour.NONE;
                }
            }
        }
        if (exit == null) {
            if (now < exitSearchAt) return Detour.NONE; // 剛剛找不到：先照常走
            if (!AiPathScheduler.acquire(self.getUUID(), 2, now)) return Detour.WAIT;
            exitSearchAt = now + 40;
            Vec3 here = self.position();
            Vec3 blocked = deadEnd != null && now < deadEndUntil ? deadEnd : null;
            Map<BlockPos, Long> costly = new HashMap<>(penalties);
            costly.putAll(stairBans);
            AiPathfinder.Exit found = AiPathfinder.findExit(self.serverLevel(), here,
                self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE), proneAllowed(), costly,
                AiConfig.indoorExitNodes(), AiConfig.indoorExitRadius(), AiConfig.indoorExitUp(), at -> {
                    for (Vec3 seen : visitedExits) if (seen.distanceToSqr(at) < 9) return false;
                    if (blocked == null) return true;
                    Vec3 to = at.subtract(here).multiply(1, 0, 1);
                    return to.lengthSqr() > 0.01 && to.normalize().dot(blocked) <= -0.5; // 只看反方向 120～240 度
                }, dangers(now), climbLimit(now));
            if (found == null || found.steps().isEmpty()) {
                visitedExits.clear();
                return Detour.NONE;
            }
            exit = found.pos();
            exitUntil = now + 300;
            path = found.steps();
            index = 0;
            stepFrom = here;
            lastSearch = now;
            nextRepath = now + 60;
            stuck = 0;
        }
        waypoint = null;
        escape = null;
        return Detour.GO;
    }

    @Nullable
    Vec3 goal() { return goal; }

    /** 已經被封住（尋路確認出不去）多久；沒有回傳 0。超過 2 秒沒再尋路就不算。 */
    long trappedFor(long now) {
        return trappedSince < 0 || now - lastSearch > 60 ? 0 : now - trappedSince;
    }

    /** 試算一次走不走得到（受每 tick 尋路額度限制；沒額度當作走不到）。 */
    boolean reachable(Vec3 to, long now) {
        if (!AiPathScheduler.acquire(self.getUUID(), 0, now)) return false;
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        return AiPathfinder.find(self.serverLevel(), self.position(), to, 1.5, false, hasMelee, proneAllowed(),
            stairBans, NODES_MULTI_FLOOR, dangers(now), climbLimit(now)).reached();
    }

    /** 跟 reachable 一樣，但分得出「沒輪到額度」：1 走得到、-1 走不到、0 這次沒算。 */
    int checkReach(Vec3 to, long now) {
        if (!AiPathScheduler.acquire(self.getUUID(), 0, now)) return 0;
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        return AiPathfinder.find(self.serverLevel(), self.position(), to, 1.5, false, hasMelee, proneAllowed(),
            stairBans, NODES_MULTI_FLOOR, dangers(now), climbLimit(now)).reached() ? 1 : -1;
    }

    /** 跟 checkReach 一樣，但起點是指定位置（電梯出口到目標能不能走）。 */
    int checkReachFrom(Vec3 from, Vec3 to, long now) {
        if (!AiPathScheduler.acquire(self.getUUID(), 0, now)) return 0;
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        return AiPathfinder.find(self.serverLevel(), from, to, 1.5, false, hasMelee, proneAllowed(),
            stairBans, NODES_MULTI_FLOOR, dangers(now), climbLimit(now)).reached() ? 1 : -1;
    }

    /** 走到 to 附近的路線節點（只用來推算轉角，不改目前路線）；沒配到尋路額度回傳空清單。 */
    List<Vec3> route(Vec3 to, long now) {
        List<Vec3> out = new ArrayList<>();
        if (!AiPathScheduler.acquire(self.getUUID(), 0, now)) return out;
        for (AiPathfinder.Step step : AiPathfinder.find(self.serverLevel(), self.position(), to, 1.5, false, false, false,
            stairBans, 600, dangers(now), climbLimit(now)).steps()) out.add(step.pos());
        return out;
    }

    private List<Vec3> dangers(long now) {
        return TeamBlackboard.of(self.getUUID()).dangers.centers(now);
    }

    /** 目前路線的節點（除錯顯示用）。 */
    List<Vec3> remainingPath() {
        List<Vec3> out = new ArrayList<>();
        if (path != null) for (int i = index; i < path.size(); i++) out.add(path.get(i).pos());
        return out;
    }

    int stuckCount() { return stuck; }

    long stuckTimer(long now) { return now - checkTick; }

    /** 路線上約 3 格外的點（走路時頭朝那裡）；沒有路線回傳 null。 */
    @Nullable
    Vec3 lookAhead() {
        if (path == null || index >= path.size()) return null;
        for (int i = index; i < path.size(); i++) {
            Vec3 p = path.get(i).pos();
            double dx = p.x - self.getX(), dz = p.z - self.getZ();
            if (dx * dx + dz * dz >= 9) return p;
        }
        return path.get(path.size() - 1).pos();
    }

    /** 一段時間內避開這一帶（毒火）。 */
    void avoid(Vec3 at, long until) {
        BlockPos base = BlockPos.containing(at);
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-3, -1, -3), base.offset(3, 1, 3))) penalties.put(p.immutable(), until);
        path = null;
    }

    /** 目標在黑名單或圈外：不走，讓呼叫者當成走不到。 */
    void refuse() {
        stop();
        refused = true;
    }

    /** 拒絕只算當下這一 tick，下一 tick 清掉（卡住次數另外累計）。 */
    void clearRefusal() { refused = false; }

    /** 沿目前路線還要走幾格；沒有路線回傳 NaN。 */
    double pathLeft() {
        if (path == null || index >= path.size()) return Double.NaN;
        Vec3 from = self.position();
        double sum = 0;
        for (int i = index; i < path.size(); i++) {
            Vec3 to = path.get(i).pos();
            sum += from.distanceTo(to);
            from = to;
        }
        return sum;
    }

    /** 一直走不到目前的目標。 */
    boolean failed() { return refused || stuck >= 6; }

    /** 看門狗：丟掉所有路徑與脫困狀態重新來。 */
    void hardReset() {
        stop();
        penalties.clear();
        escape = null;
        forced = AiPathfinder.Posture.STAND;
        nextRepath = 0;
        refused = false;
    }

    /** 每 tick 開始時清掉輸出。 */
    void resetOutputs() {
        move = Vec3.ZERO;
        jump = false;
        forceYaw = null;
        breaking = null;
        posture = AiPathfinder.Posture.STAND;
        onStairs = false;
        descending = false;
        walkOnly = false;
        climbMove = null;
    }

    void stop() {
        goal = null;
        path = null;
        exit = null;
        routeFailed = false;
        waypoint = null;
        usedWaypoints.clear();
        resetOutputs();
        stuck = 0;
        climbJumpTicks = 0;
        eave = 0;
    }

    /** 往目標走一步（每 tick 呼叫）。anyHeight = 目標高度不重要。回傳 true = 已到達 near 格以內。 */
    /** 平靜轉點時由 AiBrain 設定：沿掩體走的暴露代價權重（0＝直線）。 */
    double exposureWeight;

    boolean moveTo(Vec3 target, double near, boolean anyHeight, long now) {
        resetOutputs();
        refused = false;
        double dx = target.x - self.getX(), dz = target.z - self.getZ();
        if (dx * dx + dz * dz <= near * near && (anyHeight || Math.abs(target.y - self.getY()) < 1.8)) {
            stop();
            return true;
        }
        flatGoal = anyHeight;
        if (!anyHeight && board.banned(BlockPos.containing(target), now)) { // 試過兩次走不到：30 秒內不去
            path = null;
            goal = target;
            refused = true;
            return false;
        }
        double changed = goal == null ? Double.MAX_VALUE
            : Math.pow(goal.x - target.x, 2) + Math.pow(goal.z - target.z, 2) + (anyHeight ? 0 : Math.pow(goal.y - target.y, 2) * 4);
        if (changed > 9) {
            if (changed > 36) {
                stuck = 0;
                path = null;
                routeFailed = false;
                waypoint = null;
                usedWaypoints.clear();
            }
            goal = target;
            nextRepath = Math.min(nextRepath, now + 5);
        }
        if (now - lastCall > 2) { // 剛開始（或重新開始）走
            checkPos = self.position();
            checkTick = now;
            indoorPos = self.position();
            indoorTick = now;
            progressPos = self.position();
            progressTick = now;
            resetSpin(now);
        }
        lastCall = now;
        checkSpinning(now);
        boolean falling = !self.onGround() && self.fallDistance > 0.8f && !self.isInWater() && !self.onClimbable();
        if (falling) { // 墜落中：不重找路、不算卡住，繼續往落點推
            checkTick = now;
            indoorTick = now;
            progressTick = now;
        }
        Detour detour = exitDetour(now);
        if (detour == Detour.WAIT) { // 室內等尋路額度：不朝牆硬推
            checkTick = now;
            return false;
        }
        if (detour == Detour.GO) {
            target = exit;
            near = 0.8;
            anyHeight = false;
            dx = target.x - self.getX();
            dz = target.z - self.getZ();
        } else {
            checkIndoor(now);
        }
        if (escape != null) {
            if (now > escapeUntil || self.serverLevel().canSeeSky(self.blockPosition().above())) {
                escape = null;
                path = null;
            } else {
                target = escape;
                near = 0.8;
                anyHeight = false;
                dx = target.x - self.getX();
                dz = target.z - self.getZ();
            }
        }
        if (waypoint != null) {
            double wx = waypoint.x - self.getX(), wz = waypoint.z - self.getZ();
            if ((wx * wx + wz * wz < 2.0 && Math.abs(waypoint.y - self.getY()) < 1.5) || now > waypointUntil) {
                usedWaypoints.add(waypoint);
                waypoint = null;
                path = null;
            }
        }

        boolean used = path == null || (index >= path.size() && now - lastSearch >= 8);
        boolean due = used || (now >= nextRepath && !board.locked(AIBlackboard.Lock.PATH, now));
        if (climbJumpTicks == 0 && eave == 0 && !falling && due) search(target, near, anyHeight, now);
        checkStuck(now);

        Vec3 dir = Vec3.ZERO;
        boolean careful = false;
        noHop = false;
        if (path != null && index < path.size()) {
            AiPathfinder.Step step = path.get(index);
            // 到了（或已經衝過頭）的節點一次推進，避免回頭繞圈；樓梯與轉角一次只推進一格
            for (int skipped = 0; skipped < 3 && reached(step, index + 1 < path.size() ? path.get(index + 1) : null); skipped++) {
                boolean exact = step.precise();
                stepFrom = step.pos();
                index++;
                climbJumpTicks = 0;
                if (index >= path.size()) break;
                step = path.get(index);
                if (exact) break;
            }
            double nx = step.pos().x - self.getX(), nz = step.pos().z - self.getZ(), ny = step.pos().y - self.getY();
            double h = Math.sqrt(nx * nx + nz * nz);
            // 下一步的位置被玻璃擋著：停下來打破它
            BlockPos cell = BlockPos.containing(step.pos().x, step.pos().y + 0.01, step.pos().z);
            for (BlockPos pos : new BlockPos[] { cell.above(), cell }) {
                if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) < 12
                    && AiPathfinder.breakable(self.serverLevel(), pos)) {
                    if (!pos.equals(glass)) {
                        glass = pos;
                        glassSince = now;
                    } else if (now - glassSince > 60 + AiReactionHelper.MAX_DELAY) { // 一直打不到：放棄這條路
                        glass = null;
                        penalties.put(pos, now + 200);
                        path = null;
                        stuck++;
                        return false;
                    }
                    breaking = pos;
                    lastBreaking = now;
                    checkTick = now; // 打玻璃時站著不算卡住
                    return false;
                }
            }
            lookAheadPosture();
            onStairs = step.stair() || AiPathfinder.isStair(self.serverLevel().getBlockState(self.blockPosition()))
                || AiPathfinder.isStair(self.serverLevel().getBlockState(self.blockPosition().below()));
            descending = onStairs && ny < -0.1;
            boolean doorway = AiPathfinder.openable(self.serverLevel().getBlockState(cell))
                || AiPathfinder.openable(self.serverLevel().getBlockState(self.blockPosition()));
            walkOnly = step.precise() || onStairs;
            careful = walkOnly || doorway || posture != AiPathfinder.Posture.STAND || forced != AiPathfinder.Posture.STAND;
            dir = h < 0.05 ? Vec3.ZERO : new Vec3(nx / h, 0, nz / h);
            Vec3 aim = step.pos();
            if (careful && !falling) {
                if (onStairs || doorway || self.serverLevel().getBlockState(cell).getBlock() instanceof net.minecraft.world.level.block.SlabBlock) {
                    aim = corridorAim(aim, dir);
                    double ax = aim.x - self.getX(), az = aim.z - self.getZ(), al = Math.hypot(ax, az);
                    if (al > 0.05) dir = new Vec3(ax / al, 0, az / al);
                }
                dir = centerLine(aim, dir);
            }
            openDoorsAhead();
            if (!falling) lowerIfBlocked(dir, step, now);
            if (forced.ordinal() > posture.ordinal()) posture = forced;
            switch (step.move()) {
                case JUMP -> { if (ny > 0.55 && h < 1.6 && self.onGround()) jump = true; }
                case CLIMB -> {
                    if (step.posture() != AiPathfinder.Posture.STAND && step.pos().y - stepFrom.y < AiPathfinder.JUMP_FREE_LOW) {
                        noHop = true;
                        lowClimb(step.pos(), nx, nz, h, now);
                    } else climb(step.pos(), nx, nz, ny, h, now);
                }
                case LADDER -> { if (ny > 0.2) jump = true; }
                default -> {}
            }
            if (h > 4 || (ny < -6 && step.move() != AiPathfinder.Move.DROP)) path = null; // 偏離路線太遠：重找
        } else if (path == null && !(self.onGround() && stairFooting()) // 樓梯上沒有路線時先站穩
            && !(mustLeave(now) && enclosed(now))) { // 封閉室內不朝牆硬推
            // 還沒輪到找路（排隊中）：只有正前方淨空又有地面才直走，否則原地等，不撞牆也不走下懸崖
            Vec3 straight = new Vec3(dx, 0, dz).normalize();
            if (frontClear(straight)) dir = straight;
        }
        // 樓梯與矮通道不亂跳（跳起來會從斜坡側邊滑下去、撞到門框）
        if (!careful && !noHop && self.horizontalCollision && self.onGround()) jump = true;
        if (self.isInWater()) jump = true;
        if (unstickTicks > 0 && climbJumpTicks == 0) {
            unstickTicks--;
            if (!careful) {
                dir = dir.yRot((float) (unstickSide * Math.PI * 0.45));
                if (self.onGround()) jump = true;
            }
        }
        // 擦著牆走不動：沿牆面切向滑 0.3 秒
        wallTicks = self.horizontalCollision && !jump && dir.lengthSqr() > 0.1 ? wallTicks + 1 : 0;
        if (wallTicks >= 4 && slideTicks == 0) {
            Vec3 side = new Vec3(-dir.z, 0, dir.x);
            Vec3 probe = self.position().add(side.scale(0.5));
            boolean free = self.serverLevel().noCollision(self, self.getBoundingBox().move(side.x * 0.4, 0.05, side.z * 0.4));
            Vec3 wanted = path != null && index < path.size() ? path.get(index).pos() : probe;
            slideDir = free && wanted.distanceToSqr(probe) <= wanted.distanceToSqr(self.position().subtract(side.scale(0.5)))
                ? side : side.scale(-1);
            slideTicks = 6;
            wallTicks = 0;
        }
        if (slideTicks > 0) {
            slideTicks--;
            dir = slideDir.add(dir.scale(0.3)).normalize();
        }
        move = climbMove != null ? climbMove : dir;
        if (move.lengthSqr() > 0.01) lastDir = move;
        return false;
    }

    /** 這個節點算不算完成：夠近，或已經越過中心、朝下一個節點的方向去了。 */
    private boolean reached(AiPathfinder.Step step, @Nullable AiPathfinder.Step next) {
        if (Math.abs(step.pos().y - self.getY()) >= 1.0) return false;
        double wx = self.getX() - step.pos().x, wz = self.getZ() - step.pos().z;
        double distSqr = wx * wx + wz * wz;
        if (step.precise()) return distSqr < 0.3 * 0.3; // 樓梯與轉角：一定要走到正中心
        // 門口、樓梯、矮通道要走得比較正中，其他中間節點放寬到 0.65 格
        boolean narrow = step.stair() || step.posture() != AiPathfinder.Posture.STAND
            || AiPathfinder.openable(self.serverLevel().getBlockState(BlockPos.containing(step.pos().add(0, 0.01, 0))));
        double need = narrow ? 0.4 : next == null ? 0.45 : 0.65;
        if (distSqr < need * need) return true;
        if (next == null || distSqr > (narrow ? 0.49 : 1.44)) return false;
        double vx = next.pos().x - step.pos().x, vz = next.pos().z - step.pos().z;
        return wx * vx + wz * vz > 0; // 點積為正：已經跨過這個節點
    }

    private void resetSpin(long now) {
        spinPos = self.position();
        spinTick = now;
        spinYaw = self.getYRot();
        spinSum = 0;
    }

    /** 2 秒內轉超過一圈半卻幾乎沒前進：清掉路徑與導航狀態重新算。 */
    private void checkSpinning(long now) {
        spinSum += Math.abs(Mth.wrapDegrees(self.getYRot() - spinYaw));
        spinYaw = self.getYRot();
        if (now - spinTick < 40) return;
        double dx = self.getX() - spinPos.x, dz = self.getZ() - spinPos.z;
        if (allowEscape && spinSum > 540 && dx * dx + dz * dz < 1.2 * 1.2 && Math.abs(self.getY() - spinPos.y) < 1.0) {
            path = null;
            waypoint = null;
            escape = null;
            forced = AiPathfinder.Posture.STAND;
            climbJumpTicks = 0;
            nextRepath = now;
            stuck++;
        }
        resetSpin(now);
    }

    // ── 樓梯安全 ─────────────────────────────────────────────────────────────

    /** 腳下（或身體所在那格）是不是樓梯。 */
    boolean stairFooting() {
        ServerLevel level = self.serverLevel();
        return AiPathfinder.isStair(level.getBlockState(self.blockPosition()))
            || AiPathfinder.isStair(level.getBlockState(BlockPos.containing(self.getX(), self.getY() - 0.1, self.getZ())));
    }

    /** (x, z) 腳底往下 1.25 格內有沒有東西可踩。 */
    private boolean supported(double x, double z) {
        return !self.serverLevel().noCollision(self, new net.minecraft.world.phys.AABB(x - 0.05, self.getY() - 1.25, z - 0.05,
            x + 0.05, self.getY() + 0.6, z + 0.05));
    }

    /** 樓梯邊緣防踩空：前方或腳下懸空時，把前進方向拉回目前這一步（或腳下那一階）的中心。 */
    Vec3 guardLedge(Vec3 dir, long now) {
        AiPathfinder.Step step = lastCall == now && path != null && index < path.size() ? path.get(index) : null;
        if (dir.lengthSqr() < 1.0e-4 || !self.onGround() || self.isInWater() || self.onClimbable()) return dir;
        if (!stairFooting() && (step == null || !step.precise())) return dir;
        if (step != null && step.move() != AiPathfinder.Move.WALK) return dir; // 刻意跳下、跳上、翻爬
        Vec3 ahead = self.position().add(dir.normalize().scale(0.5));
        if (supported(self.getX(), self.getZ()) && supported(ahead.x, ahead.z)) return dir;
        BlockPos under = BlockPos.containing(self.getX(), self.getY() - 0.1, self.getZ());
        Vec3 anchor = step != null ? step.pos() : Vec3.atBottomCenterOf(under);
        Vec3 to = new Vec3(anchor.x - self.getX(), 0, anchor.z - self.getZ());
        if (step != null && to.lengthSqr() > 0.01) {
            Vec3 check = self.position().add(to.normalize().scale(0.5));
            if (!supported(check.x, check.z)) to = new Vec3(under.getX() + 0.5 - self.getX(), 0, under.getZ() + 0.5 - self.getZ());
        }
        Vec3 v = self.getDeltaMovement();
        self.setDeltaMovement(v.x * 0.3, v.y, v.z * 0.3); // 煞掉往外衝的慣性
        return to.lengthSqr() < 0.08 * 0.08 ? Vec3.ZERO : to.normalize();
    }

    /** 每 tick 呼叫：走樓梯時記錄軌跡與最高點，中途摔落就懲罰那座樓梯並重找路。 */
    void watchFall(long now) {
        if (self.isInWater() || self.onClimbable()) {
            stairTrail.clear();
            stairTick = -1000;
            return;
        }
        if (now - stairTick > 40) stairTrail.clear();
        if (self.onGround() && stairFooting()) {
            if (stairTrail.isEmpty() || self.getY() > stairPeak) stairPeak = self.getY();
            stairTick = now;
            BlockPos at = BlockPos.containing(self.getX(), self.getY() - 0.1, self.getZ());
            if (!at.equals(stairTrail.peekLast())) {
                stairTrail.addLast(at);
                if (stairTrail.size() > 40) stairTrail.removeFirst();
            }
            return;
        }
        if (stairTrail.isEmpty()) return;
        // 走下樓梯每一階都會著地，fallDistance 累積不起來；超過 1 格代表在空中掉
        if (self.fallDistance <= 1.0f || stairPeak - self.getY() <= FALL_LIMIT) return;
        boolean planned = path != null && index < path.size() && path.get(index).move() == AiPathfinder.Move.DROP;
        if (!planned) {
            for (BlockPos p : stairTrail) ban(p, now);
            if (path != null) {
                for (AiPathfinder.Step s : path) {
                    BlockPos p = BlockPos.containing(s.pos().add(0, 0.01, 0));
                    if (s.precise() && p.distSqr(stairTrail.peekLast()) < 100) ban(p, now);
                }
            }
            path = null;
            waypoint = null;
            nextRepath = now;
        }
        stairTrail.clear();
        stairTick = -1000;
    }

    private void ban(BlockPos at, long now) {
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 1, 1))) {
            stairBans.put(p.immutable(), now + STAIR_BAN_TICKS);
        }
    }

    /** 偏離「上一步到下一步」的中心線時，往中心線修正。 */
    private Vec3 centerLine(Vec3 to, Vec3 straight) {
        Vec3 axis = new Vec3(to.x - stepFrom.x, 0, to.z - stepFrom.z);
        if (axis.lengthSqr() < 0.25 || axis.lengthSqr() > 5) return straight;
        axis = axis.normalize();
        Vec3 off = new Vec3(self.getX() - to.x, 0, self.getZ() - to.z);
        Vec3 side = off.subtract(axis.scale(off.dot(axis)));
        if (side.lengthSqr() < 0.12 * 0.12) return straight;
        return straight.subtract(side.scale(3)).normalize();
    }

    /** 樓梯、門框與半磚：目標點只有一側貼牆時，往另一側偏一點（那一側要踩得到東西），免得肩膀擦著牆卡住。 */
    private Vec3 corridorAim(Vec3 to, Vec3 dir) {
        if (dir.lengthSqr() < 0.01) return to;
        Vec3 perp = new Vec3(-dir.z, 0, dir.x);
        boolean left = walled(to.add(perp.scale(0.55))), right = walled(to.add(perp.scale(-0.55)));
        if (left == right) return to;
        double side = left ? -1 : 1;
        Vec3 edge = to.add(perp.scale(side * 0.55));
        boolean floor = !self.serverLevel().noCollision(self, new net.minecraft.world.phys.AABB(edge.x - 0.05, edge.y - 1.0, edge.z - 0.05,
            edge.x + 0.05, edge.y + 0.1, edge.z + 0.05));
        return floor ? to.add(perp.scale(side * AIM_SHIFT)) : to; // 另一側懸空：照走正中央
    }

    /** 要小於 reached() 對精確節點的 0.3 格，否則永遠走不到「正中央」。 */
    static final double AIM_SHIFT = 0.2;

    private boolean walled(Vec3 p) {
        ServerLevel level = self.serverLevel();
        for (double h : new double[] { 0.7, 1.4 }) {
            BlockPos b = BlockPos.containing(p.x, p.y + h, p.z);
            if (!AiPathfinder.shape(level.getBlockState(b), level, b).isEmpty()) return true;
        }
        return false;
    }

    /** 正前方 0.9 格淨空而且腳下有地面（排隊等尋路時才敢直走）。 */
    private boolean frontClear(Vec3 dir) {
        if (dir.lengthSqr() < 1.0e-6) return false;
        var box = self.getBoundingBox();
        var level = self.serverLevel();
        return level.noCollision(self, box.move(dir.x * 0.9, 0.05, dir.z * 0.9))
            && !level.noCollision(self, box.move(dir.x * 0.9, -1.05, dir.z * 0.9));
    }

    /** 前方 1.5 格內有矮通道就提前蹲下／趴下。 */
    private void lookAheadPosture() {
        if (path == null) return;
        for (int i = Math.max(0, index - 1); i < path.size(); i++) {
            AiPathfinder.Step s = path.get(i);
            double dx = s.pos().x - self.getX(), dz = s.pos().z - self.getZ();
            if (i > index && dx * dx + dz * dz > 2.0 * 2.0) break; // 方塊中心 2 格內 ≈ 入口前 1.5 格
            if (i >= index && s.move() == AiPathfinder.Move.CLIMB) break; // 要站著才抓得到牆，爬進去的途中才會壓低
            if (s.posture().ordinal() > posture.ordinal()) posture = s.posture();
        }
    }

    private void search(Vec3 target, double near, boolean anyHeight, long now) {
        boolean multiFloor = exit == null && waypoint == null && !anyHeight && Math.abs(target.y - self.getY()) > 2.5;
        if (!AiPathScheduler.acquire(self.getUUID(), priority, now)) return;
        board.lock(AIBlackboard.Lock.PATH, now);
        penalties.values().removeIf(t -> t < now);
        stairBans.values().removeIf(t -> t < now);
        Map<BlockPos, Long> costly = new HashMap<>(penalties);
        costly.putAll(stairBans);
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        Vec3 to = waypoint != null ? waypoint : target;
        AiPathfinder.Result r = AiPathfinder.find(self.serverLevel(), self.position(), to, waypoint != null ? 1.0 : near,
            waypoint == null && anyHeight, hasMelee, proneAllowed(), costly,
            exit != null ? AiConfig.indoorExitNodes() : multiFloor ? NODES_MULTI_FLOOR : NODES, dangers(now), climbLimit(now), exit != null || waypoint != null ? 0 : exposureWeight);
        if (exit == null) routeFailed = !r.reached();
        path = r.steps();
        index = 0;
        // 一步都走不近：算這個目標失敗一次
        if (exit == null && !anyHeight && !r.reached() && goal != null && (r.steps().isEmpty()
            || r.steps().get(r.steps().size() - 1).pos().distanceToSqr(self.position()) < 2.25)) board.fail(goal, now);
        if (!r.enclosed()) trappedSince = -1;
        else if (trappedSince < 0) trappedSince = now;
        stepFrom = self.position();
        lastSearch = now;
        nextRepath = now + 30 + self.getRandom().nextInt(20);
        if (multiFloor && !r.reached()) {
            double endY = r.steps().isEmpty() ? self.getY() : r.steps().get(r.steps().size() - 1).pos().y;
            if (Math.abs(target.y - endY) > 2.5) { // 這次搜尋到不了那一層：先去找樓梯或入口
                waypoint = findConnector(target);
                if (waypoint != null) {
                    waypointUntil = now + 300;
                    path = null;
                    nextRepath = now;
                }
            }
        }
    }

    private static boolean proneAllowed() {
        try {
            return PGConfig.SERVER.proneEnabled.get();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** 附近通往別層的地方：樓梯、梯子，其次是門（建築入口）。 */
    @Nullable
    private Vec3 findConnector(Vec3 target) {
        ServerLevel level = self.serverLevel();
        BlockPos base = self.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        for (int x = -24; x <= 24; x++) {
            for (int z = -24; z <= 24; z++) {
                for (int y = -3; y <= 3; y++) {
                    p.set(base.getX() + x, base.getY() + y, base.getZ() + z);
                    BlockState s = level.getBlockState(p);
                    boolean stair = AiPathfinder.isStair(s), ladder = s.is(BlockTags.CLIMBABLE);
                    boolean door = s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
                    if (!stair && !ladder && !door) continue;
                    Vec3 at = new Vec3(p.getX() + 0.5, p.getY() + (stair ? 0.5 : 0), p.getZ() + 0.5);
                    double tx = at.x - target.x, tz = at.z - target.z;
                    double score = Math.sqrt(x * x + z * z) + Math.sqrt(tx * tx + tz * tz) * 0.5
                        + Math.abs(at.y - target.y) * 3 + (door ? 14 : 0);
                    if (score >= bestScore || at.distanceToSqr(self.position()) < 4 || used(at) || stairBans.containsKey(p)) continue;
                    bestScore = score;
                    best = at;
                }
            }
        }
        return best;
    }

    private boolean used(Vec3 at) {
        for (Vec3 u : usedWaypoints) {
            if (u.distanceToSqr(at) < 9) return true;
        }
        return false;
    }

    /** 一格高、上方只剩 1～1.5 格的入口：走到貼牆，直接從地上爬進去。 */
    private void lowClimb(Vec3 end, double nx, double nz, double h, long now) {
        if (h > 1.9 || h < 0.05 || !self.onGround()) return;
        if (!AiPathfinder.lowClimb(1.0, climbLimit(now))) { // 進了交戰或冷卻：換路
            climbJumpTicks = 0;
            path = null;
            nextRepath = now;
            return;
        }
        float yaw = (float) (Mth.atan2(nz, nx) * Mth.RAD_TO_DEG) - 90f;
        forceYaw = yaw;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        WallClimb.ClimbTarget target = WallClimb.findAiGroundLowEntry(self);
        if (target != null) {
            WallClimb.startServer(self, target.wallPos(), target.yaw());
            if (WallClimb.isClimbing(self)) {
                climbEnd = target.targetPos();
                if (movement != null) movement.used();
                climbJumpTicks = 0;
                path = null;
                return;
            }
        }
        if (++climbJumpTicks > 30) { // 爬不進去：這個入口先不走
            climbJumpTicks = 0;
            penalties.put(BlockPos.containing(end.add(0, 0.01, 0)), now + 300);
            path = null;
            stuck++;
        }
    }

    /** 面向牆、起跳、在空中抓住牆頂翻上去。 */
    private void climb(Vec3 end, double nx, double nz, double ny, double h, long now) {
        if (ny < 0.5 || h > (eave > 0 ? 3.0 : 1.7) || h < 0.05) return;
        // 起跳前再確認一次：路線算好之後可能進了交戰或冷卻，翻不了就重找一條不用翻的路
        double limit = climbLimit(now);
        if (eave == 0 && self.onGround() && limit < AiMovementTacticsEvaluator.FULL_CLIMB && ny > limit + 0.05) {
            climbJumpTicks = 0;
            climbMove = Vec3.ZERO;
            path = null;
            nextRepath = now;
            return;
        }
        Vec3 forward = new Vec3(nx / h, 0, nz / h);
        // 頭上有外凸屋簷：先退開一格多，起跳後往前越過屋簷邊緣
        if (eave == 0 && self.onGround() && !self.serverLevel().noCollision(self, new net.minecraft.world.phys.AABB(
                self.getX() - 0.29, self.getY() + 1.82, self.getZ() - 0.29, self.getX() + 0.29, end.y + 1.78, self.getZ() + 0.29))) {
            eave = 1;
            eaveTicks = 0;
            eaveStart = self.position();
        }
        if (eave > 0) {
            float face = (float) (Mth.atan2(nz, nx) * Mth.RAD_TO_DEG) - 90f;
            forceYaw = face;
            if (eave == 1) {
                climbMove = forward.scale(-1);
                if (self.position().distanceToSqr(eaveStart) >= 1.1 * 1.1 || ++eaveTicks > 20) {
                    eave = 2;
                    eaveTicks = 0;
                }
                return;
            }
            climbMove = forward;
            if (self.onGround()) {
                jump = true;
            } else {
                self.setYRot(face);
                WallClimb.ClimbTarget landing = WallClimb.findClimbTarget(self);
                if (landing != null && landing.kind() <= WallClimb.KIND_HIGH) { // 只接翻越，不接窺探／滑牆
                    WallClimb.startServer(self, landing.wallPos(), landing.yaw());
                    if (WallClimb.isClimbing(self)) {
                        climbEnd = landing.targetPos();
                        if (movement != null) movement.used();
                        eave = 0;
                        path = null;
                    }
                }
            }
            if (++eaveTicks > 30) {
                eave = 0;
                stuck++;
                path = null;
            }
            return;
        }
        if (AiPathfinder.openable(self.serverLevel().getBlockState(self.blockPosition()))) { // 門口：不翻爬，換路
            if (++climbJumpTicks > 10) {
                climbJumpTicks = 0;
                stuck++;
                path = null;
            }
            return;
        }
        float yaw = (float) (Mth.atan2(nz, nx) * Mth.RAD_TO_DEG) - 90f;
        forceYaw = yaw;
        if (self.onGround()) {
            jump = true;
            climbJumpTicks = 1;
            return;
        }
        if (climbJumpTicks == 0) return;
        if (++climbJumpTicks < 3) return;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        WallClimb.ClimbTarget target = WallClimb.findClimbTarget(self);
        if (target != null && target.kind() <= WallClimb.KIND_HIGH) {
            WallClimb.startServer(self, target.wallPos(), target.yaw());
            if (WallClimb.isClimbing(self)) {
                climbEnd = target.targetPos();
                if (movement != null) movement.used();
                climbJumpTicks = 0;
                path = null;
            }
        }
        if (climbJumpTicks > 15) {
            climbJumpTicks = 0;
            stuck++;
        }
    }


    /** 連續 1.5 秒淨水平位移不到 2 格（原地或小範圍迂迴）：清路徑、把附近標成高成本、跳開。 */
    private void checkStuck(long now) {
        if (now - checkTick < STUCK_TICKS) return;
        double dx = self.getX() - checkPos.x, dz = self.getZ() - checkPos.z;
        // 蹲、趴、用物品時 1.5 秒本來就走不到 2 格，避免誤判
        boolean slow = self.isShiftKeyDown() || self.getPose() == net.minecraft.world.entity.Pose.SWIMMING || self.isUsingItem();
        double limit = (slow ? 0.5 : 2.0) * STUCK_TICKS / 30.0; // 檢查週期縮短，門檻等比縮小
        // 旋轉樓梯水平繞小圈但高度有在變，不算卡住
        if (dx * dx + dz * dz < limit * limit && Math.abs(self.getY() - checkPos.y) < 1.0) {
            stuck++;
            if (exit == null && !flatGoal && goal != null) board.fail(goal, now); // 移動超時
            unstickTicks = 10;
            unstickSide = self.getRandom().nextBoolean() ? 1 : -1;
            BlockPos at = path != null && index < path.size() ? BlockPos.containing(path.get(index).pos()) : self.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 1, 1))) {
                penalties.put(p.immutable(), now + 200);
            }
            path = null;
            waypoint = null;
        } else if (dx * dx + dz * dz > 9) {
            board.progressed();
            if (stuck > 0) stuck--;
        }
        checkPos = self.position();
        checkTick = now;
    }

    /** 找附近高度 y 上下可以站的位置（掩體用）。 */
    @Nullable
    static BlockPos standPos(ServerLevel level, double x, double y, double z) {
        BlockPos base = BlockPos.containing(x, y, z);
        for (int i = 0; i <= 16; i++) {
            for (int s = 0; s < 2; s++) {
                BlockPos p = base.above(s == 0 ? i : -i);
                if (!AiPathfinder.shape(level.getBlockState(p.below()), level, p.below()).isEmpty()
                    && AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty()
                    && AiPathfinder.shape(level.getBlockState(p.above()), level, p.above()).isEmpty()) {
                    return p;
                }
            }
        }
        return null;
    }

    /** 路線上 2.5 格內關著的木門、柵欄門一律先打開。 */
    private void openDoorsAhead() {
        if (path == null) return;
        ServerLevel level = self.serverLevel();
        for (int i = Math.max(0, index - 1); i < Math.min(path.size(), index + 4); i++) {
            BlockPos node = BlockPos.containing(path.get(i).pos().add(0, 0.01, 0));
            for (BlockPos pos : new BlockPos[] { node, node.above() }) {
                BlockState s = level.getBlockState(pos);
                if (!AiPathfinder.openable(s) || self.distanceToSqr(Vec3.atBottomCenterOf(pos)) > 2.5 * 2.5 + 1) continue;
                if (s.getBlock() instanceof DoorBlock door && !s.getValue(DoorBlock.OPEN)) {
                    door.setOpen(self, level, s, pos, true);
                    AISoundEventBus.noise(self, Vec3.atCenterOf(pos));
                } else if (s.getBlock() instanceof FenceGateBlock && !s.getValue(FenceGateBlock.OPEN)) {
                    level.setBlock(pos, s.setValue(FenceGateBlock.OPEN, true), 10);
                    AISoundEventBus.noise(self, Vec3.atCenterOf(pos));
                }
            }
        }
    }

    /** 門口、或頭上第 3 格有方塊（門楣、矮天花板）時不能跳也不能翻爬。 */
    boolean jumpForbidden(Vec3 dir) {
        if (self.isInWater() || self.onClimbable()) return false;
        ServerLevel level = self.serverLevel();
        for (double ahead : new double[] { 0, 0.8 }) {
            BlockPos p = BlockPos.containing(self.getX() + dir.x * ahead, self.getY() + 0.1, self.getZ() + dir.z * ahead);
            if (AiPathfinder.openable(level.getBlockState(p))) return true;
            BlockPos head = p.above(2);
            if (!AiPathfinder.shape(level.getBlockState(head), level, head).isEmpty()) return true;
        }
        return false;
    }

    /** 身高 height 的身體放在 at 會不會卡到方塊。 */
    private boolean fits(Vec3 at, double height) {
        for (double lift : new double[] { 0.02, 0.55 }) { // 半磚、門檻抬一點點就過得去
            if (self.serverLevel().noCollision(self, new net.minecraft.world.phys.AABB(at.x - 0.29, at.y + lift, at.z - 0.29,
                at.x + 0.29, at.y + lift + height - 0.02, at.z + 0.29))) return true;
        }
        return false;
    }

    /** 往前走卡住而且只是頭上空間不夠：先蹲下試試，還不行就趴下；趴下仍過不去才判定此路不通。 */
    private void lowerIfBlocked(Vec3 dir, AiPathfinder.Step step, long now) {
        Vec3 at = self.position().add(dir.scale(0.7));
        if (forced != AiPathfinder.Posture.STAND && now > forcedUntil && fits(self.position(), 1.8) && fits(at, 1.8)) {
            forced = AiPathfinder.Posture.STAND;
        }
        collideTicks = self.horizontalCollision ? collideTicks + 1 : 0;
        boolean window = now - progressTick >= 7;
        double dx = self.getX() - progressPos.x, dz = self.getZ() - progressPos.z;
        boolean stalled = collideTicks >= 4 || (window && dx * dx + dz * dz < 0.04);
        if (window) {
            progressPos = self.position();
            progressTick = now;
        }
        if (!stalled || dir.lengthSqr() < 0.1 || step.move() == AiPathfinder.Move.CLIMB || step.move() == AiPathfinder.Move.JUMP) return;
        collideTicks = 0;
        progressPos = self.position();
        progressTick = now;
        if (fits(at, 1.8)) return; // 不是頭上的問題
        if (forced == AiPathfinder.Posture.STAND && fits(at, 0.6)) {
            forced = AiPathfinder.Posture.CROUCH;
        } else if (forced == AiPathfinder.Posture.CROUCH && fits(at, 0.6) && proneAllowed()) {
            forced = AiPathfinder.Posture.PRONE;
        } else {
            forced = AiPathfinder.Posture.STAND; // 完全封死：換路
            BlockPos bad = BlockPos.containing(at);
            penalties.put(bad, now + 300);
            penalties.put(bad.above(), now + 300);
            path = null;
            return;
        }
        forcedUntil = now + 30;
        checkTick = now;
    }

    /** 室內 2 秒都在原地打轉：找通往室外的門、樓梯口，沒有就找通往室外的玻璃。 */
    private void checkIndoor(long now) {
        if (now - indoorTick < 40) return;
        boolean confined = self.position().distanceToSqr(indoorPos) < 1.5 * 1.5;
        indoorPos = self.position();
        indoorTick = now;
        if (!confined || !allowEscape || escape != null || self.serverLevel().canSeeSky(self.blockPosition().above())) return;
        escape = findExit();
        if (escape != null) {
            escapeUntil = now + 200;
            path = null;
            waypoint = null;
            penalties.clear();
        }
    }

    /** 10 格內通往室外的門或樓梯口（外側位置）；沒有就找 4 格內窗戶玻璃外側。 */
    @Nullable
    private Vec3 findExit() {
        ServerLevel level = self.serverLevel();
        BlockPos base = self.blockPosition();
        boolean melee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        Vec3 door = null, window = null;
        double doorDist = Double.MAX_VALUE, windowDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-10, -3, -10), base.offset(10, 3, 10))) {
            BlockState s = level.getBlockState(p);
            boolean entrance = (AiPathfinder.openable(s)
                    && (!(s.getBlock() instanceof DoorBlock) || s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER))
                || AiPathfinder.isStair(s);
            boolean glassPane = melee && Math.abs(p.getX() - base.getX()) <= 4 && Math.abs(p.getZ() - base.getZ()) <= 4
                && p.getY() - base.getY() >= 0 && p.getY() - base.getY() <= 1 && AiPathfinder.breakable(level, p);
            if (!entrance && !glassPane) continue;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos out = p.relative(side, AiPathfinder.isStair(s) ? 2 : 1);
                if (AiPathfinder.isStair(s)) out = out.above();
                if (!level.canSeeSky(out.above()) || !AiPathfinder.shape(level.getBlockState(out), level, out).isEmpty()) continue;
                double d = out.distSqr(base);
                if (entrance && d < doorDist) {
                    doorDist = d;
                    door = Vec3.atBottomCenterOf(out);
                } else if (glassPane && d < windowDist) {
                    windowDist = d;
                    // 窗外的地面（窗台可能比腳底高一格）
                    BlockPos ground = standPos(level, out.getX() + 0.5, base.getY(), out.getZ() + 0.5);
                    if (ground != null) window = Vec3.atBottomCenterOf(ground);
                }
            }
        }
        return door != null ? door : window;
    }
}
