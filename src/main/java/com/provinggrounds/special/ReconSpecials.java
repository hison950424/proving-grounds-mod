package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.modes.br.ai.AISoundEventBus;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.KillFeedPacket;
import com.provinggrounds.network.KillNoticePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.venue.VenueCombat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: ReconSpecials.java
 * 目的: 批 15 偵測、欺敵、防護類特殊道具的伺服器端：無人偵察機、X 光透視眼鏡、假聲產生器、死屍偽裝、全反擊護盾、「這不是外掛?」。
 *   假信號槍在 AirdropManager（假空投箱沿用假箱的陷阱）；客戶端（換鏡頭、畫盾、鎖頭）在 client/ClientRecon。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ReconSpecials {

    private static final int DRONE_TICKS = 200, XRAY_TICKS = 400, SOUND_TICKS = 300, CORPSE_TICKS = 100, SHIELD_TICKS = 100, AIMBOT_TICKS = 140;
    private static final double DRONE_SPEED = 0.35, DRONE_VIEW = 30, DRONE_CONE = 40, XRAY_RADIUS = 20, AIM_RANGE = 50;
    private static final float DRONE_HEALTH = 75;
    /** 護盾擋下正面左右各幾度。 */
    private static final double SHIELD_HALF_ANGLE = 60;
    /** 無人機實體的標籤（不算擊殺；伺服器當掉後殘留的不載入）。 */
    public static final String DRONE_TAG = "pg_drone";

    /** 遙控按鍵的位元（DroneInputPacket）。 */
    public static final int FORWARD = 1, BACK = 2, LEFT = 4, RIGHT = 8, UP = 16, DOWN = 32;

    private ReconSpecials() {}

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    private static void sound(ServerPlayer p, SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 入口（SpecialUse 呼叫）。回傳 false = 沒有用掉。 */
    static boolean use(ServerPlayer p, SpecialType type) {
        long now = p.server.getTickCount();
        switch (type) {
            case DRONE -> { return launchDrone(p, now); }
            case XRAY -> {
                XRAYS.put(p.getUUID(), now + XRAY_TICKS);
                sound(p, SoundEvents.SPYGLASS_USE, 1.2f, 1.2f);
            }
            case FAKE_SOUND -> {
                NOISES.add(new Noise(p.serverLevel(), p.position(), now + SOUND_TICKS, p.getUUID()));
                sound(p, SoundEvents.NOTE_BLOCK_BIT.value(), 0.8f, 1.5f);
            }
            case FAKE_CORPSE -> playDead(p, now);
            case REFLECT_SHIELD -> {
                Engines.effect(p, SpecialRegistry.REFLECT_SHIELD.get(), SHIELD_TICKS, 0);
                sound(p, SoundEvents.BEACON_ACTIVATE, 1f, 1.8f);
            }
            case AIMBOT -> {
                Engines.effect(p, SpecialRegistry.AIMBOT.get(), AIMBOT_TICKS, 0);
                msg(p, "7 秒內開鏡自動鎖頭", ChatFormatting.RED);
                sound(p, SoundEvents.BEACON_POWER_SELECT, 1f, 2f);
            }
            default -> { return false; }
        }
        return true;
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickDrones(server, now);
        tickNoises(server, now);
        tickCorpses(server, now);
        tickXray(server, now);
        if (now % 2 == 0) tickAim(server);
    }

    static void cleanup(MinecraftServer server) {
        for (UUID id : List.copyOf(DRONES.keySet())) endDrone(id, server);
        for (UUID id : List.copyOf(CORPSES.keySet())) reveal(id, server);
        BOOMS.clear();
        NOISES.clear();
        XRAYS.clear();
        SEEN.clear();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) { cleanup(event.getServer()); }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        endDrone(p.getUUID(), p.server);
        if (CORPSES.containsKey(p.getUUID())) {
            clearDisguise(p);
            reveal(p.getUUID(), p.server);
        }
        XRAYS.remove(p.getUUID());
        // 效果會存進玩家資料：不要讓他下次登入還卡在遙控狀態
        if (p.removeEffect(SpecialRegistry.DRONE_CTRL.get())) p.removeEffect(SpecialRegistry.ROOTED.get());
    }

    // ── 無人偵察機 ───────────────────────────────────────────────────────────

    private static final class Drone {
        final ServerLevel level;
        final Mob body;
        final long end;
        final boolean ai;
        float yaw, pitch;
        int bits;

        Drone(ServerLevel level, Mob body, long end, boolean ai) {
            this.level = level;
            this.body = body;
            this.end = end;
            this.ai = ai;
        }
    }

    private static final Map<UUID, Drone> DRONES = new HashMap<>();
    private record Boom(ServerLevel level, Vec3 pos, long at, UUID owner) {}
    private static final List<Boom> BOOMS = new ArrayList<>();

    private static boolean launchDrone(ServerPlayer p, long now) {
        if (DRONES.containsKey(p.getUUID())) { msg(p, "無人機還在飛", ChatFormatting.RED); return false; }
        ServerLevel level = p.serverLevel();
        Mob body = EntityType.ALLAY.create(level);
        if (body == null) return false;
        // 面前有牆就停在牆前，不要生在牆裡或牆後
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle(), at = eye.add(look.scale(1.5));
        HitResult wall = level.clip(new ClipContext(eye, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS) at = eye.add(look.scale(Math.max(0, wall.getLocation().distanceTo(eye) - 0.4)));
        body.moveTo(at.x, at.y - 0.3, at.z, p.getYRot(), p.getXRot());
        body.setNoAi(true);
        body.setNoGravity(true);
        body.setSilent(true);
        body.setPersistenceRequired();
        body.addTag(DRONE_TAG);
        body.setCustomName(Component.literal("無人機").withStyle(ChatFormatting.GREEN));
        var hp = body.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(DRONE_HEALTH);
        body.setHealth(DRONE_HEALTH);
        if (!level.addFreshEntity(body)) return false;
        boolean ai = p instanceof AiPlayer;
        Drone d = new Drone(level, body, now + DRONE_TICKS, ai);
        d.yaw = p.getYRot();
        d.pitch = p.getXRot();
        DRONES.put(p.getUUID(), d);
        if (!ai) { // 本體不能動，畫面換成無人機
            p.stopUsingItem();
            p.closeContainer();
            Engines.effect(p, SpecialRegistry.ROOTED.get(), DRONE_TICKS + 10, 0);
            Engines.effect(p, SpecialRegistry.DRONE_CTRL.get(), DRONE_TICKS + 10, 0);
            PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.CAMERA, body.getId() + 1, 0));
            msg(p, "遙控無人機：跳躍上升、蹲下下降、特殊道具鍵引爆", ChatFormatting.GREEN);
        }
        sound(p, SoundEvents.BEE_LOOP_AGGRESSIVE, 1f, 1.6f);
        return true;
    }

    /** 正在親自遙控無人機。 */
    static boolean piloting(ServerPlayer p) {
        Drone d = DRONES.get(p.getUUID());
        return d != null && !d.ai;
    }

    /** 遙控中再按特殊道具鍵：跟被打爆一樣，1 秒後閃光與爆炸，畫面回到本體。 */
    static void detonateDrone(ServerPlayer p) {
        Drone d = DRONES.get(p.getUUID());
        if (d == null) return;
        blowUp(p, d);
        endDrone(p.getUUID(), p.server);
    }

    private static void blowUp(ServerPlayer owner, Drone d) {
        Vec3 at = d.body.position();
        Tripwires.flashAt(d.level, at.add(0, 0.3, 0), owner, Vec3.ZERO, 20);
        BOOMS.add(new Boom(d.level, at, owner.server.getTickCount() + 20L, owner.getUUID()));
    }

    /** 客戶端每 tick 回報的視角與按鍵（DroneInputPacket）。 */
    public static void droneInput(ServerPlayer p, float yaw, float pitch, int bits) {
        Drone d = DRONES.get(p.getUUID());
        if (d == null || d.ai || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        d.yaw = Mth.wrapDegrees(yaw);
        d.pitch = Mth.clamp(pitch, -90f, 90f);
        d.bits = bits;
    }

    private static void endDrone(UUID owner, MinecraftServer server) {
        Drone d = DRONES.remove(owner);
        if (d == null) return;
        if (!d.body.isRemoved()) d.body.discard();
        ServerPlayer p = server.getPlayerList().getPlayer(owner);
        if (p == null || d.ai) return;
        p.removeEffect(SpecialRegistry.ROOTED.get());
        p.removeEffect(SpecialRegistry.DRONE_CTRL.get());
        PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.CAMERA, 0, 0));
    }

    /** 這組按鍵的飛行方向（長度 1，沒按或互相抵消就是 0）。 */
    static Vec3 heading(float yaw, float pitch, int bits) {
        Vec3 look = Vec3.directionFromRotation(pitch, yaw), flat = Vec3.directionFromRotation(0, yaw);
        Vec3 right = new Vec3(-flat.z, 0, flat.x), v = Vec3.ZERO;
        if ((bits & FORWARD) != 0) v = v.add(look);
        if ((bits & BACK) != 0) v = v.subtract(look);
        if ((bits & LEFT) != 0) v = v.subtract(right);
        if ((bits & RIGHT) != 0) v = v.add(right);
        if ((bits & UP) != 0) v = v.add(0, 1, 0);
        if ((bits & DOWN) != 0) v = v.add(0, -1, 0);
        return v.lengthSqr() < 1.0e-4 ? Vec3.ZERO : v.normalize();
    }

    private static void tickDrones(MinecraftServer server, long now) {
        for (var en : List.copyOf(DRONES.entrySet())) {
            Drone d = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null || !p.isAlive() || p.isSpectator() || p.level() != d.level || BattleRoyaleMode.get().isDowned(p.getUUID())) {
                endDrone(en.getKey(), server);
                continue;
            }
            if (!d.body.isAlive()) { // 被打爆
                blowUp(p, d);
                endDrone(en.getKey(), server);
                continue;
            }
            if (now >= d.end) { endDrone(en.getKey(), server); continue; }
            Vec3 eye = d.body.getEyePosition();
            if (d.ai) { // AI 的無人機自動飛向最近的敵人，停在 6 格外
                LivingEntity t = Targets.nearestEnemy(p, 40);
                d.bits = 0;
                if (t != null) {
                    Vec3 to = t.getEyePosition().subtract(eye);
                    d.yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
                    d.pitch = (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG);
                    if (to.lengthSqr() > 36) d.bits = FORWARD;
                }
            }
            Vec3 v = heading(d.yaw, d.pitch, d.bits);
            if (v != Vec3.ZERO) d.body.move(MoverType.SELF, v.scale(DRONE_SPEED));
            d.body.setYRot(d.yaw);
            d.body.setXRot(d.pitch);
            d.body.setYHeadRot(d.yaw);
            d.body.setYBodyRot(d.yaw);
            if (now % 5 == 0) markSeen(p, d);
        }
        for (Boom b : List.copyOf(BOOMS)) {
            if (b.at() > now) continue;
            BOOMS.remove(b);
            Engines.shockwave(b.level(), b.pos(), 3, 20, 0, server.getPlayerList().getPlayer(b.owner()), true, SpecialType.DRONE);
            ZoneFx.burst(b.level(), b.pos().add(0, 0.5, 0), 3.0, ZoneFx.ORANGE, 12);
            if (BattleRoyaleMode.get().isRunning()) BlockProtection.mineBlast(b.level(), b.pos(), 3.0); // 只有大逃殺才炸地形
        }
    }

    /** 無人機鏡頭裡看得到的敵人：發光 1 秒，只有使用者與隊友看得到。 */
    private static void markSeen(ServerPlayer p, Drone d) {
        Vec3 eye = d.body.getEyePosition(), look = Vec3.directionFromRotation(d.pitch, d.yaw);
        for (LivingEntity t : Targets.all(d.level)) {
            if (!Targets.enemy(p, t) || t.distanceToSqr(d.body) > DRONE_VIEW * DRONE_VIEW) continue;
            Vec3 to = t.getEyePosition();
            if (to.subtract(eye).normalize().dot(look) < Math.cos(Math.toRadians(DRONE_CONE))) continue;
            if (d.level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, d.body)).getType() != HitResult.Type.MISS
                || SpecialWorld.smokeBlocks(d.level, eye, to)) continue;
            outline(t, GlowManager.Audience.TEAM, p, 1.0);
        }
    }

    /** 玩家用我們的發光名單；村民用原版發光。 */
    private static void outline(LivingEntity t, GlowManager.Audience audience, ServerPlayer user, double seconds) {
        if (t instanceof ServerPlayer tp) GlowManager.add(tp, audience, user, false, seconds, false);
        else t.addEffect(new MobEffectInstance(MobEffects.GLOWING, (int) (seconds * 20) + 2, 0, false, false));
    }

    /** 無人機是悅靈做的：不能把手上的東西交給它。 */
    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget().getTags().contains(DRONE_TAG)) event.setCanceled(true);
    }

    /** 伺服器當掉後留在存檔裡的無人機：沒有人控制，不載入。 */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getTags().contains(DRONE_TAG)) event.setCanceled(true);
    }

    // ── X 光透視眼鏡 ─────────────────────────────────────────────────────────

    private static final Map<UUID, Long> XRAYS = new HashMap<>();
    /** 上次取樣的位置（真人玩家在伺服器端沒有可靠的速度，要自己比對位置）。 */
    private static final Map<UUID, Vec3> SEEN = new HashMap<>();
    private static final int XRAY_EVERY = 4;

    /** 兩次取樣之間算不算在移動。 */
    static boolean moved(@Nullable Vec3 before, Vec3 now) {
        if (before == null) return false;
        Vec3 d = now.subtract(before);
        return d.horizontalDistance() > 0.08 || Math.abs(d.y) > 0.2;
    }

    private static void tickXray(MinecraftServer server, long now) {
        XRAYS.values().removeIf(end -> end <= now);
        if (XRAYS.isEmpty()) { SEEN.clear(); return; }
        if (now % XRAY_EVERY != 0) return;
        Map<UUID, Vec3> fresh = new HashMap<>();
        for (UUID id : XRAYS.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || !p.isAlive()) continue;
            for (LivingEntity t : Targets.around(p.serverLevel(), p.position(), XRAY_RADIUS)) {
                if (t == p) continue;
                fresh.put(t.getUUID(), t.position());
                if (!moved(SEEN.get(t.getUUID()), t.position())) continue;
                outline(t, GlowManager.Audience.ONE, p, 0.4);
                if (p instanceof AiPlayer ai && t instanceof ServerPlayer && Targets.enemy(p, t)) ai.xrayClue(t.getUUID(), t.position());
            }
        }
        SEEN.clear();
        SEEN.putAll(fresh);
    }

    // ── 假聲產生器 ───────────────────────────────────────────────────────────

    private record Noise(ServerLevel level, Vec3 center, long end, UUID owner) {}
    private static final List<Noise> NOISES = new ArrayList<>();

    private static void tickNoises(MinecraftServer server, long now) {
        NOISES.removeIf(n -> n.end() <= now);
        if (now % 12 != 0) return;
        for (Noise n : NOISES) {
            RandomSource r = n.level().getRandom();
            if (r.nextBoolean()) continue;
            double a = r.nextDouble() * Math.PI * 2, dist = 3 + r.nextDouble() * 12;
            Vec3 at = n.center().add(Math.cos(a) * dist, 0, Math.sin(a) * dist);
            SoundEvent s = switch (r.nextInt(4)) {
                case 0 -> SoundEvents.STONE_STEP;
                case 1 -> SoundEvents.PLAYER_SMALL_FALL;
                case 2 -> SoundEvents.CROSSBOW_LOADING_MIDDLE;
                default -> SoundEvents.GENERIC_EAT;
            };
            n.level().playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, 1.1f, 0.9f + r.nextFloat() * 0.3f);
            ServerPlayer owner = server.getPlayerList().getPlayer(n.owner());
            if (owner != null) AISoundEventBus.noise(owner, at); // 讓敵方 AI 以為那裡有人
        }
    }

    // ── 死屍偽裝 ─────────────────────────────────────────────────────────────

    /** 偽裝中的人：到期時間與假墓碑位置（墓碑往下掉時會更新；放不下時是 null）。 */
    private static final class Corpse {
        final ServerLevel level;
        final long end;
        @Nullable BlockPos tomb;
        Corpse(ServerLevel level, long end, @Nullable BlockPos tomb) { this.level = level; this.end = end; this.tomb = tomb; }
    }
    private static final Map<UUID, Corpse> CORPSES = new HashMap<>();
    private static boolean shootHooked;

    private static void playDead(ServerPlayer p, long now) {
        reveal(p.getUUID(), p.server); // 連續用兩次：先收掉上一座
        CORPSES.put(p.getUUID(), new Corpse(p.serverLevel(), now + CORPSE_TICKS, Tombstones.placeFake(p)));
        fakeDeathNotice(p);
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, CORPSE_TICKS, 0, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, CORPSE_TICKS, 1, false, false, true));
        sound(p, SoundEvents.WITHER_DEATH, 0.6f, 1.6f);
    }

    /** 假的陣亡播報：隨機挑一位敵人當擊殺者，用跟真的淘汰一樣的擊殺紀錄。 */
    private static void fakeDeathNotice(ServerPlayer victim) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        var arena = ArenaManager.current();
        boolean inArena = arena != null && arena.isParticipant(victim.getUUID());
        List<ServerPlayer> foes = new ArrayList<>();
        for (ServerPlayer o : victim.server.getPlayerList().getPlayers()) {
            if (o == victim || !o.isAlive() || o.isSpectator() || TeamManager.get().isSameTeam(o, victim)) continue;
            if (inArena ? !arena.isParticipant(o.getUUID()) || Engines.ally(victim, o) : br.isInPlay() && !br.isAliveParticipant(o.getUUID())) continue;
            foes.add(o);
        }
        RandomSource r = victim.getRandom();
        ServerPlayer killer = foes.isEmpty() ? null : foes.get(r.nextInt(foes.size()));
        String name = victim.getGameProfile().getName(), by = killer == null ? "" : killer.getGameProfile().getName();
        int flags = KillNoticePacket.flags(killer != null && r.nextInt(4) == 0);
        if (inArena) {
            com.provinggrounds.core.KillEvents.arenaFakeKill(arena, killer, victim, flags);
            return;
        }
        PGNetwork.sendToAll(new KillFeedPacket(by, killer == null ? 0xFFFFFF : br.colorOf(killer.getUUID()), name, br.colorOf(victim.getUUID()), false, flags));
    }

    /** 假墓碑往下掉了（Tombstones.moved）。 */
    public static void tombMoved(ServerLevel level, BlockPos from, BlockPos to) {
        for (Corpse c : CORPSES.values()) if (c.level == level && from.equals(c.tomb)) c.tomb = to.immutable();
    }

    /** 有人打開假墓碑：敵人發光 3 秒並震盪，墓碑消失；自己與隊友打開沒事。 */
    public static void fakeCorpseOpened(ServerPlayer opener, BlockPos pos, UUID ownerId) {
        ServerPlayer owner = opener.server.getPlayerList().getPlayer(ownerId);
        if (opener.getUUID().equals(ownerId) || owner != null && Engines.ally(owner, opener)) {
            msg(opener, "這是假墓碑", ChatFormatting.GRAY);
            return;
        }
        ServerLevel level = opener.serverLevel();
        GlowManager.add(opener, GlowManager.Audience.ALL, null, false, 3.0);
        Engines.concuss(opener, 60);
        Tombstones.removeFake(level, pos);
        Corpse c = CORPSES.get(ownerId);
        if (c != null && pos.equals(c.tomb)) c.tomb = null;
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1f, 1.5f);
    }

    /** 偽裝結束：現形，假墓碑一併消失。 */
    private static void reveal(UUID id, MinecraftServer server) {
        Corpse c = CORPSES.remove(id);
        if (c == null) return;
        if (c.tomb != null) Tombstones.removeFake(c.level, c.tomb);
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) clearDisguise(p);
    }

    private static void clearDisguise(ServerPlayer p) {
        p.removeEffect(MobEffects.MOVEMENT_SPEED);
        if (!ActionLock.cloaked(p)) p.removeEffect(MobEffects.INVISIBILITY); // 隱形斗篷的隱形要留著
    }

    private static void breakDisguise(@Nullable Entity e) {
        if (e instanceof ServerPlayer p && CORPSES.containsKey(p.getUUID())) reveal(p.getUUID(), p.server);
    }

    @SubscribeEvent
    public static void onUseItem(LivingEntityUseItemEvent.Start event) { breakDisguise(event.getEntity()); }

    private static void tickCorpses(MinecraftServer server, long now) {
        if (!shootHooked) { // 開槍的通知（只註冊一次）
            shootHooked = true;
            GunCompat.onShoot(ReconSpecials::breakDisguise);
        }
        for (var en : List.copyOf(CORPSES.entrySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (en.getValue().end <= now || p == null || !p.isAlive()) reveal(en.getKey(), server);
        }
    }

    // ── 全反擊護盾 ───────────────────────────────────────────────────────────

    private static boolean reflecting;

    /** 攻擊來自正面（以頭的朝向左右各 60 度，只看水平）。貼在身上的算正面。 */
    static boolean frontal(float headYaw, double dx, double dz) {
        Vec3 to = new Vec3(dx, 0, dz);
        return to.lengthSqr() < 1.0e-4 || Vec3.directionFromRotation(0, headYaw).dot(to.normalize()) >= Math.cos(Math.toRadians(SHIELD_HALF_ANGLE));
    }

    /** 正面打來的傷害全部取消，原數值打回攻擊者身上。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide) return;
        if (event.getSource().getDirectEntity() == event.getSource().getEntity()) breakDisguise(event.getSource().getEntity()); // 近戰打到人也會現形
        if (reflecting || event.getAmount() <= 0 || !victim.hasEffect(SpecialRegistry.REFLECT_SHIELD.get())) return;
        if (victim instanceof ServerPlayer sp && VenueCombat.inTraining(sp)) return;
        var src = event.getSource();
        Entity origin = src.getDirectEntity() != null ? src.getDirectEntity() : src.getEntity();
        Vec3 from = origin != null ? origin.position() : src.getSourcePosition();
        if (from == null || !frontal(victim.getYHeadRot(), from.x - victim.getX(), from.z - victim.getZ())) return;
        event.setCanceled(true);
        if (src.getEntity() instanceof LivingEntity shooter && shooter != victim && shooter.isAlive()) {
            reflecting = true;
            try {
                shooter.invulnerableTime = 0; // 連發子彈每一發都要全額反彈，不被受傷無敵時間吃掉
                shooter.hurt(com.provinggrounds.achieve.AttackDamage.of(victim instanceof ServerPlayer p ? victim.damageSources().playerAttack(p) : victim.damageSources().mobAttack(victim), victim, SpecialType.REFLECT_SHIELD), event.getAmount());
            } finally {
                reflecting = false;
            }
        }
        ZoneFx.burst((ServerLevel) victim.level(), victim.position().add(0, 1.2, 0), 0.9, ZoneFx.BLUE, 6);
        victim.level().playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1f, 1.6f);
    }

    // 原版不會把玩家的效果告訴別人：護盾要讓周圍的人都看得到，所以自己轉送
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffectAdded(MobEffectEvent.Added event) {
        if (isShield(event.getEffectInstance())) toWatchers(event.getEntity(), new ClientboundUpdateMobEffectPacket(event.getEntity().getId(), event.getEffectInstance()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffectRemoved(MobEffectEvent.Remove event) { if (isShield(event.getEffectInstance())) shieldGone(event.getEntity()); }

    @SubscribeEvent
    public static void onEffectExpired(MobEffectEvent.Expired event) { if (isShield(event.getEffectInstance())) shieldGone(event.getEntity()); }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getTarget() instanceof ServerPlayer t) || !(event.getEntity() instanceof ServerPlayer viewer)) return;
        MobEffectInstance e = t.getEffect(SpecialRegistry.REFLECT_SHIELD.get());
        if (e != null) viewer.connection.send(new ClientboundUpdateMobEffectPacket(t.getId(), e));
    }

    private static boolean isShield(@Nullable MobEffectInstance e) { return e != null && e.getEffect() == SpecialRegistry.REFLECT_SHIELD.get(); }

    private static void shieldGone(LivingEntity e) {
        MobEffect shield = SpecialRegistry.REFLECT_SHIELD.get();
        toWatchers(e, new ClientboundRemoveMobEffectPacket(e.getId(), shield));
    }

    private static void toWatchers(LivingEntity e, Packet<ClientGamePacketListener> packet) {
        if (e instanceof ServerPlayer p) p.serverLevel().getChunkSource().broadcast(p, packet);
    }

    // ── 這不是外掛? ─────────────────────────────────────────────────────────

    /** 告訴客戶端要鎖哪一個人（AI 在 AiCombat 處理，只鎖親眼看得到的目標）。 */
    private static void tickAim(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p instanceof AiPlayer || !p.hasEffect(SpecialRegistry.AIMBOT.get())) continue;
            LivingEntity t = Targets.nearestEnemy(p, AIM_RANGE);
            PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.AIM_TARGET, t == null ? 0 : t.getId() + 1, 0));
        }
    }
}
