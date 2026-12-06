package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.special.entity.DecoyEntity;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: SpecialWorld.java
 * 目的: 特殊物品放到世界裡、會持續一段時間的東西（伺服器每 tick 更新）：
 *   致盲黑霧、煙幕、毒氣、燃燒、雪牆、假槍聲、彈簧鞋的免摔傷。
 *   放到世界裡的方塊（雪塊、假箱）記在存檔（provinggrounds_special），伺服器重開也能清掉。
 *   每場開始與結束呼叫 cleanup：清掉地雷、假箱、分身、雪牆、毒氣、煙霧，並重置所有特殊物品效果。
 */
public final class SpecialWorld {

    private SpecialWorld() {}

    private record Burn(UUID owner, float damage, int[] ticks) {}
    private static final class Cloud { ServerLevel level; Vec3 pos; Vec3 dir; double travelled; UUID owner; }
    private record Area(ServerLevel level, Vec3 center, long end, @Nullable UUID owner, double radius, long start) {}
    private static final class SnowTrail { Snowball ball; Vec3 start; long lastCol = Long.MIN_VALUE; }
    private record SnowColumn(ServerLevel level, int x, int z, double ballY, long at) {}

    private static final Map<UUID, Burn> BURNS = new HashMap<>();
    private static final List<Cloud> BLIND = new ArrayList<>();
    private static final List<Area> SMOKES = new ArrayList<>();
    /** 煙幕彈圓柱的高度（格）：比人高一點，站著蹲著都被遮住。 */
    private static final double SMOKE_HEIGHT = 3.2;
    private static final List<Area> GASES = new ArrayList<>();
    private static final List<SnowTrail> SNOW = new ArrayList<>();
    private static final List<SnowColumn> COLUMNS = new ArrayList<>();
    private static final Map<UUID, Long> NO_FALL = new HashMap<>();

    // ═════════════════════════════════════════════════════════════════════════
    // 新增
    // ═════════════════════════════════════════════════════════════════════════

    /** 燃燒：每秒燒傷一次（不用原版的火，避免原版每秒再多扣 1）。 */
    public static void burn(LivingEntity e, @Nullable ServerPlayer owner, int ticks, float damagePerSecond) {
        BURNS.put(e.getUUID(), new Burn(owner == null ? null : owner.getUUID(), damagePerSecond, new int[] { ticks }));
    }

