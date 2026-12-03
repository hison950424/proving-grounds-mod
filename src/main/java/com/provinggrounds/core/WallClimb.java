package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.events.MeleeDrawSpeed;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WallClimbSyncPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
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
 * 目的: 跳躍後再按空白鍵翻爬前方方塊核心系統（雙端共用幾何驗證＋零抖動客戶端 travel 接管＋伺服器音效與同步）：
 *   1. 玩家在地面跳躍浮空時，面對（±45° 內）任意有碰撞箱且最高不超過自身頭頂的方塊再按一次空白鍵，即可攀上該方塊。
 *   2. 客戶端於 LivingEntity.travel 階段直接接管位置（取代原本 ClientTickEvent＋伺服器 setPos 互相打架），徹底消除第一人稱視角抖動。
 *   3. 軌跡採「先垂直拉起過頂面、後半段再跨上平台」，身體碰撞箱絕不會刮到牆面；過程伴隨第一人稱／第三人稱雙手撐起與 Hitbox 同步。
 *   4. 計畫書 AO「窺探（Ledge Peek）」：大逃殺以外用同一套掛邊偵測，但不翻上頂，只懸掛在眼睛高出牆頂 0.30 格的位置，
 *      最多 100 tick；受擊不掉落；空白／前進＝垂直掉落，後／左／右＝跟翻爬取消一樣的衝刺彈離；期間不能開槍、開鏡、用任何道具。
 *      狀態沿用翻爬的表（種類 KIND_PEEK），所以 isClimbing 成立（ActionLock 一併鎖住）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class WallClimb {

    /** 三種翻爬：低牆快速跨翻（< 2 格）、標準雙手撐起（2～2.5 格）、高牆全力攀拉（> 2.5 格，或已滯空 0.5 秒以上）。 */
    public static final int KIND_LOW = 0, KIND_MID = 1, KIND_HIGH = 2;
    /** 計畫書 AO：窺探懸掛（不是翻爬動作）。 */
    public static final int KIND_PEEK = 3;
    public static final int PEEK_TICKS = 100, PEEK_RISE_TICKS = 5, PEEK_COOLDOWN_TICKS = 15;
    /** 窺探時眼睛高出牆頂緣面的距離。 */
    public static final double PEEK_EYE_ABOVE = 0.30;
    /** 窺探時第三人稱與 Hitbox 身體固定採用的翻爬動畫進度（身體只微傾）。 */
    private static final float PEEK_POSE = 0.2f;
    /** 計畫書 AP-12：窺探時雙手定格在翻爬動畫的一半（第一人稱與第三人稱手臂）。 */
    public static final float PEEK_ARM_POSE = 0.5f;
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
    public static final double MIN_FACING_DOT = Math.cos(Math.toRadians(45.0));

    public record ClimbTarget(BlockPos wallPos, Vec3 targetPos, float yaw, int kind) {}

    private static final class ClimbState {
        final Vec3 startPos;
        final Vec3 targetPos;
        final float yaw;
        final int stowTicks;
        final int duration;
        final boolean local;
        final int kind;
        int tick;
        /** 窺探時客戶端上一 tick 放置的位置（用來發現被伺服器傳送走了）。 */
        Vec3 lastSet;

        boolean peek() { return kind == KIND_PEEK; }

        Vec3 peekPos() {
            float f = Mth.clamp(tick / (float) PEEK_RISE_TICKS, 0.0f, 1.0f);
            return startPos.lerp(targetPos, f * f * (3.0f - 2.0f * f));
        }

        ClimbState(Vec3 startPos, Vec3 targetPos, float yaw, int stowTicks, int duration, boolean local, int kind) {
            this.kind = kind;
            this.startPos = startPos;
            this.targetPos = targetPos;
            this.yaw = yaw;
            this.stowTicks = stowTicks;
            this.duration = duration;
            this.local = local;
        }

        int totalTicks() {
            return stowTicks + duration;
        }
    }

    private static final Map<UUID, ClimbState> SERVER_ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SERVER_COOLDOWN = new ConcurrentHashMap<>();
    /** Z-03：衝刺到期的遊戲 tick（伺服器）。 */
    private static final Map<UUID, Long> SERVER_DASH_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> SERVER_GROUND_Y = new ConcurrentHashMap<>();

    private static final Map<Integer, ClimbState> CLIENT_ACTIVE = new ConcurrentHashMap<>();
    private static final Map<Integer, Double> CLIENT_GROUND_Y = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> SERVER_AIR = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> CLIENT_AIR = new ConcurrentHashMap<>();
    private static volatile long clientCooldownUntilMs;
    private static volatile @Nullable Consumer<Player> localFinishHandler;

    private WallClimb() {}

    /** 由 ClientWallClimb 註冊完成攀爬時要執行的本地動畫重播回呼（避免共用類別直接依賴客戶端類別）。 */
    public static void setLocalFinishHandler(Consumer<Player> handler) {
        localFinishHandler = handler;
    }

    /** 主手或副手是否拿著任何物品（需要先行收起騰出雙手）。 */
    public static boolean hasHeldItem(Player p) {
        return !p.getMainHandItem().isEmpty() || !p.getOffhandItem().isEmpty();
    }

    /** 雙端通用：該實體是否正在翻爬中（供 ActionLock 等查詢）。 */
    public static boolean isClimbing(Entity e) {
        if (!(e instanceof Player p)) return false;
        return p.level().isClientSide
            ? CLIENT_ACTIVE.containsKey(p.getId())
            : SERVER_ACTIVE.containsKey(p.getUUID());
    }

    /** 雙端通用：是否正在窺探懸掛（計畫書 AO）。 */
    public static boolean isPeeking(Entity e) {
        if (!(e instanceof Player p)) return false;
        ClimbState s = p.level().isClientSide ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s != null && s.peek();
    }

    /** 尋找跳躍浮空後前方（±45° 內、頂面不高於自身頭頂）可翻上的方塊（大逃殺）。 */
    @Nullable
    public static ClimbTarget findClimbTarget(Player p) {
        if (!canStartBase(p) || !climbModeAllowed(p)) return null;
        return scanLedges(p, false);
    }

    /** 計畫書 AO：大逃殺以外，尋找可以掛邊窺探的牆緣（偵測條件跟翻爬同一套）。 */
    @Nullable
    public static ClimbTarget findPeekTarget(Player p) {
        if (!canStartBase(p) || !peekModeAllowed(p)) return null;
        return scanLedges(p, true);
    }

    @Nullable
    private static ClimbTarget scanLedges(Player p, boolean peek) {
        if (p.level().isClientSide) {
            if (CLIENT_ACTIVE.containsKey(p.getId()) || System.currentTimeMillis() < clientCooldownUntilMs) return null;
        } else {
            if (SERVER_ACTIVE.containsKey(p.getUUID())) return null;
            Long cd = SERVER_COOLDOWN.get(p.getUUID());
            if (cd != null && p.level().getGameTime() < cd) return null;
        }

        double rad = Math.toRadians(p.getYRot());
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);

        double groundY = takeoffGroundY(p);
        int yTop = Mth.floor(groundY + 3.05);
        int yBot = Mth.floor(groundY + 1.40);

        for (double dist : new double[] { 0.50, 0.78, 1.02 }) {
            for (int by = yTop; by >= yBot; by--) {
                BlockPos wallPos = BlockPos.containing(p.getX() + fx * dist, by + 0.5, p.getZ() + fz * dist);
                ClimbTarget target = peek ? computePeek(p, wallPos, p.getYRot(), fx, fz, groundY)
                    : computeLanding(p, wallPos, p.getYRot(), fx, fz, groundY);
                if (target != null) return target;
            }
        }
        return null;
    }

    /** 推算本次起跳的地面高度（優先採用起跳前最後一次站地的 Y，避免隨跳躍高度浮動）。 */
    private static double takeoffGroundY(Player p) {
        Double rec = p.level().isClientSide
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
            if (!sh.isEmpty()) {
                double top = by + sh.max(Direction.Axis.Y);
                if (top <= p.getY() + 0.05) return top;
            }
        }
        return p.getY();
    }

    /** 翻爬與窺探共用的牆緣偵測結果。 */
    private record Ledge(double topY, double wallHeight, double minX, double maxX, double minZ, double maxZ, double horizDist) {}

    /** 牆高、頂面相對身體的高度、水平距離與面朝角度（±45°）。 */
    @Nullable
    private static Ledge detectLedge(Player p, BlockPos wallPos, double fx, double fz, double groundY) {
        Level level = p.level();
        BlockState st = level.getBlockState(wallPos);
        VoxelShape shape = st.getCollisionShape(level, wallPos);
        if (shape.isEmpty()) return null;

        double topY = wallPos.getY() + shape.max(Direction.Axis.Y);
        double wallHeight = topY - groundY;
        // 僅翻爬相對起跳地面 1.5 ~ 3.0 格高的方塊（1 格高不觸發攀爬，直接跳上即可）
        if (wallHeight < 1.45 || wallHeight > 3.05) return null;
        if (topY <= p.getY() + 0.15 || topY > p.getY() + p.getBbHeight() + 1.55) return null;

        AABB sb = shape.bounds();
        double minX = wallPos.getX() + sb.minX;
        double maxX = wallPos.getX() + sb.maxX;
        double minZ = wallPos.getZ() + sb.minZ;
        double maxZ = wallPos.getZ() + sb.maxZ;

        double closestX = Mth.clamp(p.getX(), minX, maxX);
        double closestZ = Mth.clamp(p.getZ(), minZ, maxZ);
        double toX = closestX - p.getX();
        double toZ = closestZ - p.getZ();
        double horizDist = Math.hypot(toX, toZ);
        if (horizDist < 0.05) {
            toX = (minX + maxX) * 0.5 - p.getX();
            toZ = (minZ + maxZ) * 0.5 - p.getZ();
            horizDist = Math.hypot(toX, toZ);
        }
        if (horizDist < 0.05 || horizDist > 1.15) return null;

        double facingDot = (toX * fx + toZ * fz) / horizDist;
        if (facingDot < MIN_FACING_DOT) return null;

        return new Ledge(topY, wallHeight, minX, maxX, minZ, maxZ, horizDist);
    }

    /** 窺探落點：貼著牆面、眼睛高出牆頂 0.30 格；牆頂上方至少要有 1 格空間讓頭探出去。 */
    @Nullable
    private static ClimbTarget computePeek(Player p, BlockPos wallPos, float yaw, double fx, double fz, double groundY) {
        Ledge l = detectLedge(p, wallPos, fx, fz, groundY);
        if (l == null) return null;
        Level level = p.level();
        double outX = p.getX() < l.minX() ? l.minX() - p.getX() : p.getX() > l.maxX() ? p.getX() - l.maxX() : 0.0;
        double outZ = p.getZ() < l.minZ() ? l.minZ() - p.getZ() : p.getZ() > l.maxZ() ? p.getZ() - l.maxZ() : 0.0;
        if (outX <= 0.0 && outZ <= 0.0) return null;
        // 貼在比較外側的那一面（離面 0.31：不重疊，又近到原版不會判定成「懸空飛行」）
        double hx, hz, headX, headZ;
        if (outX >= outZ) {
            boolean west = p.getX() < l.minX();
            hz = Mth.clamp(p.getZ(), l.minZ(), l.maxZ());
            hx = west ? l.minX() - 0.31 : l.maxX() + 0.31;
            headX = west ? l.minX() + 0.2 : l.maxX() - 0.2;
            headZ = hz;
        } else {
            boolean north = p.getZ() < l.minZ();
            hx = Mth.clamp(p.getX(), l.minX(), l.maxX());
            hz = north ? l.minZ() - 0.31 : l.maxZ() + 0.31;
            headX = hx;
            headZ = north ? l.minZ() + 0.2 : l.maxZ() - 0.2;
        }
        double top = l.topY();
        if (!level.noCollision(p, new AABB(headX - 0.15, top + 0.01, headZ - 0.15, headX + 0.15, top + 1.0, headZ + 0.15))) return null;
        double hy = top + PEEK_EYE_ABOVE - p.getEyeHeight(Pose.STANDING);
        if (!level.noCollision(p, p.getDimensions(Pose.STANDING).makeBoundingBox(hx, hy, hz).deflate(1.0E-4))) return null;
        return new ClimbTarget(wallPos.immutable(), new Vec3(hx, hy, hz), yaw, KIND_PEEK);
    }

    @Nullable
    private static ClimbTarget computeLanding(Player p, BlockPos wallPos, float yaw, double fx, double fz, double groundY) {
        Ledge ledge = detectLedge(p, wallPos, fx, fz, groundY);
        if (ledge == null) return null;
        Level level = p.level();
        double topY = ledge.topY(), wallHeight = ledge.wallHeight(), horizDist = ledge.horizDist();
        double minX = ledge.minX(), maxX = ledge.maxX(), minZ = ledge.minZ(), maxZ = ledge.maxZ();

        double ty = topY + 0.01;
        double stepForward = Math.max(0.55, horizDist + 0.32);
        double tx = (maxX - minX >= 0.42)
            ? Mth.clamp(p.getX() + fx * stepForward, minX + 0.20, maxX - 0.20)
            : (minX + maxX) * 0.5;
        double tz = (maxZ - minZ >= 0.42)
            ? Mth.clamp(p.getZ() + fz * stepForward, minZ + 0.20, maxZ - 0.20)
            : (minZ + maxZ) * 0.5;

        // 檢查頂端落腳空間（排除太矮的天花板）
        AABB landBox = new AABB(tx - 0.28, ty + 0.02, tz - 0.28, tx + 0.28, ty + 1.78, tz + 0.28);
        if (!level.noCollision(p, landBox)) return null;

        // 檢查垂直拉起空間（避免起跳上方有頂蓋撞頭）
        AABB riseBox = new AABB(p.getX() - 0.28, Math.min(p.getY() + 1.0, ty), p.getZ() - 0.28,
            p.getX() + 0.28, ty + 1.78, p.getZ() + 0.28);
        if (!level.noCollision(p, riseBox)) return null;

        int air = level.isClientSide ? CLIENT_AIR.getOrDefault(p.getId(), 0) : SERVER_AIR.getOrDefault(p.getUUID(), 0);
        return new ClimbTarget(wallPos.immutable(), new Vec3(tx, ty, tz), yaw, kindOf(wallHeight, air));
    }

    private static int kindOf(double wallHeight, int airTicks) {
        if (airTicks >= LONG_AIR_TICKS || wallHeight > 2.55) return KIND_HIGH;
        return wallHeight < 1.95 ? KIND_LOW : KIND_MID;
    }

    /** 目前翻爬的種類（沒在翻爬 = 標準）。 */
    public static int kind(Player p) {
        ClimbState s = p.level().isClientSide ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        return s == null ? KIND_MID : s.kind;
    }

    private static boolean canStartBase(Player p) {
        if (p.onGround()) return false;
        if (p.isSpectator() || p.isPassenger() || p.isFallFlying() || p.isSleeping() || p.getAbilities().flying) return false;
        if (p.isInWater() || p.isInLava()) return false;
        if (PoseOverride.mustCrawl(p) || p.getPose() == Pose.SWIMMING) return false;
        if (!p.level().isClientSide && BattleRoyaleMode.get().isAirborne(p.getUUID())) return false;
        return true;
    }

    /** 只有大逃殺能完整翻爬（使用者決定）：伺服器看「大逃殺進行中＋活著的參賽者」，客戶端看自己的大逃殺狀態。 */
    private static boolean climbModeAllowed(Player p) {
        if (p.level().isClientSide) {
            java.util.function.Predicate<Player> allowed = clientModeAllowed;
            return allowed != null && allowed.test(p);
        }
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return br.isInPlay() && br.isAliveParticipant(p.getUUID());
    }

    /** 計畫書 AO：不屬於大逃殺的人可以窺探（大廳、訓練場、團隊死鬥、佔點、槍王之王…）。創造模式不套用（避免干擾蓋房子）。 */
    private static boolean peekModeAllowed(Player p) {
        if (p.isCreative()) return false;
        if (p.level().isClientSide) {
            java.util.function.Predicate<Player> allowed = clientPeekAllowed;
            return allowed != null && allowed.test(p);
        }
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return !(br.isRunning() && br.isParticipant(p.getUUID()));
    }

    private static volatile @Nullable java.util.function.Predicate<Player> clientPeekAllowed;

    public static void setClientPeekAllowed(java.util.function.Predicate<Player> allowed) {
        clientPeekAllowed = allowed;
    }

    /** 客戶端：現在的模式能不能翻爬（由 ClientWallClimb 註冊，避免共用類別直接依賴客戶端類別）。 */
    private static volatile @Nullable java.util.function.Predicate<Player> clientModeAllowed;

    public static void setClientModeAllowed(java.util.function.Predicate<Player> allowed) {
        clientModeAllowed = allowed;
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

    /** 收起手上物品的進度（0 = 剛開始，1 = 已收好；未持有物品或不在攀爬時回傳 0）。 */
    public static float stowProgress(Player p, float partialTick) {
        ClimbState s = p.level().isClientSide ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null || s.stowTicks <= 0) return 0.0f;
        float tAbs = p.level().isClientSide ? (s.tick + partialTick) : s.tick;
        return Mth.clamp(tAbs / (float) s.stowTicks, 0.0f, 1.0f);
    }

    /** 雙手是否已完成收起物品並騰出來攀爬（第一／三人稱隱藏手上物品、HumanoidArms/Hitbox 收起持槍姿勢）。 */
    public static boolean isHandsStowed(Player p, float partialTick) {
        ClimbState s = p.level().isClientSide ? CLIENT_ACTIVE.get(p.getId()) : SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return false;
        if (s.stowTicks <= 0) return true;
        float tAbs = p.level().isClientSide ? (s.tick + partialTick) : s.tick;
        return tAbs >= s.stowTicks;
    }

    public static boolean isHandsStowed(Player p) {
        return isHandsStowed(p, 0.0f);
    }

    /** 本地玩家攀爬時的基準水平朝向（限制左右 ±45° 轉頭用；未攀爬回傳 Float.NaN）。 */
    public static float climbBaseYaw(Player p) {
        if (!p.level().isClientSide) return Float.NaN;
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        return (s != null && s.local && !s.peek()) ? s.yaw : Float.NaN; // 窺探時自由轉頭
    }

    /** 客戶端任意玩家攀爬時鎖定的身體朝向（未攀爬回傳 Float.NaN）。 */
    public static float climbBodyYaw(Player p) {
        if (!p.level().isClientSide) return Float.NaN;
        ClimbState s = CLIENT_ACTIVE.get(p.getId());
        return s != null ? s.yaw : Float.NaN;
    }

    /** 目前攀爬進度（0 = 未攀爬或收起物品階段；(0, 1] = 攀爬動畫進度）。雙端與 F3+B 共用。 */
    public static float progress(Player p, float partialTick) {
        if (p.level().isClientSide) {
            ClimbState s = CLIENT_ACTIVE.get(p.getId());
            if (s == null || s.duration <= 0) return 0.0f;
            if (s.peek()) return PEEK_POSE;
            float climbTick = (s.tick + partialTick) - s.stowTicks;
            if (climbTick <= 0.0f) return 0.0f;
            return Mth.clamp(climbTick / (float) s.duration, 0.0f, 1.0f);
        }
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null || s.duration <= 0) return 0.0f;
        if (s.peek()) return PEEK_POSE;
        int climbTick = s.tick - s.stowTicks;
        if (climbTick <= 0) return 0.0f;
        return Mth.clamp(climbTick / (float) s.duration, 0.0f, 1.0f);
    }

    // ── 伺服器端權威狀態與廣播（不再每 tick 強行 teleport 覆寫位置，避免與客戶端封包互扯）──

    public static void startServer(ServerPlayer p, BlockPos wallPos, float yaw) {
        if (SERVER_ACTIVE.containsKey(p.getUUID())) return;
        if (!climbModeAllowed(p)) { // 大逃殺以外：窺探（計畫書 AO）
            if (!startPeekServer(p, wallPos, yaw)) { // 客戶端已先進入懸掛：拒絕時要叫它放掉
                PGNetwork.sendTo(p, new WallClimbSyncPacket(p.getId(), p.position(), p.position(), yaw, 0, 0, KIND_PEEK));
            }
            return;
        }
        if (!canStartBase(p)) return;
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos)) return;
        long now = level.getGameTime();
        Long cd = SERVER_COOLDOWN.get(p.getUUID());
        if (cd != null && now < cd) return;

        double dx = p.getX() - (wallPos.getX() + 0.5);
        double dz = p.getZ() - (wallPos.getZ() + 0.5);
        if (dx * dx + dz * dz > 1.85 * 1.85) return;

        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        ClimbTarget target = computeLanding(p, wallPos, yaw, fx, fz, takeoffGroundY(p));
        if (target == null) return;

        int stow = hasHeldItem(p) ? STOW_TICKS : 0;
        p.stopUsingItem();
        GunCompat.cancelGunAction(p);
        // 爬完客戶端會重新拿槍：那次不要把「收槍時間」算進等待（使用者回饋：舉槍動畫播完還不能開鏡／開槍）
        com.provinggrounds.compat.TaczRedraw.expect(p, 4000L);

        Vec3 start = p.position();
        int duration = DURATIONS[target.kind()];
        SERVER_ACTIVE.put(p.getUUID(), new ClimbState(start, target.targetPos(), yaw, stow, duration, false, target.kind()));
        p.fallDistance = 0.0f;
        com.provinggrounds.modes.br.ai.AISoundEventBus.noise(p, p.position()); // AI 聽得到翻爬聲

        if (stow == 0) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.6f, 1.15f);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.LADDER_STEP, SoundSource.PLAYERS, 0.5f, 1.25f);
        }
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, target.targetPos(), yaw, stow, duration, target.kind()));
    }

    private static boolean startPeekServer(ServerPlayer p, BlockPos wallPos, float yaw) {
        if (!canStartBase(p) || !peekModeAllowed(p) || !Float.isFinite(yaw)) return false;
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(wallPos)) return false;
        Long cd = SERVER_COOLDOWN.get(p.getUUID());
        if (cd != null && level.getGameTime() < cd) return false;
        double dx = p.getX() - (wallPos.getX() + 0.5);
        double dz = p.getZ() - (wallPos.getZ() + 0.5);
        if (dx * dx + dz * dz > 1.85 * 1.85) return false;
        double rad = Math.toRadians(yaw);
        ClimbTarget target = computePeek(p, wallPos, yaw, -Math.sin(rad), Math.cos(rad), takeoffGroundY(p));
        if (target == null) return false;
        p.stopUsingItem();
        GunCompat.cancelGunAction(p); // 收鏡、取消換彈
        Vec3 start = p.position();
        SERVER_ACTIVE.put(p.getUUID(), new ClimbState(start, target.targetPos(), yaw, 0, PEEK_TICKS, false, KIND_PEEK));
        p.fallDistance = 0.0f;
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.6f, 1.15f);
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), start, target.targetPos(), yaw, 0, PEEK_TICKS, KIND_PEEK));
        return true;
    }

    /** 結束窺探（鬆手、超時、狀態改變）；沒在窺探就不做事。 */
    public static void endPeek(ServerPlayer p) {
        if (isPeeking(p)) cancelServerImpl(p);
    }

    /** 對局開始／結束：所有人的窺探當下清掉。 */
    public static void endAllPeeks(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) endPeek(sp);
    }

    private static void tickPeek(ServerPlayer p, ClimbState s) {
        p.fallDistance = 0.0f;
        if (p.isUsingItem()) p.stopUsingItem();
        s.tick++;
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || p.isInWater() || PoseOverride.mustCrawl(p) || !peekModeAllowed(p)
            || p.position().distanceToSqr(s.peekPos()) > 1.5 * 1.5 || s.tick >= PEEK_TICKS) {
            cancelServerImpl(p);
        }
    }

    /** 窺探中受擊不掉落。 */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onPeekKnockback(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        if (!event.getEntity().level().isClientSide && isPeeking(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) endPeek(p);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) endPeek(p);
    }

    @SubscribeEvent
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) endPeek(p);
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
        SERVER_DASH_UNTIL.put(p.getUUID(), p.serverLevel().getGameTime() + DASH_TICKS);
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
        SERVER_COOLDOWN.put(p.getUUID(), level.getGameTime() + (s.peek() ? PEEK_COOLDOWN_TICKS : COOLDOWN_TICKS));
        p.fallDistance = 0.0f;
        if (!s.peek()) MeleeDrawSpeed.restartDraw(p); // 窺探結束當 tick 就能打，不重播切出
        level.playSound(null, p.getX(), p.getY(), p.getZ(),
            SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.45f, 0.9f);
        PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), s.yaw, 0, 0, s.kind));
        return true;
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player any = event.player;
        if (any.onGround()) {
            if (any.level().isClientSide) CLIENT_GROUND_Y.put(any.getId(), any.getY());
            else SERVER_GROUND_Y.put(any.getUUID(), any.getY());
        }
        boolean grounded = any.onGround() || any.isInWater() || any.getAbilities().flying; // 滯空計時（高牆動作判定）
        if (any.level().isClientSide) CLIENT_AIR.merge(any.getId(), 1, (a, b) -> grounded ? 0 : a + b);
        else SERVER_AIR.merge(any.getUUID(), 1, (a, b) -> grounded ? 0 : a + b);
        if (!(any instanceof ServerPlayer p)) return;
        Long dashUntil = SERVER_DASH_UNTIL.get(p.getUUID());
        if (dashUntil != null) {
            BattleRoyaleMode br = BattleRoyaleMode.get();
            if (p.serverLevel().getGameTime() >= dashUntil || p.isDeadOrDying() || p.isSpectator()
                || (br.isInPlay() && !br.isAliveParticipant(p.getUUID()))) clearDash(p);
        }
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return;
        if (s.peek()) {
            tickPeek(p, s);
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
        float frac = Mth.clamp(Math.max(0, s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
        Vec3 expected = interpolatePos(s.startPos, s.targetPos, frac);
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
            BlockPos below = BlockPos.containing(s.targetPos.x, s.targetPos.y - 0.15, s.targetPos.z);
            BlockState st = level.getBlockState(below);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), st.getSoundType().getStepSound(), SoundSource.PLAYERS, 0.6f, 1.05f);
            MeleeDrawSpeed.restartDraw(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SERVER_ACTIVE.remove(id);
        SERVER_COOLDOWN.remove(id);
        SERVER_AIR.remove(id);
        SERVER_DASH_UNTIL.remove(id);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && SERVER_ACTIVE.remove(p.getUUID()) != null) {
            PGNetwork.sendToAll(new WallClimbSyncPacket(p.getId(), p.position(), p.position(), p.getYRot(), 0, 0, KIND_MID));
        }
    }

    /** AI 敵人用（沒有客戶端接管移動）：伺服器上這次翻爬目前應該在的位置；沒在翻爬回傳 null。 */
    @Nullable
    public static Vec3 serverClimbPos(ServerPlayer p) {
        ClimbState s = SERVER_ACTIVE.get(p.getUUID());
        if (s == null) return null;
        float frac = Mth.clamp(Math.max(0, s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
        return interpolatePos(s.startPos, s.targetPos, frac);
    }

    // ── 客戶端狀態管理 ──

    public static void startClientLocal(Player p, ClimbTarget target) {
        boolean peek = target.kind() == KIND_PEEK;
        int stow = !peek && hasHeldItem(p) ? STOW_TICKS : 0;
        p.stopUsingItem();
        CLIENT_ACTIVE.put(p.getId(), new ClimbState(p.position(), target.targetPos(), target.yaw(), stow,
            peek ? PEEK_TICKS : DURATIONS[target.kind()], true, target.kind()));
    }

    public static void applyClientSync(int entityId, int localPlayerId, Vec3 start, Vec3 target, float yaw, int stowTicks, int duration, int kind) {
        if (duration <= 0) {
            CLIENT_ACTIVE.remove(entityId);
            return;
        }
        if (entityId == localPlayerId) {
            ClimbState existing = CLIENT_ACTIVE.get(entityId);
            if (existing != null && existing.local) return;
        }
        CLIENT_ACTIVE.put(entityId, new ClimbState(start, target, yaw, Math.max(0, stowTicks), duration, false, Math.max(KIND_LOW, Math.min(KIND_PEEK, kind))));
    }

    public static boolean isClientClimbing(int entityId) {
        return CLIENT_ACTIVE.containsKey(entityId);
    }

    /** 客戶端目前攀爬已經過幾 tick（未攀爬回傳 -1）。 */
    public static int clientClimbTick(int entityId) {
        ClimbState s = CLIENT_ACTIVE.get(entityId);
        return s != null ? s.tick : -1;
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

    /** 客戶端：窺探中按空白／前進——鬆手垂直掉落，不給水平速度。 */
    public static boolean dropClientLocal(Player localPlayer) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local || !s.peek()) return false;
        CLIENT_ACTIVE.remove(localPlayer.getId());
        clientCooldownUntilMs = System.currentTimeMillis() + PEEK_COOLDOWN_TICKS * 50L;
        localPlayer.setDeltaMovement(Vec3.ZERO);
        localPlayer.fallDistance = 0.0f;
        return true;
    }

    /**
     * 在本地玩家 LivingEntity.travel 階段直接步進翻爬位置（xo/yo/zo 之後、sendPosition 之前），
     * 取消原版重力與牆面碰撞擠壓，徹底消除第一人稱視角抖動。
     * @return true 代表目前正在翻爬並已接管本 tick 移動，呼叫端應取消原版 travel()。
     */
    public static boolean stepLocalTravel(Player localPlayer) {
        ClimbState s = CLIENT_ACTIVE.get(localPlayer.getId());
        if (s == null || !s.local) return false;
        if (s.peek()) return stepLocalPeek(localPlayer, s);

        s.tick++;
        if (s.tick <= s.stowTicks) {
            localPlayer.setPos(s.startPos.x, s.startPos.y, s.startPos.z);
        } else {
            float frac = Mth.clamp((s.tick - s.stowTicks) / (float) s.duration, 0.0f, 1.0f);
            Vec3 pos = interpolatePos(s.startPos, s.targetPos, frac);
            localPlayer.setPos(pos.x, pos.y, pos.z);
        }
        localPlayer.setDeltaMovement(Vec3.ZERO);
        localPlayer.fallDistance = 0.0f;

        if (s.tick >= s.totalTicks()) {
            localPlayer.setOnGround(true);
            clientCooldownUntilMs = System.currentTimeMillis() + COOLDOWN_TICKS * 50L;
            CLIENT_ACTIVE.remove(localPlayer.getId());
            Consumer<Player> cb = localFinishHandler;
            if (cb != null) cb.accept(localPlayer);
        }
        return true;
    }

    /** 窺探：固定在牆緣；死亡、觀戰或被傳送走就放掉；100 tick 到了鬆手。 */
    private static boolean stepLocalPeek(Player localPlayer, ClimbState s) {
        if (!localPlayer.isAlive() || localPlayer.isSpectator()
            || (s.lastSet != null && localPlayer.position().distanceToSqr(s.lastSet) > 1.0)) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
            return false;
        }
        s.tick++;
        if (s.tick >= PEEK_TICKS) {
            CLIENT_ACTIVE.remove(localPlayer.getId());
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

    /** ClientTickEvent 用：僅推進畫面中其他遠端玩家的攀爬動畫進度。 */
    public static void tickRemoteClients(int localPlayerId) {
        if (CLIENT_ACTIVE.isEmpty()) return;
        Iterator<Map.Entry<Integer, ClimbState>> it = CLIENT_ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ClimbState> e = it.next();
            ClimbState s = e.getValue();
            if (s.local && e.getKey() == localPlayerId) continue;
            s.tick++;
            if (s.tick >= s.totalTicks()) it.remove();
        }
    }

    public static void clearClient() {
        CLIENT_ACTIVE.clear();
        CLIENT_AIR.clear();
        clientCooldownUntilMs = 0L;
    }
}
