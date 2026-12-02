package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.modes.br.ai.AiRoute;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SizeSyncPacket;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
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
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: Plan15Specials.java
 * 目的: v0.44.0 綜合計畫書第七項的 15 種特殊道具（伺服器端邏輯與狀態；體型事件兩端共用）。
 *   效果類（高敏、看地板、巨大化／縮小化、暴雪、自瞄、伺服器卡了）都用自訂 MobEffect 表示狀態：
 *   效果到期自動還原；死亡、登出、回合清理（SpecialWorld.cleanup）時再強制清一次。
 *   AI 是 ServerPlayer，走同一套；只有靠客戶端產生的部分在 modes/br/ai/AiSpecialEffects 另外做。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Plan15Specials {

    private Plan15Specials() {}

    // ── 數值 ─────────────────────────────────────────────────────────────────
    public static final float GIANT_SCALE = 30f, SHRINK_SCALE = 1f / 30f;
    private static final int HYPER_TICKS = 200, FLOOR_TICKS = 20, SIZE_TICKS = 200, AIMBOT_TICKS = 140,
        TRACE_TICKS = 300, SNOW_TICKS = 300, DRAGON_TICKS = 160, ACID_TICKS = 240, LAG_TICKS = 100, AREA_TICKS = 200;
    private static final double AREA_RADIUS = 5;
    private static final double SNOW_RADIUS = 50, ACID_RADIUS = 35, DRAGON_RADIUS = 3.5, AIM_RANGE = 50;
    private static final float DRAGON_DAMAGE = 6f, ACID_DAMAGE = 2f;

    private static final UUID HEALTH_MOD = UUID.fromString("5b0e6b8e-9d1a-4b57-9f0b-1c7a3f2d9e01");
    private static final UUID SPEED_MOD = UUID.fromString("5b0e6b8e-9d1a-4b57-9f0b-1c7a3f2d9e02");

    // ── 狀態 ─────────────────────────────────────────────────────────────────
    private record Zone(ServerLevel level, SpecialType kind, Vec3 center, long end, @Nullable UUID owner) {}
    private static final List<Zone> ZONES = new ArrayList<>();

    /** 體型改變中的玩家。safe = 最後一個「正常大小站得下」的位置。 */
    private static final class Size {
        final float scale;
        Vec3 safe;
        Size(float scale, Vec3 safe) { this.scale = scale; this.safe = safe; }
    }
    private static final Map<UUID, Size> SIZES = new java.util.concurrent.ConcurrentHashMap<>();

    /** 欸伺服器卡了：回溯點與斷線時繼續滑行的水平速度。 */
    private record Lag(ServerLevel level, Vec3 pos, float yaw, float pitch, Vec3 drift, long end) {}
    private static final Map<UUID, Lag> LAGS = new HashMap<>();

    private static final class Trace {
        final UUID target;
        final long end;
        List<Vec3> path = List.of();
        Trace(UUID target, long end) { this.target = target; this.end = end; }
    }
    private static final Map<UUID, Trace> TRACES = new HashMap<>();

    private static final Map<UUID, SpecialProjectile> BOMBS = new HashMap<>();

    private static final double DASH_SPEED = 1.25;
    private static final class Dash {
        final Vec3 dir;
        int left = 8;
        Dash(Vec3 dir) { this.dir = dir; }
    }
    private static final Map<UUID, Dash> DASHES = new HashMap<>();

    private static List<MobEffect> effects() {
        return List.of(SpecialRegistry.HYPERSENSE.get(), SpecialRegistry.FLOOR_LOCK.get(), SpecialRegistry.GIANT.get(),
            SpecialRegistry.SHRUNK.get(), SpecialRegistry.BLIZZARD.get(), SpecialRegistry.AIMBOT.get(), SpecialRegistry.SERVER_LAG.get());
    }

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    private static void sound(LivingEntity p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }


    // ═════════════════════════════════════════════════════════════════════════
    // 入口（SpecialUse 呼叫；投擲球類在 SpecialUse 直接丟）
    // ═════════════════════════════════════════════════════════════════════════

    public static boolean use(ServerPlayer p, SpecialType type) {
        return switch (type) {
            case HIGH_SENSITIVITY -> highSensitivity(p);
            case FLOOR_LOOK -> floorLook(p);
            case GIANT_FORM -> resize(p, true);
            case SHRINK_FORM -> resize(p, false);
            case SNOW_STORM -> zone(p, SpecialType.SNOW_STORM, SNOW_TICKS);
            case DASH -> dash(p);
            case GRAPPLE_HOOK -> grapple(p);
            case AIMBOT -> aimbot(p);
            case SHOELACE -> shoelace(p);
            case ACID_RAIN -> zone(p, SpecialType.ACID_RAIN, ACID_TICKS);
            case SERVER_LAG -> serverLag(p);
            case BOMB_PACK -> bomb(p);
            default -> false;
        };
    }

    // 1. 高敏手感好
    private static boolean highSensitivity(ServerPlayer p) {
        for (LivingEntity t : Targets.around(p.serverLevel(), p.position(), 20)) {
            Engines.effect(t, SpecialRegistry.HYPERSENSE.get(), HYPER_TICKS, 0);
            Targets.msg(t, "高敏手感好！靈敏度拉到最高", ChatFormatting.YELLOW);
        }
        sound(p, SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 2.0f);
        return true;
    }

    // 2. ㄟ你踩到...地板了（沒有敵人也能用，不提示）
    private static boolean floorLook(ServerPlayer p) {
        LivingEntity t = Targets.nearestEnemy(p, 20);
        if (t != null) {
            Engines.effect(t, SpecialRegistry.FLOOR_LOCK.get(), FLOOR_TICKS, 0);
            t.setXRot(90f);
            Targets.msg(t, "ㄟ你踩到...地板了", ChatFormatting.YELLOW);
            sound(t, SoundEvents.MUD_STEP, 1.2f, 0.8f);
        } else {
            sound(p, SoundEvents.MUD_STEP, 0.7f, 0.8f);
        }
        return true;
    }

    // 4、5. 巨大化／縮小化
    private static boolean resize(ServerPlayer p, boolean giant) {
        if (SIZES.containsKey(p.getUUID())) {
            msg(p, "體型已經在變化中", ChatFormatting.RED);
            return false;
        }
        if (p.isPassenger()) p.stopRiding();
        float oldMax = p.getMaxHealth(), oldHealth = p.getHealth();
        SIZES.put(p.getUUID(), new Size(giant ? GIANT_SCALE : SHRINK_SCALE, p.position()));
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
        Engines.shockwave(level, c, 15, 25, 0, p, true);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 3, c.z, 3, 4, 2, 4, 0);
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
        return level.noCollision((Entity) null, new AABB(at.x - 0.3, at.y + 0.01, at.z - 0.3, at.x + 0.3, at.y + 1.8, at.z + 0.3));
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
            // 變回正常大小時卡在方塊裡（巨大化可以穿牆）：回到最後一個站得下的位置
            if (!p.isSpectator() && !standsAt(p.serverLevel(), p.position()) && standsAt(p.serverLevel(), s.safe)) {
                p.teleportTo(s.safe.x, s.safe.y, s.safe.z);
            }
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

    // 6、14. 範圍區域（暴雪、酸雨）
    private static boolean zone(ServerPlayer p, SpecialType kind, int ticks) {
        ZONES.add(new Zone(p.serverLevel(), kind, p.position(), p.server.getTickCount() + (long) ticks, p.getUUID()));
        if (kind == SpecialType.SNOW_STORM) sound(p, SoundEvents.POWDER_SNOW_BREAK, 2f, 0.5f);
        else sound(p, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.5f, 1.4f);
        return true;
    }

    // 8. DASH：像彈簧鞋一樣用速度衝出去（水平），8 tick × 1.25 格 = 10 格，撞到牆自然停下
    private static boolean dash(ServerPlayer p) {
        if (p.isPassenger()) p.stopRiding();
        Dash d = new Dash(Vec3.directionFromRotation(0, p.getYRot()));
        DASHES.put(p.getUUID(), d);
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
        p.serverLevel().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.8, p.getZ(), 3, 0.15, 0.3, 0.15, 0.01);
        d.left--;
    }

    private static void tickDashes(MinecraftServer server) {
        for (Iterator<Map.Entry<UUID, Dash>> it = DASHES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Dash> en = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null || !p.isAlive() || p.isSpectator() || ActionLock.lagged(p) || ActionLock.rooted(p)) {
                it.remove();
                continue;
            }
            if (en.getValue().left <= 0) { // 衝完：把速度收掉，不要多滑出去
                BulletHitEvents.allow(p);
                p.setDeltaMovement(en.getValue().dir.x * 0.2, p.getDeltaMovement().y, en.getValue().dir.z * 0.2);
                p.hurtMarked = true;
                it.remove();
                continue;
            }
            push(p, en.getValue());
        }
    }

    // 11. 鉤索
    private static boolean grapple(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        BlockHitResult wall = level.clip(new ClipContext(eye, eye.add(look.scale(15)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double reach = wall.getType() == HitResult.Type.MISS ? 15 : eye.distanceTo(wall.getLocation());
        Vec3 end = eye.add(look.scale(reach));
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity t : Targets.all(level)) {
            if (!Targets.enemy(p, t)) continue;
            AABB box = t.getBoundingBox().inflate(0.35);
            Optional<Vec3> hit = box.contains(eye) ? Optional.of(eye) : box.clip(eye, end);
            if (hit.isPresent() && eye.distanceToSqr(hit.get()) < best) {
                best = eye.distanceToSqr(hit.get());
                target = t;
            }
        }
        Vec3 tip = target != null ? target.getBoundingBox().getCenter() : end;
        Vec3 hand = eye.add(0, -0.3, 0);
        int n = Math.max(4, (int) (hand.distanceTo(tip) * 4));
        for (int i = 0; i <= n; i++) {
            Vec3 at = hand.lerp(tip, i / (double) n);
            level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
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
        if (target.isPassenger()) target.stopRiding();
        target.teleportTo(dest.x, dest.y, dest.z);
        target.fallDistance = 0;
        Targets.msg(target, "你被鉤索拉走了！", ChatFormatting.RED);
        sound(target, SoundEvents.FISHING_BOBBER_RETRIEVE, 1.2f, 0.7f);
        SpecialUse.consumeWhole(); // 命中：整條鉤索用掉
        return true;
    }

    // 12. 這不是外掛?
    private static boolean aimbot(ServerPlayer p) {
        Engines.effect(p, SpecialRegistry.AIMBOT.get(), AIMBOT_TICKS, 0);
        msg(p, "7 秒內開鏡自動鎖頭", ChatFormatting.GOLD);
        sound(p, SoundEvents.BEACON_POWER_SELECT, 1f, 2f);
        return true;
    }

    /** 自瞄目標：50 格內最近的敵人（無視牆壁）。沒有自瞄效果回傳 null。 */
    @Nullable
    public static LivingEntity aimTarget(ServerPlayer p) {
        return p.hasEffect(SpecialRegistry.AIMBOT.get()) ? Targets.nearestEnemy(p, AIM_RANGE) : null;
    }

    // 13. 你的褲子脫線鉤到我的鞋子了
    private static boolean shoelace(ServerPlayer p) {
        LivingEntity t = Targets.nearestEnemy(p, 45);
        if (t != null) { // 沒有敵人也能使用（不提示有沒有鉤到人以外的資訊）
            TRACES.put(p.getUUID(), new Trace(t.getUUID(), p.server.getTickCount() + (long) TRACE_TICKS));
            msg(p, "線鉤到 " + t.getName().getString() + " 的鞋子了", ChatFormatting.GOLD);
        }
        sound(p, SoundEvents.TRIPWIRE_ATTACH, 1.2f, 1.2f);
        return true;
    }

    /** AI 用：目前被自己的線鉤住的敵人。 */
    @Nullable
    public static LivingEntity traced(ServerPlayer p) {
        Trace tr = TRACES.get(p.getUUID());
        if (tr == null) return null;
        LivingEntity t = Targets.find(p.serverLevel(), tr.target);
        return t != null && t.isAlive() && !t.isSpectator() && t.level() == p.level() ? t : null;
    }

    private static void tickTraces(MinecraftServer server, long now) {
        for (Iterator<Map.Entry<UUID, Trace>> it = TRACES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Trace> en = it.next();
            Trace tr = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            LivingEntity t = p == null ? null : Targets.find(p.serverLevel(), tr.target);
            if (now >= tr.end || p == null || t == null || !p.isAlive() || !t.isAlive() || t.isSpectator() || p.level() != t.level()) {
                it.remove();
                continue;
            }
            if (p instanceof AiPlayer) continue; // AI 直接拿到位置，不用畫
            ServerLevel level = p.serverLevel();
            long left = tr.end - now;
            if (left % 20 == 19 || tr.path.isEmpty()) tr.path = AiRoute.walkable(level, p.position(), t.position()); // 每秒重算一次路線
            List<Vec3> line = tr.path.isEmpty() ? groundLine(level, p.position(), t.position()) : tr.path;
            List<ServerPlayer> viewers = new ArrayList<>();
            for (ServerPlayer v : level.players()) {
                if (!(v instanceof AiPlayer) && (v == p || Engines.ally(p, v))) viewers.add(v);
            }
            DustParticleOptions thread = new DustParticleOptions(new Vector3f(1f, 0.25f, 0.75f), 1f);
            for (int i = 0; i + 1 < line.size(); i++) {
                Vec3 a = line.get(i), b = line.get(i + 1);
                int n = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 0.5));
                for (int k = 0; k < n; k++) {
                    Vec3 at = a.lerp(b, k / (double) n);
                    for (ServerPlayer v : viewers) level.sendParticles(v, thread, true, at.x, at.y + 0.15, at.z, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    /** 走不到時：沿直線投影到地面。 */
    private static List<Vec3> groundLine(ServerLevel level, Vec3 from, Vec3 to) {
        int n = Math.max(1, (int) Math.ceil(Math.hypot(to.x - from.x, to.z - from.z)));
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            Vec3 at = from.lerp(to, i / (double) n);
            BlockPos.MutableBlockPos m = BlockPos.containing(at.x, at.y + 2, at.z).mutable();
            double y = at.y;
            for (int k = 0; k < 10; k++, m.move(0, -1, 0)) {
                var shape = level.getBlockState(m).getCollisionShape(level, m);
                if (!shape.isEmpty()) {
                    y = m.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                    break;
                }
            }
            out.add(new Vec3(at.x, y, at.z));
        }
        return out;
    }

    // 15. 欸伺服器卡了
    private static boolean serverLag(ServerPlayer p) {
        long end = p.server.getTickCount() + (long) LAG_TICKS;
        for (LivingEntity v : Targets.around(p.serverLevel(), p.position(), 128)) { // 附近的村民也一起卡
            if (!(v instanceof net.minecraft.world.entity.npc.AbstractVillager) || LAGS.containsKey(v.getUUID())) continue;
            LAGS.put(v.getUUID(), new Lag(p.serverLevel(), v.position(), v.getYRot(), v.getXRot(), drift(v), end));
            Engines.effect(v, SpecialRegistry.SERVER_LAG.get(), LAG_TICKS + 10, 0);
        }
        for (ServerPlayer t : p.server.getPlayerList().getPlayers()) {
            if (!t.isAlive() || t.isSpectator() || LAGS.containsKey(t.getUUID())) continue;
            if (t != p && !Engines.inCombat(t)) continue; // 大廳裡的人不受影響
            var br = BattleRoyaleMode.get();
            if (br.isOnPlane(t.getUUID()) || br.isAirborne(t.getUUID())) continue; // 飛機上、跳傘中不回溯
            Vec3 drift = drift(t);
            BattleRoyaleMode.get().interruptProgress(t);
            t.stopUsingItem();
            t.closeContainer();
            LAGS.put(t.getUUID(), new Lag(t.serverLevel(), t.position(), t.getYRot(), t.getXRot(), drift, end));
            Engines.effect(t, SpecialRegistry.SERVER_LAG.get(), LAG_TICKS + 10, 0);
        }
        sound(p, SoundEvents.BEACON_DEACTIVATE, 1.5f, 0.5f);
        return true;
    }

    /** 斷線前一刻的水平移動（每 tick）。 */
    private static Vec3 drift(LivingEntity t) {
        Vec3 d = new Vec3(t.getX() - t.xOld, 0, t.getZ() - t.zOld);
        return d.lengthSqr() > 0.64 ? d.normalize().scale(0.8) : d;
    }

    /** AI、村民用：斷線期間繼續滑行的水平速度。 */
    public static Vec3 lagDrift(LivingEntity p) {
        Lag l = LAGS.get(p.getUUID());
        return l == null ? Vec3.ZERO : l.drift;
    }

    /** AI 用：斷線那一刻的視角 {yaw, pitch}；沒有回傳 null。 */
    @Nullable
    public static float[] lagLook(LivingEntity p) {
        Lag l = LAGS.get(p.getUUID());
        return l == null ? null : new float[] { l.yaw, l.pitch };
    }

    private static void tickLag(MinecraftServer server, long now) {
        for (Iterator<Map.Entry<UUID, Lag>> it = LAGS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Lag> en = it.next();
            Lag l = en.getValue();
            LivingEntity p = Targets.find(l.level, en.getKey());
            // 效果中途不見（死亡重生、回合重置…）就放棄回溯，不要把人傳回舊位置
            if (p == null || !p.isAlive() || p.isSpectator() || !p.hasEffect(SpecialRegistry.SERVER_LAG.get())) {
                if (p != null) p.removeEffect(SpecialRegistry.SERVER_LAG.get());
                it.remove();
                continue;
            }
            if (now < l.end) continue;
            it.remove();
            p.removeEffect(SpecialRegistry.SERVER_LAG.get());
            if (p.isPassenger()) p.stopRiding();
            if (p instanceof ServerPlayer sp) sp.teleportTo(l.level, l.pos.x, l.pos.y, l.pos.z, l.yaw, l.pitch);
            else Targets.teleport(p, l.pos, l.yaw, l.pitch);
            p.setYHeadRot(l.yaw);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0;
            if (!(p instanceof ServerPlayer sp)) continue;
            sp.connection.send(new ClientboundSetTitlesAnimationPacket(2, 60, 10));
            sp.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("請按下ALT+F4修復伺服器").withStyle(ChatFormatting.WHITE)));
            sp.connection.send(new ClientboundSetTitleTextPacket(Component.literal("剛剛伺服器延遲了5秒").withStyle(ChatFormatting.WHITE)));
            sp.sendSystemMessage(Component.literal("剛剛伺服器延遲了5秒，請按下ALT+F4修復伺服器").withStyle(ChatFormatting.WHITE));
        }
    }

    // 9. 炸彈包：第一次丟出，第二次引爆
    private static boolean bomb(ServerPlayer p) {
        SpecialProjectile b = BOMBS.remove(p.getUUID());
        if (b != null && !b.isRemoved() && b.level() == p.level()) {
            detonate(p.serverLevel(), b.position());
            b.discard();
        } else {
            BOMBS.put(p.getUUID(), SpecialProjectile.throwFrom(p, SpecialType.BOMB_PACK, 1.1f));
            msg(p, "再按一次使用鍵引爆", ChatFormatting.GOLD);
        }
        return true;
    }

    /** 場上自己的炸彈包（沒有回傳 null）。 */
    @Nullable
    public static SpecialProjectile bombOf(ServerPlayer p) {
        SpecialProjectile b = BOMBS.get(p.getUUID());
        return b == null || b.isRemoved() ? null : b;
    }

    /** 純擊退：半徑 3 格內的人往外彈飛，不傷害、不震盪、不破壞方塊。 */
    private static void detonate(ServerLevel level, Vec3 at) {
        for (LivingEntity t : Targets.all(level)) {
            Vec3 center = t.getBoundingBox().getCenter();
            if (center.distanceTo(at) > 4 && t.position().distanceTo(at) > 4) continue; // 彈飛半徑 4 格
            Vec3 d = center.subtract(at);
            Vec3 flat = new Vec3(d.x, 0, d.z);
            flat = flat.lengthSqr() < 1.0e-4 ? Vec3.ZERO : flat.normalize();
            BulletHitEvents.allow(t);
            t.setDeltaMovement(flat.x * 2.0, 1.0, flat.z * 2.0);
            t.hurtMarked = true;
        }
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y + 0.3, at.z, 4, 0.8, 0.5, 0.8, 0);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1f, 1.5f);
    }

    // 3、7、10. 球類落地：都形成一片區域
    public static void stinkBurst(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        cloud(level, SpecialType.STINK_BOMB, at, owner, AREA_TICKS);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.5f, 0.5f);
    }

    public static void slowBurst(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        cloud(level, SpecialType.SLOW_BALL, at, owner, AREA_TICKS);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.HONEY_BLOCK_BREAK, SoundSource.PLAYERS, 1.5f, 0.8f);
    }

    private static void cloud(ServerLevel level, SpecialType kind, Vec3 at, @Nullable ServerPlayer owner, int ticks) {
        ZONES.add(new Zone(level, kind, at, level.getServer().getTickCount() + (long) ticks, owner == null ? null : owner.getUUID()));
    }

    public static void dragonBurst(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        cloud(level, SpecialType.DRAGON_BOMB, at, owner, DRAGON_TICKS);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 1.5f, 1f);
    }

    private static boolean inside(Zone z, ServerLevel level, Vec3 pos, double radius) {
        if (z.level != level) return false;
        double dx = pos.x - z.center.x, dz = pos.z - z.center.z;
        return dx * dx + dz * dz <= radius * radius;
    }

    /** AI 用：腳下是不是（或快要踩進）龍息火場。 */
    public static boolean inDragonFire(ServerPlayer p, double margin) {
        for (Zone z : ZONES) {
            if (z.kind == SpecialType.DRAGON_BOMB && inside(z, p.serverLevel(), p.position(), DRAGON_RADIUS + margin)
                && Math.abs(p.getY() - z.center.y) < 3) return true;
        }
        return false;
    }

    /** AI 用：場上的龍息火場中心（讓尋路繞開）。 */
    public static List<Vec3> dragonFires(ServerLevel level) {
        if (ZONES.isEmpty()) return List.of();
        List<Vec3> out = new ArrayList<>();
        for (Zone z : ZONES) if (z.kind == SpecialType.DRAGON_BOMB && z.level == level) out.add(z.center);
        return out;
    }

    /** AI 用：在不在硫酸雨範圍內（不管有沒有屋頂）。 */
    public static boolean inAcidZone(ServerPlayer p) {
        for (Zone z : ZONES) {
            if (z.kind == SpecialType.ACID_RAIN && inside(z, p.serverLevel(), p.position(), ACID_RADIUS)) return true;
        }
        return false;
    }

    private static void tickZones(MinecraftServer server, long now) {
        if (ZONES.isEmpty()) return;
        ZONES.removeIf(z -> z.end <= now);
        for (Zone z : new ArrayList<>(ZONES)) { // 傷害可能讓對局結束並清掉區域
            ServerLevel level = z.level;
            Vec3 c = z.center;
            long left = z.end - now;
            ServerPlayer owner = z.owner == null ? null : server.getPlayerList().getPlayer(z.owner);
            if (z.kind == SpecialType.STINK_BOMB || z.kind == SpecialType.SLOW_BALL) {
                boolean stink = z.kind == SpecialType.STINK_BOMB;
                if (left % 4 == 0) {
                    level.sendParticles(stink ? STINK_DUST : SLOW_DUST, c.x, c.y + 0.8, c.z, 60, AREA_RADIUS * 0.5, 0.6, AREA_RADIUS * 0.5, 0);
                }
                if (left % 5 != 0) continue;
                for (LivingEntity t : Targets.around(level, c, AREA_RADIUS)) {
                    // 緩速 IV 1 秒（走出去 1 秒內解除）；反胃要夠長畫面才看得出來
                    t.addEffect(stink ? new MobEffectInstance(MobEffects.CONFUSION, 100, 9, false, false, true)
                        : new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 3, false, false, true));
                }
            } else if (z.kind == SpecialType.DRAGON_BOMB) {
                if (left % 2 == 0) {
                    level.sendParticles(ParticleTypes.DRAGON_BREATH, c.x, c.y + 0.2, c.z, 40, DRAGON_RADIUS * 0.5, 0.15, DRAGON_RADIUS * 0.5, 0.01);
                    level.sendParticles(ParticleTypes.FLAME, c.x, c.y + 0.1, c.z, 6, DRAGON_RADIUS * 0.5, 0.05, DRAGON_RADIUS * 0.5, 0.01);
                }
                if (left % 10 != 0) continue;
                for (LivingEntity t : Targets.all(level)) {
                    if (!inside(z, level, t.position(), DRAGON_RADIUS)) continue;
                    if (t.getY() < c.y - 1.5 || t.getY() > c.y + 2.5) continue;
                    t.hurt(NewSpecials.sourceFor(level, owner, t), DRAGON_DAMAGE);
                }
            } else if (z.kind == SpecialType.SNOW_STORM) {
                if (left % 4 == 0) { // 範圍外的人也看得到那一團雪
                    level.sendParticles(ParticleTypes.SNOWFLAKE, c.x, c.y + 8, c.z, 250, SNOW_RADIUS * 0.4, 5, SNOW_RADIUS * 0.4, 0.05);
                }
                if (left % 5 != 0) continue;
                for (LivingEntity t : Targets.all(level)) {
                    if (inside(z, level, t.position(), SNOW_RADIUS)) {
                        Engines.effect(t, SpecialRegistry.BLIZZARD.get(), 12, 0);
                    }
                }
            } else if (z.kind == SpecialType.ACID_RAIN) {
                if (left % 3 == 0) acidParticles(z);
                if (left % 40 == 0) level.playSound(null, c.x, c.y, c.z, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, 2f, 0.8f);
                if (left % 10 != 0) continue;
                for (LivingEntity t : Targets.all(level)) {
                    if (!inside(z, level, t.position(), ACID_RADIUS)) continue;
                    if (level.canSeeSky(t.blockPosition().above())) t.hurt(NewSpecials.sourceFor(level, owner, t), ACID_DAMAGE);
                }
            }
        }
    }

    private static final ParticleOptions STINK_DUST = new DustParticleOptions(new Vector3f(0.55f, 0.5f, 0.1f), 3f);
    private static final ParticleOptions SLOW_DUST = new DustParticleOptions(new Vector3f(0.45f, 0.55f, 0.75f), 2.5f);
    private static final ParticleOptions ACID_DROP = new DustParticleOptions(new Vector3f(0.45f, 1f, 0.1f), 0.9f);
    private static final ParticleOptions ACID_CLOUD = new DustParticleOptions(new Vector3f(0.18f, 0.24f, 0.14f), 4f);

    /** 每位附近的真人身邊畫綠色雨滴與頭上的烏雲（整個範圍都畫太耗流量）。 */
    private static void acidParticles(Zone z) {
        ServerLevel level = z.level;
        RandomSource r = level.getRandom();
        for (ServerPlayer v : level.players()) {
            if (v instanceof AiPlayer || !inside(z, level, v.position(), ACID_RADIUS + 32)) continue;
            for (int i = 0; i < 30; i++) {
                double x = v.getX() + (r.nextDouble() - 0.5) * 24, wz = v.getZ() + (r.nextDouble() - 0.5) * 24;
                double dx = x - z.center.x, dz = wz - z.center.z;
                if (dx * dx + dz * dz > ACID_RADIUS * ACID_RADIUS) continue;
                BlockPos at = BlockPos.containing(x, v.getY() + 1 + r.nextDouble() * 7, wz);
                if (!level.canSeeSky(at)) continue; // 屋頂下面不畫雨
                level.sendParticles(v, i % 3 == 0 ? ParticleTypes.FALLING_SPORE_BLOSSOM : ACID_DROP, false,
                    x, at.getY() + r.nextDouble(), wz, 1, 0, 0, 0, 0);
            }
            for (int i = 0; i < 8; i++) {
                double a = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * ACID_RADIUS;
                level.sendParticles(v, ACID_CLOUD, true, z.center.x + Math.cos(a) * d, z.center.y + 16 + r.nextDouble() * 2,
                    z.center.z + Math.sin(a) * d, 4, 1.5, 0.4, 1.5, 0);
            }
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick（SpecialWorld.tick 呼叫）
    // ═════════════════════════════════════════════════════════════════════════

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickZones(server, now);
        if (now % 5 == 0) tickTraces(server, now);
        tickLag(server, now);
        tickDashes(server);
        tickSizes(server, now);
        BOMBS.values().removeIf(Entity::isRemoved);
        if (now % 2 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p instanceof AiPlayer || !p.hasEffect(SpecialRegistry.AIMBOT.get())) continue;
                LivingEntity t = aimTarget(p);
                PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.AIM_TARGET, t == null ? 0 : t.getId() + 1, 0));
            }
        }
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

    // ═════════════════════════════════════════════════════════════════════════
    // 事件
    // ═════════════════════════════════════════════════════════════════════════

    /** 體型與眼高（兩端都會觸發；客戶端倍率由 SizeSyncPacket 給）。 */
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player p) || p.level() == null) return;
        float f = SpecialHooks.scaleOf(p);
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
        if (event.getSource().is(DamageTypes.IN_WALL) && event.getEntity().hasEffect(SpecialRegistry.GIANT.get())) event.setCanceled(true);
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

    /** 這位玩家身上本檔的狀態全部清掉（死亡、重生、登出、回合清理）。 */
    private static void forget(ServerPlayer p) {
        restoreSize(p, false);
        LAGS.remove(p.getUUID());
        DASHES.remove(p.getUUID());
        TRACES.remove(p.getUUID());
        SpecialProjectile b = BOMBS.remove(p.getUUID());
        if (b != null) b.discard();
        for (MobEffect e : effects()) p.removeEffect(e);
    }

    static void cleanup(MinecraftServer server) {
        ZONES.clear();
        LAGS.clear();
        DASHES.clear();
        TRACES.clear();
        BOMBS.values().forEach(Entity::discard);
        BOMBS.clear();
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            restoreSize(p, true);
            for (MobEffect e : effects()) p.removeEffect(e);
        }
        SIZES.clear();
        updateGiantFlag();
        syncSizes(server);
    }
}