    public static void addBlindCloud(ServerPlayer p) {
        Cloud c = new Cloud();
        c.level = p.level();
        c.dir = p.getLookAngle().normalize();
        c.pos = p.getEyePosition().add(c.dir.scale(1.5));
        c.owner = p.getUUID();
        BLIND.add(c);
        c.level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SQUID_SQUIRT, SoundSource.PLAYERS, 1f, 0.6f);
    }

    public static void addSmoke(ServerPlayer p) {
        long now = p.level().getServer().getTickCount();
        long dur = SpecialConfig.ticks(SpecialConfig.get().smokeSeconds);
        double r = SpecialConfig.get().smokeRadius.get();
        SMOKES.add(new Area(p.level(), p.position(), now + dur, p.getUUID(), r, now));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 0.6f);
    }

    /** 在指定座標部署戰術煙幕區（供原生煙霧彈 PgThrowableEntity 呼叫）。 */
    public static void addSmokeAt(ServerLevel level, Vec3 pos, @Nullable ServerPlayer owner, double radius, int ticks) {
        long now = level.getServer().getTickCount();
        SMOKES.add(new Area(level, pos, now + Math.max(20, ticks), owner == null ? null : owner.getUUID(), Math.max(1.5, radius), now));
    }

    public static void addGas(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        long now = level.getServer().getTickCount();
        long end = now + SpecialConfig.ticks(SpecialConfig.get().gasSeconds);
        GASES.add(new Area(level, at, end, owner == null ? null : owner.getUUID(), 5.0, now));
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SPLASH_POTION_BREAK, SoundSource.PLAYERS, 1f, 0.7f);
    }

    /** from 到 to 的視線有沒有穿過煙幕彈的煙（AI 感知用）。 */
    public static boolean smokeBlocks(ServerLevel level, Vec3 from, Vec3 to) {
        if (PlanGSpecials.wallBlocks(level, from, to)) return true; // 火牆也擋視線
        if (SMOKES.isEmpty()) return false;
        Vec3 d = to.subtract(from);
        int steps = Math.max(1, (int) Math.ceil(d.length() / 0.75));
        for (Area a : SMOKES) {
            if (a.level() != level) continue;
            double r = a.radius();
            for (int i = 0; i <= steps; i++) {
                Vec3 p = from.add(d.scale(i / (double) steps));
                double dx = p.x - a.center().x, dz = p.z - a.center().z, dy = p.y - a.center().y;
                if (dy >= -0.5 && dy <= SMOKE_HEIGHT + 0.3 && dx * dx + dz * dz <= r * r) return true;
            }
        }
        return false;
    }

    /**
     * 救援用的嚴格版：視線要穿過「已展開至少 expandTicks、還能維持 minRemaining 以上」的煙，
     * 半徑打 radiusRatio 折（煙邊緣太薄不算）。
     */
    public static boolean smokeOccludes(ServerLevel level, Vec3 from, Vec3 to, double radiusRatio, int expandTicks, int minRemaining) {
        if (SMOKES.isEmpty()) return false;
        long now = level.getServer().getTickCount();
        Vec3 d = to.subtract(from);
        int steps = Math.max(1, (int) Math.ceil(d.length() / 0.75));
        for (Area a : SMOKES) {
            long left = a.end() - now;
            if (a.level() != level || left < minRemaining || now - a.start() < expandTicks) continue;
            double r = a.radius() * radiusRatio;
            for (int i = 0; i <= steps; i++) {
                Vec3 p = from.add(d.scale(i / (double) steps));
                double dx = p.x - a.center().x, dz = p.z - a.center().z, dy = p.y - a.center().y;
                if (dy >= -0.5 && dy <= SMOKE_HEIGHT + 0.3 && dx * dx + dz * dz <= r * r) return true;
            }
        }
        return false;
    }

    /** 這個點在不在某團可靠煙霧的中心範圍內（水平距離 ≤ 半徑 × centerRatio）。 */
    public static boolean smokeCovers(ServerLevel level, Vec3 pos, double centerRatio, int expandTicks, int minRemaining) {
        if (SMOKES.isEmpty()) return false;
        long now = level.getServer().getTickCount();
        for (Area a : SMOKES) {
            long left = a.end() - now;
            if (a.level() != level || left < minRemaining || now - a.start() < expandTicks) continue;
            double r = a.radius() * centerRatio;
            double dx = pos.x - a.center().x, dz = pos.z - a.center().z, dy = pos.y - a.center().y;
            if (dy >= -1 && dy <= SMOKE_HEIGHT && dx * dx + dz * dz <= r * r) return true;
        }
        return false;
    }

    public static void addSnowTrail(ServerPlayer p) {
        SpecialProjectile.throwFrom(p, SpecialType.SNOW_WALL, 1.5f);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 1f, 0.8f);
    }

    /** 臨時雪牆投擲物飛過一格時呼叫：0.5 秒後在該格地面升起雪牆。 */
    /** 臨時水泥：只放在空氣上，到期（或每場清理）自動拆掉；記在存檔，伺服器重開也清得掉。 */
    public static void placeCement(ServerLevel level, BlockPos pos, long expireGameTime) {
        if (!level.getBlockState(pos).isAir()) return;
        level.setBlock(pos, CEMENT.defaultBlockState(), 3);
        Ledger l = Ledger.get(level);
        l.snow.put(pos.asLong(), expireGameTime);
        l.setDirty();
    }

    private static final net.minecraft.world.level.block.Block CEMENT = Blocks.CONCRETE.gray();

    public static void recordSnowColumn(ServerLevel level, int x, int z, double ballY, Vec3 motion) {
        long now = level.getServer().getTickCount();
        COLUMNS.add(new SnowColumn(level, x, z, ballY, now + 10));
    }

    private static final String ANCHOR_TAG = "pg_special_anchor";

    public static void noFallFor(ServerPlayer p, int ticks) {
        NO_FALL.put(p.getUUID(), p.level().getServer().getTickCount() + (long) ticks);
    }

    public static boolean noFall(ServerPlayer p) {
        Long until = NO_FALL.get(p.getUUID());
        return until != null && p.level().getServer().getTickCount() < until;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick
    // ═════════════════════════════════════════════════════════════════════════

    public static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickBurns(server, now);
        tickBlind(now);
        tickSmoke(now);
        tickGas(server, now);
        tickSnow(server, now);
        NewSpecials.tick(server);
        Plan9Specials.tick(server);
        Plan15Specials.tick(server);
        PlanGSpecials.tick(server);
        if (now % 20 == 0) {
            NO_FALL.values().removeIf(t -> t < now);
            for (ServerLevel l : server.getAllLevels()) expireSnow(l);
        }
    }

    private static void tickBurns(MinecraftServer server, long now) {
        for (Iterator<Map.Entry<UUID, Burn>> it = BURNS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Burn> en = it.next();
            Burn b = en.getValue();
            Entity e = null;
            for (ServerLevel l : server.getAllLevels()) { e = l.getEntity(en.getKey()); if (e != null) break; }
            if (!(e instanceof LivingEntity le) || !le.isAlive() || b.ticks()[0]-- <= 0) { it.remove(); continue; }
            ServerLevel level = (ServerLevel) le.level();
            if (b.ticks()[0] % 4 == 0) ZoneFx.body(level, le, ZoneFx.ORANGE, 6); // 燃燒中的火焰外殼
            if (b.ticks()[0] % 20 == 0) {
                ServerPlayer owner = b.owner() == null ? null : server.getPlayerList().getPlayer(b.owner());
                le.hurt(owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().onFire(), b.damage());
            }
        }
    }

    private static final DustParticleOptions BLACK = new DustParticleOptions(ARGB.colorFromFloat(1f, 0.02f, 0.02f, 0.02f), 3f);
    private static final DustParticleOptions GREEN = new DustParticleOptions(ARGB.colorFromFloat(1f, 0.35f, 0.85f, 0.15f), 2.5f);

    private static void tickBlind(long now) {
        SpecialConfig s = SpecialConfig.get();
        double step = s.blindSpeed.get() / 20.0;
        int blind = SpecialConfig.ticks(s.blindSeconds);
        for (Iterator<Cloud> it = BLIND.iterator(); it.hasNext(); ) {
            Cloud c = it.next();
            c.pos = c.pos.add(c.dir.scale(step)); // 可穿透方塊：不做碰撞
            c.travelled += step;
            ZoneFx.zone(c.level, c.pos, ZoneFx.SOLID_SPHERE, 1.3, 0, ZoneFx.DARK, 3); // 黑霧（幾乎不透明）
            for (LivingEntity p : c.level.getEntitiesOfClass(LivingEntity.class, new AABB(c.pos, c.pos).inflate(1.5),
                    t -> t instanceof Player || t instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) {
                if (p.isSpectator() || p.getUUID().equals(c.owner)) continue; // 使用者本人不會被自己的黑霧致盲（隊友仍會）
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, blind, 0, false, false, true));
            }
            if (c.travelled >= s.blindRange.get()) it.remove();
        }
    }

    private static void tickSmoke(long now) {
        if (SMOKES.isEmpty()) return;
        SMOKES.removeIf(a -> a.end() <= now);
        for (Area a : SMOKES) {
            double r = a.radius();
            if (now % 10 == 0) ZoneFx.zone(a.level(), a.center(), ZoneFx.SOLID_CYL, r, SMOKE_HEIGHT, 0xBBB, 14);
            if (now % 2 == 0) {
                RandomSource rnd = a.level().getRandom();
                int n = Math.max(4, (int) Math.round(r * r * 0.35));
                for (int i = 0; i < n; i++) {
                    double dx = (rnd.nextDouble() * 2 - 1) * r, dz = (rnd.nextDouble() * 2 - 1) * r;
                    if (dx * dx + dz * dz > r * r) continue;
                    double dy = 0.2 + rnd.nextDouble() * SMOKE_HEIGHT;
                    a.level().sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        a.center().x + dx, a.center().y + dy, a.center().z + dz,
                        1, 0.25, 0.25, 0.25, 0.004);
                }
            }
        }
    }

    private static void tickGas(MinecraftServer server, long now) {
        if (GASES.isEmpty()) return;
        GASES.removeIf(a -> a.end() <= now);
        SpecialConfig s = SpecialConfig.get();
        int linger = Math.max(1, SpecialConfig.ticks(s.gasLingerSeconds));
        int poison = SpecialConfig.ticks(s.gasPoisonSeconds);
        for (Area a : GASES) {
            Vec3 c = a.center();
            if (now % 10 == 0) ZoneFx.zone(a.level(), c.add(0, 1.0, 0), ZoneFx.SPHERE, 3.6, 0, ZoneFx.OLIVE, 14); // 毒氣團
            AABB box = new AABB(c.x - 3.5, c.y - 0.5, c.z - 3.5, c.x + 3.5, c.y + 3.5, c.z + 3.5);
            ServerPlayer owner = a.owner() == null ? null : server.getPlayerList().getPlayer(a.owner());
            for (LivingEntity p : a.level().getEntitiesOfClass(LivingEntity.class, box, Targets::valid)) {
                if (p.isSpectator() || (!s.friendlyFire.get() && owner != null && Engines.ally(owner, p))) continue; // 預設自己與隊友也會中毒氣
                p.addEffect(new MobEffectInstance(SpecialRegistry.GASSED, linger, 0, false, false, true));
                MobEffectInstance cur = p.getEffect(MobEffects.POISON);
                if (cur == null || cur.getDuration() < poison - 20) p.addEffect(new MobEffectInstance(MobEffects.POISON, poison, 0, false, false, true));
            }
        }
    }

    private static void tickSnow(MinecraftServer server, long now) {
        SpecialConfig s = SpecialConfig.get();
        for (Iterator<SnowTrail> it = SNOW.iterator(); it.hasNext(); ) {
            SnowTrail t = it.next();
            if (t.ball.isRemoved()) { it.remove(); continue; }
            Vec3 pos = t.ball.position();
            if (Math.hypot(pos.x - t.start.x, pos.z - t.start.z) >= s.snowRange.get()) { t.ball.discard(); it.remove(); continue; }
            int x = (int) Math.floor(pos.x), z = (int) Math.floor(pos.z);
            long key = ((long) x << 32) ^ (z & 0xffffffffL);
            if (key != t.lastCol) {
                t.lastCol = key;
                COLUMNS.add(new SnowColumn((ServerLevel) t.ball.level(), x, z, pos.y, now + 10)); // 0.5 秒後升起
            }
        }
        for (Iterator<SnowColumn> it = COLUMNS.iterator(); it.hasNext(); ) {
            SnowColumn c = it.next();
            if (c.at() > now) continue;
            it.remove();
            raiseColumn(c, s);
        }
    }

    private static void raiseColumn(SnowColumn c, SpecialConfig s) {
        ServerLevel level = c.level();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(c.x(), (int) Math.floor(c.ballY()), c.z());
        int ground = Integer.MIN_VALUE;
        for (int i = 0; i < 64 && m.getY() > level.getMinY(); i++, m.move(0, -1, 0)) {
            if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty()) { ground = m.getY(); break; }
        }
        if (ground == Integer.MIN_VALUE) return;
        int h = (int) Math.ceil(c.ballY() - (ground + 1));
        h = Math.max(1, Math.min(s.snowHeight.get(), h)); // 雪球離地不超過最高高度時，依目前離地高度
        long expire = level.getGameTime() + SpecialConfig.ticks(s.snowSeconds);
        Ledger ledger = Ledger.get(level);
        for (int y = ground + 1; y <= ground + h; y++) {
            BlockPos p = new BlockPos(c.x(), y, c.z());
            BlockState st = level.getBlockState(p);
            if (!st.isAir() && !st.canBeReplaced()) break;
            level.setBlockAndUpdate(p, Blocks.SNOW_BLOCK.defaultBlockState());
            ledger.snow.put(p.asLong(), expire);
        }
        ledger.setDirty();
        level.playSound(null, c.x() + 0.5, ground + 1, c.z() + 0.5, SoundEvents.SNOW_PLACE, SoundSource.BLOCKS, 0.6f, 0.8f);
    }

    private static void expireSnow(ServerLevel level) {
        Ledger ledger = Ledger.getIfLoaded(level);
        if (ledger == null || ledger.snow.isEmpty()) return;
        long now = level.getGameTime();
        boolean changed = ledger.snow.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            BlockPos p = BlockPos.of(e.getKey());
            if (level.isLoaded(p) && (level.getBlockState(p).is(Blocks.SNOW_BLOCK) || level.getBlockState(p).is(CEMENT))) level.removeBlock(p, false);
            return true;
        });
        if (changed) ledger.setDirty();
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 假箱
    // ═════════════════════════════════════════════════════════════════════════

    public static void rememberFakeCrate(ServerLevel level, BlockPos pos) {
        Ledger l = Ledger.get(level);
        l.crates.add(pos.asLong());
        l.setDirty();
    }

    public static void forgetFakeCrate(ServerLevel level, BlockPos pos) {
        Ledger l = Ledger.get(level);
        if (l.crates.remove(pos.asLong())) l.setDirty();
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 清除（每場開始、結束、強制停止）
    // ═════════════════════════════════════════════════════════════════════════

    public static void cleanup(MinecraftServer server) {
        BURNS.clear();
        BLIND.clear();
        SMOKES.clear();
        GASES.clear();
        for (SnowTrail t : SNOW) t.ball.discard();
        SNOW.clear();
        COLUMNS.clear();
        NO_FALL.clear();
        GlowManager.clearAll(server);
        ScannerManager.clearAll(server);
        KnockbackShield.restoreAll(server);
        SpecialUse.reset();
        NewSpecials.cleanup(server);
        Plan9Specials.cleanup(server);
        Plan15Specials.cleanup(server);
        PlanGSpecials.cleanup(server);
        for (ServerLevel level : server.getAllLevels()) {
            Ledger l = Ledger.getIfLoaded(level);
            if (l != null) {
                for (long key : l.snow.keySet()) {
                    BlockPos p = BlockPos.of(key);
                    if (level.getBlockState(p).is(Blocks.SNOW_BLOCK) || level.getBlockState(p).is(CEMENT)) level.removeBlock(p, false);
                }
                for (long key : l.crates) {
                    BlockPos p = BlockPos.of(key);
                    if (level.getBlockEntity(p) instanceof CrateBlockEntity c && c.isFake()) level.removeBlock(p, false);
                }
                l.snow.clear();
                l.crates.clear();
                l.setDirty();
            }
            List<Entity> remove = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof MineEntity || e instanceof DecoyEntity || e instanceof SpecialProjectile || e.entityTags().contains(ANCHOR_TAG)) remove.add(e);
                else if (e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager v) VillagerEffects.cleanup(v);
            }
            remove.forEach(Entity::discard);
        }
        VillagerEffects.reset();
        // 所有特殊物品效果重置
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            for (var eff : List.of(SpecialRegistry.CONCUSSION, SpecialRegistry.CLOAK, SpecialRegistry.ADRENALINE, SpecialRegistry.SILENT,
                    SpecialRegistry.SHIELD_BUBBLE, SpecialRegistry.BUBBLE_SPEED, SpecialRegistry.ZONE_SHELTER, SpecialRegistry.GASSED,
                    SpecialRegistry.TOTEM_HELD, SpecialRegistry.BRAINWASH, SpecialRegistry.ROOTED,
                    SpecialRegistry.FRIEND_OR_FOE, SpecialRegistry.PARANOIA, SpecialRegistry.MISFIRE, SpecialRegistry.ICE_SKATES,
                    SpecialRegistry.HUD_JAM, SpecialRegistry.OVERHEAT, SpecialRegistry.ETHEREAL, SpecialRegistry.MIMIC)) {
                p.removeEffect(eff);
            }
            Totem.remove(p);
        }
        ProvingGroundsMod.LOGGER.info("Special items: world cleaned up.");
    }

    /** 每位玩家身上的地雷數（超過上限時移除最舊的）。 */

    // ═════════════════════════════════════════════════════════════════════════
    // 存檔：放到世界裡的雪塊、假箱
    // ═════════════════════════════════════════════════════════════════════════

    public static final class Ledger extends SavedData {
        private static final String NAME = "provinggrounds_special";
        private static final SavedDataType<Ledger> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "special_world"),
            Ledger::new,
            CompoundTag.CODEC.xmap(Ledger::load, l -> l.save(new CompoundTag())),
            null
        );
        final Map<Long, Long> snow = new HashMap<>();
        final Set<Long> crates = new HashSet<>();

        static Ledger get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(TYPE);
        }

        @Nullable
        static Ledger getIfLoaded(ServerLevel level) {
            return level.getDataStorage().get(TYPE);
        }

        static Ledger load(CompoundTag tag) {
            Ledger l = new Ledger();
            for (Tag t : tag.getListOrEmpty("Snow")) {
                CompoundTag c = (CompoundTag) t;
                l.snow.put(c.getLongOr("Pos", 0L), c.getLongOr("Expire", 0L));
            }
            for (long v : tag.getLongArray("Crates").orElse(new long[0])) l.crates.add(v);
            return l;
        }

        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            snow.forEach((pos, exp) -> {
                CompoundTag c = new CompoundTag();
                c.putLong("Pos", pos);
                c.putLong("Expire", exp);
                list.add(c);
            });
            tag.put("Snow", list);
            tag.putLongArray("Crates", crates.stream().mapToLong(Long::longValue).toArray());
            return tag;
        }
    }
}
