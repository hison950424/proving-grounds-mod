package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.events.MeleeDrawSpeed;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WallClimbSyncPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 檔案: WallClimb.java
 * 目的: 計畫書整合版（AT + AU）五大戰術身法核心系統（雙端共用幾何驗證＋客戶端 travel 接管＋伺服器音效與同步）：
 *   1. 官方統一命名：窺探（Ledge Peek）、攀爬（Wall Climb）、蹬牆跳（Wall Jump）、飛撲（Dive）、貼牆滑行（Wall Slide）。
 *   2. [AT-01] / [AY-07] 窺探：1.5 ～ 3.0 格牆面、牆頂淨空 >= 0.5 格；上限 100 ticks（5.0 秒），超時或按跳躍鬆手進入自由落體鎖定（FREE_FALL_LOCKED = true）直到落地／入水／抓梯子。
 *   3. [AT-02] 攀爬：大逃殺（> 1.05 格）／大廳（>= 1.5 格）完成瞬間依牆頂淨空四段適配（0.5 轉窺探、1.0 趴下、1.5 蹲下、>= 2.0 站立）。
 *   4. [AT-03] / [AY-03] 貼牆滑行：滯空貼近 >= 3.5 格高牆或 45° < θ <= 75° 斜角可攀牆體時觸發，等速 -0.08 blocks/tick 下滑，上限 100 ticks（5.0 秒），過程遇開口自動轉窺探／攀爬（AY-02）。
 *   5. [AY-01] 牆面接觸 180° 廣角視角鎖：窺探、攀爬、貼牆滑行期間限制在面朝牆面中心 ±90.0° 內。
 *   6. [AT-04] 蹬牆跳：窺探／攀爬中／貼牆滑行時依當前 LookYaw 與移動鍵觸發，抬升 1.0 格、平地最大距離 2.5 格、1.5x 重力、固定 3 格推牆動畫、無自由落體鎖且可空中連鎖。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class WallClimb {

    /** 五大身法官方統一命名常數。 */
    public static final String NAME_LEDGE_PEEK = WallMovementMath.NAME_LEDGE_PEEK;
    public static final String NAME_WALL_CLIMB = WallMovementMath.NAME_WALL_CLIMB;
    public static final String NAME_WALL_JUMP  = WallMovementMath.NAME_WALL_JUMP;
    public static final String NAME_DIVE       = WallMovementMath.NAME_DIVE;
    public static final String NAME_WALL_SLIDE = WallMovementMath.NAME_WALL_SLIDE;

    /** 三種攀爬：低牆快速跨翻（< 2 格）、標準雙手撐起（2～2.5 格）、高牆全力攀拉（> 2.5 格，或已滯空 0.5 秒以上）。 */
    public static final int KIND_LOW = 0, KIND_MID = 1, KIND_HIGH = 2;
    /** 計畫書 AT-01：窺探懸掛；AT-03：貼牆滑行；AT-04：蹬牆跳統一推牆動畫（固定 3 格高標準規格）。 */
    public static final int KIND_PEEK = 3, KIND_SLIDE = 4, KIND_WALL_JUMP = 5;
    public static final int PEEK_TICKS = WallMovementMath.PEEK_MAX_TICKS;
    public static final int SLIDE_TICKS = WallMovementMath.WALL_SLIDE_MAX_TICKS;
    public static final double SLIDE_DESCENT_SPEED = WallMovementMath.WALL_SLIDE_DESCENT_SPEED;
    public static final int WALL_JUMP_ANIM_TICKS = WallMovementMath.WALL_JUMP_ANIM_TICKS;
    public static final int PEEK_RISE_TICKS = 5, PEEK_COOLDOWN_TICKS = 15, SLIDE_COOLDOWN_TICKS = 10;
    /** 窺探時眼睛高出牆頂緣面的距離（0.35 ~ 0.45m 視角精準抬升至牆沿上方）。 */
    public static final double PEEK_EYE_ABOVE = 0.40;
    /** 窺探與貼牆滑行時第三人稱／Hitbox 採用的固定動畫進度。 */
    private static final float PEEK_POSE = 0.2f;
    private static final float SLIDE_POSE = 0.35f;
    /** 滯空幾 tick 以上一律用高牆動作。 */
    public static final int LONG_AIR_TICKS = 10;
    private static final int[] DURATIONS = { 8, 12, 17 };
    public static final int STOW_TICKS = 3;
    public static final int COOLDOWN_TICKS = 10;
    public static final double CANCEL_PUSH_SPEED = 0.28;
    /** Z-03：A/S/D 取消攀爬的爆發衝刺——持續 12 tick、移速 +100%（總 2.0 倍）、無冷卻；起手推力同步加倍。 */
    public static final int DASH_TICKS = 12;
    public static final double CANCEL_DASH_PUSH_SPEED = CANCEL_PUSH_SPEED * 2.0;
    public static final double CANCEL_PUSH_UP = 0.06;
    public static final float MAX_YAW_OFFSET = 45.0f;
    public static final double MIN_FACING_DOT = WallMovementMath.WALL_CLIMB_TRIGGER_FACING_DOT;
    public static final double MIN_SLIDE_FACING_DOT = WallMovementMath.WALL_SLIDE_TRIGGER_FACING_DOT;
    private static final int POST_CROUCH_TICKS = 12;

    public record ClimbTarget(BlockPos wallPos, Vec3 targetPos, float yaw, int kind, WallMovementMath.PostClimbPose postPose,
                              boolean stairGap) {
        public ClimbTarget(BlockPos wallPos, Vec3 targetPos, float yaw, int kind, WallMovementMath.PostClimbPose postPose) {
            this(wallPos, targetPos, yaw, kind, postPose, false);
        }
    }

    private static final class ClimbState {
        BlockPos wallPos;
        Vec3 startPos;
        Vec3 targetPos;
        final float yaw;
        final int stowTicks;
        final int duration;
        final boolean local;
        final int kind;
        final WallMovementMath.PostClimbPose postPose;
        boolean lowPoseEntered;
        /** 目標牆緣是階梯：翻越途中忽略路徑上的樓梯碰撞與鏡頭外推。 */
        boolean stairPath;
        /** 旁邊有較高的方塊：左右位移先在上升途中做完，再往牆內走。 */
        boolean sideFirst;
        int tick;
        /** 從窺探接攀爬時，當下手臂舉起的程度（0..1）；-1＝不是從窺探接續。 */
        float peekRise = -1.0f;
        /** AV-01：貼牆滑行當前平滑收斂中的垂直速度（維持切入滑行當 tick 的真實 v_y 起始）。 */
        double slideVy;
        /** 窺探時客戶端上一 tick 放置的位置（用來發現被伺服器傳送走了）。 */
        Vec3 lastSet;

        /** 掛在電梯平台邊（第 28 批）：整條路線跟著平台平移；null＝一般的牆。 */
        @Nullable com.provinggrounds.lift.Lift lift;
        /** 上一 tick 跟著平台移了多少（鏡頭在兩個 tick 之間補間用）。 */
        double liftDy;

        void shift(double dy) {
            liftDy = dy;
            if (dy == 0) return;
            startPos = startPos.add(0, dy, 0);
            targetPos = targetPos.add(0, dy, 0);
            if (lastSet != null) lastSet = lastSet.add(0, dy, 0);
            wallPos = new BlockPos(wallPos.getX(), Mth.ceil(lift.surface() - 1.0e-4) - 1, wallPos.getZ());
        }

        boolean peek() { return kind == KIND_PEEK; }
        boolean slide() { return kind == KIND_SLIDE; }

        /** 翻越進度 t（0..1）時應在的位置。 */
        Vec3 pathPos(float t) {
            return WallAlign.path(startPos, targetPos, t, wallOnX(yaw), sideFirst);
        }

        Vec3 peekPos() {
            double hEase = WallMovementMath.smoothWallSnapFactor(tick);
            double yEase = WallMovementMath.peekSettleFactor(tick);
            return new Vec3(
                Mth.lerp(hEase, startPos.x, targetPos.x),
                Mth.lerp(yEase, startPos.y, targetPos.y),
                Mth.lerp(hEase, startPos.z, targetPos.z)
            );
        }

        ClimbState(BlockPos wallPos, Vec3 startPos, Vec3 targetPos, float yaw, int stowTicks, int duration,
                   boolean local, int kind, WallMovementMath.PostClimbPose postPose) {
            this(wallPos, startPos, targetPos, yaw, stowTicks, duration, local, kind, postPose, 0.0);
        }

        ClimbState(BlockPos wallPos, Vec3 startPos, Vec3 targetPos, float yaw, int stowTicks, int duration,
                   boolean local, int kind, WallMovementMath.PostClimbPose postPose, double initialVy) {
            this.wallPos = wallPos;
            this.kind = kind;
            this.postPose = postPose == null ? WallMovementMath.PostClimbPose.NONE : postPose;
            this.startPos = startPos;
            this.targetPos = targetPos;
            this.yaw = yaw;
            this.stowTicks = stowTicks;
            this.duration = duration;
            this.local = local;
            this.slideVy = initialVy;
        }

        int totalTicks() {
            return stowTicks + duration;
        }
    }

    /** AT-04：蹬牆跳滯空鎖向軌道與推牆動畫狀態。 */
    private static final class WallJumpFlight {
        final BlockPos wallPos;
        final double vx;
        final double vz;
        int ticks;

        WallJumpFlight(BlockPos wallPos, double vx, double vz) {
            this.wallPos = wallPos;
            this.vx = vx;
            this.vz = vz;
        }
    }

    private static final class JumpAnimState {
        final float yaw;
        final int duration;
        int tick;

        JumpAnimState(float yaw, int duration) {
            this.yaw = yaw;
            this.duration = duration;
        }
    }

    private record JumpChain(int count, double nx, double nz) {}

    private static final Map<UUID, ClimbState> SERVER_ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, JumpChain> SERVER_JUMP_CHAIN = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SERVER_COOLDOWN = new ConcurrentHashMap<>();
    /** Z-03：衝刺到期的遊戲 tick（伺服器）。 */
    private static final Map<UUID, Long> SERVER_DASH_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> SERVER_GROUND_Y = new ConcurrentHashMap<>();
    /** 落地前最後一次蹬牆跳的起跳高度：往上連續蹬牆後，牆緣高度改從這裡算起。 */
    private static final Map<UUID, Double> SERVER_WALL_NODE_Y = new ConcurrentHashMap<>();
    /** [AT-01] / [AT-03] 自由落體鎖定（窺探或貼牆滑行超時／跳躍鬆手後，落地／入水／抓梯子前禁止再吸附）。 */
    private static final java.util.Set<UUID> SERVER_FREE_FALL_LOCKED = ConcurrentHashMap.newKeySet();
    /** [AT-02] 攀爬完成於 1.5 ～ < 2.0 格淨空時的短暫蹲下保持（伺服器遊戲刻）。 */
    private static final Map<UUID, Long> SERVER_POST_CROUCH_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, WallJumpFlight> SERVER_JUMP_FLIGHT = new ConcurrentHashMap<>();
    private static final Map<UUID, JumpAnimState> SERVER_JUMP_ANIM = new ConcurrentHashMap<>();
    /** [AW-01] / [AW-02] 前一 tick Y 座標（兩 tick 垂直軌跡掃描）、15 tick 鬆手寬容抑制與 3 tick 擦邊記憶。 */
    private static final Map<UUID, Double> SERVER_PREV_Y = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SERVER_TOLERANCE_SUPPRESS_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, EdgeMemory> SERVER_EDGE_MEMORY = new ConcurrentHashMap<>();

    private static final Map<Integer, ClimbState> CLIENT_ACTIVE = new ConcurrentHashMap<>();
    private static final Map<Integer, Double> CLIENT_GROUND_Y = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> SERVER_AIR = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> CLIENT_AIR = new ConcurrentHashMap<>();
    private static final Map<Integer, JumpAnimState> CLIENT_JUMP_ANIM = new ConcurrentHashMap<>();
    private static final Map<Integer, Double> CLIENT_PREV_Y = new ConcurrentHashMap<>();
    private static final Map<Integer, EdgeMemory> CLIENT_EDGE_MEMORY = new ConcurrentHashMap<>();
    private static volatile @Nullable WallJumpFlight clientJumpFlight;
    private static volatile int clientJumpChainCount;
    private static volatile double clientLastJumpNx;
    private static volatile double clientLastJumpNz;
    private static volatile double clientWallNodeY = Double.NaN;
    private static volatile boolean clientFreeFallLocked;
    private static volatile long clientToleranceSuppressUntilMs;
    private static volatile long clientPostCrouchUntilMs;
    private static volatile long clientCooldownUntilMs;
    private static volatile @Nullable Consumer<Player> localFinishHandler;

    /** AW-01：3 ticks（0.15 秒）擦邊／越界寬容記憶點。 */
    private record EdgeMemory(BlockPos wallPos, boolean isSlide, WallMovementMath.WallNormal normal,
                              double minX, double maxX, double minZ, double maxZ, double topY, long timeMs) {}

    private WallClimb() {}

    /** 由 ClientWallClimb 註冊完成攀爬時要執行的本地動畫重播回呼（避免共用類別直接依賴客戶端類別）。 */
    public static void setLocalFinishHandler(Consumer<Player> handler) {
        localFinishHandler = handler;
    }

    private static boolean isAi(Player p) {
        return p instanceof com.provinggrounds.modes.br.ai.AiPlayer;
    }

    /** 當成牆緣的形狀：一般方塊用它的碰撞箱，井道裡的空格看電梯平台（AI 不爬電梯）。 */
    private static VoxelShape wallShape(Player p, BlockPos pos) {
        Level level = p.level();
        BlockState st = level.getBlockState(pos);
        VoxelShape sh = st.getCollisionShape(level, pos);
        if (!sh.isEmpty() || isAi(p) || !(st.isAir() || st.canBeReplaced())) return sh;
        return com.provinggrounds.lift.Lifts.ledge(level, pos);
    }

    @Nullable
    private static com.provinggrounds.lift.Lift liftAt(Player p, BlockPos wallPos) {
        return isAi(p) || !p.level().getBlockState(wallPos).getCollisionShape(p.level(), wallPos).isEmpty() ? null
            : com.provinggrounds.lift.Lifts.ledgeLift(p.level(), wallPos);
    }

    /** 雙端通用：是否正掛在（或正翻上）這部電梯的平台邊；l 為 null＝任何一部。 */
    public static boolean onLift(Entity e, @Nullable com.provinggrounds.lift.Lift l) {
        if (!(e instanceof Player p)) return false;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s != null && s.lift != null && (l == null || s.lift == l);
    }

    /** 電梯平台這一 tick 移了 dy（沒動也要呼叫，鏡頭補間才會歸零）：掛在上面的人整條路線跟著平移。 */
    public static void onLiftMoved(com.provinggrounds.lift.Lift l, Level level, double dy) {
        if (!level.isClientSide()) {
            for (Map.Entry<UUID, ClimbState> e : SERVER_ACTIVE.entrySet()) {
                if (e.getValue().lift != l) continue;
                e.getValue().shift(dy);
                Player p = level.getPlayerByUUID(e.getKey());
                if (p != null) shiftHeights(p, dy);
            }
            return;
        }
        for (Map.Entry<Integer, ClimbState> e : CLIENT_ACTIVE.entrySet()) {
            ClimbState s = e.getValue();
            if (s.lift != l) continue;
            s.shift(dy);
            if (dy == 0 || !(level.getEntity(e.getKey()) instanceof Player p)) continue;
            if (s.local) {
                p.setPos(p.getX(), p.getY() + dy, p.getZ());
                shiftHeights(p, dy);
            } else if (s.peek()) { // 別人的位置封包比平台慢：直接貼在平台邊
                p.setPos(p.getX(), s.peekPos().y, p.getZ());
            }
        }
    }

    /** 跟著電梯平移時，起跳地面與上一 tick 高度也一起移，之後的攀爬高度才算得對。 */
    public static void shiftHeights(Player p, double dy) {
        if (p.level().isClientSide()) {
            CLIENT_GROUND_Y.computeIfPresent(p.getId(), (k, y) -> y + dy);
            CLIENT_PREV_Y.computeIfPresent(p.getId(), (k, y) -> y + dy);
        } else {
            SERVER_GROUND_Y.computeIfPresent(p.getUUID(), (k, y) -> y + dy);
            SERVER_PREV_Y.computeIfPresent(p.getUUID(), (k, y) -> y + dy);
        }
    }

    /** 主手或副手是否拿著任何物品（需要先行收起騰出雙手）。 */
    public static boolean hasHeldItem(Player p) {
        return !p.getMainHandItem().isEmpty() || !p.getOffhandItem().isEmpty();
    }

    /** 雙端通用：該實體是否正在窺探／攀爬／貼牆滑行中（供 ActionLock 等查詢）。 */
    public static boolean isClimbing(Entity e) {
        if (!(e instanceof Player p)) return false;
        return p.level().isClientSide()
            ? CLIENT_ACTIVE.containsKey(p.getId())
            : SERVER_ACTIVE.containsKey(p.getUUID());
    }

    /** 雙端通用：是否正在翻越階梯牆緣。 */
    public static boolean isStairVault(Entity e) {
        return stairVaultState(e) != null;
    }

    /** 雙端通用：翻越階梯途中，這個樓梯方塊是否暫時不擋該玩家（BlockCollisionMixin 查詢）。 */
    public static boolean ignoresStairCollision(Entity e, BlockPos pos) {
        ClimbState s = stairVaultState(e);
        return s != null && WallMovementMath.isStairInsideClimbPath(pos.getX(), pos.getY(), pos.getZ(),
            s.wallPos.getX(), s.wallPos.getZ(), s.targetPos.y);
    }

    @Nullable
    private static ClimbState stairVaultState(Entity e) {
        if (!(e instanceof Player p)) return null;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s != null && s.stairPath ? s : null;
    }

    /** 雙端通用：是否正在窺探懸掛（AT-01）。 */
    public static boolean isPeeking(Entity e) {
        if (!(e instanceof Player p)) return false;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s != null && s.peek();
    }

    /** 雙端通用：是否正在貼牆滑行（AT-03）。 */
    public static boolean isSliding(Entity e) {
        if (!(e instanceof Player p)) return false;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s != null && s.slide();
    }

    /** 雙端通用：是否正在蹬牆跳滯空鎖向飛行中（AT-04）。 */
    public static boolean isWallJumping(Entity e) {
        if (!(e instanceof Player p)) return false;
        if (p.level().isClientSide()) {
            return p.isLocalPlayer() && clientJumpFlight != null;
        }
        return SERVER_JUMP_FLIGHT.containsKey(p.getUUID());
    }

    /** 雙端通用：是否正在播放標準 3 格蹬牆跳推牆雙手動畫（固定 8 ticks）。 */
    public static boolean isJumpPushing(Player p) {
        if (p == null) return false;
        return p.level().isClientSide()
            ? CLIENT_JUMP_ANIM.containsKey(p.getId())
            : SERVER_JUMP_ANIM.containsKey(p.getUUID());
    }

    /** 雙端通用：是否處於自由落體鎖定中（窺探／貼牆滑行超時或鬆手後，落地前禁止吸附）。 */
    public static boolean isFreeFallLocked(Player p) {
        if (p == null) return false;
        return p.level().isClientSide()
            ? (p.isLocalPlayer() && clientFreeFallLocked)
            : SERVER_FREE_FALL_LOCKED.contains(p.getUUID());
    }

    /** 雙端通用：落地、入水或抓梯子時解除自由落體鎖定並重置連續蹬牆跳衰減鏈。 */
    public static void clearFreeFallIfLanded(Player p) {
        if (p == null) return;
        if (!WallMovementMath.shouldClearFreeFallLock(p.onGround(), p.isInWater(), p.onClimbable(), p.isSpectator(), p.getAbilities().flying)) {
            return;
        }
        if (p.level().isClientSide()) {
            if (p.isLocalPlayer()) {
                clientFreeFallLocked = false;
                clientJumpChainCount = 0;
                clientWallNodeY = Double.NaN;
            }
        } else {
            SERVER_FREE_FALL_LOCKED.remove(p.getUUID());
            SERVER_JUMP_CHAIN.remove(p.getUUID());
            SERVER_WALL_NODE_Y.remove(p.getUUID());
        }
    }

    /** 落地前最後一次蹬牆跳的起跳高度；沒有蹬過回傳 NaN。 */
    private static double wallNodeY(Player p) {
        if (p.level().isClientSide()) return p.isLocalPlayer() ? clientWallNodeY : Double.NaN;
        return SERVER_WALL_NODE_Y.getOrDefault(p.getUUID(), Double.NaN);
    }

    /** AT-02：攀爬完成於 1.5 ～ < 2.0 格淨空時的短暫蹲下狀態（PlayerPoseMixin 查詢）。 */
    public static boolean isPostClimbCrouching(Player p) {
        if (p == null || p.isSpectator() || p.isPassenger() || p.isInWater() || p.isSwimming()) return false;
        if (p.level().isClientSide()) {
            return p.isLocalPlayer() && System.currentTimeMillis() < clientPostCrouchUntilMs;
        }
        Long until = SERVER_POST_CROUCH_UNTIL.get(p.getUUID());
        return until != null && p.level().getGameTime() < until;
    }

    public static void clearPostClimbCrouch(Player p) {
        if (p == null) return;
        if (p.level().isClientSide()) {
            if (p.isLocalPlayer()) clientPostCrouchUntilMs = 0L;
        } else {
            SERVER_POST_CROUCH_UNTIL.remove(p.getUUID());
        }
    }

    /** 雙端通用：目前是否允許 AW-01／AW-02 空間寬容吸附（排除自由落體鎖、飛撲、鬆手後 15 ticks 冷卻）。 */
    public static boolean isToleranceAllowed(Player p) {
        if (p == null || isFreeFallLocked(p)) return false;
        if (p.level().isClientSide()) {
            if (p.isLocalPlayer() && com.provinggrounds.client.ClientDiveData.diving()) return false;
            return System.currentTimeMillis() >= clientToleranceSuppressUntilMs;
        }
        if (ProneManager.isMidairDiving(p)) return false;
        Long until = SERVER_TOLERANCE_SUPPRESS_UNTIL.get(p.getUUID());
        return until == null || p.level().getGameTime() >= until;
    }

    private static double prevYOf(Player p) {
        Double val = p.level().isClientSide() ? CLIENT_PREV_Y.get(p.getId()) : SERVER_PREV_Y.get(p.getUUID());
        return val != null ? val : p.getY();
    }

    /** 尋找跳躍浮空後前方可直接跨越／攀爬的低牆（大逃殺 <= 1.55m 直接翻爬；> 1.55m 先走貼牆／窺探）。 */
    @Nullable
    public static ClimbTarget findClimbTarget(Player p) {
        if (!canStartBase(p) || isFreeFallLocked(p) || !climbModeAllowed(p)) return null;
        ClimbTarget ledge = scanLedges(p, false, isAi(p), false); // AI 不做窺探，高牆直接一段翻越
        if (ledge != null) return ledge;
        ClimbTarget low = scanLowGap(p, false);
        if (isAi(p)) return low;
        // 抬頭看著上面的牆緣時，優先抓上面那道
        return low != null && p.getXRot() < LOW_GAP_LOOK_UP_PITCH && findPeekTarget(p) != null ? null : low;
    }

    /** 抬頭超過這個角度就視為想抓上面的牆緣，而不是鑽進眼前的低矮空間。 */
    private static final float LOW_GAP_LOOK_UP_PITCH = -30.0f;

    /** 站在地上、頭頂太低跳不起來，但前方一格高的方塊上面鑽得進去：這一下跳躍直接改成攀爬。 */
    @Nullable
    public static ClimbTarget findGroundLowGap(Player p) {
        if (!p.onGround() || !climbModeAllowed(p)) return null;
        return scanLowGap(p, true);
    }

    /** AI 用：站在地上，前方一格高的方塊上面只剩 1～1.5 格也鑽得進去時的攀爬目標（不管頭頂高低，路線已經決定要鑽）。 */
    @Nullable
    public static ClimbTarget findAiGroundLowEntry(ServerPlayer p) {
        return p.onGround() && climbModeAllowed(p) ? scanLowGap(p, false) : null;
    }

    /** AI 用：落地前已經連續蹬了幾次牆。 */
    public static int serverWallJumps(Player p) {
        JumpChain chain = SERVER_JUMP_CHAIN.get(p.getUUID());
        return chain == null ? 0 : chain.count();
    }

    @Nullable
    private static ClimbTarget scanLowGap(Player p, boolean needLowCeiling) {
        if (p.level().isClientSide()
            && (CLIENT_ACTIVE.containsKey(p.getId()) || System.currentTimeMillis() < clientCooldownUntilMs)) return null;
        double rad = Math.toRadians(p.getYRot());
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        int base = Mth.floor(lowGapFloorY(p) + 1.0e-4);
        ClimbTarget low = scanLowGapRows(p, base, base + 1, fx, fz, needLowCeiling);
        if (low != null || p.onGround()) return low;
        // 蹬牆後腳已經到牆緣高度，卻被上面的方塊擋在外面
        return scanLowGapRows(p, Mth.floor(p.getY() - WallMovementMath.LIP_BELOW_FEET - 1.0),
            Mth.floor(p.getY() + WallMovementMath.LIP_ABOVE_FEET), fx, fz, needLowCeiling);
    }

    @Nullable
    private static ClimbTarget scanLowGapRows(Player p, int from, int to, double fx, double fz, boolean needLowCeiling) {
        for (double dist : new double[] { 0.36, 0.62, 0.90 }) {
            for (int by = from; by <= to; by++) {
                BlockPos pos = BlockPos.containing(p.getX() + fx * dist, by + 0.5, p.getZ() + fz * dist);
                ClimbTarget target = lowGapAt(p, pos, fx, fz, needLowCeiling);
                if (target != null) return target;
            }
        }
        return null;
    }

    /** 腳下實際地面高度（不沿用起跳點，避免從高處掉下來時把高牆當成低矮方塊）。 */
    private static double lowGapFloorY(Player p) {
        return p.onGround() ? p.getY() : p.getY() - measureGroundClearanceBelow(p.level(), p.getX(), p.getY(), p.getZ());
    }

    /** 這道牆緣是從下方上來的（蹬牆，或從構得到的地面起跳）；從高處掉下來經過的洞不算。 */
    private static boolean cameUpFromBelow(Player p, double top) {
        if (!Double.isNaN(wallNodeY(p))) return WallMovementMath.isWithinClimbReach(top, takeoffGroundY(p));
        Double ground = p.level().isClientSide() ? CLIENT_GROUND_Y.get(p.getId()) : SERVER_GROUND_Y.get(p.getUUID());
        return ground != null && top > ground && WallMovementMath.isWithinClimbReach(top, ground);
    }

    /** 低矮方塊（不到最低牆高，平常用跳的）或腳邊的牆緣，上方或頭頂被擋住、站著過不去時的攀爬目標。 */
    @Nullable
    private static ClimbTarget lowGapAt(Player p, BlockPos wallPos, double fx, double fz, boolean needLowCeiling) {
        if (!canStartPosture(p) || isFreeFallLocked(p)) return null;
        Level level = p.level();
        wallPos = WallSurface.backingWall(level, wallPos, p.getX(), p.getZ());
        BlockState st = level.getBlockState(wallPos);
        if (isLeaf(st)) return null; // 樹葉不能攀爬
        if (com.provinggrounds.block.RopeLadderBlock.is(st) || st.getBlock() instanceof StairBlock
            || SlabRampShapes.isRampBlock(level, wallPos, st)) return null; // 樓梯與斜坡用走的
        VoxelShape shape = st.getCollisionShape(level, wallPos);
        if (shape.isEmpty()) return null;
        double top = wallPos.getY() + shape.max(Direction.Axis.Y);
        double minHeight = isBrMatchClimb(p) ? WallMovementMath.MIN_BR_CLIMB_HEIGHT : WallMovementMath.MIN_LEDGE_HEIGHT;
        double height = top - lowGapFloorY(p);
        boolean lipAtFeet = !p.onGround() && WallMovementMath.isLipAtFeet(height, top, p.getY())
            && cameUpFromBelow(p, top);
        if (!lipAtFeet && !WallMovementMath.isLowObstacle(height, minHeight)) return null;

        AABB b = shape.bounds().move(wallPos);
        WallMovementMath.WallNormal wn = WallMovementMath.resolveWallNormal(p.getX(), p.getZ(), b.minX, b.maxX, b.minZ, b.maxZ);
        int nx = (int) wn.normalX(), nz = (int) wn.normalZ();
        if (-nx * fx - nz * fz < WallMovementMath.WALL_CLIMB_TRIGGER_FACING_DOT - 1.0e-6) return null;
        if (WallSurface.isFenceLayer(level, wallPos.above(), nx, nz)) return null;
        boolean onX = nx != 0;
        int sign = onX ? nx : nz;
        double face = onX ? (nx < 0 ? b.minX : b.maxX) : (nz < 0 ? b.minZ : b.maxZ);
        double front = ((onX ? p.getX() : p.getZ()) - face) * sign - WallMovementMath.PLAYER_HALF_WIDTH;
        if (!WallMovementMath.isWithinHorizontalTolerance(front, isToleranceAllowed(p))) return null;
        double tang = onX ? p.getZ() : p.getX(), min = onX ? b.minZ : b.minX, max = onX ? b.maxZ : b.maxX;
        if (tang < min - 0.20 || tang > max + 0.20) return null;

        java.util.function.Predicate<AABB> free = box -> level.noCollision(p, box);
        if (needLowCeiling && free.test(WallAlign.body(p.getX(), top + 0.01, p.getZ(), 1.8))) return null; // 跳得起來就照常跳
        Vec3 start = computeSafeInitialStart(p, new ClimbTarget(wallPos, new Vec3(p.getX(), top, p.getZ()), wn.inwardYaw(),
            KIND_LOW, WallMovementMath.PostClimbPose.PRONE));
        WallAlign.LowEntry entry = WallAlign.lowEntry(start, face, onX, sign, top, min, max, free);
        return entry == null ? null
            : new ClimbTarget(wallPos.immutable(), entry.target(), wn.inwardYaw(), KIND_LOW, entry.pose());
    }

    /** 計畫書 AT-01 / AW-01 / AW-02：尋找可窺探懸掛的牆緣（包含大逃殺 > 1.55m 高牆分階段窺探）。 */
    @Nullable
    public static ClimbTarget findPeekTarget(Player p) {
        if (!canStartBase(p) || isFreeFallLocked(p) || !peekModeAllowed(p)) return null;
        ClimbTarget ledge = scanLedges(p, true, false, false);
        ClimbTarget gap = scanStairGaps(p, false);
        if (ledge != null && gap != null) return chooseByView(p, java.util.List.of(ledge, gap)); // 上下都有：看哪邊選哪邊
        return ledge != null ? ledge : gap;
    }

    /**
     * 0.88.43：前方上下兩個相近的點，依視線高度選：視線在伸手距離（0.6 格）處的高度，離哪個牆頂近就選哪個。
     * AI 不看視角（維持原本的優先順序）。
     */
    private static ClimbTarget chooseByView(Player p, java.util.List<ClimbTarget> list) {
        if (list.size() == 1 || isAi(p)) return list.get(0);
        double pitch = Math.toRadians(p.getXRot());
        double rayY = p.getEyeY() - Math.tan(Mth.clamp(pitch, -1.2, 1.2)) * 0.6;
        ClimbTarget best = null;
        double bestD = Double.MAX_VALUE;
        for (ClimbTarget t : list) {
            double top = t.kind() == KIND_PEEK ? t.targetPos().y + p.getEyeHeight(Pose.STANDING) - PEEK_EYE_ABOVE : t.targetPos().y;
            double d = Math.abs(top - rayY);
            if (d < bestD - 1e-6) { bestD = d; best = t; }
        }
        return best != null ? best : list.get(0);
    }

    /** v0.52.14：貼牆滑行靠近牆頂邊緣按空白鍵升級為「邊緣探頭（Ledge Peek）」。 */
    @Nullable
    public static ClimbTarget findPeekTargetFromSlide(Player p) {
        if (!canStartBase(p) || isFreeFallLocked(p) || !peekModeAllowed(p)) return null;
        ClimbTarget ledge = scanLedges(p, true, false, true);
        return ledge != null ? ledge : scanStairGaps(p, true);
    }

    /** v0.52.14：大逃殺處於「邊緣探頭」時，玩家主動按 W + Space 執行完整翻越攀爬（Mantle Climb）。 */
    @Nullable
    public static ClimbTarget findBrMantleTarget(Player p) {
        if (!canStartBase(p) || isFreeFallLocked(p) || !climbModeAllowed(p)) return null;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s != null && s.peek()) {
            ClimbTarget hanging = mantleFromPeek(p, s);
            if (hanging != null) return hanging;
        }
        return scanLedges(p, false, true, true);
    }

    /**
     * 從窺探翻越：人已經掛在這道牆緣上，就是合法的高處節點——直接用掛著的牆緣算落點，
     * 不再套起跳地面的高度上限（蹬牆跳上來時起跳地面會比 3 格更低）與掃描冷卻。
     */
    @Nullable
    private static ClimbTarget mantleFromPeek(Player p, ClimbState s) {
        Level level = p.level();
        VoxelShape shape = wallShape(p, s.wallPos);
        if (shape.isEmpty()) return null;
        AABB sb = shape.bounds().move(s.wallPos);
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        double exposed = measureExposedWallHeight(level, s.wallPos, shape,
            (int) Math.round(wn.normalX()), (int) Math.round(wn.normalZ()));
        double horizDist = Math.hypot(Mth.clamp(p.getX(), sb.minX, sb.maxX) - p.getX(),
            Mth.clamp(p.getZ(), sb.minZ, sb.maxZ) - p.getZ());
        Ledge ledge = new Ledge(sb.maxY, WallMovementMath.peekMantleWallHeight(exposed),
            sb.minX, sb.maxX, sb.minZ, sb.maxZ, Math.max(0.25, horizDist), wn);
        ClimbTarget target = resolveClimbTargetFromLedge(p, s.wallPos, ledge, -wn.normalX(), -wn.normalZ(), p.getY(), false, false);
        if (target != null && target.kind() != KIND_PEEK) return target;
        return isAi(p) ? null : lowMantle(p, s.wallPos, ledge);
    }

    /** 掛在牆緣但站著翻不上去（例如頭上有突出的方塊、裡面反而較高）：整段路改用蹲或趴鑽進去。 */
    @Nullable
    private static ClimbTarget lowMantle(Player p, BlockPos wallPos, Ledge l) {
        Level level = p.level();
        BlockState st = level.getBlockState(wallPos);
        if (st.getBlock() instanceof StairBlock || SlabRampShapes.isRampBlock(level, wallPos, st)) return null;
        int nx = (int) Math.round(l.normal().normalX()), nz = (int) Math.round(l.normal().normalZ());
        boolean onX = nx != 0;
        double face = onX ? (nx < 0 ? l.minX() : l.maxX()) : (nz < 0 ? l.minZ() : l.maxZ());
        WallAlign.LowEntry entry = WallAlign.lowEntry(p.position(), face, onX, onX ? nx : nz, l.topY(),
            onX ? l.minZ() : l.minX(), onX ? l.maxZ() : l.maxX(), box -> level.noCollision(p, box));
        if (entry == null) return null;
        int air = level.isClientSide() ? CLIENT_AIR.getOrDefault(p.getId(), 0) : SERVER_AIR.getOrDefault(p.getUUID(), 0);
        return new ClimbTarget(wallPos.immutable(), entry.target(), l.normal().inwardYaw(), kindOf(l.wallHeight(), air), entry.pose());
    }

    /**
     * [AV-02] / [AV-03] AI 戰術窺探搜尋：
     * @param slitOnly true（例如 [中] AI 在大逃殺）僅允許牆頂淨空 &lt; 1.0 格（0.5 格矮縫）；
     *                 false（[強]/[惡夢] 轉角偵察）允許任一 1.5 ～ 3.0 格實心牆緣窺探。
     */
    @Nullable
    public static ClimbTarget findAiPeekTarget(ServerPlayer ai, boolean slitOnly) {
        if (!canStartBase(ai) || isFreeFallLocked(ai)) return null;
        ClimbTarget candidate = scanLedges(ai, true, false, false);
        if (candidate == null) return null;
        if (!slitOnly) return candidate;
        double rad = Math.toRadians(candidate.yaw());
        double clearance = measureTopClearance(ai.level(), ai,
            candidate.targetPos().x - Math.sin(rad) * 0.45,
            candidate.targetPos().y + ai.getEyeHeight(Pose.STANDING) - PEEK_EYE_ABOVE,
            candidate.targetPos().z + Math.cos(rad) * 0.45, 0.25);
        return clearance < WallMovementMath.CLEARANCE_PRONE ? candidate : null;
    }

    /** [AV-03] 伺服器端直接替 AI 啟動窺探懸掛。 */
    public static boolean startAiPeek(ServerPlayer ai, ClimbTarget target) {
        if (target == null || !canStartBase(ai) || isFreeFallLocked(ai)) return false;
        if (SERVER_ACTIVE.containsKey(ai.getUUID())) return false;
        launchServerPeek(ai, target);
        return true;
    }

    /** [AT-03] / [AW-01] / [AW-02] / [AY-03] 滯空貼近 >= 3.5 格實心牆或 45° < θ <= 75° 斜角可攀牆體時，自動進入貼牆滑行。 */
    @Nullable
    public static ClimbTarget findWallSlideTarget(Player p) {
        return findWallSlideTargetImpl(p, false);
    }

    /** [AY-03] 空中按跳躍面對斜角（45° < θ <= 75°）可攀爬牆體時轉為貼牆滑行（允許微幅上升期切入）。 */
    @Nullable
    public static ClimbTarget findObliqueSlideTarget(Player p) {
        return findWallSlideTargetImpl(p, true);
    }

    @Nullable
    private static ClimbTarget findWallSlideTargetImpl(Player p, boolean obliqueOnly) {
        if (!canStartBase(p) || isFreeFallLocked(p) || p.onClimbable()) return null;
        if (p.level().isClientSide()) {
            if (!p.isLocalPlayer() || CLIENT_ACTIVE.containsKey(p.getId()) || System.currentTimeMillis() < clientCooldownUntilMs) return null;
            WallJumpFlight jf = clientJumpFlight;
            if (jf != null && jf.ticks < 3) return null;
        } else {
            if (SERVER_ACTIVE.containsKey(p.getUUID())) return null;
            Long cd = SERVER_COOLDOWN.get(p.getUUID());
            if (cd != null && p.level().getGameTime() < cd) return null;
            WallJumpFlight jf = SERVER_JUMP_FLIGHT.get(p.getUUID());
            if (jf != null && jf.ticks < 3) return null;
        }

        boolean allowTol = isToleranceAllowed(p);
        double rad = Math.toRadians(p.getYRot());
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double[] ySamples = WallMovementMath.sweptVerticalSamples(prevYOf(p), p.getY(), p.getDeltaMovement().y);
        double[] reachDists = allowTol
            ? new double[] { 0.36, 0.55, 0.78, 0.94 }
            : new double[] { 0.34, 0.48 };

        for (double sampleY : ySamples) {
            for (double dist : reachDists) {
                for (double dy : new double[] { 0.95, 1.35, -0.25 }) {
                    BlockPos wallPos = BlockPos.containing(p.getX() + fx * dist, sampleY + dy, p.getZ() + fz * dist);
                    ClimbTarget target = computeSlideTargetAtSample(p, wallPos, sampleY, fx, fz, allowTol, obliqueOnly);
                    if (target != null) return target;
                }
            }
            // [AY-03] 45° < θ <= 75° 斜向擦牆時，正前射線可能貼著牆緣外側，補掃四向近身方塊（嚴格受 θ <= 75° 約束）
            for (int[] dir : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
                for (double dist : new double[] { 0.36, 0.55 }) {
                    for (double dy : new double[] { 0.95, 1.35, 0.20 }) {
                        BlockPos wallPos = BlockPos.containing(p.getX() + dir[0] * dist, sampleY + dy, p.getZ() + dir[1] * dist);
                        ClimbTarget target = computeSlideTargetAtSample(p, wallPos, sampleY, fx, fz, allowTol, obliqueOnly);
                        if (target != null) return target;
                    }
                }
            }
        }
        if (allowTol) {
            EdgeMemory mem = p.level().isClientSide() ? CLIENT_EDGE_MEMORY.get(p.getId()) : SERVER_EDGE_MEMORY.get(p.getUUID());
            if (mem != null && mem.isSlide() && (System.currentTimeMillis() - mem.timeMs()) <= WallMovementMath.OVERSHOOT_WINDOW_TICKS * 55L) {
                return computeSlideTargetAtSample(p, mem.wallPos(), p.getY(), fx, fz, true, obliqueOnly);
            }
        }
        return null;
    }

    @Nullable
    private static ClimbTarget scanLedges(Player p, boolean peekOnly, boolean allowStagedHighBrVault, boolean allowReplacingActive) {
        if (p.level().isClientSide()) {
            if ((!allowReplacingActive && CLIENT_ACTIVE.containsKey(p.getId())) || System.currentTimeMillis() < clientCooldownUntilMs) return null;
        } else {
            if ((!allowReplacingActive && SERVER_ACTIVE.containsKey(p.getUUID()))) return null;
            Long cd = SERVER_COOLDOWN.get(p.getUUID());
            if (!allowReplacingActive && cd != null && p.level().getGameTime() < cd) return null;
        }

        boolean allowTol = isToleranceAllowed(p);
        double rad = Math.toRadians(p.getYRot());
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);

        double groundY = takeoffGroundY(p);
        double[] ySamples = WallMovementMath.sweptVerticalSamples(prevYOf(p), p.getY(), p.getDeltaMovement().y);
        double[] reachDists = allowTol
            ? new double[] { 0.36, 0.62, 0.90 }
            : new double[] { 0.42, 0.56 };

        for (double sampleY : ySamples) {
            int yTop = Math.max(Mth.floor(groundY + WallMovementMath.MAX_LEDGE_HEIGHT),
                Mth.floor(sampleY + p.getEyeHeight(Pose.STANDING) + WallMovementMath.LEDGE_TOP_BELOW_TOLERANCE + 0.3));
            int yBot = Math.min(Mth.floor(groundY + 0.85),
                Mth.floor(sampleY + p.getEyeHeight(Pose.STANDING) - WallMovementMath.LEDGE_TOP_ABOVE_TOLERANCE - 0.5));
            for (double dist : reachDists) {
                java.util.List<ClimbTarget> found = null;
                for (int by = yBot; by <= yTop; by++) {
                    BlockPos wallPos = BlockPos.containing(p.getX() + fx * dist, by + 0.5, p.getZ() + fz * dist);
                    ClimbTarget target = peekOnly
                        ? computePeekAtSample(p, wallPos, sampleY, fx, fz, groundY, allowTol)
                        : computeLandingAtSample(p, wallPos, sampleY, fx, fz, groundY, allowTol, allowStagedHighBrVault);
                    if (target == null) continue;
                    if (isAi(p)) return target; // AI 維持原本的第一個
                    if (found == null) found = new java.util.ArrayList<>();
                    boolean dup = false;
                    for (ClimbTarget f : found) if (Math.abs(f.targetPos().y - target.targetPos().y) < 0.2) { dup = true; break; }
                    if (!dup) found.add(target);
                }
                if (found != null) return chooseByView(p, found); // 0.88.43：上下都有可攀爬／窺探的點，依視角選
            }
        }
        if (allowTol) {
            EdgeMemory mem = p.level().isClientSide() ? CLIENT_EDGE_MEMORY.get(p.getId()) : SERVER_EDGE_MEMORY.get(p.getUUID());
            if (mem != null && !mem.isSlide() && (System.currentTimeMillis() - mem.timeMs()) <= WallMovementMath.OVERSHOOT_WINDOW_TICKS * 55L) {
                return peekOnly
                    ? computePeekAtSample(p, mem.wallPos(), p.getY(), fx, fz, groundY, true)
                    : computeLandingAtSample(p, mem.wallPos(), p.getY(), fx, fz, groundY, true, allowStagedHighBrVault);
            }
        }
        return null;
    }

    /** 牆緣高度的起算點：起跳地面；往上蹬過牆的話，改從最後一次蹬牆的高度算。 */
    private static double takeoffGroundY(Player p) {
        return WallMovementMath.climbReferenceY(standingGroundY(p), wallNodeY(p), p.getY());
    }

    /** 推算本次起跳的地面高度（優先採用起跳前最後一次站地的 Y，避免隨跳躍高度浮動）。 */
    private static double standingGroundY(Player p) {
        Double rec = p.level().isClientSide()
            ? CLIENT_GROUND_Y.get(p.getId())
            : SERVER_GROUND_Y.get(p.getUUID());
        if (rec != null && p.getY() >= rec - 0.5 && p.getY() <= rec + 2.2) {
            return rec;
        }
        Level level = p.level();
        int bx = Mth.floor(p.getX());
        int bz = Mth.floor(p.getZ());
        int startY = Mth.floor(p.getY());
        for (int by = startY; by >= startY - 2; by--) {
            BlockPos bp = new BlockPos(bx, by, bz);
            VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
            if (!sh.isEmpty() && WallSurface.attachmentSide(level, bp) == null) {
                double top = by + sh.max(Direction.Axis.Y);
                if (top <= p.getY() + 0.05) return top;
            }
        }
        return p.getY();
    }

    /** 窺探、攀爬共用的牆緣偵測結果。 */
    private record Ledge(double topY, double wallHeight, double minX, double maxX, double minZ, double maxZ,
                         double horizDist, WallMovementMath.WallNormal normal) {}

    /** AW-01 / AW-02：重構共用牆體距離與高低落差寬容偵測器 detectLedgeWithTolerance。 */
    @Nullable
    private static Ledge detectLedgeWithTolerance(Player p, BlockPos wallPos, double sampleY,
                                                  double fx, double fz, double groundY, boolean allowTolerance) {
        return detectLedgeWithTolerance(p, wallPos, sampleY, fx, fz, groundY, allowTolerance, Double.NaN);
    }

    /** @param stepTop 指定牆緣高度（樓梯的低階面）；NaN＝用方塊頂面。 */
    @Nullable
    private static Ledge detectLedgeWithTolerance(Player p, BlockPos wallPos, double sampleY, double fx, double fz,
                                                  double groundY, boolean allowTolerance, double stepTop) {
        Level level = p.level();
        BlockState st = level.getBlockState(wallPos);
        if (isLeaf(st)) return null; // 樹葉不能攀爬、窺探
        if (com.provinggrounds.block.RopeLadderBlock.is(st)) return null; // 繩梯不是牆，用爬的
        VoxelShape shape = wallShape(p, wallPos);
        if (shape.isEmpty()) return null;

        AABB sb = shape.bounds();
        double minX = wallPos.getX() + sb.minX;
        double maxX = wallPos.getX() + sb.maxX;
        double minZ = wallPos.getZ() + sb.minZ;
        double maxZ = wallPos.getZ() + sb.maxZ;
        boolean onStep = !Double.isNaN(stepTop);
        double topY = onStep ? stepTop : wallPos.getY() + shape.max(Direction.Axis.Y);

        WallMovementMath.WallNormal normal = WallMovementMath.resolveWallNormal(p.getX(), p.getZ(), minX, maxX, minZ, maxZ);
        // 夾在牆裡的柵欄與它下面那格都不是牆緣，要抓的是最上面
        if (!onStep && (WallSurface.isFenceLayer(level, wallPos, (int) normal.normalX(), (int) normal.normalZ())
            || WallSurface.isFenceLayer(level, wallPos.above(), (int) normal.normalX(), (int) normal.normalZ()))) return null;
        double[] exposed = measureExposedWallBounds(level, wallPos, shape, (int) normal.normalX(), (int) normal.normalZ());
        double exposedHeight = (onStep ? topY : exposed[1]) - exposed[0];
        double relGroundHeight = topY - groundY;
        if (!WallMovementMath.isWithinClimbReach(topY, groundY)) return null; // 裸露段再矮，離起跳地面太高一樣不能抓
        double minHeight = isBrMatchClimb(p) ? WallMovementMath.MIN_BR_CLIMB_HEIGHT : WallMovementMath.MIN_LEDGE_HEIGHT;
        Double ground = level.isClientSide() ? CLIENT_GROUND_Y.get(p.getId()) : SERVER_GROUND_Y.get(p.getUUID());
        boolean midWall = (!Double.isNaN(wallNodeY(p)) || isSliding(p))
            && !(ground != null && topY >= ground - 1.0e-4 && topY - ground < minHeight);
        double wallHeight = WallMovementMath.resolveLedgeWallHeight(exposedHeight, relGroundHeight, minHeight, midWall);
        if (Double.isNaN(wallHeight)) return null;

        // AW-02：牆頂雙向垂直寬容窗口（+0.55 / -0.65 格）與常規跳上 1.5~3.0 矮牆判定
        double grabRefY = sampleY + p.getEyeHeight(Pose.STANDING);
        boolean inDualWindow = WallMovementMath.isWithinLedgeVerticalWindow(grabRefY, topY);
        boolean inJumpRange = topY > sampleY + 0.15 && topY <= sampleY + p.getBbHeight() + 1.55;
        if (!inDualWindow && !inJumpRange) return null;

        // AW-01：碰撞箱外緣至牆面法線水平距離 d_front（前方 +0.65 伸手寬容 / 後方 -0.18 擦邊寬容）
        boolean onX = Math.abs(normal.normalX()) > 0.5;
        double faceCoord = onX ? (normal.normalX() < 0 ? minX : maxX) : (normal.normalZ() < 0 ? minZ : maxZ);
        double playerCoord = onX ? p.getX() : p.getZ();
        double normalSign = onX ? normal.normalX() : normal.normalZ();
        double centerOut = (playerCoord - faceCoord) * normalSign;
        double dFront = centerOut - WallMovementMath.PLAYER_HALF_WIDTH;

        double tangCoord = onX ? p.getZ() : p.getX();
        double tMin = onX ? minZ : minX;
        double tMax = onX ? maxZ : maxX;
        double tangGap = tangCoord < tMin ? (tMin - tangCoord) : tangCoord > tMax ? (tangCoord - tMax) : 0.0;
        double maxTangGap = allowTolerance ? WallMovementMath.FORWARD_REACH_TOLERANCE : 0.20;
        if (tangGap > maxTangGap || !WallMovementMath.isWithinHorizontalTolerance(dFront, allowTolerance)) {
            return null;
        }

        double closestX = Mth.clamp(p.getX(), minX, maxX);
        double closestZ = Mth.clamp(p.getZ(), minZ, maxZ);
        double toX = closestX - p.getX();
        double toZ = closestZ - p.getZ();
        double horizDist = Math.hypot(toX, toZ);
        if (horizDist < 0.05) {
            horizDist = 1.0;
        }
        // [AY-03] 攀爬／窺探需較正面朝向牆面（與牆面內法線夾角 θ <= 45°）
        double normalDot = (-normal.normalX()) * fx + (-normal.normalZ()) * fz;
        if (normalDot < WallMovementMath.WALL_CLIMB_TRIGGER_FACING_DOT - 1.0e-6) return null;

        if (allowTolerance) {
            EdgeMemory mem = new EdgeMemory(wallPos.immutable(), false, normal, minX, maxX, minZ, maxZ, topY, System.currentTimeMillis());
            if (level.isClientSide()) CLIENT_EDGE_MEMORY.put(p.getId(), mem);
            else SERVER_EDGE_MEMORY.put(p.getUUID(), mem);
        }
        return new Ledge(topY, wallHeight, minX, maxX, minZ, maxZ, horizDist, normal);
    }

    /** 測量牆頂上方淨空高度（對應 AT-01 / AT-02 四段門檻：0.5 / 1.0 / 1.5 / >= 2.0 格）。 */
    private static double measureTopClearance(Level level, Player p, double x, double topY, double z, double halfWidth) {
        double ty = topY + 0.01;
        if (!level.noCollision(p, new AABB(x - halfWidth, ty, z - halfWidth, x + halfWidth, ty + 0.46, z + halfWidth))) return 0.0;
        // 玩家：地毯、薄板讓 1 格空間略矮時，趴得進去（0.6 格）就算；AI 維持整整 1 格
        double prone = isAi(p) ? 0.96 : WallMovementMath.PRONE_BODY_HEIGHT;
        if (!level.noCollision(p, new AABB(x - halfWidth, ty, z - halfWidth, x + halfWidth, ty + prone, z + halfWidth))) return 0.5;
        if (!level.noCollision(p, new AABB(x - halfWidth, ty, z - halfWidth, x + halfWidth, ty + 1.46, z + halfWidth))) return 1.0;
        if (!level.noCollision(p, new AABB(x - halfWidth, ty, z - halfWidth, x + halfWidth, ty + 1.96, z + halfWidth))) return 1.5;
        return 2.0;
    }

    /** AT-01 / AW 窺探落點：貼著牆面、眼睛高出牆頂 0.30 格；牆頂上方具備 >= 0.5 格空間即可懸掛窺探。 */
    @Nullable
    private static ClimbTarget computePeekAtSample(Player p, BlockPos wallPos, double sampleY,
                                                   double fx, double fz, double groundY, boolean allowTolerance) {
        wallPos = WallSurface.backingWall(p.level(), wallPos, p.getX(), p.getZ());
        Ledge l = detectLedgeWithTolerance(p, wallPos, sampleY, fx, fz, groundY, allowTolerance);
        if (l == null) return null;
        return buildPeekTarget(p, wallPos, l);
    }

    @Nullable
    private static ClimbTarget buildPeekTarget(Player p, BlockPos wallPos, Ledge l) {
        ClimbTarget t = buildPeekTarget(p, wallPos, l, PEEK_EYE_ABOVE);
        // 0.89.4：牆頂到天花板只剩約 0.5 格時（玩家）把眼睛壓低到牆頂上 0.25 格，頭頂（眼睛上 0.18）剛好不碰天花板，鏡頭也不會穿進去
        if (t == null && !isAi(p)) t = buildPeekTarget(p, wallPos, l, LOW_GAP_EYE_ABOVE);
        return t;
    }

    /** 牆頂上方空隙只有約 0.5 格時的眼睛高度（高出牆頂）。 */
    public static final double LOW_GAP_EYE_ABOVE = 0.25;

    @Nullable
    private static ClimbTarget buildPeekTarget(Player p, BlockPos wallPos, Ledge l, double eyeAbove) {
        Level level = p.level();
        boolean lowEye = eyeAbove < PEEK_EYE_ABOVE;
        BlockPos above = wallPos.above();
        // 上面是實心方塊，不是牆緣；地毯、薄板的空間在自己那一格裡，交給下面的淨空檢查
        if (l.topY() >= wallPos.getY() + 0.95 && level.getBlockState(above).isCollisionShapeFullBlock(level, above)) return null;
        // 視高基準＝玩家實際碰得到的碰撞箱頂面（不是方塊快取形狀）
        double top = WallMovementMath.shapeTopY(wallPos.getY(),
            level.getBlockState(wallPos).getCollisionShape(level, wallPos, CollisionContext.of(p)), l.topY());
        double hy = WallMovementMath.peekFeetY(top, eyeAbove, p.getEyeHeight(Pose.STANDING));
        double tang = alignHang(p, l, top, hy);
        double hx, hz, headX, headZ;
        if (Math.abs(l.normal().normalX()) > 0.5) {
            boolean west = l.normal().normalX() < 0.0;
            hz = tang;
            hx = west ? l.minX() - WallMovementMath.STANDARD_WALL_OFFSET : l.maxX() + WallMovementMath.STANDARD_WALL_OFFSET;
            headX = west ? l.minX() + 0.2 : l.maxX() - 0.2;
            headZ = hz;
        } else {
            boolean north = l.normal().normalZ() < 0.0;
            hx = tang;
            hz = north ? l.minZ() - WallMovementMath.STANDARD_WALL_OFFSET : l.maxZ() + WallMovementMath.STANDARD_WALL_OFFSET;
            headX = hx;
            headZ = north ? l.minZ() + 0.2 : l.maxZ() - 0.2;
        }
        double clr = measureTopClearance(level, p, headX, top, headZ, 0.15);
        if (lowEye ? clr < 0.5 - 1.0e-4 || clr >= WallMovementMath.CLEARANCE_PEEK
            : clr < WallMovementMath.CLEARANCE_PEEK && !lipClear(level, p, above, l, top, tang)) return null;
        Vec3 clear = clearOfAttachments(level, l, hx, hz, hy, top);
        hx = clear.x;
        hz = clear.z;
        if (!level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(hx, hy, hz).deflate(1.0E-4))) return null;
        return new ClimbTarget(wallPos.immutable(), new Vec3(hx, hy, hz), l.normal().inwardYaw(), KIND_PEEK, WallMovementMath.PostClimbPose.NONE);
    }

    /** 牆緣上方是內縮的石牆類方塊（只縮 0.25 格，比頭部檢查範圍淺）：改看它前面露出來的窄邊有沒有空間。 */
    private static boolean lipClear(Level level, Player p, BlockPos above, Ledge l, double top, double tang) {
        VoxelShape up = level.getBlockState(above).getCollisionShape(level, above);
        if (up.isEmpty()) return false;
        int nx = (int) Math.round(l.normal().normalX()), nz = (int) Math.round(l.normal().normalZ());
        AABB ub = up.bounds().move(above);
        if (!WallMovementMath.isRecessedUpperAttachment(l.minX(), l.maxX(), l.minZ(), l.maxZ(),
            ub.minX, ub.maxX, ub.minZ, ub.maxZ, nx, nz)) return false;
        boolean onX = nx != 0;
        int sign = onX ? nx : nz;
        double face = onX ? (nx < 0 ? l.minX() : l.maxX()) : (nz < 0 ? l.minZ() : l.maxZ());
        double a = face - sign * 0.02, b = face - sign * (WallMovementMath.UPPER_ATTACHMENT_RECESS_THRESHOLD - 0.01);
        double lo = Math.min(a, b), hi = Math.max(a, b), y0 = top + 0.01, y1 = y0 + 0.96; // 淨空同樣要 1 格
        return level.noCollision(p, onX
            ? new AABB(lo, y0, tang - 0.15, hi, y1, tang + 0.15)
            : new AABB(tang - 0.15, y0, lo, tang + 0.15, y1, hi));
    }

    /** 掛點沿牆面的座標：旁邊有較高的方塊時，挪到之後翻上去不會撞到的位置（優先能站著進去，再來蹲、趴）。 */
    private static double alignHang(Player p, Ledge l, double top, double hy) {
        Level level = p.level();
        int nx = (int) Math.round(l.normal().normalX()), nz = (int) Math.round(l.normal().normalZ());
        boolean onX = nx != 0;
        int sign = onX ? nx : nz;
        double face = onX ? (nx < 0 ? l.minX() : l.maxX()) : (nz < 0 ? l.minZ() : l.maxZ());
        double min = onX ? l.minZ() : l.minX(), max = onX ? l.maxZ() : l.maxX();
        double natural = Mth.clamp(onX ? p.getZ() : p.getX(), min, max);
        double out = face + sign * WallMovementMath.STANDARD_WALL_OFFSET;
        for (double height : new double[] { 1.81, 1.50, 0.61 }) {
            double tang = WallAlign.nearest(natural, min, max, t -> {
                if (!level.noCollision(p, WallAlign.entryBox(onX, face, sign, t, top, height))) return false;
                Vec3 at = clearOfAttachments(level, l, onX ? out : t, onX ? t : out, hy, top);
                return level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(at.x, at.y, at.z).deflate(1.0E-4));
            });
            if (!Double.isNaN(tang)) return tang;
        }
        return natural;
    }

    /** 牆面是否朝東西向（法線在 X 軸）。 */
    private static boolean wallOnX(float inwardYaw) {
        return Math.abs(WallMovementMath.wallOutwardNormalFromInwardYaw(inwardYaw).normalX()) > 0.5;
    }

    static double poseHeight(WallMovementMath.PostClimbPose pose) {
        return switch (pose) {
            case PRONE -> 0.6;
            case CROUCH -> 1.5;
            default -> 1.8;
        };
    }

    private static boolean needsSideFirst(Player p, ClimbState s) {
        return WallAlign.needsSideFirst(s.startPos, s.targetPos, wallOnX(s.yaw), poseHeight(s.postPose),
            box -> p.level().noCollision(p, box));
    }

    /** 掛點下方的牆面貼著地板門等薄片時，把掛點往外移到薄片外側。 */
    private static Vec3 clearOfAttachments(Level level, Ledge l, double hx, double hz, double minY, double maxY) {
        int nx = (int) Math.round(l.normal().normalX()), nz = (int) Math.round(l.normal().normalZ());
        double face = nx != 0 ? (nx < 0 ? l.minX() : l.maxX()) : (nz < 0 ? l.minZ() : l.maxZ());
        double depth = WallSurface.attachmentDepth(level, face, nx, nz, nx != 0 ? hz : hx, minY, maxY);
        return new Vec3(hx + nx * depth, minY, hz + nz * depth);
    }

    /** 掃描伸手範圍內「樓梯與方塊之間的半格空間」（只給玩家窺探用，一般牆緣優先）。 */
    @Nullable
    private static ClimbTarget scanStairGaps(Player p, boolean allowReplacingActive) {
        if (isAi(p)) return null;
        if (p.level().isClientSide()) {
            if ((!allowReplacingActive && CLIENT_ACTIVE.containsKey(p.getId())) || System.currentTimeMillis() < clientCooldownUntilMs) return null;
        } else if (!allowReplacingActive && SERVER_ACTIVE.containsKey(p.getUUID())) {
            return null;
        }
        boolean allowTol = isToleranceAllowed(p);
        double rad = Math.toRadians(p.getYRot());
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        double groundY = takeoffGroundY(p);
        double[] reachDists = allowTol ? new double[] { 0.36, 0.62, 0.90 } : new double[] { 0.42, 0.56 };
        for (double sampleY : WallMovementMath.sweptVerticalSamples(prevYOf(p), p.getY(), p.getDeltaMovement().y)) {
            double eyeY = sampleY + p.getEyeHeight(Pose.STANDING);
            int yBot = Mth.floor(eyeY - WallMovementMath.LEDGE_TOP_ABOVE_TOLERANCE - 1.0);
            int yTop = Mth.floor(eyeY + WallMovementMath.LEDGE_TOP_BELOW_TOLERANCE);
            for (double dist : reachDists) {
                for (int by = yBot; by <= yTop; by++) {
                    BlockPos pos = BlockPos.containing(p.getX() + fx * dist, by + 0.5, p.getZ() + fz * dist);
                    ClimbTarget target = computeStairGapAtSample(p, pos, sampleY, fx, fz, groundY, allowTol);
                    if (target != null) return target;
                }
            }
        }
        return null;
    }

    /** 樓梯與方塊之間的半格空間：只能掛著窺探，人塞不進去所以不能翻入。 */
    @Nullable
    private static ClimbTarget computeStairGapAtSample(Player p, BlockPos wallPos, double sampleY, double fx, double fz,
                                                       double groundY, boolean allowTolerance) {
        Level level = p.level();
        wallPos = WallSurface.backingWall(level, wallPos, p.getX(), p.getZ());
        BlockState st = level.getBlockState(wallPos);
        if (isLeaf(st)) return null; // 樹葉不能攀爬、窺探
        VoxelShape shape = st.getCollisionShape(level, wallPos);
        if (shape.isEmpty()) return null;
        if (WallSurface.isUprightStair(st) || WallSurface.isBottomSlab(st)) { // 先看低階面（0.88.43：下半磚上面放方塊也有縫）
            ClimbTarget step = computeStairGapAtTop(p, wallPos, wallPos.getY() + 0.5, sampleY, fx, fz, groundY, allowTolerance);
            if (step != null) return step;
        }
        net.minecraft.world.level.block.Block upB = level.getBlockState(wallPos.above()).getBlock();
        if (!(upB instanceof StairBlock) && !(upB instanceof net.minecraft.world.level.block.SlabBlock)) return null;
        return computeStairGapAtTop(p, wallPos, wallPos.getY() + shape.max(Direction.Axis.Y), sampleY, fx, fz, groundY, allowTolerance);
    }

    @Nullable
    private static ClimbTarget computeStairGapAtTop(Player p, BlockPos wallPos, double top, double sampleY, double fx, double fz,
                                                    double groundY, boolean allowTolerance) {
        Level level = p.level();
        // 高度一律從最後一次站地算起：不能靠一道道半格縫分段爬上高牆
        Double ground = level.isClientSide() ? CLIENT_GROUND_Y.get(p.getId()) : SERVER_GROUND_Y.get(p.getUUID());
        if (ground != null && !WallMovementMath.isWithinClimbReach(top, ground)) return null;
        if (!WallMovementMath.isWithinLedgeVerticalWindow(sampleY + p.getEyeHeight(Pose.STANDING), top)) return null;
        Ledge l = detectLedgeWithTolerance(p, wallPos, sampleY, fx, fz, groundY, allowTolerance, top);
        if (l == null) return null;

        int nx = (int) Math.round(l.normal().normalX()), nz = (int) Math.round(l.normal().normalZ());
        boolean onX = nx != 0;
        double face = onX ? (nx < 0 ? l.minX() : l.maxX()) : (nz < 0 ? l.minZ() : l.maxZ());
        double hy = WallMovementMath.peekFeetY(top, PEEK_EYE_ABOVE, p.getEyeHeight(Pose.STANDING));
        for (double shift : new double[] { 0.0, 0.15, -0.15, 0.3, -0.3 }) { // 側放樓梯只有半邊有洞，左右稍微找一下
            double tang = onX ? Mth.clamp(p.getZ() + shift, l.minZ(), l.maxZ()) : Mth.clamp(p.getX() + shift, l.minX(), l.maxX());
            double headX = onX ? face - nx * 0.2 : tang;
            double headZ = onX ? tang : face - nz * 0.2;
            if (!WallSurface.isStairGap(WallSurface.stairGapHeight(level, headX, top, headZ, 0.15))) continue;
            Vec3 at = clearOfAttachments(level, l, onX ? face + nx * WallMovementMath.STANDARD_WALL_OFFSET : tang,
                onX ? tang : face + nz * WallMovementMath.STANDARD_WALL_OFFSET, hy, top);
            if (!level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(at.x, at.y, at.z).deflate(1.0E-4))) continue;
            return new ClimbTarget(wallPos.immutable(), at, l.normal().inwardYaw(), KIND_PEEK, WallMovementMath.PostClimbPose.NONE, true);
        }
        return null;
    }

    @Nullable
    private static ClimbTarget computeLandingAtSample(Player p, BlockPos wallPos, double sampleY,
                                                      double fx, double fz, double groundY, boolean allowTolerance,
                                                      boolean allowStagedHighBrVault) {
        wallPos = WallSurface.backingWall(p.level(), wallPos, p.getX(), p.getZ());
        Ledge ledge = detectLedgeWithTolerance(p, wallPos, sampleY, fx, fz, groundY, allowTolerance);
        if (ledge == null) return null;
        if (!allowStagedHighBrVault && WallMovementMath.shouldStagePeekFirst(climbModeAllowed(p), ledge.wallHeight())) {
            return null;
        }
        return resolveClimbTargetFromLedge(p, wallPos, ledge, fx, fz, sampleY, false, true);
    }

    /** 共用：依已知牆緣計算翻上頂點落腳點與姿態適配（供常規攀爬與 [AY-02] 貼牆滑行開口轉換共用）。 */
    @Nullable
    private static ClimbTarget resolveClimbTargetFromLedge(Player p, BlockPos wallPos, Ledge ledge,
                                                             double fx, double fz, double sampleY,
                                                             boolean forceSlideOpeningRules, boolean allowPeekFallback) {
        Level level = p.level();
        double topY = ledge.topY();
        double wallHeight = ledge.wallHeight(), horizDist = ledge.horizDist();
        double minX = ledge.minX(), maxX = ledge.maxX(), minZ = ledge.minZ(), maxZ = ledge.maxZ();

        double ty = topY + 0.01;
        double stepForward = Math.max(0.55, horizDist + 0.32);
        double tx = (maxX - minX >= 0.60)
            ? Mth.clamp(p.getX() + fx * stepForward, minX + 0.29, maxX - 0.29)
            : (maxX - minX >= 0.42)
                ? Mth.clamp(p.getX() + fx * stepForward, minX + 0.20, maxX - 0.20)
                : (minX + maxX) * 0.5;
        double tz = (maxZ - minZ >= 0.60)
            ? Mth.clamp(p.getZ() + fz * stepForward, minZ + 0.29, maxZ - 0.29)
            : (maxZ - minZ >= 0.42)
                ? Mth.clamp(p.getZ() + fz * stepForward, minZ + 0.20, maxZ - 0.20)
                : (minZ + maxZ) * 0.5;

        double minHeight = isBrMatchClimb(p) ? WallMovementMath.MIN_BR_CLIMB_HEIGHT : WallMovementMath.MIN_LEDGE_HEIGHT;
        BlockState wallState = level.getBlockState(wallPos);
        boolean stairWall = wallState.getBlock() instanceof StairBlock;
        if (stairWall
                || SlabRampShapes.isRampBlock(level, wallPos, wallState)) {
            // 階梯／斜坡由很多小台階組成：一次對齊最終踩得到的頂面，翻上去後不再掉落或被擠高
            double inX = -ledge.normal().normalX(), inZ = -ledge.normal().normalZ();
            double[] steps = stairWall
                ? WallMovementMath.STAIR_LANDING_FORWARD_STEPS : WallMovementMath.RAMP_LANDING_FORWARD_STEPS;
            for (double forward : steps) {
                double[] tops = footprintTops(level, p, tx + inX * forward, topY, tz + inZ * forward);
                boolean rests = java.util.Arrays.stream(tops).anyMatch(h -> h >= ledge.topY() - 0.02);
                if (rests || forward >= steps[steps.length - 1]) {
                    tx += inX * forward;
                    tz += inZ * forward;
                    topY = WallMovementMath.resolveRampLandingY(topY, tops);
                    ty = topY + 0.01;
                    break;
                }
            }
        }
        double clearance = measureTopClearance(level, p, tx, topY, tz, 0.28);
        WallMovementMath.LedgeAction action = forceSlideOpeningRules
            ? WallMovementMath.classifySlideOpeningAction(clearance, climbModeAllowed(p))
            : WallMovementMath.classifyLedgeAction(wallHeight, clearance, true, minHeight);
        if (action == WallMovementMath.LedgeAction.NONE) {
            // [AX-06] 牆頂中央被內縮護欄（如鐵欄杆、柵欄）遮擋時，嘗試優先落於最靠近玩家的前緣落腳點
            WallMovementMath.WallNormal wn = ledge.normal();
            boolean onX = Math.abs(wn.normalX()) > 0.5;
            double[] insets = { 0.13, 0.05, -0.04 };
            for (double inset : insets) {
                double candX = tx;
                double candZ = tz;
                if (onX) candX = wn.normalX() < 0 ? minX + inset : maxX - inset;
                else candZ = wn.normalZ() < 0 ? minZ + inset : maxZ - inset;
                double overlapX = Math.min(candX + 0.28, maxX) - Math.max(candX - 0.28, minX);
                double overlapZ = Math.min(candZ + 0.28, maxZ) - Math.max(candZ - 0.28, minZ);
                if (overlapX < 0.22 || overlapZ < 0.22) continue;
                double candClearance = measureTopClearance(level, p, candX, topY, candZ, 0.25);
                WallMovementMath.LedgeAction candAction = forceSlideOpeningRules
                    ? WallMovementMath.classifySlideOpeningAction(candClearance, climbModeAllowed(p))
                    : WallMovementMath.classifyLedgeAction(wallHeight, candClearance, true, minHeight);
                if (candAction == WallMovementMath.LedgeAction.NONE || candAction == WallMovementMath.LedgeAction.PEEK) continue;
                double candH = switch (candAction) {
                    case CLIMB_PRONE -> 0.58;
                    case CLIMB_CROUCH -> 1.46;
                    default -> 1.78;
                };
                if (!level.noCollision(p, new AABB(candX - 0.28, ty, candZ - 0.28, candX + 0.28, ty + candH, candZ + 0.28))) continue;
                tx = candX;
                tz = candZ;
                clearance = candClearance;
                action = candAction;
                break;
            }
        }
        if (action == WallMovementMath.LedgeAction.NONE) {
            return allowPeekFallback ? buildPeekTarget(p, wallPos, ledge) : null;
        }
        if (action == WallMovementMath.LedgeAction.PEEK) {
            return buildPeekTarget(p, wallPos, ledge);
        }

        WallMovementMath.PostClimbPose postPose = switch (action) {
            case CLIMB_PRONE -> WallMovementMath.PostClimbPose.PRONE;
            case CLIMB_CROUCH -> WallMovementMath.PostClimbPose.CROUCH;
            case CLIMB_STAND -> WallMovementMath.PostClimbPose.STAND;
            default -> WallMovementMath.PostClimbPose.NONE;
        };
        double riseTop = ty + switch (postPose) {
            case PRONE -> 0.58;
            case CROUCH -> 1.46;
            default -> 1.78;
        };

        // 蹲下碰撞箱正好 1.5 高：落點不能再墊高 0.01，否則 1.5 格通道會頂到天花板被擠出來
        double landY = postPose == WallMovementMath.PostClimbPose.CROUCH ? topY : ty;
        if (!isAi(p)) { // 玩家的落點要容得下完整碰撞箱，否則會被伺服器拉回而掉下去
            boolean onX = Math.abs(ledge.normal().normalX()) > 0.5;
            double[] fit = WallAlign.fitLanding(tx, landY, tz, poseHeight(postPose), onX,
                (int) Math.round(onX ? ledge.normal().normalX() : ledge.normal().normalZ()),
                onX ? minZ : minX, onX ? maxZ : maxX, box -> level.noCollision(p, box));
            if (fit != null) {
                tx = fit[0];
                tz = fit[1];
            } else if (!stairWall && !SlabRampShapes.isRampBlock(level, wallPos, wallState)) {
                return allowPeekFallback ? buildPeekTarget(p, wallPos, ledge) : null;
            }
        }

        AABB riseBox = new AABB(p.getX() - 0.28, Math.min(sampleY + 1.0, ty), p.getZ() - 0.28,
            p.getX() + 0.28, riseTop, p.getZ() + 0.28);
        if (!level.noCollision(p, riseBox)) return allowPeekFallback ? buildPeekTarget(p, wallPos, ledge) : null;

        int air = level.isClientSide() ? CLIENT_AIR.getOrDefault(p.getId(), 0) : SERVER_AIR.getOrDefault(p.getUUID(), 0);
        return new ClimbTarget(wallPos.immutable(), new Vec3(tx, landY, tz), ledge.normal().inwardYaw(), kindOf(wallHeight, air), postPose);
    }

    /** 玩家腳底範圍（0.6 見方）在牆緣附近實際踩得到的各個表面高度。 */
    private static double[] footprintTops(Level level, Player p, double x, double topY, double z) {
        AABB probe = new AABB(x - 0.3, topY - 0.6, z - 0.3, x + 0.3, topY + 0.6, z + 0.3);
        java.util.List<Double> tops = new java.util.ArrayList<>();
        for (VoxelShape shape : level.getBlockCollisions(p, probe)) {
            for (AABB box : shape.toAabbs()) {
                if (box.maxX > probe.minX && box.minX < probe.maxX && box.maxZ > probe.minZ && box.minZ < probe.maxZ) {
                    tops.add(box.maxY);
                }
            }
        }
        return tops.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** [AT-03] / [AY-03] 偵測貼牆滑行牆面（>= 3.5 格高牆 θ <= 75° 或 45° < θ <= 75° 斜向可攀爬牆自動降級，> 75° 嚴格拒絕）。 */
    @Nullable
    private static ClimbTarget computeSlideTargetAtSample(Player p, BlockPos wallPos, double sampleY,
                                                          double fx, double fz, boolean allowTolerance, boolean obliqueOnly) {
        Level level = p.level();
        wallPos = WallSurface.backingWall(level, wallPos, p.getX(), p.getZ());
        BlockState st = level.getBlockState(wallPos);
        if (isLeaf(st)) return null; // 樹葉不能攀爬、窺探
        if (com.provinggrounds.block.RopeLadderBlock.is(st)) return null; // 繩梯不是牆，用爬的
        VoxelShape shape = st.getCollisionShape(level, wallPos);
        if (shape.isEmpty()) return null;

        AABB sb = shape.bounds();
        WallMovementMath.WallNormal seedNormal = WallMovementMath.resolveWallNormal(p.getX(), p.getZ(),
            wallPos.getX() + sb.minX, wallPos.getX() + sb.maxX, wallPos.getZ() + sb.minZ, wallPos.getZ() + sb.maxZ);
        if (WallSurface.isFenceLayer(level, wallPos, (int) seedNormal.normalX(), (int) seedNormal.normalZ())) {
            wallPos = wallPos.above(); // 胸口對到牆裡的柵欄：改用上面那格方塊的牆面，才會貼在外側
            shape = level.getBlockState(wallPos).getCollisionShape(level, wallPos);
            sb = shape.bounds();
        }
        double minX = wallPos.getX() + sb.minX;
        double maxX = wallPos.getX() + sb.maxX;
        double minZ = wallPos.getZ() + sb.minZ;
        double maxZ = wallPos.getZ() + sb.maxZ;

        WallMovementMath.WallNormal wn = WallMovementMath.resolveWallNormal(p.getX(), p.getZ(), minX, maxX, minZ, maxZ);
        boolean onX = Math.abs(wn.normalX()) > 0.5;
        double faceCoord = onX ? (wn.normalX() < 0 ? minX : maxX) : (wn.normalZ() < 0 ? minZ : maxZ);
        double playerCoord = onX ? p.getX() : p.getZ();
        double normalSign = onX ? wn.normalX() : wn.normalZ();
        double dFront = (playerCoord - faceCoord) * normalSign - WallMovementMath.PLAYER_HALF_WIDTH;

        double tangCoord = onX ? p.getZ() : p.getX();
        double tMin = onX ? minZ : minX;
        double tMax = onX ? maxZ : maxX;
        double tangGap = tangCoord < tMin ? (tMin - tangCoord) : tangCoord > tMax ? (tangCoord - tMax) : 0.0;
        if (tangGap > (allowTolerance ? WallMovementMath.FORWARD_REACH_TOLERANCE : 0.20)
            || !WallMovementMath.isWithinHorizontalTolerance(dFront, allowTolerance)) {
            return null;
        }

        // [AY-03] 嚴格禁止 θ > 75°（平行擦牆或背對牆體）誤觸貼牆滑行
        double normalDot = (-wn.normalX()) * fx + (-wn.normalZ()) * fz;
        if (normalDot < WallMovementMath.WALL_SLIDE_TRIGGER_FACING_DOT - 1.0e-6) return null;

        // 滑行看的是「牆面」：半格凹槽／半磚缺口不切斷牆面（能否抓緣落腳另由淨空判定決定）
        double[] wallBounds = measureSlideSurfaceBounds(level, wallPos, shape, (int) wn.normalX(), (int) wn.normalZ());
        double wallHeight = wallBounds[1] - wallBounds[0];
        double groundClearance = measureGroundClearanceBelow(level, p.getX(), sampleY, p.getZ());
        double minClimbHeight = isBrMatchClimb(p) ? WallMovementMath.MIN_BR_CLIMB_HEIGHT : WallMovementMath.MIN_LEDGE_HEIGHT;
        WallMovementMath.ApproachResult approach = WallMovementMath.classifyWallApproach(normalDot, wallHeight, minClimbHeight);
        boolean stagedBrHighSlide = !obliqueOnly && WallMovementMath.shouldStagePeekFirst(climbModeAllowed(p), wallHeight)
            && approach == WallMovementMath.ApproachResult.CLIMB_OR_PEEK;
        // 只要前方是夠高的垂直牆面就能貼牆滑行：不論牆頂有沒有空間、牆高落在哪一段
        // （攀爬／窺探已在呼叫端先試過，構不到才輪到這裡；牆太矮能直接跨過的不算）
        boolean anyVerticalWall = !obliqueOnly && wallHeight >= minClimbHeight;
        if (approach != WallMovementMath.ApproachResult.OBLIQUE_SLIDE && !stagedBrHighSlide && !anyVerticalWall) {
            return null;
        }
        if (WallMovementMath.isWallSlideHeight(wallHeight)) {
            if (obliqueOnly) return null;
            // 離地淨空放寬到 0.30：剛起跳、離地面還近時再按一次跳躍也要能貼牆
            if (sampleY > wallBounds[1] + WallMovementMath.SLIDE_TOP_ABOVE_TOLERANCE + 1.0e-6 || groundClearance < 0.30) {
                return null;
            }
        } else {
            // [AY-03] / v0.52.14：2+ 格高牆或斜角可攀牆進入貼牆滑行
            // 0.89.7：懸空的一小段牆（牆底離地比腳高，例如下面兩格空氣、上面一格方塊加半磚）：玩家身體（頭）已經碰到牆面 0.5 格以上就算貼著牆，
            // 否則腳在牆底以下永遠滑不起來；只放寬「腳要在牆底以上」這一條，牆高、離地淨空、面向角度的限制不變，AI 不套用
            boolean overhang = !isAi(p) && sampleY + p.getBbHeight() >= wallBounds[0] + 0.5;
            if (sampleY > wallBounds[1] + 0.25 || (sampleY < wallBounds[0] + 0.05 && !overhang) || groundClearance < 0.30) {
                return null;
            }
        }

        if (allowTolerance) {
            EdgeMemory mem = new EdgeMemory(wallPos.immutable(), true, wn, minX, maxX, minZ, maxZ, wallBounds[1], System.currentTimeMillis());
            if (level.isClientSide()) CLIENT_EDGE_MEMORY.put(p.getId(), mem);
            else SERVER_EDGE_MEMORY.put(p.getUUID(), mem);
        }

        double snapX = wn.normalX() != 0.0 ? (wn.normalX() < 0 ? minX - WallMovementMath.STANDARD_WALL_OFFSET : maxX + WallMovementMath.STANDARD_WALL_OFFSET) : p.getX();
        double snapZ = wn.normalZ() != 0.0 ? (wn.normalZ() < 0 ? minZ - WallMovementMath.STANDARD_WALL_OFFSET : maxZ + WallMovementMath.STANDARD_WALL_OFFSET) : p.getZ();
        double attached = WallSurface.attachmentDepth(level, faceCoord, (int) wn.normalX(), (int) wn.normalZ(), tangCoord,
            sampleY - SLIDE_ATTACHMENT_LOOKAHEAD, sampleY + p.getBbHeight());
        snapX += wn.normalX() * attached;
        snapZ += wn.normalZ() * attached;
        if (!level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(snapX, sampleY, snapZ).deflate(1.0E-4))) {
            snapX = p.getX();
            snapZ = p.getZ();
        }
        return new ClimbTarget(wallPos.immutable(), new Vec3(snapX, sampleY, snapZ), wn.inwardYaw(), KIND_SLIDE, WallMovementMath.PostClimbPose.NONE);
    }

    /** AW-02：掃描實體腳底至正下方實心方塊的垂直離地距離（格）。 */
    private static double measureGroundClearanceBelow(Level level, double x, double feetY, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int startY = Mth.floor(feetY);
        for (int by = startY; by >= startY - 4; by--) {
            BlockPos bp = new BlockPos(bx, by, bz);
            VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
            if (sh.isEmpty() || WallSurface.attachmentSide(level, bp) != null) continue;
            double top = by + sh.max(Direction.Axis.Y);
            if (top <= feetY + 0.05) {
                return Math.max(0.0, feetY - top);
            }
        }
        return 4.5;
    }

    /** 計算沿著玩家側裸露牆柱的 [wallBaseY, wallTopY]（避免將地面以下地基算入牆高）。 */
    private static double[] measureExposedWallBounds(Level level, BlockPos seedPos, VoxelShape seedShape, int stepX, int stepZ) {
        double baseY = seedPos.getY() + seedShape.min(Direction.Axis.Y);
        if (seedShape.min(Direction.Axis.Y) <= 0.05) {
            for (int dy = 1; dy <= 16; dy++) {
                BlockPos bp = seedPos.below(dy);
                BlockPos front = bp.offset(stepX, 0, stepZ);
                if (WallSurface.isFrontFloor(level, front)) break;
                VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
                if (sh.isEmpty() || sh.max(Direction.Axis.Y) < 0.95) break;
                baseY = bp.getY() + sh.min(Direction.Axis.Y);
                if (sh.min(Direction.Axis.Y) > 0.05) break;
            }
        }
        double topY = seedPos.getY() + seedShape.max(Direction.Axis.Y);
        if (seedShape.max(Direction.Axis.Y) >= 0.95) {
            AABB refBounds = seedShape.bounds();
            for (int dy = 1; dy <= 16; dy++) {
                BlockPos bp = seedPos.above(dy);
                VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
                if (sh.isEmpty() || sh.min(Direction.Axis.Y) > 0.05) break;
                AABB ub = sh.bounds();
                // [AX-06] 上方方塊若為內縮護欄／鐵欄杆／柵欄，立即中止合併，確保優先辨識前方實心牆緣
                if (WallMovementMath.isRecessedUpperAttachment(
                        refBounds.minX, refBounds.maxX, refBounds.minZ, refBounds.maxZ,
                        ub.minX, ub.maxX, ub.minZ, ub.maxZ, stepX, stepZ)) {
                    if (WallSurface.isFenceLayer(level, bp, stepX, stepZ)) continue; // 柵欄上面還有方塊：同一道牆
                    break;
                }
                topY = bp.getY() + sh.max(Direction.Axis.Y);
                if (sh.max(Direction.Axis.Y) < 0.95) break;
                refBounds = ub;
            }
        }
        return new double[] { baseY, topY };
    }

    private static double[] measureSlideSurfaceBounds(Level level, BlockPos seedPos, VoxelShape seedShape, int stepX, int stepZ) {
        AABB seed = seedShape.bounds();
        java.util.List<double[]> spans = new java.util.ArrayList<>();
        for (int dy = -1; dy >= -16; dy--) {
            BlockPos bp = seedPos.offset(0, dy, 0);
            BlockPos front = bp.offset(stepX, 0, stepZ);
            if (WallSurface.isFrontFloor(level, front)) break; // 前方是地面
            VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
            if (!sh.isEmpty()) spans.add(0, new double[] { bp.getY() + sh.min(Direction.Axis.Y), bp.getY() + sh.max(Direction.Axis.Y) });
        }
        for (int dy = 0; dy <= 16; dy++) {
            BlockPos bp = seedPos.above(dy);
            VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
            if (sh.isEmpty()) continue;
            AABB b = sh.bounds();
            if (dy > 0 && WallMovementMath.isRecessedUpperAttachment(seed.minX, seed.maxX, seed.minZ, seed.maxZ,
                    b.minX, b.maxX, b.minZ, b.maxZ, stepX, stepZ)
                    && !WallSurface.isFenceLayer(level, bp, stepX, stepZ)) break;
            spans.add(new double[] { bp.getY() + sh.min(Direction.Axis.Y), bp.getY() + sh.max(Direction.Axis.Y) });
        }
        double[] merged = WallMovementMath.mergeSlideSurface(spans, seedPos.getY() + seed.minY,
            WallMovementMath.SLIDE_SURFACE_MAX_GAP);
        return merged != null ? merged : measureExposedWallBounds(level, seedPos, seedShape, stepX, stepZ);
    }

    /** 滑行往下預看多遠的薄片附著物（格）。 */
    private static final double SLIDE_ATTACHMENT_LOOKAHEAD = 0.8;

    /** 滑行途中牆面下方有地板門等薄片：回傳這一 tick 該往外讓開多少，避免停在薄片上緣。 */
    private static double slideAttachmentPush(Player p, ClimbState s) {
        Level level = p.level();
        VoxelShape sh = level.getBlockState(s.wallPos).getCollisionShape(level, s.wallPos);
        if (sh.isEmpty()) return 0.0;
        AABB b = sh.bounds().move(s.wallPos);
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        int nx = (int) Math.round(wn.normalX()), nz = (int) Math.round(wn.normalZ());
        double face = nx != 0 ? (nx < 0 ? b.minX : b.maxX) : (nz < 0 ? b.minZ : b.maxZ);
        double depth = WallSurface.attachmentDepth(level, face, nx, nz, nx != 0 ? p.getZ() : p.getX(),
            p.getY() - Math.max(SLIDE_ATTACHMENT_LOOKAHEAD, -s.slideVy * 3.0), p.getY() + p.getBbHeight());
        double out = nx != 0 ? (p.getX() - face) * nx : (p.getZ() - face) * nz;
        return depth <= 0.0 ? 0.0 : Mth.clamp(WallMovementMath.STANDARD_WALL_OFFSET + depth - out, 0.0, 0.12);
    }

    private static double measureExposedWallHeight(Level level, BlockPos seedPos, VoxelShape seedShape, int stepX, int stepZ) {
        double[] b = measureExposedWallBounds(level, seedPos, seedShape, stepX, stepZ);
        return b[1] - b[0];
    }

    private static int kindOf(double wallHeight, int airTicks) {
        if (airTicks >= LONG_AIR_TICKS || wallHeight > 2.55) return KIND_HIGH;
        return wallHeight < 1.95 ? KIND_LOW : KIND_MID;
    }

    /** 目前所處動作種類（包含牆面動作與標準 3 格蹬牆跳動畫）。 */
    public static int kind(Player p) {
        if (p.level().isClientSide()) {
            ClimbState s = CLIENT_ACTIVE.get(p.getId());
            if (s != null) return s.kind;
            return CLIENT_JUMP_ANIM.containsKey(p.getId()) ? KIND_WALL_JUMP : KIND_MID;
        }
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s != null) return s.kind;
        return SERVER_JUMP_ANIM.containsKey(p.getUUID()) ? KIND_WALL_JUMP : KIND_MID;
    }

    private static boolean canStartBase(Player p) {
        return !p.onGround() && canStartPosture(p);
    }

    /** 除了「必須滯空」以外的起手條件。 */
    private static boolean canStartPosture(Player p) {
        if (com.provinggrounds.special.SpecialHooks.scaleOf(p) != 1f) return false; // 巨大化／縮小化：抓牆的高度都是用正常體型算的
        if (com.provinggrounds.special.ActionLock.lagged(p)) return false;
        if (p.isSpectator() || p.isPassenger() || p.isFallFlying() || p.isSleeping() || p.getAbilities().flying) return false;
        if (p.isInWater() || p.isInLava()) return false;
        if (PoseOverride.mustCrawl(p) || p.getPose() == Pose.SWIMMING) return false;
        if (p.level().isClientSide()) {
            if (p.isLocalPlayer() && com.provinggrounds.client.ClientDiveData.diving()) return false;
        } else {
            if (ProneManager.isMidairDiving(p) || BattleRoyaleMode.get().isAirborne(p.getUUID())) return false;
        }
        return true;
    }

    /** 是否正處於大逃殺實戰攀爬規則（大逃殺允許 > 1.05 格攀爬；大廳則是 >= 1.5 格攀爬、低於 1.5 格直接跳過）。 */
    private static boolean isBrMatchClimb(Player p) {
        if (p.level().isClientSide()) {
            java.util.function.Predicate<Player> brOnly = clientBrMatchAllowed;
            return brOnly != null && brOnly.test(p);
        }
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return br.isInPlay() && br.isAliveParticipant(p.getUUID());
    }

    /**
     * 完整翻爬：大逃殺存活參賽者（實戰規則）；不在任何進行中對局裡的人（大廳、已淘汰送回大廳、沒參賽者）也可以。
     * 團隊場地參賽者、旁觀者、BR 準備／跳傘中的人不行。創造模式一樣可以（飛行中由 canStartPosture 擋掉）。
     */
    /** 這個人現在能不能翻上去（供輸入端判斷：不能翻的模式掛邊時 W＋跳要直接放手）。 */
    public static boolean canMantleHere(Player p) { return climbModeAllowed(p); }

    private static boolean climbModeAllowed(Player p) {
        if (p.level().isClientSide()) {
            java.util.function.Predicate<Player> allowed = clientModeAllowed;
            return allowed != null && allowed.test(p);
        }
        if (p.isSpectator() || com.provinggrounds.modes.arena.ArenaManager.isParticipant(p.getUUID())) return false;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isParticipant(p.getUUID()) && br.isAliveParticipant(p.getUUID())) return isBrMatchClimb(p);
        return true;
    }

    /** 窺探全模式皆可啟用（包含大逃殺 2+ 格高牆先探頭再主動 W+Space 翻越）；創造模式也可以。 */
    private static boolean peekModeAllowed(Player p) {
        if (p.level().isClientSide()) {
            java.util.function.Predicate<Player> allowed = clientPeekAllowed;
            return allowed != null && allowed.test(p);
        }
        return true;
    }

    private static volatile @Nullable java.util.function.Predicate<Player> clientPeekAllowed;

    public static void setClientPeekAllowed(java.util.function.Predicate<Player> allowed) {
        clientPeekAllowed = allowed;
    }

    /** 客戶端：現在的模式能不能翻爬（由 ClientWallClimb 註冊，避免共用類別直接依賴客戶端類別）。 */
    private static volatile @Nullable java.util.function.Predicate<Player> clientModeAllowed;
    private static volatile @Nullable java.util.function.Predicate<Player> clientBrMatchAllowed;

    public static void setClientModeAllowed(java.util.function.Predicate<Player> allowed) {
        clientModeAllowed = allowed;
    }

    public static void setClientBrMatchAllowed(java.util.function.Predicate<Player> allowed) {
        clientBrMatchAllowed = allowed;
    }

    /** 先垂直拉起超過牆頂、後半段再平滑向前跨上平台，確保碰撞箱絕不會擦到前方牆面造成抖動。 */
    public static Vec3 interpolatePos(Vec3 start, Vec3 target, float t) {
        float c = Mth.clamp(t, 0.0f, 1.0f);
        float upT = Mth.clamp(c / 0.60f, 0.0f, 1.0f);
        float easeY = upT * upT * (3.0f - 2.0f * upT);
        float fwdT = Mth.clamp((c - 0.56f) / 0.44f, 0.0f, 1.0f);
        float easeXZ = fwdT * fwdT * (3.0f - 2.0f * fwdT);
        return new Vec3(
            Mth.lerp(easeXZ, start.x, target.x),
            Mth.lerp(easeY, start.y, target.y),
            Mth.lerp(easeXZ, start.z, target.z)
        );
    }

    /** 窺探／貼牆滑行起手時，第三人稱手臂由持槍姿勢過渡到身法姿勢的比例（0..1，0.15 秒）。 */
    public static float maneuverBlend(Player p, float partialTick) {
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null || !(s.peek() || s.slide())) return 1.0f;
        float tAbs = p.level().isClientSide() ? (s.tick + partialTick) : s.tick;
        return Mth.clamp(tAbs / (float) STOW_TICKS, 0.0f, 1.0f);
    }

    /** 收起手上物品的進度（0 = 剛開始，1 = 已收好；未持有物品或不在攀爬時回傳 0）。 */
    public static float stowProgress(Player p, float partialTick) {
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null || s.stowTicks <= 0) return 0.0f;
        float tAbs = p.level().isClientSide() ? (s.tick + partialTick) : s.tick;
        return Mth.clamp(tAbs / (float) s.stowTicks, 0.0f, 1.0f);
    }

    /** 雙手是否已完成收起物品並騰出牆面動作或蹬牆跳推牆（第一／三人稱隱藏手持物品）。 */
    public static boolean isHandsStowed(Player p, float partialTick) {
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return isJumpPushing(p);
        if (s.stowTicks <= 0) return true;
        float tAbs = p.level().isClientSide() ? (s.tick + partialTick) : s.tick;
        return tAbs >= s.stowTicks;
    }

    public static boolean isHandsStowed(Player p) {
        return isHandsStowed(p, 0.0f);
    }

    /** 處於窺探／攀爬／貼牆滑行時回傳基準垂直朝牆中心 Yaw（供 145° 廣角視角鎖使用；否則回傳 Float.NaN）。 */
    public static float climbBaseYaw(Player p) {
        if (!p.level().isClientSide()) return Float.NaN;
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        return (s != null && s.local) ? s.yaw : Float.NaN;
    }

    /** 客戶端任意玩家攀爬時鎖定的身體朝向（未攀爬回傳 Float.NaN）。 */
    public static float climbBodyYaw(Player p) {
        if (!p.level().isClientSide()) return Float.NaN;
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        return s != null ? s.yaw : Float.NaN;
    }

    /** 目前動作動畫進度（0 = 未執行；(0, 1] = 窺探／攀爬／貼牆滑行／蹬牆跳推牆進度）。 */
    public static float progress(Player p, float partialTick) {
        if (p.level().isClientSide()) {
            ClimbState s = CLIENT_ACTIVE.get(p.getId());
            if (s != null && s.duration > 0) {
                if (s.peek()) return PEEK_POSE;
                if (s.slide()) return SLIDE_POSE;
                float climbTick = (s.tick + partialTick) - s.stowTicks;
                if (climbTick <= 0.0f) return 0.0f;
                return Mth.clamp(climbTick / (float) s.duration, 0.0f, 1.0f);
            }
            JumpAnimState ja = CLIENT_JUMP_ANIM.get(p.getId());
            if (ja != null && ja.duration > 0) {
                return Mth.clamp((ja.tick + partialTick) / (float) ja.duration, 0.0f, 1.0f);
            }
            return 0.0f;
        }
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s != null && s.duration > 0) {
            if (s.peek()) return PEEK_POSE;
            if (s.slide()) return SLIDE_POSE;
            int climbTick = s.tick - s.stowTicks;
            if (climbTick <= 0) return 0.0f;
            return Mth.clamp(climbTick / (float) s.duration, 0.0f, 1.0f);
        }
        JumpAnimState ja = SERVER_JUMP_ANIM.get(p.getUUID());
        if (ja != null && ja.duration > 0) {
            return Mth.clamp(ja.tick / (float) ja.duration, 0.0f, 1.0f);
        }
        return 0.0f;
    }

    // ── 伺服器端權威狀態與廣播（不再每 tick 強行 teleport 覆寫位置，避免與客戶端封包互扯）──

    public static void startServer(ServerPlayer p, BlockPos clientWall, float yaw) {
        BlockPos wallPos = p.level().isLoaded(clientWall) ? com.provinggrounds.lift.Lifts.remapLedge(p.level(), clientWall) : clientWall;
        ClimbState existing = SERVER_ACTIVE.get(p.getUUID());
        if (!isAi(p) && (existing == null || existing.slide())) {
            // 客戶端已掛在牆緣按翻越，但伺服器沒登記到窺探：位置吻合就按窺探接續，不可回絕而卡死
            ClimbTarget hang = adoptableHang(p, wallPos, WallMovementMath.HANG_SETTLED_TOLERANCE);
            if (hang != null) {
                existing = new ClimbState(hang.wallPos(), p.position(), hang.targetPos(), hang.yaw(),
                    0, PEEK_TICKS, false, KIND_PEEK, WallMovementMath.PostClimbPose.NONE);
            }
        }
        boolean fromPeek = existing != null && existing.peek();
        if ((existing != null && !fromPeek) || isFreeFallLocked(p)) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_PEEK));
            return;
        }
        if (!climbModeAllowed(p)) { // 非大逃殺模式：直接進入窺探（AT-01）
            if (!startPeekServer(p, wallPos, yaw)) {
                PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_PEEK));
            }
            return;
        }
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos)) return;
        ClimbTarget low = fromPeek || !Float.isFinite(yaw) ? null
            : lowGapAt(p, wallPos, -Math.sin(Math.toRadians(yaw)), Math.cos(Math.toRadians(yaw)), false);
        if ((low == null && !canStartBase(p)) || !Float.isFinite(yaw)) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_MID));
            return;
        }
        long now = level.getGameTime();
        Long cd = SERVER_COOLDOWN.get(p.getUUID());
        if (!fromPeek && cd != null && now < cd) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_MID));
            return;
        }

        double dx = p.getX() - (wallPos.getX() + 0.5);
        double dz = p.getZ() - (wallPos.getZ() + 0.5);
        if (dx * dx + dz * dz > 1.85 * 1.85) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_MID));
            return;
        }

        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        ClimbTarget target = fromPeek ? mantleFromPeek(p, existing) : null;
        if (target == null && !p.onGround()) {
            target = computeSweptTarget(p, wallPos, fx, fz, takeoffGroundY(p), false, fromPeek || isAi(p));
        }
        if (target == null) target = low;
        if (target == null) {
            target = computeSweptTarget(p, wallPos, fx, fz, takeoffGroundY(p), true, false);
        }
        if (target == null) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_MID));
            return;
        }
        if (fromPeek) SERVER_ACTIVE.remove(p.getUUID());
        if (target.kind() == KIND_PEEK) { // AT-02 第一段：大逃殺牆頂淨空 0.5 (<1.0) 或高牆分階段窺探
            launchServerPeek(p, target);
            return;
        }
        launchServerClimb(p, target, fromPeek);
    }

    private static void launchServerClimb(ServerPlayer p, ClimbTarget target) {
        launchServerClimb(p, target, false);
    }

    private static void launchServerClimb(ServerPlayer p, ClimbTarget target, boolean fromPeek) {
        ServerLevel level = p.serverLevel();
        clearPostClimbCrouch(p);
        int stow = !fromPeek && hasHeldItem(p) ? STOW_TICKS : 0;
        p.stopUsingItem();
        GunCompat.cancelGunAction(p);

        Vec3 start = computeSafeInitialStart(p, target);
        int duration = DURATIONS[target.kind()];
        ClimbState state = new ClimbState(target.wallPos(), start, target.targetPos(), target.yaw(),
            stow, duration, false, target.kind(), target.postPose());
        state.stairPath = level.getBlockState(target.wallPos()).getBlock() instanceof StairBlock;
        state.lift = liftAt(p, target.wallPos());
        state.sideFirst = needsSideFirst(p, state);
        SERVER_ACTIVE.put(p.getUUID(), state);
        if (!isAi(p) && lowPoseDue(p, state, SERVER_LOW_POSE_LOOKAHEAD)) { // 頭頂很低時第一步就會撞到，不能等到下一 tick
            state.lowPoseEntered = true;
            applyServerPostClimbPose(p, state.postPose);
        }
        SERVER_JUMP_FLIGHT.remove(p.getUUID());
        SERVER_JUMP_ANIM.remove(p.getUUID());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0f;
        com.provinggrounds.modes.br.ai.AISoundEventBus.noise(p, p.position());

        if (stow == 0) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.6f, 1.15f);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.LADDER_STEP, SoundSource.PLAYERS, 0.5f, 1.25f);
        }
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, target.targetPos(), target.yaw(), stow, duration, target.kind()));
    }

    /** [AY-02] 伺服器端處理貼牆滑行過程遇到牆緣開口（玩家一律轉窺探）。 */
    public static void convertSlideServer(ServerPlayer p, BlockPos clientLedge, float yaw) {
        BlockPos ledgePos = p.level().isLoaded(clientLedge) ? com.provinggrounds.lift.Lifts.remapLedge(p.level(), clientLedge) : clientLedge;
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null || !s.slide() || !canStartBase(p)) return;
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(ledgePos)) return;
        double dx = p.getX() - (ledgePos.getX() + 0.5);
        double dz = p.getZ() - (ledgePos.getZ() + 0.5);
        if (dx * dx + dz * dz > 2.25 * 2.25) return;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        ClimbTarget target = buildSlideOpeningAtPos(p, s, ledgePos, -wn.normalX(), -wn.normalZ());
        if (target == null) { // 客戶端是依牆面方向找到半格縫的，這裡也用牆面方向驗證
            target = computeStairGapAtSample(p, ledgePos, p.getY(), -wn.normalX(), -wn.normalZ(), takeoffGroundY(p), true);
        }
        if (target == null) {
            double rad = Math.toRadians(yaw);
            target = computeSweptTarget(p, ledgePos, -Math.sin(rad), Math.cos(rad), takeoffGroundY(p), true, false);
        }
        // 客戶端已經停在窺探：伺服器不可留在滑行狀態，否則之後的翻越會被回絕
        if (target == null) target = adoptableHang(p, ledgePos, WallMovementMath.HANG_ENTRY_TOLERANCE);
        if (target == null) return;
        SERVER_ACTIVE.remove(p.getUUID());
        if (target.kind() == KIND_PEEK) {
            launchServerPeek(p, target);
        } else {
            launchServerClimb(p, target);
        }
    }

    /** 客戶端抓住牆緣進入窺探：伺服器同步登記（含蹬牆跳、滑行後接上來的情況）。 */
    public static void startPeekFromClient(ServerPlayer p, BlockPos clientWall, float yaw) {
        BlockPos wallPos = p.level().isLoaded(clientWall) ? com.provinggrounds.lift.Lifts.remapLedge(p.level(), clientWall) : clientWall;
        ClimbState existing = SERVER_ACTIVE.get(p.getUUID());
        if (existing != null && !existing.slide()) return;
        if (!Float.isFinite(yaw) || !p.level().isLoaded(wallPos)) return;
        ClimbTarget target = null;
        if (existing == null && canStartBase(p) && !isFreeFallLocked(p) && peekModeAllowed(p)) {
            double rad = Math.toRadians(yaw);
            double dx = p.getX() - (wallPos.getX() + 0.5);
            double dz = p.getZ() - (wallPos.getZ() + 0.5);
            if (dx * dx + dz * dz <= 1.85 * 1.85) {
                target = computeSweptTarget(p, wallPos, -Math.sin(rad), Math.cos(rad), takeoffGroundY(p), true, false);
            }
        }
        if (target == null) target = adoptableHang(p, wallPos, WallMovementMath.HANG_ENTRY_TOLERANCE);
        if (target == null) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_PEEK));
            return;
        }
        SERVER_ACTIVE.remove(p.getUUID());
        launchServerPeek(p, target);
    }

    /** 伺服器依實際方塊重算掛點；僅限滑行／蹬牆跳中且位置吻合時回傳。 */
    @Nullable
    private static ClimbTarget adoptableHang(ServerPlayer p, BlockPos wallPos, double tolerance) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        boolean sliding = s != null && s.slide();
        boolean jumping = SERVER_JUMP_FLIGHT.containsKey(p.getUUID());
        if ((!sliding && !jumping) || !canStartBase(p) || isFreeFallLocked(p) || !peekModeAllowed(p)) return null;
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos) || isLeaf(level.getBlockState(wallPos))) return null;
        VoxelShape shape = wallShape(p, wallPos);
        if (shape.isEmpty()) return null;
        AABB sb = shape.bounds().move(wallPos);
        WallMovementMath.WallNormal wn = WallMovementMath.resolveWallNormal(p.getX(), p.getZ(), sb.minX, sb.maxX, sb.minZ, sb.maxZ);
        ClimbTarget hang = buildPeekTarget(p, wallPos, new Ledge(sb.maxY, WallMovementMath.MIN_LEDGE_HEIGHT,
            sb.minX, sb.maxX, sb.minZ, sb.maxZ, 0.31, wn));
        if (hang == null) return null;
        Vec3 d = hang.targetPos().subtract(p.position());
        return WallMovementMath.canAdoptClientHang(sliding, jumping, d.x, d.y, d.z, tolerance) ? hang : null;
    }

    /** 不能當牆來攀爬或窺探的方塊：原版樹葉（人走得進去）、迷宮樹葉、山吹城的光滑岩壁與城牆。 */
    private static boolean isLeaf(BlockState st) {
        return st.is(net.minecraft.tags.BlockTags.LEAVES) || st.getBlock() instanceof com.provinggrounds.block.MazeLeavesBlock
            || com.provinggrounds.block.CastleBlocks.unclimbable(st);
    }

    private static boolean startPeekServer(ServerPlayer p, BlockPos wallPos, float yaw) {
        if (!canStartBase(p) || isFreeFallLocked(p) || !peekModeAllowed(p) || !Float.isFinite(yaw)) return false;
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos)) return false;
        Long cd = SERVER_COOLDOWN.get(p.getUUID());
        if (cd != null && level.getGameTime() < cd) return false;
        double dx = p.getX() - (wallPos.getX() + 0.5);
        double dz = p.getZ() - (wallPos.getZ() + 0.5);
        if (dx * dx + dz * dz > 1.85 * 1.85) return false;
        double rad = Math.toRadians(yaw);
        ClimbTarget target = computeSweptTarget(p, wallPos, -Math.sin(rad), Math.cos(rad), takeoffGroundY(p), true, false);
        if (target == null) return false;
        launchServerPeek(p, target);
        return true;
    }

    /** AW-02：伺服器端驗證啟動點時亦支援兩 tick（v_y < -0.25）與前後寬容掃描。 */
    @Nullable
    private static ClimbTarget computeSweptTarget(ServerPlayer p, BlockPos wallPos, double fx, double fz,
                                                    double groundY, boolean peekOnly, boolean allowStagedHighBrVault) {
        boolean allowTol = isToleranceAllowed(p);
        double[] ySamples = WallMovementMath.sweptVerticalSamples(prevYOf(p), p.getY(), p.getDeltaMovement().y);
        for (double sy : ySamples) {
            ClimbTarget target = peekOnly
                ? computePeekAtSample(p, wallPos, sy, fx, fz, groundY, allowTol)
                : computeLandingAtSample(p, wallPos, sy, fx, fz, groundY, allowTol, allowStagedHighBrVault);
            if (target != null) return target;
        }
        if (peekOnly && !isAi(p)) {
            for (double sy : ySamples) {
                ClimbTarget gap = computeStairGapAtSample(p, wallPos, sy, fx, fz, groundY, allowTol);
                if (gap != null) return gap;
            }
        }
        return null;
    }

    private static void launchServerPeek(ServerPlayer p, ClimbTarget target) {
        clearPostClimbCrouch(p);
        ServerLevel level = p.serverLevel();
        p.stopUsingItem();
        GunCompat.cancelGunAction(p);
        Vec3 start = computeSafeInitialStart(p, target);
        ClimbState hang = new ClimbState(target.wallPos(), start, target.targetPos(), target.yaw(),
            0, PEEK_TICKS, false, KIND_PEEK, WallMovementMath.PostClimbPose.NONE);
        hang.lift = liftAt(p, target.wallPos());
        SERVER_ACTIVE.put(p.getUUID(), hang);
        SERVER_JUMP_FLIGHT.remove(p.getUUID());
        SERVER_JUMP_ANIM.remove(p.getUUID());
        if (!target.stairGap()) SERVER_JUMP_CHAIN.remove(p.getUUID()); // 抓到牆緣＝抵達合法高處節點：解除同牆蹬牆限制與冷卻
        SERVER_COOLDOWN.remove(p.getUUID());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0f;
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.6f, 1.15f);
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, target.targetPos(), target.yaw(), 0, PEEK_TICKS, KIND_PEEK));
    }

    /** AT-03：伺服器端驗證並啟動貼牆滑行（牆高 >= 3.5 格、非飛撲、非自由落體鎖定中）。 */
    public static void startSlideServer(ServerPlayer p, BlockPos wallPos, float yaw) {
        if (SERVER_ACTIVE.containsKey(p.getUUID()) || isFreeFallLocked(p) || !canStartBase(p) || !Float.isFinite(yaw)) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_SLIDE));
            return;
        }
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos)) return;
        Long cd = SERVER_COOLDOWN.get(p.getUUID());
        if (cd != null && level.getGameTime() < cd) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_SLIDE));
            return;
        }
        double dx = p.getX() - (wallPos.getX() + 0.5);
        double dz = p.getZ() - (wallPos.getZ() + 0.5);
        if (dx * dx + dz * dz > 1.85 * 1.85) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_SLIDE));
            return;
        }
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        boolean allowTol = isToleranceAllowed(p);
        ClimbTarget target = null;
        for (double sy : WallMovementMath.sweptVerticalSamples(prevYOf(p), p.getY(), p.getDeltaMovement().y)) {
            target = computeSlideTargetAtSample(p, wallPos, sy, fx, fz, allowTol, false);
            if (target == null) {
                target = computeSlideTargetAtSample(p, wallPos, sy, fx, fz, allowTol, true);
            }
            if (target != null) break;
        }
        if (target == null) {
            PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_SLIDE));
            return;
        }
        clearPostClimbCrouch(p);
        p.stopUsingItem();
        GunCompat.cancelGunAction(p);
        Vec3 start = p.position();
        SERVER_ACTIVE.put(p.getUUID(), new ClimbState(wallPos.immutable(), start, target.targetPos(), target.yaw(),
            0, SLIDE_TICKS, false, KIND_SLIDE, WallMovementMath.PostClimbPose.NONE, p.getDeltaMovement().y));
        SERVER_JUMP_FLIGHT.remove(p.getUUID());
        SERVER_JUMP_ANIM.remove(p.getUUID());
        p.fallDistance = 0.0f;
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.5f, 0.95f);
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, target.targetPos(), target.yaw(), 0, SLIDE_TICKS, KIND_SLIDE));
    }

    /** [AY-05] 窺探、攀爬（未完成前）或貼牆滑行中按空白鍵垂直鬆手（設定自由落體鎖定直到落地／入水／抓梯子，並抑制寬容吸附 15 ticks）。 */
    public static void dropWithFreeFallLock(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s != null) {
            SERVER_FREE_FALL_LOCKED.add(p.getUUID());
            SERVER_TOLERANCE_SUPPRESS_UNTIL.put(p.getUUID(),
                p.level().getGameTime() + WallMovementMath.RELEASE_TOLERANCE_COOLDOWN_TICKS);
            cancelServerImpl(p);
        }
    }

    /** 貼牆滑行因落地或離開牆面自然結束（不進入自由落體鎖定）。 */
    public static void endSlideClean(ServerPlayer p) {
        if (isSliding(p)) cancelServerImpl(p);
    }

    /** 結束窺探（狀態改變／管理結束）；沒在窺探就不做事。 */
    public static void endPeek(ServerPlayer p) {
        if (isPeeking(p)) cancelServerImpl(p);
    }

    /** 對局開始／結束：所有人的窺探／滑行／蹬牆跳／自由落體鎖與寬容暫存當下清掉。 */
    public static void endAllPeeks(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            endPeek(sp);
            endSlideClean(sp);
            clearServerTransientState(sp.getUUID());
        }
    }

    private static void clearServerTransientState(UUID id) {
        SERVER_FREE_FALL_LOCKED.remove(id);
        SERVER_POST_CROUCH_UNTIL.remove(id);
        SERVER_JUMP_FLIGHT.remove(id);
        SERVER_JUMP_ANIM.remove(id);
        SERVER_JUMP_CHAIN.remove(id);
        SERVER_WALL_NODE_Y.remove(id);
        SERVER_PREV_Y.remove(id);
        SERVER_TOLERANCE_SUPPRESS_UNTIL.remove(id);
        SERVER_EDGE_MEMORY.remove(id);
    }

    /** [AT-04] / [AY-04] / v0.52.14：執行含連續衰減上限（1.0 -> 0.9 -> 0.8 -> 0.7 -> 0.6，最多 5 次；切換 > 60° 牆體重置）的蹬牆跳。 */
    public static boolean startWallJumpServer(ServerPlayer p, float lookYaw, float strafe, float fwd) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null || !Float.isFinite(lookYaw) || !Float.isFinite(strafe) || !Float.isFinite(fwd)) return false;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        JumpChain prev = SERVER_JUMP_CHAIN.get(p.getUUID());
        double scale = prev == null
            ? 1.0
            : WallMovementMath.resolveDecayedWallJumpScale(prev.count(), prev.nx(), prev.nz(), wn.normalX(), wn.normalZ());
        if (scale <= 0.0) return false;

        SERVER_ACTIVE.remove(p.getUUID());
        boolean resetChain = prev == null || (prev.nx() * wn.normalX() + prev.nz() * wn.normalZ()) < WallMovementMath.WALL_JUMP_CHAIN_RESET_DOT - 1.0e-6;
        SERVER_JUMP_CHAIN.put(p.getUUID(), new JumpChain(resetChain ? 1 : prev.count() + 1, wn.normalX(), wn.normalZ()));

        ServerLevel level = p.serverLevel();
        WallMovementMath.HorizontalDir vel = s.peek()
            ? WallMovementMath.resolvePeekWallJumpVelocity(lookYaw, strafe, fwd, wn.normalX(), wn.normalZ())
            : WallMovementMath.resolveWallJumpVelocity(lookYaw, strafe, fwd, wn.normalX(), wn.normalZ());

        double vx = vel.x() * scale;
        double vz = vel.z() * scale;
        double vy = WallMovementMath.wallJumpInitialVyForScale(scale);
        double vLen = Math.hypot(vx, vz);
        double dirX = vLen > 1.0e-6 ? vx / vLen : wn.normalX();
        double dirZ = vLen > 1.0e-6 ? vz / vLen : wn.normalZ();
        clearPostClimbCrouch(p);
        SERVER_FREE_FALL_LOCKED.remove(p.getUUID());
        SERVER_COOLDOWN.remove(p.getUUID());
        SERVER_WALL_NODE_Y.put(p.getUUID(), p.getY());
        SERVER_JUMP_FLIGHT.put(p.getUUID(), new WallJumpFlight(s.wallPos, vx, vz));
        SERVER_JUMP_ANIM.put(p.getUUID(), new JumpAnimState(s.yaw, WALL_JUMP_ANIM_TICKS));
        p.setDeltaMovement(vx, vy, vz);
        p.fallDistance = 0.0f;

        level.playSound(null, p.getX(), p.getY(), p.getZ(),
            SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.55f, 1.15f);
        Vec3 start = p.position();
        Vec3 targetHint = start.add(dirX * (WallMovementMath.WALL_JUMP_TARGET_DISTANCE * scale),
            WallMovementMath.WALL_JUMP_TARGET_HEIGHT * scale, dirZ * (WallMovementMath.WALL_JUMP_TARGET_DISTANCE * scale));
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, targetHint, s.yaw, 0, WALL_JUMP_ANIM_TICKS, KIND_WALL_JUMP));
        return true;
    }

    /** AT-05：高難度 AI 觸發蹬牆跳（[惡夢]／[強] 連段用），回傳此次彈出方向；未觸發回傳 null。 */
    @Nullable
    public static Vec3 triggerAiWallJump(ServerPlayer ai, float lookYaw, float strafe, float fwd) {
        if (!startWallJumpServer(ai, lookYaw, strafe, fwd)) return null;
        WallJumpFlight jf = SERVER_JUMP_FLIGHT.get(ai.getUUID());
        if (jf == null) return null;
        double len = Math.hypot(jf.vx, jf.vz);
        return len > 1.0e-6 ? new Vec3(jf.vx / len, 0.0, jf.vz / len) : null;
    }

    /** AI 查詢用：目前是否處於攀爬／窺探（不含貼牆滑行）與已持續 tick。 */
    public static int serverActiveTick(Player p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        return s != null ? s.tick : -1;
    }

    /** AI 用：目前掛著的牆的朝向（面朝牆內）；沒在做身法就回傳自己的朝向。 */
    public static float serverWallYaw(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        return s != null ? s.yaw : p.getYRot();
    }

    /** AI 用：這次翻爬的落腳點；沒在翻爬回傳 null。 */
    @Nullable
    public static Vec3 serverClimbTarget(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        return s != null && !s.peek() && !s.slide() ? s.targetPos : null;
    }

    /** AT-04 → AT-05：滯空蹬牆跳期間銜接飛撲時，立刻結束蹬牆跳狀態與推牆動畫。 */
    public static void onEnterDiveServer(ServerPlayer p) {
        SERVER_JUMP_FLIGHT.remove(p.getUUID());
        if (SERVER_JUMP_ANIM.remove(p.getUUID()) != null) {
            PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), p.getYRot(), 0, 0, KIND_WALL_JUMP));
        }
    }

    private static boolean peekStillAllowed(ServerPlayer p) {
        return climbModeAllowed(p) || peekModeAllowed(p);
    }

    private static void tickPeek(ServerPlayer p, ClimbState s) {
        p.fallDistance = 0.0f;
        if (p.isUsingItem()) p.stopUsingItem();
        s.tick++;
        if (s.tick >= PEEK_TICKS) {
            SERVER_FREE_FALL_LOCKED.add(p.getUUID());
            cancelServerImpl(p);
            return;
        }
        if (p instanceof com.provinggrounds.modes.br.ai.AiPlayer) {
            Vec3 pos = s.peekPos();
            p.setPos(pos.x, pos.y, pos.z);
        }
        p.setDeltaMovement(Vec3.ZERO);
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || p.isInWater() || PoseOverride.mustCrawl(p)
            || (!peekStillAllowed(p) && !(p instanceof com.provinggrounds.modes.br.ai.AiPlayer))
            || p.position().distanceToSqr(s.peekPos()) > 3.5 * 3.5) {
            cancelServerImpl(p);
        }
    }

    private static void tickSlide(ServerPlayer p, ClimbState s) {
        p.fallDistance = 0.0f;
        if (p.isUsingItem()) p.stopUsingItem();
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || (p.onGround() && s.tick >= 6) || p.isInWater() || p.onClimbable()
            || PoseOverride.mustCrawl(p) || ProneManager.isMidairDiving(p)) {
            cancelServerImpl(p);
            return;
        }
        s.slideVy = WallMovementMath.stepWallSlideVerticalVelocity(s.slideVy);
        s.tick++;
        if (p instanceof com.provinggrounds.modes.br.ai.AiPlayer) {
            if (s.tick <= WallMovementMath.SMOOTH_WALL_SNAP_TICKS) {
                Vec3 snap = s.peekPos();
                p.setPos(snap.x, p.getY(), snap.z);
            }
            WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
            double push = slideAttachmentPush(p, s);
            p.setDeltaMovement(wn.normalX() * push, s.slideVy, wn.normalZ() * push);
            ClimbTarget opening = findSlideOpeningTarget(p, s);
            if (opening != null) {
                SERVER_ACTIVE.remove(p.getUUID());
                if (opening.kind() == KIND_PEEK) launchServerPeek(p, opening);
                else launchServerClimb(p, opening);
                return;
            }
        }
        emitWallSlideFeedback(p, s);
        if (s.tick >= SLIDE_TICKS) {
            SERVER_FREE_FALL_LOCKED.add(p.getUUID());
            cancelServerImpl(p);
        }
    }

    /** AV-01：貼牆滑行摩擦粒子（高速階段密度 1.5x）與動態音高（1.05 → 0.90 收斂）。 */
    private static void emitWallSlideFeedback(ServerPlayer p, ClimbState s) {
        ServerLevel level = p.serverLevel();
        BlockPos faceBlock = BlockPos.containing(s.wallPos.getX() + 0.5, p.getY() + 1.1, s.wallPos.getZ() + 0.5);
        BlockState wallState = level.getBlockState(faceBlock);
        if (wallState.isAir()) wallState = level.getBlockState(s.wallPos);
        if (!wallState.isAir() && s.tick % 2 == 0) {
            int count = WallMovementMath.wallSlideParticleCount(s.slideVy);
            double rad = Math.toRadians(s.yaw);
            double px = p.getX() - Math.sin(rad) * 0.28;
            double pz = p.getZ() + Math.cos(rad) * 0.28;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, wallState),
                px, p.getY() + 1.0, pz, count, 0.08, 0.20, 0.08, 0.04);
        }
        if (s.tick % 4 == 0) {
            float pitch = WallMovementMath.wallSlideSoundPitch(s.slideVy);
            float volume = WallMovementMath.isWallSlideHighSpeed(s.slideVy) ? 0.42f : 0.26f;
            level.playSound(null, p.getX(), p.getY() + 1.0, p.getZ(),
                wallState.isAir() ? SoundEvents.STONE_STEP : wallState.getSoundType().getStepSound(),
                SoundSource.PLAYERS, volume, pitch);
        }
    }

    /** 窺探中受擊不掉落。 */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onPeekKnockback(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        if (!event.getEntity().level().isClientSide() && isPeeking(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            endPeek(p);
            endSlideClean(p);
            clearServerTransientState(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            endPeek(p);
            endSlideClean(p);
            clearServerTransientState(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            endPeek(p);
            endSlideClean(p);
            clearServerTransientState(p.getUUID());
        }
    }

    /** 伺服器端：玩家於攀爬中按後退／左／右主動取消攀爬，立即結束鎖定並通知所有客戶端恢復姿勢。 */
    public static void cancelServer(ServerPlayer p) {
        cancelServerImpl(p);
    }

    /** Z-03：玩家按 A/S/D 取消攀爬（封包路徑）——取消成功後給 12 tick 的 +100% 衝刺（大逃殺限定，翻爬本來就只有大逃殺能用）。 */
    public static void cancelServerByInput(ServerPlayer p) {
        boolean peek = isPeeking(p); // 計畫書 AO：窺探按後／左／右＝同一套衝刺
        if (!cancelServerImpl(p)) return;
        DiveLock.startDash(p); // 計畫書 AP-10／AP-11：衝刺滯空不能用武器、水平速度封頂
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!peek && (!br.isInPlay() || !br.isAliveParticipant(p.getUUID()))) return;
        SERVER_DASH_UNTIL.put(p.getUUID(), p.level().getGameTime() + DASH_TICKS);
        com.provinggrounds.modes.br.BRMovement.applyDash(p);
    }

    /** 清除衝刺（對局結束、死亡、登出、到期）。 */
    public static void clearDash(ServerPlayer p) {
        if (SERVER_DASH_UNTIL.remove(p.getUUID()) != null) com.provinggrounds.modes.br.BRMovement.removeDash(p);
    }

    /** 整場結束：所有人的衝刺一律清掉。 */
    public static void clearAllDash(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) clearDash(sp);
        SERVER_DASH_UNTIL.clear();
    }

    private static boolean cancelServerImpl(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.remove(p.getUUID());
        if (s == null) return false;
        ServerLevel level = p.serverLevel();
        int cdTicks = s.peek() ? PEEK_COOLDOWN_TICKS : s.slide() ? SLIDE_COOLDOWN_TICKS : COOLDOWN_TICKS;
        SERVER_COOLDOWN.put(p.getUUID(), level.getGameTime() + cdTicks);
        p.fallDistance = 0.0f;
        if (!s.peek() && !s.slide()) MeleeDrawSpeed.restartDraw(p);
        level.playSound(null, p.getX(), p.getY(), p.getZ(),
            SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.45f, 0.9f);
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), s.yaw, 0, 0, s.kind));
        return true;
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player any = event.player;
        clearFreeFallIfLanded(any);
        if (any.onGround()) {
            if (any.level().isClientSide()) CLIENT_GROUND_Y.put(any.getId(), any.getY());
            else SERVER_GROUND_Y.put(any.getUUID(), any.getY());
        }
        boolean grounded = any.onGround() || any.isInWater() || any.getAbilities().flying; // 滯空計時（高牆動作判定）
        if (any.level().isClientSide()) {
            CLIENT_AIR.merge(any.getId(), 1, (a, b) -> grounded ? 0 : a + b);
            CLIENT_PREV_Y.put(any.getId(), any.getY());
        } else {
            SERVER_AIR.merge(any.getUUID(), 1, (a, b) -> grounded ? 0 : a + b);
            SERVER_PREV_Y.put(any.getUUID(), any.getY());
        }
        if (!(any instanceof ServerPlayer p)) return;
        Long crouchUntil = SERVER_POST_CROUCH_UNTIL.get(p.getUUID());
        if (crouchUntil != null && (p.level().getGameTime() >= crouchUntil || p.isDeadOrDying() || p.isSprinting())) {
            SERVER_POST_CROUCH_UNTIL.remove(p.getUUID());
        }
        tickServerJump(p);
        Long dashUntil = SERVER_DASH_UNTIL.get(p.getUUID());
        if (dashUntil != null) {
            BattleRoyaleMode br = BattleRoyaleMode.get();
            if (p.level().getGameTime() >= dashUntil || p.isDeadOrDying() || p.isSpectator()
                || (br.isInPlay() && !br.isAliveParticipant(p.getUUID()))) clearDash(p);
        }
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return;
        if (s.peek()) {
            tickPeek(p, s);
            return;
        }
        if (s.slide()) {
            tickSlide(p, s);
            return;
        }

        ServerLevel level = p.serverLevel();
        p.fallDistance = 0.0f;
        if (p.isUsingItem()) p.stopUsingItem();

        if (p.isDeadOrDying()) {
            SERVER_ACTIVE.remove(p.getUUID());
            PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), s.yaw, 0, 0, s.kind));
            return;
        }

        s.tick++;
        // 伺服器要比客戶端早縮小碰撞箱，客戶端送來的位置才不會被判成卡進方塊
        if (!s.lowPoseEntered && lowPoseDue(p, s, SERVER_LOW_POSE_LOOKAHEAD)) {
            s.lowPoseEntered = true;
            applyServerPostClimbPose(p, s.postPose);
        }
        float frac = Mth.clamp(Math.max(0, s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
        Vec3 expected = s.pathPos(frac);
        if (p.position().distanceToSqr(expected) > 3.0 * 3.0) {
            SERVER_ACTIVE.remove(p.getUUID());
            PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), s.yaw, 0, 0, s.kind));
            return;
        }

        if (s.stowTicks > 0 && s.tick == s.stowTicks + 1) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.6f, 1.15f);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.LADDER_STEP, SoundSource.PLAYERS, 0.5f, 1.25f);
        }

        if (s.tick >= s.totalTicks()) {
            SERVER_ACTIVE.remove(p.getUUID());
            SERVER_COOLDOWN.put(p.getUUID(), level.getGameTime() + COOLDOWN_TICKS);
            applyServerPostClimbPose(p, s.postPose);
            BlockPos below = BlockPos.containing(s.targetPos.x, s.targetPos.y - 0.15, s.targetPos.z);
            BlockState st = level.getBlockState(below);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), st.getSoundType().getStepSound(), SoundSource.PLAYERS, 0.6f, 1.05f);
            MeleeDrawSpeed.restartDraw(p);
        }
    }

    private static final int SERVER_LOW_POSE_LOOKAHEAD = 6;

    private static boolean lowPoseDue(Player p, ClimbState s, int lookahead) {
        return WallMovementMath.needsLowPoseNow(s.postPose, s.tick, s.stowTicks, s.duration, lookahead, frac -> {
            Vec3 at = s.pathPos(frac);
            return !p.level().noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(at.x, at.y, at.z).deflate(1.0E-4));
        });
    }

    /** AT-02：攀爬翻越完成瞬間依牆頂淨空切換最終姿態（1.0 趴下無額外冷卻、1.5 蹲下、>= 2.0 站立）。 */
    private static void applyServerPostClimbPose(ServerPlayer p, WallMovementMath.PostClimbPose pose) {
        if (pose == WallMovementMath.PostClimbPose.PRONE) {
            ProneManager.enterProneForClimb(p); // 翻越途中就要趴下
        } else if (pose == WallMovementMath.PostClimbPose.CROUCH) {
            p.setPose(Pose.CROUCHING);
            SERVER_POST_CROUCH_UNTIL.put(p.getUUID(), p.level().getGameTime() + POST_CROUCH_TICKS);
        }
    }

    /** AT-04：伺服器端更新蹬牆跳推牆動畫計時與 AI 鎖向飛行物理（1.5x 重力）。 */
    private static void tickServerJump(ServerPlayer p) {
        JumpAnimState ja = SERVER_JUMP_ANIM.get(p.getUUID());
        if (ja != null) {
            ja.tick++;
            if (ja.tick >= ja.duration || p.onGround() || p.isDeadOrDying() || isClimbing(p) || ProneManager.isMidairDiving(p)) {
                SERVER_JUMP_ANIM.remove(p.getUUID());
                if (!isClimbing(p) && !ProneManager.isMidairDiving(p)) {
                    MeleeDrawSpeed.restartDraw(p);
                }
            }
        }
        WallJumpFlight jf = SERVER_JUMP_FLIGHT.get(p.getUUID());
        if (jf != null) {
            if (!p.isAlive() || p.isSpectator() || p.isInWater() || p.onClimbable() || p.isPassenger()
                || p.isFallFlying() || p.getAbilities().flying || isClimbing(p) || ProneManager.isMidairDiving(p)
                || (jf.ticks >= 2 && p.onGround()) || jf.ticks > 120) {
                SERVER_JUMP_FLIGHT.remove(p.getUUID());
                return;
            }
            jf.ticks++;
            if (p instanceof com.provinggrounds.modes.br.ai.AiPlayer) {
                Vec3 v = p.getDeltaMovement();
                p.setDeltaMovement(jf.vx, v.y - WallMovementMath.TACTICAL_EXTRA_GRAVITY, jf.vz);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SERVER_ACTIVE.remove(id);
        SERVER_COOLDOWN.remove(id);
        SERVER_AIR.remove(id);
        SERVER_DASH_UNTIL.remove(id);
        clearServerTransientState(id);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            SERVER_JUMP_FLIGHT.remove(p.getUUID());
            SERVER_JUMP_ANIM.remove(p.getUUID());
            if (SERVER_ACTIVE.remove(p.getUUID()) != null) {
                PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), p.getYRot(), 0, 0, KIND_MID));
            }
        }
    }

    /** AI 敵人用（沒有客戶端接管移動）：伺服器上這次翻爬目前應該在的位置；沒在翻爬回傳 null。 */
    @Nullable
    public static Vec3 serverClimbPos(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return null;
        float frac = Mth.clamp(Math.max(0, s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
        return s.pathPos(frac);
    }

    // ── 客戶端狀態管理 ──

    public static void startClientLocal(Player p, ClimbTarget target) {
        clearPostClimbCrouch(p);
        clientJumpFlight = null;
        CLIENT_JUMP_ANIM.remove(p.getId());
        boolean peek = target.kind() == KIND_PEEK;
        boolean slide = target.kind() == KIND_SLIDE;
        ClimbState previous = CLIENT_ACTIVE.get(p.getId());
        boolean fromPeek = !peek && !slide && previous != null && previous.peek();
        // 從窺探接續：手已經在牆上，不再收槍
        int stow = (!peek && !slide && !fromPeek && hasHeldItem(p)) ? STOW_TICKS : 0;
        int dur = peek ? PEEK_TICKS : slide ? SLIDE_TICKS : DURATIONS[target.kind()];
        p.stopUsingItem();
        Vec3 startPos = slide ? p.position() : computeSafeInitialStart(p, target);
        if (!slide) {
            p.setPos(startPos.x, startPos.y, startPos.z);
            p.xo = startPos.x;
            p.yo = startPos.y;
            p.zo = startPos.z;
            p.xOld = startPos.x;
            p.yOld = startPos.y;
            p.zOld = startPos.z;
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0.0f;
        }
        ClimbState next = new ClimbState(target.wallPos(), startPos, target.targetPos(), target.yaw(),
            stow, dur, true, target.kind(), target.postPose(), p.getDeltaMovement().y);
        // 持物進入窺探時手臂要等收槍完（STOW_TICKS）才舉起
        if (fromPeek) next.peekRise = Mth.clamp((previous.tick - (hasHeldItem(p) ? STOW_TICKS : 0)) / (float) PEEK_RISE_TICKS, 0.0f, 1.0f);
        next.stairPath = !peek && !slide && p.level().getBlockState(target.wallPos()).getBlock() instanceof StairBlock;
        next.sideFirst = !peek && !slide && needsSideFirst(p, next);
        if (!slide) next.lift = liftAt(p, target.wallPos());
        CLIENT_ACTIVE.put(p.getId(), next);
        if (peek && !target.stairGap()) { // 半格縫不是可以站上去的節點，不重算蹬牆跳次數
            clientJumpChainCount = 0;
            clientCooldownUntilMs = 0L;
        }
        clampLocalPlayerToCone(p, target.yaw());
    }

    /** [AX-01] 觸發攀爬／窺探瞬間（tick == 0）的安全淨空起點計算：維持外法線 >= 0.31 格與安全視線高度。 */
    private static Vec3 computeSafeInitialStart(Player p, ClimbTarget target) {
        Level level = p.level();
        BlockPos wp = target.wallPos();
        VoxelShape sh = wallShape(p, wp);
        AABB sb = sh.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : sh.bounds();
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(target.yaw());
        boolean peek = target.kind() == KIND_PEEK;
        double[] clamped = WallMovementMath.clampInitialClimbStartPos(
            p.getX(), p.getY(), p.getZ(), p.getEyeHeight(Pose.STANDING),
            wp.getX() + sb.minX, wp.getX() + sb.maxX,
            wp.getZ() + sb.minZ, wp.getZ() + sb.maxZ,
            wp.getY() + sb.minY, target.targetPos().y,
            wn.normalX(), wn.normalZ(), peek);
        Vec3 candidate = new Vec3(clamped[0], clamped[1], clamped[2]);
        if (level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(candidate.x, candidate.y, candidate.z).deflate(1.0E-4))) {
            return candidate;
        }
        Vec3 verticalOnly = new Vec3(p.getX(), clamped[1], p.getZ());
        if (level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(verticalOnly.x, verticalOnly.y, verticalOnly.z).deflate(1.0E-4))) {
            return verticalOnly;
        }
        return p.position();
    }

    /** [AX-01] 是否正在執行攀爬或窺探（不含貼牆滑行，滑行本即向下緩降）。 */
    public static boolean isActivelyVaultingOrPeeking(int entityId) {
        ClimbState s = CLIENT_ACTIVE.get(entityId);
        return s != null && !s.slide();
    }

    /** [AX-01] 取得目前攀爬／窺探牆面外法線 {nx, nz}（供第一人稱相機外推 0.15 格防穿模使用）。 */
    @Nullable
    public static double[] activeClimbOutwardNormal(Player p) {
        if (p == null) return null;
        ClimbState s = p.level().isClientSide() ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null || s.slide()) return null;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        return new double[] { wn.normalX(), wn.normalZ() };
    }

    /** [AY-01] 將本地玩家水平視角順平限制於面朝牆面中心 180°（±90.0°）廣角內。 */
    public static void clampLocalPlayerToCone(Player p, float baseYaw) {
        if (Float.isNaN(baseYaw)) return;
        float clamped = WallMovementMath.clampYawToWallCone(p.getYRot(), baseYaw);
        float diff = Mth.wrapDegrees(clamped - p.getYRot());
        if (Math.abs(diff) > 1.0e-4f) {
            p.setYRot(p.getYRot() + diff);
            p.yRotO += diff;
        }
    }

    public static void applyClientSync(int entityId, int localPlayerId, Vec3 start, Vec3 target, float yaw, int stowTicks, int duration, int kind) {
        if (kind == KIND_WALL_JUMP) {
            if (duration <= 0) {
                CLIENT_JUMP_ANIM.remove(entityId);
                return;
            }
            // 蹬牆跳開始＝這個人的窺探／攀爬／滑牆已經結束：非本地的殘留身法狀態一併清掉（否則別人看你、或你自己的模型會卡在攀爬姿勢直到計時跑完）
            ClimbState stale = CLIENT_ACTIVE.get(entityId);
            if (stale != null && !stale.local) CLIENT_ACTIVE.remove(entityId);
            if (entityId != localPlayerId || !CLIENT_JUMP_ANIM.containsKey(entityId)) {
                CLIENT_JUMP_ANIM.put(entityId, new JumpAnimState(yaw, duration));
            }
            return;
        }
        if (duration <= 0) {
            if (entityId == localPlayerId) {
                ClimbState existing = CLIENT_ACTIVE.get(entityId);
                // 避免伺服器因短暫位置不同步或起滑 6 tick 延遲送來過期 duration=0 而砍斷本地 5 秒貼牆／窺探
                if (existing != null && existing.local && (existing.peek() || existing.slide()) && existing.tick < existing.duration) {
                    return;
                }
            }
            CLIENT_ACTIVE.remove(entityId);
            return;
        }
        if (entityId == localPlayerId) {
            ClimbState existing = CLIENT_ACTIVE.get(entityId);
            if (existing != null && existing.local) return;
            if (CLIENT_JUMP_ANIM.containsKey(entityId)) return; // 本地剛蹬牆跳：伺服器晚到的舊攀爬同步不要再建狀態
        }
        ClimbState synced = new ClimbState(BlockPos.ZERO, start, target, yaw, Math.max(0, stowTicks), duration, false,
            Math.max(KIND_LOW, Math.min(KIND_SLIDE, kind)), WallMovementMath.PostClimbPose.NONE);
        if (kind != KIND_SLIDE) synced.lift = com.provinggrounds.lift.Lifts.clientLedge(target, yaw, kind == KIND_PEEK);
        CLIENT_ACTIVE.put(entityId, synced);
    }

    public static boolean isClientClimbing(int entityId) {
        return CLIENT_ACTIVE.containsKey(entityId);
    }

    /** 窺探中第一人稱鏡頭應在的高度；沒在窺探回傳 NaN。 */
    public static double clientPeekCameraY(Player p, double rawCameraY, float partialTick) {
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        if (s == null || !s.local || !s.peek()) return Double.NaN;
        return WallMovementMath.peekCameraY(s.targetPos.y - s.liftDy * (1 - partialTick), p.getEyeHeight(Pose.STANDING), rawCameraY, s.tick + partialTick);
    }

    /** 本次攀爬若是從窺探接續，回傳接續當下手臂舉起程度（0..1），否則 -1。 */
    public static float peekRiseAtMantle(Player p) {
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        return s != null ? s.peekRise : -1.0f;
    }

    /** 客戶端目前攀爬已經過幾 tick（未攀爬回傳 -1）。 */
    public static int clientClimbTick(int entityId) {
        ClimbState s = CLIENT_ACTIVE.get(entityId);
        return s != null ? s.tick : -1;
    }

    /** 客戶端當前本地牆面身法型態（未處於本地身法時回傳 -1）。 */
    public static int clientActiveKind(int entityId) {
        ClimbState s = CLIENT_ACTIVE.get(entityId);
        return (s != null && s.local) ? s.kind : -1;
    }

    /** 客戶端：AT-04 / AY-04 / v0.52.14 含連續衰減上限（1.0 -> 0.9 -> 0.8 -> 0.7 -> 0.6，最多 5 次）之蹬牆跳。 */
    public static boolean triggerWallJumpClientLocal(Player localPlayer, float lookYaw, float strafe, float fwd) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local) return false;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        double scale = clientJumpChainCount <= 0
            ? 1.0
            : WallMovementMath.resolveDecayedWallJumpScale(clientJumpChainCount, clientLastJumpNx, clientLastJumpNz, wn.normalX(), wn.normalZ());
        if (scale <= 0.0) return false;

        CLIENT_ACTIVE.remove(localPlayer.getId());
        boolean resetChain = clientJumpChainCount <= 0
            || (clientLastJumpNx * wn.normalX() + clientLastJumpNz * wn.normalZ()) < WallMovementMath.WALL_JUMP_CHAIN_RESET_DOT - 1.0e-6;
        clientJumpChainCount = resetChain ? 1 : clientJumpChainCount + 1;
        clientLastJumpNx = wn.normalX();
        clientLastJumpNz = wn.normalZ();

        WallMovementMath.HorizontalDir vel = s.peek()
            ? WallMovementMath.resolvePeekWallJumpVelocity(lookYaw, strafe, fwd, wn.normalX(), wn.normalZ())
            : WallMovementMath.resolveWallJumpVelocity(lookYaw, strafe, fwd, wn.normalX(), wn.normalZ());

        double vx = vel.x() * scale;
        double vz = vel.z() * scale;
        double vy = WallMovementMath.wallJumpInitialVyForScale(scale);
        clientFreeFallLocked = false;
        clientCooldownUntilMs = 0L;
        clientWallNodeY = localPlayer.getY();
        clientJumpFlight = new WallJumpFlight(s.wallPos, vx, vz);
        CLIENT_JUMP_ANIM.put(localPlayer.getId(), new JumpAnimState(s.yaw, WALL_JUMP_ANIM_TICKS));
        localPlayer.setDeltaMovement(vx, vy, vz);
        localPlayer.fallDistance = 0.0f;
        return true;
    }

    /** 客戶端 ClientTickEvent(START)：維持蹬牆跳鎖向水平飛行向量與 1.5x 重力曲線。 */
    public static void stepClientWallJump(@Nullable Player localPlayer) {
        if (localPlayer == null) {
            clientJumpFlight = null;
            return;
        }
        if (com.provinggrounds.client.ClientDiveData.diving()) {
            clientJumpFlight = null;
            CLIENT_JUMP_ANIM.remove(localPlayer.getId());
            return;
        }
        WallJumpFlight jf = clientJumpFlight;
        if (jf == null) return;
        if (!localPlayer.isAlive() || localPlayer.isSpectator() || localPlayer.isInWater() || localPlayer.onClimbable()
            || localPlayer.isPassenger() || localPlayer.isFallFlying() || localPlayer.getAbilities().flying
            || CLIENT_ACTIVE.containsKey(localPlayer.getId()) || (jf.ticks >= 2 && localPlayer.onGround())) {
            boolean landed = localPlayer.onGround();
            clientJumpFlight = null;
            if (landed && CLIENT_JUMP_ANIM.remove(localPlayer.getId()) != null) {
                Consumer<Player> cb = localFinishHandler;
                if (cb != null) cb.accept(localPlayer);
            }
            return;
        }
        jf.ticks++;
        Vec3 v = localPlayer.getDeltaMovement();
        double y = v.y - WallMovementMath.TACTICAL_EXTRA_GRAVITY;
        localPlayer.setDeltaMovement(jf.vx, y, jf.vz);
    }

    /** 客戶端：主動朝指定世界水平方向 (dirX, dirZ) 推離並取消攀爬，立刻解鎖操作與重舉手持物品。 */
    public static boolean cancelClientLocal(Player localPlayer, double dirX, double dirZ) {
        ClimbState s = CLIENT_ACTIVE.remove(localPlayer.getId());
        if (s == null || !s.local) return false;
        clientCooldownUntilMs = System.currentTimeMillis() + (s.peek() ? PEEK_COOLDOWN_TICKS : COOLDOWN_TICKS) * 50L;
        DiveLock.startDash(localPlayer); // 計畫書 AP-10
        localPlayer.setDeltaMovement(DiveLock.capHorizontal(new Vec3(dirX * CANCEL_DASH_PUSH_SPEED, CANCEL_PUSH_UP, dirZ * CANCEL_DASH_PUSH_SPEED))); // AP-11
        localPlayer.fallDistance = 0.0f;
        Consumer<Player> cb = localFinishHandler;
        if (cb != null && !s.peek()) cb.accept(localPlayer);
        return true;
    }

    /** [AY-05] 客戶端：窺探、攀爬（未完成前）或貼牆滑行中按跳躍鍵垂直鬆手自由落體——設定自由落體鎖與 15 tick 寬容抑制（無水平推力）。 */
    public static boolean dropClientLocal(Player localPlayer) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local) return false;
        CLIENT_ACTIVE.remove(localPlayer.getId());
        clientFreeFallLocked = true;
        long now = System.currentTimeMillis();
        clientToleranceSuppressUntilMs = now + WallMovementMath.RELEASE_TOLERANCE_COOLDOWN_TICKS * 50L;
        clientCooldownUntilMs = now + (s.peek() ? PEEK_COOLDOWN_TICKS : s.slide() ? SLIDE_COOLDOWN_TICKS : COOLDOWN_TICKS) * 50L;
        localPlayer.setDeltaMovement(Vec3.ZERO);
        localPlayer.fallDistance = 0.0f;
        return true;
    }

    /** 客戶端：結束本地貼牆滑行並通知伺服器清理（未超時，不套自由落體鎖）。 */
    public static boolean endLocalSlideClean(Player localPlayer) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local || !s.slide()) return false;
        CLIENT_ACTIVE.remove(localPlayer.getId());
        clientCooldownUntilMs = System.currentTimeMillis() + SLIDE_COOLDOWN_TICKS * 50L;
        return true;
    }

    /**
     * 在本地玩家 LivingEntity.travel 階段直接步進窺探／攀爬／貼牆滑行位置，
     * 取消原版重力與牆面碰撞擠壓，徹底消除第一人稱視角抖動。
     * @return true 代表目前正在執行並已接管本 tick 移動，呼叫端應取消原版 travel()。
     */
    public static boolean stepLocalTravel(Player localPlayer) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local) return false;
        clampLocalPlayerToCone(localPlayer, s.yaw);
        if (s.peek()) return stepLocalPeek(localPlayer, s);
        if (s.slide()) return stepLocalSlide(localPlayer, s);

        s.tick++;
        if (!s.lowPoseEntered && lowPoseDue(localPlayer, s, 1)) {
            s.lowPoseEntered = true;
            long keepMs = (Math.max(0, s.totalTicks() - s.tick) + POST_CROUCH_TICKS) * 50L;
            if (s.postPose == WallMovementMath.PostClimbPose.PRONE) {
                com.provinggrounds.client.ClientProneData.markOptimisticCrawl(localPlayer.getUUID(), keepMs + 400L);
                localPlayer.setPose(Pose.SWIMMING);
            } else {
                clientPostCrouchUntilMs = System.currentTimeMillis() + keepMs;
                localPlayer.setPose(Pose.CROUCHING);
            }
        }
        if (s.tick <= s.stowTicks) {
            localPlayer.setPos(s.startPos.x, s.startPos.y, s.startPos.z);
        } else {
            float frac = Mth.clamp((s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
            Vec3 pos = s.pathPos(frac);
            localPlayer.setPos(pos.x, pos.y, pos.z);
        }
        localPlayer.setDeltaMovement(Vec3.ZERO);
        localPlayer.fallDistance = 0.0f;

        if (s.tick >= s.totalTicks()) {
            localPlayer.setOnGround(true);
            clientCooldownUntilMs = System.currentTimeMillis() + COOLDOWN_TICKS * 50L;
            CLIENT_ACTIVE.remove(localPlayer.getId());
            if (s.postPose == WallMovementMath.PostClimbPose.PRONE) {
                com.provinggrounds.client.ClientProneData.markOptimisticCrawl(localPlayer.getUUID(), 350L);
                localPlayer.setPose(Pose.SWIMMING);
            } else if (s.postPose == WallMovementMath.PostClimbPose.CROUCH) {
                clientPostCrouchUntilMs = System.currentTimeMillis() + POST_CROUCH_TICKS * 50L;
                localPlayer.setPose(Pose.CROUCHING);
            }
            Consumer<Player> cb = localFinishHandler;
            if (cb != null) cb.accept(localPlayer);
        }
        return true;
    }

    /** [AT-01] / [AY-07] 窺探：固定在牆緣；100 ticks（5.0 秒）到期強制鬆手並進入自由落體鎖定（FREE_FALL_LOCKED = true）。 */
    private static boolean stepLocalPeek(Player localPlayer, ClimbState s) {
        if (!localPlayer.isAlive() || localPlayer.isSpectator()
            || (s.lastSet != null && localPlayer.position().distanceToSqr(s.lastSet) > 2.25)) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
            return false;
        }
        s.tick++;
        if (s.tick >= PEEK_TICKS) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
            clientFreeFallLocked = true;
            clientCooldownUntilMs = System.currentTimeMillis() + PEEK_COOLDOWN_TICKS * 50L;
            localPlayer.setDeltaMovement(Vec3.ZERO);
            return false;
        }
        Vec3 pos = s.peekPos();
        localPlayer.setPos(pos.x, pos.y, pos.z);
        s.lastSet = pos;
        localPlayer.setDeltaMovement(Vec3.ZERO);
        localPlayer.fallDistance = 0.0f;
        return true;
    }

    /** [AT-03] / [AV-01] / [AY-02] / [AY-07] / v0.52.15 貼牆滑行：最長 100 ticks（5.0 秒）；僅於中段出現低於起點開口時轉切，不於剛起滑時被牆頂誤斷。 */
    private static boolean stepLocalSlide(Player localPlayer, ClimbState s) {
        if (!localPlayer.isAlive() || localPlayer.isSpectator() || (localPlayer.onGround() && s.tick >= 2) || localPlayer.isInWater()
            || localPlayer.onClimbable() || localPlayer.getAbilities().flying
            || com.provinggrounds.client.ClientDiveData.diving() || PoseOverride.mustCrawl(localPlayer)
            || !hasSlideWallBeside(localPlayer, s.wallPos, s.yaw, s.tick)) {
            endLocalSlideClean(localPlayer);
            Consumer<Player> stopCb = localSlideStopHandler;
            if (stopCb != null) stopCb.accept(localPlayer);
            return false;
        }
        s.slideVy = WallMovementMath.stepWallSlideVerticalVelocity(s.slideVy);
        s.tick++;
        ClimbTarget opening = findSlideOpeningTarget(localPlayer, s);
        if (opening != null && (!isBrMatchClimb(localPlayer) || opening.targetPos().y < s.startPos.y - 0.65)) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
            clientCooldownUntilMs = 0L;
            startClientLocal(localPlayer, opening);
            java.util.function.BiConsumer<Player, ClimbTarget> convCb = localSlideConvertHandler;
            if (convCb != null) convCb.accept(localPlayer, opening);
            return true;
        }
        if (s.tick >= SLIDE_TICKS) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
            clientFreeFallLocked = true;
            clientCooldownUntilMs = System.currentTimeMillis() + SLIDE_COOLDOWN_TICKS * 50L;
            localPlayer.setDeltaMovement(0.0, s.slideVy, 0.0);
            return false;
        }
        double snapStepX = 0.0;
        double snapStepZ = 0.0;
        if (s.tick <= WallMovementMath.SMOOTH_WALL_SNAP_TICKS) {
            double df = WallMovementMath.smoothWallSnapFactor(s.tick)
                - WallMovementMath.smoothWallSnapFactor(s.tick - 1);
            snapStepX = (s.targetPos.x - s.startPos.x) * df;
            snapStepZ = (s.targetPos.z - s.startPos.z) * df;
        }
        WallMovementMath.WallNormal slideNormal = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        double attachPush = slideAttachmentPush(localPlayer, s);
        double push = attachPush - (snapStepX * slideNormal.normalX() + snapStepZ * slideNormal.normalZ());
        if (attachPush > 0.0 && push > 0.0) {
            snapStepX += slideNormal.normalX() * push;
            snapStepZ += slideNormal.normalZ() * push;
        }
        localPlayer.setDeltaMovement(snapStepX, s.slideVy, snapStepZ);
        localPlayer.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(snapStepX, s.slideVy, snapStepZ));
        localPlayer.setDeltaMovement(0.0, s.slideVy, 0.0);
        localPlayer.fallDistance = 0.0f;
        if ((localPlayer.onGround() && s.tick >= 2) || localPlayer.isInWater() || localPlayer.onClimbable()) {
            endLocalSlideClean(localPlayer);
            localPlayer.setDeltaMovement(Vec3.ZERO);
            Consumer<Player> stopCb = localSlideStopHandler;
            if (stopCb != null) stopCb.accept(localPlayer);
            Consumer<Player> finishCb = localFinishHandler;
            if (finishCb != null) finishCb.accept(localPlayer);
            return true;
        }
        return true;
    }

    private static boolean hasSlideWallBeside(Player p, BlockPos wallPos, float yaw, int tick) {
        if (wallPos == null) return false;
        Level level = p.level();
        int chestY = Mth.floor(p.getY() + 1.0);
        double maxDist = tick <= WallMovementMath.SMOOTH_WALL_SNAP_TICKS ? 1.15 : 0.85;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(yaw);
        BlockPos frontPos = BlockPos.containing(p.getX() - wn.normalX() * 0.50, chestY + 0.5, p.getZ() - wn.normalZ() * 0.50);
        for (int dy = 1; dy >= -1; dy--) {
            for (BlockPos base : new BlockPos[] { wallPos, frontPos }) {
                BlockPos bp = new BlockPos(base.getX(), chestY + dy, base.getZ());
                if (com.provinggrounds.block.CastleBlocks.unclimbable(level.getBlockState(bp))) continue; // 不能從別的牆滑到光滑岩壁上
                VoxelShape sh = level.getBlockState(bp).getCollisionShape(level, bp);
                if (sh.isEmpty()) continue;
                AABB sb = sh.bounds();
                double cx = Mth.clamp(p.getX(), bp.getX() + sb.minX, bp.getX() + sb.maxX);
                double cz = Mth.clamp(p.getZ(), bp.getZ() + sb.minZ, bp.getZ() + sb.maxZ);
                if (Math.hypot(cx - p.getX(), cz - p.getZ()) <= maxDist) return true;
            }
        }
        return false;
    }

    /** [AY-02] 貼牆滑行期間掃描胸口／視線高度的牆緣開口：玩家一律轉窺探；AI 依淨空轉攀爬或窺探。 */
    @Nullable
    private static ClimbTarget findSlideOpeningTarget(Player p, ClimbState s) {
        if (s == null || !s.slide() || s.tick < 2 || !canStartBase(p)) return null;
        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        double inX = -wn.normalX();
        double inZ = -wn.normalZ();
        int yLow = Mth.floor(p.getY() + 0.45);
        int yHigh = Mth.floor(p.getY() + 1.85);
        for (int by = yLow; by <= yHigh; by++) {
            BlockPos[] cands = {
                BlockPos.containing(p.getX() + inX * 0.62, by + 0.5, p.getZ() + inZ * 0.62),
                new BlockPos(s.wallPos.getX(), by, s.wallPos.getZ())
            };
            for (BlockPos cand : cands) {
                ClimbTarget hit = buildSlideOpeningAtPos(p, s, cand, inX, inZ);
                if (hit != null) return hit;
            }
        }
        if (!isAi(p) && peekModeAllowed(p)) {
            for (int by = yLow; by <= yHigh; by++) {
                BlockPos cand = BlockPos.containing(p.getX() + inX * 0.62, by + 0.5, p.getZ() + inZ * 0.62);
                ClimbTarget gap = computeStairGapAtSample(p, cand, p.getY(), inX, inZ, takeoffGroundY(p), true);
                if (gap != null) return gap;
            }
        }
        return null;
    }

    @Nullable
    private static ClimbTarget buildSlideOpeningAtPos(Player p, ClimbState s, BlockPos wallPos, double inX, double inZ) {
        Level level = p.level();
        VoxelShape shape = level.getBlockState(wallPos).getCollisionShape(level, wallPos);
        if (shape.isEmpty()) return null;
        AABB sb = shape.bounds();
        double minX = wallPos.getX() + sb.minX;
        double maxX = wallPos.getX() + sb.maxX;
        double minZ = wallPos.getZ() + sb.minZ;
        double maxZ = wallPos.getZ() + sb.maxZ;
        double topY = wallPos.getY() + shape.max(Direction.Axis.Y);
        if (topY < p.getY() + 0.50 || topY > p.getY() + 1.85) return null;
        if (!WallMovementMath.isWithinClimbReach(topY, takeoffGroundY(p))) return null;

        // 確認開口靠玩家側在 topY 上方至少有 0.5 格可探頭／進入空間
        // 0.89.4：玩家空隙剛好 0.5 格也成立（窺探時眼睛壓低，見 buildPeekTarget）
        double needClear = isAi(p) ? WallMovementMath.CLEARANCE_PEEK : 0.5 - 1.0e-4;
        if (measureTopClearance(level, p, p.getX() + inX * 0.34, topY, p.getZ() + inZ * 0.34, 0.22) < needClear) {
            return null;
        }
        double cx = (minX + maxX) * 0.5;
        double cz = (minZ + maxZ) * 0.5;
        double centerClear = measureTopClearance(level, p, cx, topY, cz, 0.26);
        if (centerClear < needClear) {
            return null;
        }
        // 避免剛從露天屋頂跨出進入貼牆滑行時，立刻被起始點上方的露天屋頂吸回去；有上方天花板的開口（窗戶／門洞）不受此限
        if (topY > s.startPos.y + 0.25 && centerClear >= WallMovementMath.CLEARANCE_STAND
            && level.noCollision(p, new AABB(cx - 0.24, topY + 2.0, cz - 0.24, cx + 0.24, topY + 3.5, cz + 0.24))) {
            return null;
        }

        WallMovementMath.WallNormal wn = WallMovementMath.wallOutwardNormalFromInwardYaw(s.yaw);
        double horizDist = Math.hypot(Mth.clamp(p.getX(), minX, maxX) - p.getX(), Mth.clamp(p.getZ(), minZ, maxZ) - p.getZ());
        Ledge ledge = new Ledge(topY, Math.max(WallMovementMath.MIN_LEDGE_HEIGHT, topY - takeoffGroundY(p)),
            minX, maxX, minZ, maxZ, Math.max(0.25, horizDist), wn);
        // 玩家：滑到合法牆緣一律先窺探停住，翻越或蹬牆跳由下一次按鍵決定
        if (WallMovementMath.slideLedgeAlwaysPeeks(p instanceof com.provinggrounds.modes.br.ai.AiPlayer)) {
            return peekModeAllowed(p) ? buildPeekTarget(p, wallPos, ledge) : null;
        }
        if (WallMovementMath.shouldStagePeekFirst(climbModeAllowed(p), ledge.wallHeight())) {
            return buildPeekTarget(p, wallPos, ledge);
        }
        ClimbTarget candidate = resolveClimbTargetFromLedge(p, wallPos, ledge, inX, inZ, p.getY(), true, false);
        if (candidate == null) return null;
        if (candidate.kind() == KIND_PEEK && !peekModeAllowed(p) && !climbModeAllowed(p)) return null;
        return candidate;
    }

    private static volatile @Nullable Consumer<Player> localSlideStopHandler;
    private static volatile @Nullable java.util.function.BiConsumer<Player, ClimbTarget> localSlideConvertHandler;

    public static void setLocalSlideStopHandler(Consumer<Player> handler) {
        localSlideStopHandler = handler;
    }

    public static void setLocalSlideConvertHandler(java.util.function.BiConsumer<Player, ClimbTarget> handler) {
        localSlideConvertHandler = handler;
    }

    /** ClientTickEvent 用：推進遠端玩家攀爬與所有玩家蹬牆跳 3 格推牆動畫進度。 */
    public static void tickRemoteClients(int localPlayerId) {
        tickRemoteClients(localPlayerId, null);
    }

    public static void tickRemoteClients(int localPlayerId, @Nullable Player localPlayer) {
        if (!CLIENT_ACTIVE.isEmpty()) {
            Iterator<Map.Entry<Integer, ClimbState>> it = CLIENT_ACTIVE.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, ClimbState> e = it.next();
                ClimbState s = e.getValue();
                if (s.local && e.getKey() == localPlayerId) continue;
                if (!s.local && e.getKey() == localPlayerId && localPlayer != null && localPlayer.onGround() && s.tick > 5) { it.remove(); continue; } // 自己的非本地狀態只是伺服器同步殘留，著地就清
                s.tick++;
                if (s.tick >= s.totalTicks()) it.remove();
            }
        }
        if (!CLIENT_JUMP_ANIM.isEmpty()) {
            Iterator<Map.Entry<Integer, JumpAnimState>> it = CLIENT_JUMP_ANIM.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, JumpAnimState> e = it.next();
                JumpAnimState ja = e.getValue();
                ja.tick++;
                if (ja.tick >= ja.duration) {
                    it.remove();
                    if (localPlayer != null && e.getKey() == localPlayerId
                        && !CLIENT_ACTIVE.containsKey(localPlayerId)
                        && !com.provinggrounds.client.ClientDiveData.diving()) {
                        Consumer<Player> cb = localFinishHandler;
                        if (cb != null) cb.accept(localPlayer);
                    }
                }
            }
        }
    }

    public static void clearClient() {
        CLIENT_ACTIVE.clear();
        CLIENT_AIR.clear();
        CLIENT_JUMP_ANIM.clear();
        CLIENT_PREV_Y.clear();
        CLIENT_EDGE_MEMORY.clear();
        clientJumpFlight = null;
        clientFreeFallLocked = false;
        clientToleranceSuppressUntilMs = 0L;
        clientPostCrouchUntilMs = 0L;
        clientCooldownUntilMs = 0L;
        clientJumpChainCount = 0;
        clientWallNodeY = Double.NaN;
    }
}
