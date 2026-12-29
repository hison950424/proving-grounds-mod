package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SizeSyncPacket;
import com.provinggrounds.network.SpecialFxPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: Plan15Specials.java
 * 目的: 後續版本特殊道具的伺服器端邏輯（批 9 先搬巨大化、縮小化、DASH、鉤索；同系列其他道具之後加在這裡）。
 *   體型用自訂 MobEffect（giant／shrunk）計時：到期自動還原；死亡、倒地、登出、回合清理（SpecialWorld.cleanup）時強制還原。
 *   體型事件（碰撞箱、跳躍）兩端共用。AI 是 ServerPlayer，走同一套。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Plan15Specials {

    private Plan15Specials() {}

    private static final int SIZE_TICKS = 200;
    private static final UUID HEALTH_MOD = UUID.fromString("5b0e6b8e-9d1a-4b57-9f0b-1c7a3f2d9e01");
    private static final UUID SPEED_MOD = UUID.fromString("5b0e6b8e-9d1a-4b57-9f0b-1c7a3f2d9e02");

    /** 體型改變中的玩家。safe = 最後一個「正常大小站得下」的位置。 */
    private static final class Size {
        final float scale;
        Vec3 safe;
        Size(float scale, Vec3 safe) { this.scale = scale; this.safe = safe; }
    }
    private static final Map<UUID, Size> SIZES = new ConcurrentHashMap<>();

    static final int DASH_TICKS = 8;
    static final double DASH_SPEED = 1.25;
    /** 0.64.1：空中衝刺結束後保留的水平速度（格／tick，約衝刺速度的 48%），靠空氣阻力（每 tick ×0.91）自然衰減；客戶端限速讓開 DASH_COAST_TICKS。 */
    static final double DASH_AIR_COAST = 0.6;
    static final int DASH_COAST_TICKS = 14;
    private static final class Dash {
        final Vec3 dir;
        int left = DASH_TICKS;
        Dash(Vec3 dir) { this.dir = dir; }
    }
    private static final Map<UUID, Dash> DASHES = new HashMap<>();

    private static List<MobEffect> effects() {
        return List.of(SpecialRegistry.GIANT.get(), SpecialRegistry.SHRUNK.get());
    }

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    private static void sound(LivingEntity p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 入口（SpecialUse 呼叫）。回傳 false = 沒有用掉。 */
    public static boolean use(ServerPlayer p, SpecialType type) {
        return switch (type) {
            case GIANT_FORM -> resize(p, true);
            case SHRINK_FORM -> resize(p, false);
            case DASH -> dash(p);
            case GRAPPLE_HOOK -> grapple(p);
            default -> false;
        };
    }

    // ── 巨大化／縮小化 ────────────────────────────────────────────────────────

    private static boolean resize(ServerPlayer p, boolean giant) {
        if (SIZES.containsKey(p.getUUID())) {
            msg(p, "體型已經在變化中", ChatFormatting.RED);
            return false;
        }
        if (BattleRoyaleMode.get().isDowned(p.getUUID())) {
            msg(p, "倒地時不能改變體型", ChatFormatting.RED);
            return false;
        }
        WallClimb.cancelServer(p); // 身法的位置是用正常體型算的
        DASHES.remove(p.getUUID());
        if (p.isPassenger()) p.stopRiding();
        float oldMax = p.getMaxHealth(), oldHealth = p.getHealth();
        SIZES.put(p.getUUID(), new Size(giant ? EntityScaleManager.GIANT : EntityScaleManager.SHRINK, p.position()));
        updateGiantFlag();
        modifier(p.getAttribute(Attributes.MAX_HEALTH), HEALTH_MOD, giant ? 9.0 : -0.9);
        modifier(p.getAttribute(Attributes.MOVEMENT_SPEED), SPEED_MOD, giant ? -0.5 : 2.0);
        if (giant) p.setHealth(p.getMaxHealth());
        else p.setHealth(Math.max(1f, oldHealth / Math.max(1f, oldMax) * p.getMaxHealth()));
        Engines.effect(p, giant ? SpecialRegistry.GIANT.get() : SpecialRegistry.SHRUNK.get(), SIZE_TICKS, 0);
        p.refreshDimensions();
        syncSizes(p.server);
        sound(p, giant ? SoundEvents.ENDER_DRAGON_GROWL : SoundEvents.BEACON_DEACTIVATE, 1.5f, giant ? 0.8f : 2.0f);
        if (giant) giantBlast(p);
        return true;
    }

    private static void modifier(@Nullable AttributeInstance a, UUID id, double amount) {
        if (a == null) return;
        a.removeModifier(id);
        // 暫時性屬性：不會寫進存檔
        a.addTransientModifier(new AttributeModifier(id, "provinggrounds_size", amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    /** 巨大化瞬間：大逃殺炸掉半徑 15 格內腳下地板以上的方塊；所有模式都把附近敵人震飛。 */
    private static void giantBlast(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 c = p.position();
        if (BlockProtection.giantMayBreak()) {
            int floor = Mth.ceil(c.y - 0.01);
            BlockPos base = BlockPos.containing(c.x, floor, c.z);
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(-15, 0, -15), base.offset(15, 15, 15))) {
                double dx = pos.getX() + 0.5 - c.x, dy = pos.getY() + 0.5 - c.y, dz = pos.getZ() + 0.5 - c.z;
                if (dx * dx + dy * dy + dz * dz <= 15 * 15) BlockProtection.clearForGiant(level, pos);
            }
        }
        Engines.shockwave(level, c, 15, 25, 0, p, true, SpecialType.GIANT_FORM);
    }

    /** 巨大化期間：碰撞箱碰到的方塊清掉（只有大逃殺）。 */
    private static void giantClear(ServerPlayer p) {
        if (!BlockProtection.giantMayBreak()) return;
        AABB box = p.getBoundingBox().inflate(0.4);
        int minY = Math.max(Mth.ceil(p.getY() - 0.01), Mth.floor(box.minY));
        for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(box.minX), minY, Mth.floor(box.minZ),
                Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
            BlockProtection.clearForGiant(p.serverLevel(), pos);
        }
    }

    private static boolean standsAt(ServerLevel level, Vec3 at) {
        return EntityScaleManager.standsAt(level, at);
    }

    /** 體型還原。heal = 順便回滿血（時間到、回合清理）。 */
    private static void restoreSize(ServerPlayer p, boolean heal) {
        Size s = SIZES.remove(p.getUUID());
        if (s == null) return;
        updateGiantFlag();
        AttributeInstance h = p.getAttribute(Attributes.MAX_HEALTH), v = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (h != null) h.removeModifier(HEALTH_MOD);
        if (v != null) v.removeModifier(SPEED_MOD);
        p.removeEffect(SpecialRegistry.GIANT.get());
        p.removeEffect(SpecialRegistry.SHRUNK.get());
        p.refreshDimensions();
        if (p.isAlive()) {
            if (heal) p.setHealth(p.getMaxHealth());
            else if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
            // 變回正常大小時卡在方塊裡：先推到半徑 3 格、上方 2 格內最近的空位，找不到才回到最後一個站得下的位置（V-02）
            if (!p.isSpectator() && !standsAt(p.serverLevel(), p.position())) {
                Vec3 spot = EntityScaleManager.findSafeSpot(p.serverLevel(), p.position());
                if (spot == null && standsAt(p.serverLevel(), s.safe)) spot = s.safe;
                if (spot != null) p.teleportTo(spot.x, spot.y, spot.z);
            }
            EntityScaleManager.grantInWallImmunity(p); // 1 秒窒息免疫
            p.fallDistance = 0;
            SpecialWorld.noFallFor(p, 100);
        }
        syncSizes(p.server);
    }

    /** 這位玩家目前的體型倍率（伺服器端）。 */
    static float serverScale(UUID id) {
        Size s = SIZES.get(id);
        return s == null ? 1f : s.scale;
    }

    private static void updateGiantFlag() {
        boolean any = false;
        for (Size s : SIZES.values()) if (s.scale > 1.5f) any = true;
        SpecialHooks.serverGiant = any;
    }

    private static Map<UUID, Float> scaleMap() {
        Map<UUID, Float> m = new HashMap<>();
        SIZES.forEach((id, s) -> m.put(id, s.scale));
        return m;
    }

    private static void syncSizes(MinecraftServer server) {
        PGNetwork.sendToAll(new SizeSyncPacket(scaleMap()));
    }

    // ── DASH：水平高速衝刺，8 tick × 1.25 格 = 10 格，撞到牆自然停下 ───────────

    private static boolean dash(ServerPlayer p) {
        if (p.isPassenger()) p.stopRiding();
        Dash d = new Dash(Vec3.directionFromRotation(0, p.getYRot()));
        DASHES.put(p.getUUID(), d);
        PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.DASH, DASH_TICKS + 2, 0)); // 客戶端空中操控的限速先讓開
        push(p, d);
        SpecialWorld.noFallFor(p, 60);
        sound(p, SoundEvents.SLIME_JUMP, 1f, 1.3f);
        return true;
    }

    private static void push(ServerPlayer p, Dash d) {
        BulletHitEvents.allow(p); // 自己的移動
        p.setDeltaMovement(d.dir.x * DASH_SPEED, Math.max(0, p.getDeltaMovement().y), d.dir.z * DASH_SPEED);
        p.hurtMarked = true;
        p.fallDistance = 0;
        d.left--;
    }

    private static void tickDashes(MinecraftServer server) {
        for (Iterator<Map.Entry<UUID, Dash>> it = DASHES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Dash> en = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            // 衝刺途中抓牆、飛撲：交給身法，不再推
            if (p == null || !p.isAlive() || p.isSpectator() || ActionLock.rooted(p) || ActionLock.lagged(p)
                || WallClimb.isClimbing(p) || ProneManager.isMidairDiving(p) || DiveLock.locked(p)) {
                it.remove();
                if (p != null) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.DASH, 0, 0));
                continue;
            }
            if (en.getValue().left <= 0) { // 衝完：把速度收掉，不要多滑出去
                BulletHitEvents.allow(p);
                boolean airborne = !p.onGround() && !p.isInWater() && !p.onClimbable();
                double keep = airborne ? DASH_AIR_COAST : 0.2; // 空中衝完保留往前的慣性，之後由空氣阻力自然衰減；地面照舊收速
                p.setDeltaMovement(en.getValue().dir.x * keep, p.getDeltaMovement().y, en.getValue().dir.z * keep);
                p.hurtMarked = true;
                if (airborne) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.DASH, DASH_COAST_TICKS, 0)); // 客戶端空中限速再讓開一段
                it.remove();
                continue;
            }
            push(p, en.getValue());
        }
    }

    // ── 鉤索 ──────────────────────────────────────────────────────────────────

    private static boolean grapple(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        BlockHitResult wall = level.clip(new ClipContext(eye, eye.add(look.scale(15)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double reach = wall.getType() == HitResult.Type.MISS ? 15 : eye.distanceTo(wall.getLocation());
        Vec3 end = eye.add(look.scale(reach));
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity t : Targets.all(level)) {
            if (!Targets.enemy(p, t) || BattleRoyaleMode.get().isOnPlane(t.getUUID())) continue;
            AABB box = t.getBoundingBox().inflate(0.35);
            Optional<Vec3> hit = box.contains(eye) ? Optional.of(eye) : box.clip(eye, end);
            if (hit.isPresent() && eye.distanceToSqr(hit.get()) < best) {
                best = eye.distanceToSqr(hit.get());
                target = t;
            }
        }
        Vec3 tip = target != null ? target.getBoundingBox().getCenter() : end;
        Vec3 hand = eye.add(0, -0.3, 0);
        for (ServerPlayer v : level.players()) ZoneFx.line(v, 0x5000 + p.getId(), hand, tip, ZoneFx.WHITE, 8); // 鉤索繩（客戶端畫）
        sound(p, SoundEvents.FISHING_BOBBER_THROW, 1f, 0.6f);
        if (target == null) {
            msg(p, "鉤索落空，扣 1 點耐久", ChatFormatting.GRAY);
            return true;
        }
        Vec3 front = p.position().add(Vec3.directionFromRotation(0, p.getYRot()).scale(1.5));
        Vec3 dest = p.position();
        for (double up : new double[] { 0, 0.55, 1.05 }) {
            Vec3 at = front.add(0, up, 0);
            if (level.noCollision(target, target.getBoundingBox().move(at.subtract(target.position())).deflate(1.0e-4))) {
                dest = at;
                break;
            }
        }
        if (target instanceof ServerPlayer tp) WallClimb.cancelServer(tp); // 正在攀牆／窺探的人先放手，免得又被身法拉回牆上
        if (target.isPassenger()) target.stopRiding();
        target.teleportTo(dest.x, dest.y, dest.z);
        target.fallDistance = 0;
        Targets.msg(target, "你被鉤索拉走了！", ChatFormatting.RED);
        sound(target, SoundEvents.FISHING_BOBBER_RETRIEVE, 1.2f, 0.7f);
        SpecialUse.consumeWhole(); // 命中：整條鉤索用掉
        return true;
    }

    // ── 每 tick（SpecialWorld.tick 呼叫） ─────────────────────────────────────

    static void tick(MinecraftServer server) {
        tickDashes(server);
        tickSizes(server, server.getTickCount());
    }

    private static void tickSizes(MinecraftServer server, long now) {
        if (SIZES.isEmpty()) return;
        for (UUID id : new ArrayList<>(SIZES.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                SIZES.remove(id);
                updateGiantFlag();
                syncSizes(server);
                continue;
            }
            Size s = SIZES.get(id);
            if (!p.isAlive() || p.isSpectator() || BattleRoyaleMode.get().isDowned(id)) {
                restoreSize(p, false);
            } else if (!p.hasEffect(SpecialRegistry.GIANT.get()) && !p.hasEffect(SpecialRegistry.SHRUNK.get())) {
                restoreSize(p, true); // 時間到
            } else {
                if (now % 5 == 0 && standsAt(p.serverLevel(), p.position())) s.safe = p.position();
                if (s.scale > 1.5f && now % 2 == 0) giantClear(p);
            }
        }
        if (now % 40 == 0 && !SIZES.isEmpty()) syncSizes(server); // 中途進入視野的客戶端
    }

    // ── 事件 ──────────────────────────────────────────────────────────────────

    /** 體型與眼高（兩端都會觸發；客戶端倍率由 SizeSyncPacket 給）。 */
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player p) || p.level() == null) return;
        float f = EntityScaleManager.bodyScale(p);
        if (f == 1f) return;
        float eye = event.getNewEyeHeight();
        event.setNewSize(event.getNewSize().scale(f));
        event.setNewEyeHeight(eye * f);
    }

    /** 縮小化：跳躍初速度 +200%（兩端）。 */
    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        LivingEntity e = event.getEntity();
        if (!e.hasEffect(SpecialRegistry.SHRUNK.get())) return;
        Vec3 v = e.getDeltaMovement();
        e.setDeltaMovement(v.x, v.y * 3.0, v.z);
    }

    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        LivingEntity e = event.getEntity();
        if (e.hasEffect(SpecialRegistry.SHRUNK.get()) || e.hasEffect(SpecialRegistry.GIANT.get())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        if (event.getSource().is(DamageTypes.IN_WALL) && (event.getEntity().hasEffect(SpecialRegistry.GIANT.get()) || EntityScaleManager.inWallImmune(event.getEntity()))) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        forget(p);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) forget(p);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) forget(p);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!SIZES.containsKey(p.getUUID())) for (MobEffect e : effects()) p.removeEffect(e); // 伺服器重開前殘留的
        PGNetwork.sendTo(p, new SizeSyncPacket(scaleMap()));
    }

    /** 這位玩家身上本檔的狀態全部清掉（死亡、重生、登出）。 */
    private static void forget(ServerPlayer p) {
        restoreSize(p, false);
        EntityScaleManager.clear(p.getUUID());
        DASHES.remove(p.getUUID());
        for (MobEffect e : effects()) p.removeEffect(e);
    }

    static void cleanup(MinecraftServer server) {
        DASHES.clear();
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            restoreSize(p, true);
            for (MobEffect e : effects()) p.removeEffect(e);
        }
        SIZES.clear();
        EntityScaleManager.clearAll();
        updateGiantFlag();
        syncSizes(server);
    }
}
