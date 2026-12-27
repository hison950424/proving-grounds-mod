package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.TacticalStepPacket;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: Footsteps.java
 * 目的: Phase 3 立體空間腳步與落地聲系統（所有模式通用，兩端共用）：
 *   - 五種移動姿態（衝刺 28m、一般 18m、靜走 9m、趴爬 6m、蹲走 4m）＋ 落地音效（一般 22m、飛撲砸地 32m）。
 *   - 衝刺首步（靜止／非衝刺切換進衝刺的第一步）額外 +12% 音量強化轉角預警。
 *   - 草植、樹葉、砂礫、鐵金屬、玻璃等高頻材質自動柔化（音量 ×0.78、音高 ×0.92）。
 *   - 伺服器端分發 TacticalStepPacket 給可聽見距離內的人類玩家；客戶端本人 0ms 本地播放。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Footsteps {

    @FunctionalInterface
    public interface LocalAudioHandler {
        void play(int actorId, ResourceLocation soundId, double x, double y, double z,
                  SpatialFootstepMath.PoseKind pose, SpatialFootstepMath.Relation relation,
                  boolean firstSprintStep, boolean highFreqMaterial);
    }

    private static volatile LocalAudioHandler localHandler;

    /** 伺服器：正在靜走的玩家。 */
    private static final Set<UUID> QUIET = ConcurrentHashMap.newKeySet();
    /** 客戶端：自己是否正在靜走（ClientMovement 每 tick 更新）。 */
    public static volatile boolean localQuiet;

    /** 衝刺首步偵測（伺服器 & 客戶端各記一組）：上次是否處於衝刺狀態。 */
    private static final Set<UUID> SERVER_WAS_SPRINTING = ConcurrentHashMap.newKeySet();
    private static volatile boolean clientWasSprinting;

    /** 落地去重與滯空追蹤（避免 playBlockFallSound 與 onGround 切換同幀重複播音）。 */
    private static final Map<UUID, Integer> SERVER_AIR_TICKS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SERVER_LAST_LAND_TICK = new ConcurrentHashMap<>();
    private static final Set<UUID> SERVER_WAS_DIVING = ConcurrentHashMap.newKeySet();
    /** 伺服器：每位玩家上次出腳步聲時的水平步距（walkDist），用來擋掉沒在移動的假腳步。 */
    private static final Map<UUID, Float> SERVER_LAST_STEP_WALK = new ConcurrentHashMap<>();
    /** 上一次出聲時的位置：原地來回抖動（AI 卡住來回、被拉扯的隊友）累積的步距不算，淨位移太小就不出聲。 */
    private static final Map<UUID, net.minecraft.world.phys.Vec3> SERVER_LAST_STEP_POS = new ConcurrentHashMap<>();
    private static final double MIN_NET_BETWEEN_STEPS = 0.4;
    private static final boolean DEBUG = Boolean.getBoolean("pg.footstepDebug");
    /** 兩次腳步聲之間水平步距至少要走這麼多（原版正常步伐約 0.6～1.0，趴爬／蹲走也遠大於此）。 */
    private static final float MIN_WALK_BETWEEN_STEPS = 0.25f;
    /** 伺服器：本次滯空期間的最高 Y（落地聲要求落差夠大，貼地 onGround 抖動不算落地）。 */
    /** 伺服器：已確實離地（滯空 ≥3 tick 或飛撲滯空）而尚未播過落地聲的玩家。沒有這個紀錄就不播落地聲（飛撲落地也一樣）。 */
    private static final Set<UUID> LAND_ARMED = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Double> SERVER_AIR_MAX_Y = new ConcurrentHashMap<>();
    /** 落地聲最少要有這麼多的垂直落差（原版起跳約 1.25，貼地抖動遠小於此）。 */
    private static final double MIN_LAND_DROP = 0.3;
    /** 偵錯：每人每秒統計（onGround 切換次數、腳步聲次數、落地聲次數），只在有事件時才寫一行。 */
    private static final Map<UUID, int[]> DBG = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> DBG_LAST_GROUND = new ConcurrentHashMap<>();
    private static int clientAirTicks;
    private static boolean clientWasDiving;
    private static long clientLastLandMs;

    private Footsteps() {}

    public static void setLocalAudioHandler(@Nullable LocalAudioHandler handler) {
        localHandler = handler;
    }

    public static void setQuiet(UUID id, boolean quiet) {
        if (quiet) QUIET.add(id); else QUIET.remove(id);
    }

    public static boolean quiet(Player p) {
        if (!p.isInWater() && p.getPose() == Pose.SWIMMING) return false;
        return p.level().isClientSide() ? (p.isLocalPlayer() && localQuiet) : QUIET.contains(p.getUUID());
    }

    public static void clearClient() {
        localQuiet = false;
        clientWasSprinting = false;
        clientAirTicks = 0;
        clientWasDiving = false;
        clientLastLandMs = 0L;
    }

    public static void clearServerPlayer(UUID id) {
        QUIET.remove(id);
        SERVER_WAS_SPRINTING.remove(id);
        SERVER_AIR_TICKS.remove(id);
        SERVER_LAST_LAND_TICK.remove(id);
        SERVER_WAS_DIVING.remove(id);
        SERVER_LAST_STEP_WALK.remove(id);
        SERVER_LAST_STEP_POS.remove(id);
        SERVER_AIR_MAX_Y.remove(id);
        LAND_ARMED.remove(id);
        DBG.remove(id);
        DBG_LAST_GROUND.remove(id);
    }

    /** 重生、換維度、登入、跳傘落地：伺服器端每人的步距與落地基準全部重設（舊玩家物件的 walkDist 與位置不可沿用）。 */
    @SubscribeEvent
    public static void onRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent e) {
        clearServerPlayer(e.getEntity().getUUID());
        if (e.getEntity() instanceof ServerPlayer sp) ProneManager.resetDive(sp); // 飛撲紀錄與客戶端飛撲旗標一併重設
    }
    @SubscribeEvent
    public static void onDimChange(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent e) { clearServerPlayer(e.getEntity().getUUID()); }
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) { clearServerPlayer(e.getEntity().getUUID()); }

    private static void dbg(UUID id, int idx) { if (DEBUG) DBG.computeIfAbsent(id, k -> new int[3])[idx]++; }

    /** 判定是否屬於高頻尖銳材質（草植、樹葉、砂礫／砂、鐵金屬、玻璃等），套用 0.78x 音量 × 0.92x 音高柔化。 */
    public static boolean isHighFrequencyMaterial(SoundType st) {
        return st == SoundType.METAL || st == SoundType.ANVIL || st == SoundType.CHAIN
            || st == SoundType.COPPER || st == SoundType.NETHERITE_BLOCK || st == SoundType.LANTERN
            || st == SoundType.GLASS || st == SoundType.AMETHYST || st == SoundType.AMETHYST_CLUSTER || st == SoundType.CALCITE
            || st == SoundType.GRAVEL || st == SoundType.SAND || st == SoundType.SUSPICIOUS_SAND || st == SoundType.SUSPICIOUS_GRAVEL
            || st == SoundType.SNOW || st == SoundType.POWDER_SNOW
            || st == SoundType.GRASS || st == SoundType.MOSS || st == SoundType.MOSS_CARPET
            || st == SoundType.AZALEA_LEAVES || st == SoundType.CHERRY_LEAVES
            || st == SoundType.VINE || st == SoundType.BAMBOO_SAPLING || st == SoundType.CROP || st == SoundType.ROOTED_DIRT;
    }

    public static SpatialFootstepMath.PoseKind detectPose(Player p) {
        if (!p.isInWater() && (p.getPose() == Pose.SWIMMING || (!p.level().isClientSide() && ProneManager.isProne(p.getUUID())))) {
            return SpatialFootstepMath.PoseKind.PRONE_CRAWL;
        }
        if (p.isShiftKeyDown() || p.isCrouching()) {
            return SpatialFootstepMath.PoseKind.SNEAK;
        }
        if (quiet(p)) {
            return SpatialFootstepMath.PoseKind.SLOW_WALK;
        }
        if (p.isSprinting()) {
            return SpatialFootstepMath.PoseKind.SPRINT;
        }
        return SpatialFootstepMath.PoseKind.WALK;
    }

    private static float clientLastStepWalk = -1f;

    /** 玩家腳步聲主入口（EntitySpecialMixin 攔截原版 playStepSound 後呼叫）。 */
    public static boolean play(Player p, BlockPos pos, BlockState state) {
        if (state.liquid()) return false;
        if (SpecialHooks.silent(p) || p.isSpectator()) return true;

        SoundType st = state.getSoundType(p.level(), pos, p);
        ResourceLocation soundId = st.getStepSound().getLocation();
        boolean highFreq = isHighFrequencyMaterial(st);
        SpatialFootstepMath.PoseKind pose = detectPose(p);

        if (p.level().isClientSide()) {
            if (!p.isLocalPlayer()) return true; // 遠端玩家腳步由伺服器 TacticalStepPacket 精準同步，不重複觸發
            // 站著不動卻出聲（蹬牆跳後殘留的位移讓 moveDist 一直累積）：跟伺服器一樣，自上次出聲起水平步距沒增加夠就不出聲
            float walkNow = p.walkDist;
            if (clientLastStepWalk >= 0 && walkNow >= clientLastStepWalk && walkNow - clientLastStepWalk < MIN_WALK_BETWEEN_STEPS) return true;
            clientLastStepWalk = walkNow;
            boolean firstSprint = (pose == SpatialFootstepMath.PoseKind.SPRINT) && !clientWasSprinting;
            clientWasSprinting = (pose == SpatialFootstepMath.PoseKind.SPRINT);
            LocalAudioHandler h = localHandler;
            if (h != null) {
                h.play(p.getId(), soundId, p.getX(), p.getY(), p.getZ(),
                    pose, SpatialFootstepMath.Relation.SELF, firstSprint, highFreq);
            }
            return true;
        }

        if (!(p instanceof ServerPlayer sp)) return false;
        // 站著不動卻出聲：原版步距 moveDist 含垂直位移，貼地抖動（樓梯、半磚邊緣、位置微調）也會累積出聲。
        // 水平步距 walkDist 只算水平移動，自上次出聲起沒有真的往前走就不出聲。
        Float lastWalk = SERVER_LAST_STEP_WALK.get(sp.getUUID());
        float walkNow = sp.walkDist;
        if (lastWalk != null && walkNow >= lastWalk && walkNow - lastWalk < MIN_WALK_BETWEEN_STEPS) return true;
        net.minecraft.world.phys.Vec3 lastPos = SERVER_LAST_STEP_POS.get(sp.getUUID());
        if (lastPos != null && Math.hypot(sp.getX() - lastPos.x, sp.getZ() - lastPos.z) < MIN_NET_BETWEEN_STEPS) {
            if (DEBUG) com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 擋下原地腳步 {} ai={} walkDist={} net={}", sp.getGameProfile().getName(), sp instanceof AiPlayer, walkNow, Math.hypot(sp.getX() - lastPos.x, sp.getZ() - lastPos.z));
            return true;
        }
        SERVER_LAST_STEP_POS.put(sp.getUUID(), sp.position());
        dbg(sp.getUUID(), 1);
        if (DEBUG) com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 發聲 {} ai={} pose={} walkDist={} pos={}", sp.getGameProfile().getName(), sp instanceof AiPlayer, pose, walkNow, sp.position());
        SERVER_LAST_STEP_WALK.put(sp.getUUID(), walkNow);
        boolean wasSprint = SERVER_WAS_SPRINTING.contains(sp.getUUID());
        boolean firstSprint = (pose == SpatialFootstepMath.PoseKind.SPRINT) && !wasSprint;
        if (pose == SpatialFootstepMath.PoseKind.SPRINT) SERVER_WAS_SPRINTING.add(sp.getUUID());
        else SERVER_WAS_SPRINTING.remove(sp.getUUID());

        dispatchFromServer(sp, soundId, pose, firstSprint, highFreq);
        return true;
    }

    /** 原版跌落音效攔截入口（LivingSpecialMixin）。 */
    public static void playLandingFromVanillaFall(Player p) {
        boolean dive = !p.level().isClientSide() && ProneManager.isMidairDiving(p);
        playLanding(p, dive);
    }

    /** 播放獨立的落地／飛撲砸地音效（一般 22m / Pitch 0.82，飛撲 32m / Pitch 0.75）。 */
    public static void playLanding(Player p, boolean dive) {
        if (p == null || p.isSpectator() || SpecialHooks.silent(p)) return;
        BlockPos below = BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ());
        BlockState state = p.level().getBlockState(below);
        if (state.isAir()) {
            below = p.getOnPos();
            state = p.level().getBlockState(below);
        }
        SoundType st = state.getSoundType(p.level(), below, p);
        ResourceLocation soundId = st.getFallSound().getLocation();
        boolean highFreq = isHighFrequencyMaterial(st);
        SpatialFootstepMath.PoseKind pose = dive ? SpatialFootstepMath.PoseKind.LAND_DIVE : SpatialFootstepMath.PoseKind.LAND_NORMAL;

        if (p.level().isClientSide()) {
            if (!p.isLocalPlayer()) return;
            long nowMs = System.currentTimeMillis();
            if (nowMs - clientLastLandMs < 180L) return;
            clientLastLandMs = nowMs;
            LocalAudioHandler h = localHandler;
            if (h != null) {
                h.play(p.getId(), soundId, p.getX(), p.getY(), p.getZ(),
                    pose, SpatialFootstepMath.Relation.SELF, false, highFreq);
            }
            return;
        }

        if (!(p instanceof ServerPlayer sp)) return;
        if (!LAND_ARMED.remove(sp.getUUID())) { // 沒有真的離地過就不播（飛撲紀錄卡住、onGround 抖動都擋在這）
            if (DEBUG) com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 擋下落地聲（未離地過） {} dive={} {}", sp.getGameProfile().getName(), dive, ProneManager.debugState(sp.getUUID()));
            return;
        }
        long now = sp.server.getTickCount();
        Long last = SERVER_LAST_LAND_TICK.get(sp.getUUID());
        if (last != null && now - last < 4L) return;
        SERVER_LAST_LAND_TICK.put(sp.getUUID(), now);
        dbg(sp.getUUID(), 2);
        if (DEBUG) com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 發落地聲 {} 飛撲={} {} pos={}", sp.getGameProfile().getName(), dive, ProneManager.debugState(sp.getUUID()), sp.position());
        dispatchFromServer(sp, soundId, pose, false, highFreq);
    }

    /** 客戶端每 tick 偵測本人跳躍／飛撲落地（確保低高度跳躍與飛撲砸地不漏播）。 */
    public static void tickClientLanding(Player p, boolean localDivingNow) {
        if (p == null || !p.level().isClientSide() || !p.isLocalPlayer()) return;
        if (!p.isAlive() || p.isSpectator() || p.isInWater() || p.onClimbable() || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) {
            clientAirTicks = 0;
            clientWasDiving = false;
            return;
        }
        if (p.onGround()) {
            if (clientAirTicks >= 4 || clientWasDiving) {
                playLanding(p, clientWasDiving);
            }
            clientAirTicks = 0;
            clientWasDiving = false;
        } else {
            clientAirTicks++;
            if (localDivingNow) clientWasDiving = true;
        }
    }

    /** 伺服器每 tick 追蹤一般跳躍／AI 落地音效與衝刺狀態清理。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        debugFlush(server);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!sp.isAlive() || sp.isSpectator()) {
                SERVER_AIR_TICKS.remove(sp.getUUID());
                SERVER_WAS_SPRINTING.remove(sp.getUUID());
                SERVER_WAS_DIVING.remove(sp.getUUID());
                continue;
            }
            if (!sp.isSprinting()) SERVER_WAS_SPRINTING.remove(sp.getUUID());
            if (sp.isInWater() || sp.onClimbable() || sp.isPassenger() || sp.isFallFlying() || sp.getAbilities().flying) {
                SERVER_AIR_TICKS.remove(sp.getUUID());
                SERVER_AIR_MAX_Y.remove(sp.getUUID());
                SERVER_WAS_DIVING.remove(sp.getUUID());
                continue;
            }
            if (DEBUG) {
                Boolean lg = DBG_LAST_GROUND.put(sp.getUUID(), sp.onGround());
                if (lg != null && lg != sp.onGround()) dbg(sp.getUUID(), 0);
            }
            if (sp.onGround()) {
                int air = SERVER_AIR_TICKS.getOrDefault(sp.getUUID(), 0);
                boolean dive = SERVER_WAS_DIVING.remove(sp.getUUID()) || ProneManager.divePendingLanding(sp);
                Double maxY = SERVER_AIR_MAX_Y.remove(sp.getUUID());
                boolean droppedEnough = maxY != null && maxY - sp.getY() >= MIN_LAND_DROP;
                if ((air >= 4 && droppedEnough) || dive) {
                    playLanding(sp, dive);
                } else if (air < 4 || !droppedEnough) {
                    LAND_ARMED.remove(sp.getUUID()); // 沒有真的落地（落差不足的抖動），解除
                }
                if (DEBUG && air >= 4 && !((air >= 4 && droppedEnough) || dive)) {
                    com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 擋下落地聲（落差不足） {} air={} drop={}", sp.getGameProfile().getName(), air, maxY == null ? null : maxY - sp.getY());
                }
                SERVER_AIR_TICKS.put(sp.getUUID(), 0);
            } else {
                SERVER_AIR_MAX_Y.merge(sp.getUUID(), sp.getY(), Math::max);
                int airNow = SERVER_AIR_TICKS.merge(sp.getUUID(), 1, Integer::sum);
                if (airNow >= 3) LAND_ARMED.add(sp.getUUID());
                if (ProneManager.isMidairDiving(sp)) { SERVER_WAS_DIVING.add(sp.getUUID()); LAND_ARMED.add(sp.getUUID()); }
            }
        }
    }

    /** 偵錯日誌：每人每秒最多一行（有 onGround 切換、腳步聲或落地聲才寫）。 */
    private static void debugFlush(MinecraftServer server) {
        if (!DEBUG || server.getTickCount() % 20 != 0) return;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            int[] c = DBG.get(sp.getUUID());
            if (c == null || (c[0] == 0 && c[1] == 0 && c[2] == 0)) continue;
            com.provinggrounds.ProvingGroundsMod.LOGGER.info("[footstep] 每秒統計 {} ai={} pos={} onGround切換={} 腳步聲={} 落地聲={} fallFlying={} vel={}",
                sp.getGameProfile().getName(), sp instanceof AiPlayer, sp.position(), c[0], c[1], c[2], sp.isFallFlying(), sp.getDeltaMovement());
            c[0] = c[1] = c[2] = 0;
        }
    }

    private static void dispatchFromServer(ServerPlayer actor, ResourceLocation soundId,
                                         SpatialFootstepMath.PoseKind pose,
                                         boolean firstSprintStep, boolean highFreqMaterial) {
        MinecraftServer server = actor.server;
        TeamManager tm = TeamManager.get();
        double limitSq = (pose.maxRange + 4.0) * (pose.maxRange + 4.0);
        for (ServerPlayer listener : server.getPlayerList().getPlayers()) {
            if (listener == actor || listener instanceof AiPlayer) continue;
            if (listener.level() != actor.level()) continue;
            if (listener.distanceToSqr(actor) > limitSq) continue;
            SpatialFootstepMath.Relation rel = tm.isSameTeam(listener, actor)
                ? SpatialFootstepMath.Relation.TEAMMATE
                : SpatialFootstepMath.Relation.ENEMY;
            PGNetwork.sendTo(listener, new TacticalStepPacket(
                actor.getId(), soundId, actor.getX(), actor.getY(), actor.getZ(),
                pose, rel, firstSprintStep, highFreqMaterial));
        }
    }
}
