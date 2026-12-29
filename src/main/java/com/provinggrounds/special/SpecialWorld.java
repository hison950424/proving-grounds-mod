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
import net.minecraft.resources.ResourceLocation;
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
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Vector3f;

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

    private record Burn(UUID owner, float damage, int[] ticks, @Nullable SpecialType type) {}
    private static final class Cloud { ServerLevel level; Vec3 pos; Vec3 dir; double travelled; UUID owner; }
    private record Area(ServerLevel level, Vec3 center, long end, @Nullable UUID owner) {}
    private static final class SnowTrail { Snowball ball; Vec3 start; long lastCol = Long.MIN_VALUE; }
    private record SnowColumn(ServerLevel level, int x, int z, double ballY, long at) {}

    private static final Map<UUID, Burn> BURNS = new HashMap<>();
    private static final List<Cloud> BLIND = new ArrayList<>();
    private static final List<Entity> SMOKE_FX = new ArrayList<>();
    private static final List<Area> GASES = new ArrayList<>();
    private static final List<SnowTrail> SNOW = new ArrayList<>();
    private static final List<SnowColumn> COLUMNS = new ArrayList<>();
    private static final Map<UUID, Long> NO_FALL = new HashMap<>();

    // ═════════════════════════════════════════════════════════════════════════
    // 新增
    // ═════════════════════════════════════════════════════════════════════════

    /** 燃燒：每秒燒傷一次（不用原版的火，避免原版每秒再多扣 1）。 */
    public static void burn(LivingEntity e, @Nullable ServerPlayer owner, int ticks, float damagePerSecond, @Nullable SpecialType type) {
        BURNS.put(e.getUUID(), new Burn(owner == null ? null : owner.getUUID(), damagePerSecond, new int[] { ticks }, type));
    }

    public static void addBlindCloud(ServerPlayer p) {
        Cloud c = new Cloud();
        c.level = p.serverLevel();
        c.dir = p.getLookAngle().normalize();
        c.pos = p.getEyePosition().add(c.dir.scale(1.5));
        c.owner = p.getUUID();
        BLIND.add(c);
        c.level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SQUID_SQUIRT, SoundSource.PLAYERS, 1f, 0.6f);
    }

    public static void addSmoke(ServerPlayer p) {
        // 0.88.22：整套改用自製煙霧彈的煙團實體（貼片外觀、起霧、擋視線與擊中提示、AI 判定），形狀是球形；半徑與持續時間照特殊道具設定
        var fx = com.provinggrounds.registry.PGBlocks.SMOKE_CLOUD.get().create(p.serverLevel());
        if (fx != null) {
            fx.setPos(p.getX(), p.getY(), p.getZ());
            fx.configure(SpecialConfig.get().smokeRadius.get(), SpecialConfig.ticks(SpecialConfig.get().smokeSeconds), true); // special＝判定半徑用自己的
            p.serverLevel().addFreshEntity(fx);
            SMOKE_FX.add(fx);
        }
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 0.6f);
    }

    public static void addGas(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        long end = level.getServer().getTickCount() + SpecialConfig.ticks(SpecialConfig.get().gasSeconds);
        GASES.add(new Area(level, at, end, owner == null ? null : owner.getUUID()));
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SPLASH_POTION_BREAK, SoundSource.PLAYERS, 1f, 0.7f);
    }

    /** from 到 to 的視線有沒有穿過煙幕彈的煙或火牆（偵察用）。煙幕彈現在是跟自製煙霧彈同一套的煙團實體（球形）。 */
    public static boolean smokeBlocks(ServerLevel level, Vec3 from, Vec3 to) {
        if (AssaultSpecials.wallBlocks(level, from, to)) return true; // 火牆
        return com.provinggrounds.compat.SmokeTweaks.segmentThroughSmoke(level, from, to);
    }

    public static void addSnowTrail(ServerPlayer p) {
        SpecialProjectile.throwFrom(p, SpecialType.SNOW_WALL, SpecialPreviewSpec.throwSpeed(SpecialType.SNOW_WALL));
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 1f, 0.8f);
    }

    private static final net.minecraft.world.level.block.Block CEMENT = Blocks.GRAY_CONCRETE;

    /** 快乾水泥：只放在空氣上，到期或清場時拆掉；跟雪牆一起記在存檔，伺服器重開也清得掉。 */
    static void placeCement(ServerLevel level, BlockPos pos, long expireGameTime) {
        if (!level.getBlockState(pos).isAir()) return;
        level.setBlockAndUpdate(pos, CEMENT.defaultBlockState());
        Ledger l = Ledger.get(level);
        l.snow.put(pos.asLong(), expireGameTime);
        l.setDirty();
        DeployedStructures.register(level, pos, DeployedStructures.CEMENT_HP);
    }

    /** 雪牆或水泥（到期、清場時要拆的臨時方塊）。 */
    private static boolean temporary(BlockState st) { return DeployedStructures.isTempBlock(st); }

    /** 臨時雪牆投擲物飛過一格時呼叫：0.5 秒後在該格地面升起雪牆。 */
    public static void recordSnowColumn(ServerLevel level, int x, int z, double ballY) {
        long now = level.getServer().getTickCount();
        COLUMNS.add(new SnowColumn(level, x, z, ballY, now + 10));
    }

    private static final String ANCHOR_TAG = "pg_special_anchor";

    public static void noFallFor(ServerPlayer p, int ticks) {
        NO_FALL.put(p.getUUID(), p.server.getTickCount() + (long) ticks);
    }

    public static boolean noFall(ServerPlayer p) {
        Long until = NO_FALL.get(p.getUUID());
        return until != null && p.server.getTickCount() < until;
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
        AssaultSpecials.tick(server);
        DeployedStructures.tick(server);
        ReconSpecials.tick(server);
        PrankSpecials.tick(server);
        if (now % 20 == 0) NO_FALL.values().removeIf(t -> t < now);
        if (now % 20 == 0 || expireBacklog) {
            expireBacklog = false;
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
            if (b.ticks()[0] % 4 == 0) level.sendParticles(ParticleTypes.FLAME, le.getX(), le.getY() + 1, le.getZ(), 3, 0.3, 0.5, 0.3, 0.01);
            if (b.ticks()[0] % 20 == 0) {
                ServerPlayer owner = b.owner() == null ? null : server.getPlayerList().getPlayer(b.owner());
                le.hurt(com.provinggrounds.achieve.AttackDamage.of(owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().onFire(), owner, b.type()), b.damage());
            }
        }
    }

    private static final DustParticleOptions BLACK = new DustParticleOptions(new Vector3f(0.02f, 0.02f, 0.02f), 3f);
    private static final DustParticleOptions GREEN = new DustParticleOptions(new Vector3f(0.35f, 0.85f, 0.15f), 2.5f);

    private static void tickBlind(long now) {
        SpecialConfig s = SpecialConfig.get();
        double step = s.blindSpeed.get() / 20.0;
        int blind = SpecialConfig.ticks(s.blindSeconds);
        for (Iterator<Cloud> it = BLIND.iterator(); it.hasNext(); ) {
            Cloud c = it.next();
            c.pos = c.pos.add(c.dir.scale(step)); // 可穿透方塊：不做碰撞
            c.travelled += step;
            c.level.sendParticles(BLACK, c.pos.x, c.pos.y, c.pos.z, 14, 1.0, 1.0, 1.0, 0);
            for (Player p : c.level.getEntitiesOfClass(Player.class, new AABB(c.pos, c.pos).inflate(1.5))) {
                if (p.isSpectator() || p.getUUID().equals(c.owner)) continue; // 使用者本人不會被自己的黑霧致盲（隊友仍會）
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, blind, 0, false, false, true));
            }
            if (c.travelled >= s.blindRange.get()) it.remove();
        }
    }

    private static void tickSmoke(long now) {
        SMOKE_FX.removeIf(fx -> fx.isRemoved()); // 煙團實體自己到時間會消失；這裡只清掉已移除的參照
    }

    private static void tickGas(MinecraftServer server, long now) {
        if (GASES.isEmpty()) return;
        GASES.removeIf(a -> a.end() <= now);
        SpecialConfig s = SpecialConfig.get();
        int linger = Math.max(1, SpecialConfig.ticks(s.gasLingerSeconds));
        int poison = SpecialConfig.ticks(s.gasPoisonSeconds);
        for (Area a : GASES) {
            Vec3 c = a.center();
            if (now % 2 == 0) a.level().sendParticles(GREEN, c.x, c.y + 1.5, c.z, 10, 1.2, 1.2, 1.2, 0);
            AABB box = new AABB(c.x - 1.5, c.y - 0.5, c.z - 1.5, c.x + 1.5, c.y + 2.5, c.z + 1.5);
            ServerPlayer owner = a.owner() == null ? null : server.getPlayerList().getPlayer(a.owner());
            for (ServerPlayer p : a.level().getEntitiesOfClass(ServerPlayer.class, box)) {
                if (p.isSpectator() || (!s.friendlyFire.get() && owner != null && Engines.ally(owner, p))) continue; // 預設自己與隊友也會中毒氣
                p.addEffect(new MobEffectInstance(SpecialRegistry.GASSED.get(), linger, 0, false, false, true));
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
        for (int i = 0; i < 64 && m.getY() > level.getMinBuildHeight(); i++, m.move(0, -1, 0)) {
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
            DeployedStructures.register(level, p, DeployedStructures.SNOW_HP);
        }
        ledger.setDirty();
        level.playSound(null, c.x() + 0.5, ground + 1, c.z() + 0.5, SoundEvents.SNOW_PLACE, SoundSource.BLOCKS, 0.6f, 0.8f);
    }

    /** 到期但這個 tick 額度不夠沒拆完：下個 tick 繼續（不用等每秒一次的檢查）。 */
    private static boolean expireBacklog;

    private static void expireSnow(ServerLevel level) {
        Ledger ledger = Ledger.getIfLoaded(level);
        if (ledger == null || ledger.snow.isEmpty()) return;
        long now = level.getGameTime();
        // 0.88.47：到期的方塊同一組（同到期時間）以組中心為圓心由近到遠拆，全場每 tick 額度內拆，拆不完下個 tick 繼續
        java.util.List<Long> due = new java.util.ArrayList<>();
        java.util.Map<Long, double[]> cen = new java.util.HashMap<>();
        for (java.util.Map.Entry<Long, Long> e : ledger.snow.entrySet()) {
            if (e.getValue() > now) continue;
            due.add(e.getKey());
            BlockPos p = BlockPos.of(e.getKey());
            double[] c = cen.computeIfAbsent(e.getValue(), k -> new double[4]);
            c[0] += p.getX(); c[1] += p.getY(); c[2] += p.getZ(); c[3]++;
        }
        if (due.isEmpty()) return;
        java.util.Map<Long, Long> expireOf = ledger.snow;
        due.sort(java.util.Comparator.<Long, Long>comparing(expireOf::get).thenComparingDouble(k -> {
            double[] c = cen.get(expireOf.get(k));
            return BlockPos.of(k).distToCenterSqr(c[0] / c[3] + 0.5, c[1] / c[3] + 0.5, c[2] / c[3] + 0.5);
        }));
        int allow = com.provinggrounds.core.BlockBudget.take(due.size());
        for (int i = 0; i < allow; i++) {
            long key = due.get(i);
            BlockPos p = BlockPos.of(key);
            if (level.isLoaded(p) && temporary(level.getBlockState(p))) {
                com.provinggrounds.core.NoDropZones.mark(level, p);
                level.removeBlock(p, false);
            }
            DeployedStructures.forget(p);
            ledger.snow.remove(key);
        }
        expireBacklog = allow < due.size();
        ledger.setDirty();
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
        com.provinggrounds.item.IncendiaryZones.clearAll(); // 燃燒彈火場與餘燃
        com.provinggrounds.core.BulletBurn.clearAll(); // 燃燒彈匣的子彈燃燒
        BURNS.clear();
        BLIND.clear();
        for (Entity fx : SMOKE_FX) fx.discard();
        SMOKE_FX.clear();
        GASES.clear();
        for (SnowTrail t : SNOW) t.ball.discard();
        SNOW.clear();
        COLUMNS.clear();
        NO_FALL.clear();
        DeployedStructures.clearAll();
        GlowManager.clearAll(server);
        ScannerManager.clearAll(server);
        KnockbackShield.restoreAll(server);
        SpecialUse.reset();
        NewSpecials.cleanup(server);
        Plan9Specials.cleanup(server);
        Plan15Specials.cleanup(server);
        PlanGSpecials.cleanup(server);
        AssaultSpecials.cleanup(server);
        ReconSpecials.cleanup(server);
        PrankSpecials.cleanup(server);
        for (ServerLevel level : server.getAllLevels()) {
            Ledger l = Ledger.getIfLoaded(level);
            if (l != null) {
                for (long key : l.snow.keySet()) {
                    BlockPos p = BlockPos.of(key);
                    if (temporary(level.getBlockState(p))) level.removeBlock(p, false);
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
                if (e instanceof com.provinggrounds.item.GrenadeEntity || e instanceof com.provinggrounds.item.SmokeCloudEntity
                    || e instanceof com.provinggrounds.item.FireFieldEntity || e instanceof com.provinggrounds.item.RopeLadderProjectile // 投擲物：飛行中、落地未爆、煙團、火場外觀一律清掉
                    || e instanceof MineEntity || e instanceof DecoyEntity || e instanceof SpecialProjectile
                    || e instanceof com.provinggrounds.special.entity.BoomMelonEntity || e.getTags().contains(ANCHOR_TAG)
                    || e.getTags().contains(ReconSpecials.DRONE_TAG)) remove.add(e);
            }
            remove.forEach(Entity::discard);
        }
        // 所有特殊物品效果重置
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            for (var eff : List.of(SpecialRegistry.CONCUSSION, SpecialRegistry.CLOAK, SpecialRegistry.ADRENALINE, SpecialRegistry.SILENT,
                    SpecialRegistry.SHIELD_BUBBLE, SpecialRegistry.BUBBLE_SPEED, SpecialRegistry.ZONE_SHELTER, SpecialRegistry.GASSED,
                    SpecialRegistry.TOTEM_HELD, SpecialRegistry.BRAINWASH, SpecialRegistry.ROOTED,
                    SpecialRegistry.FRIEND_OR_FOE, SpecialRegistry.PARANOIA, SpecialRegistry.MISFIRE, SpecialRegistry.ICE_SKATES,
                    SpecialRegistry.HUD_JAM, SpecialRegistry.OVERHEAT, SpecialRegistry.ETHEREAL, SpecialRegistry.MIMIC, SpecialRegistry.BLIZZARD,
                    SpecialRegistry.AIMBOT, SpecialRegistry.REFLECT_SHIELD, SpecialRegistry.DRONE_CTRL,
                    SpecialRegistry.HYPERSENSE, SpecialRegistry.FLOOR_LOCK, SpecialRegistry.SERVER_LAG, SpecialRegistry.BIG_HEAD,
                    SpecialRegistry.KEY_INVERT, SpecialRegistry.SLEEPY, SpecialRegistry.NO_ADS, SpecialRegistry.VIEW_SWAP, SpecialRegistry.HEAVY_GUN)) {
                p.removeEffect(eff.get());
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
        final Map<Long, Long> snow = new HashMap<>();
        final Set<Long> crates = new HashSet<>();

        static Ledger get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Ledger::load, Ledger::new, NAME);
        }

        @Nullable
        static Ledger getIfLoaded(ServerLevel level) {
            return level.getDataStorage().get(Ledger::load, NAME);
        }

        static Ledger load(CompoundTag tag) {
            Ledger l = new Ledger();
            for (Tag t : tag.getList("Snow", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) t;
                l.snow.put(c.getLong("Pos"), c.getLong("Expire"));
            }
            for (long v : tag.getLongArray("Crates")) l.crates.add(v);
            return l;
        }

        @Override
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
