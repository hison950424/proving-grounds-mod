package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PlayerFlagsPacket;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: PlanGSpecials.java
 * 目的: v0.44.0 計畫書 G 第四章的特殊道具（伺服器端）。批次 2：大頭模式、你的鍵盤進水了、GO TO SLEEP、
 *   震盪聲波彈、盲狙大師、這把槍太重了、清空彈匣、換彈癌發作。
 *   狀態用自訂 MobEffect 表示（到期自動還原；死亡、回合清理時 SpecialWorld.cleanup 再清一次）。
 */
public final class PlanGSpecials {

    private static final int BIG_HEAD_TICKS = 160, KEY_TICKS = 120, SLEEP_TICKS = 140, NO_ADS_TICKS = 160, HEAVY_TICKS = 120;

    /** 外觀旗標（PlayerFlagsPacket）。 */
    public static final int FLAG_BIG_HEAD = 1;

    private static int lastFlagsHash;

    private PlanGSpecials() {}

    static java.util.List<MobEffect> effects() {
        return java.util.List.of(SpecialRegistry.BIG_HEAD.get(), SpecialRegistry.KEY_INVERT.get(), SpecialRegistry.SLEEPY.get(),
            SpecialRegistry.NO_ADS.get(), SpecialRegistry.HEAVY_GUN.get());
    }

    public static boolean use(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        switch (type) {
            case BIG_HEAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 20)) Engines.effect(t, SpecialRegistry.BIG_HEAD.get(), BIG_HEAD_TICKS, 0);
                sound(p, SoundEvents.SLIME_BLOCK_PLACE, 1.2f, 0.6f);
            }
            case KEYBOARD_WET -> {
                LivingEntity t = Targets.nearestEnemy(p, 15); // 沒有敵人也能用，不提示
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.KEY_INVERT.get(), KEY_TICKS, 0);
                    Targets.msg(t, "你的鍵盤進水了！方向全反了", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.BUCKET_EMPTY, 1f, 1.4f);
            }
            case GO_TO_SLEEP -> {
                for (LivingEntity t : Targets.around(level, p.position(), 8)) {
                    Engines.effect(t, SpecialRegistry.SLEEPY.get(), SLEEP_TICKS, 0);
                    Targets.msg(t, "GO TO SLEEP…", ChatFormatting.DARK_PURPLE);
                }
                sound(p, SoundEvents.VILLAGER_YES, 1f, 0.5f);
            }
            case BLIND_SNIPER -> {
                for (LivingEntity t : Targets.around(level, p.position(), 15)) {
                    Engines.effect(t, SpecialRegistry.NO_ADS.get(), NO_ADS_TICKS, 0);
                    Targets.msg(t, "盲狙大師！8 秒內不能開鏡", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.SPYGLASS_STOP_USING, 1.2f, 0.7f);
            }
            case HEAVY_GUN -> {
                LivingEntity t = Targets.nearestEnemy(p, 15);
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.HEAVY_GUN.get(), HEAVY_TICKS, 0);
                    Targets.msg(t, "這把槍太重了！開鏡變慢、移動變慢", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.ANVIL_LAND, 0.8f, 0.6f);
            }
            case EMPTY_MAG -> {
                LivingEntity t = Targets.nearestEnemy(p, 15);
                if (t != null) {
                    ItemStack gun = t.getMainHandItem();
                    if (GunCompat.gunId(gun) != null) {
                        TaczBot.setLoaded(gun, 0, false);
                        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
                        Targets.msg(t, "你媽有告訴你你忘記換彈了嗎", ChatFormatting.RED);
                    }
                }
                sound(p, SoundEvents.DISPENSER_FAIL, 1f, 1.2f);
            }
            case FORCE_RELOAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 15)) forceReload(t);
                sound(p, SoundEvents.CROSSBOW_LOADING_END, 1.2f, 0.8f);
            }
            case FAKE_SOUND -> {
                ZONES.add(new Zone(level, type, p.position(), p.server.getTickCount() + 300L, p.getUUID(), Vec3.ZERO));
                sound(p, SoundEvents.NOTE_BLOCK_BIT.value(), 0.8f, 1.5f);
            }
            default -> { return false; }
        }
        return true;
    }

    // ── 落地後形成區域或部署物（升空風場、快乾水泥、彈簧跳板、液態氮冷凍彈、假聲） ──

    private record Zone(ServerLevel level, SpecialType kind, Vec3 c, long end, @Nullable UUID owner, Vec3 dir) {}
    private static final java.util.List<Zone> ZONES = new java.util.ArrayList<>();
    private static final Map<UUID, Long> PAD_COOL = new HashMap<>();

    /** 可反彈球落地（SpecialProjectile 呼叫）。flight = 從丟出點到落點的方向。 */
    public static void landed(ServerLevel level, SpecialType k, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        long now = level.getServer().getTickCount();
        UUID id = owner == null ? null : owner.getUUID();
        switch (k) {
            case UPDRAFT -> {
                ZONES.add(new Zone(level, k, at, now + 240, id, Vec3.ZERO));
                level.playSound(null, at.x, at.y, at.z, SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 1.5f, 0.6f);
            }
            case SPRING_PAD -> {
                ZONES.add(new Zone(level, k, at, now + 300, id, Vec3.ZERO));
                level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.2f, 1.4f);
            }
            case FREEZE_BOMB -> {
                ZONES.add(new Zone(level, k, at, now + 160, id, Vec3.ZERO));
                level.playSound(null, at.x, at.y, at.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.5f);
            }
            case QUICK_CEMENT -> cement(level, at, owner, flight);
            default -> {}
        }
    }

    /** 寬 4 格、高 2 格的水泥矮牆，寬面對著飛來的方向；只放在空氣上。 */
    private static void cement(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        Vec3 f = new Vec3(flight.x, 0, flight.z);
        if (f.lengthSqr() < 0.01 && owner != null) f = Vec3.directionFromRotation(0, owner.getYRot());
        boolean alongX = Math.abs(f.x) >= Math.abs(f.z); // 往 X 飛：牆沿著 Z 排開
        BlockPos base = BlockPos.containing(at.x, at.y + 0.2, at.z);
        long expire = level.getGameTime() + 240;
        for (int i = -2; i <= 1; i++) {
            for (int y = 0; y <= 1; y++) {
                SpecialWorld.placeCement(level, base.offset(alongX ? 0 : i, y, alongX ? i : 0), expire);
            }
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.STONE_PLACE, SoundSource.PLAYERS, 1.5f, 0.7f);
    }

    private static void tickZones(MinecraftServer server, long now) {
        if (ZONES.isEmpty()) return;
        ZONES.removeIf(z -> z.end() <= now);
        for (Zone z : new java.util.ArrayList<>(ZONES)) {
            ServerLevel level = z.level();
            Vec3 c = z.c();
            switch (z.kind()) {
                case UPDRAFT -> {
                    if (now % 2 == 0) level.sendParticles(ParticleTypes.CLOUD, c.x, c.y + 6, c.z, 6, 0.3, 6, 0.3, 0.02);
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 0.8 * 0.8 || t.getY() < c.y - 0.5 || t.getY() > c.y + 12) continue;
                        Vec3 v = t.getDeltaMovement();
                        com.provinggrounds.events.BulletHitEvents.allow(t);
                        t.setDeltaMovement(v.x * 0.9, Math.min(0.45, Math.max(v.y, -0.2) + 0.12), v.z * 0.9);
                        t.hurtMarked = true;
                        t.fallDistance = 0;
                        t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 60, 0, false, false, false)); // 落地減緩摔落
                    }
                }
                case SPRING_PAD -> {
                    if (now % 4 == 0) level.sendParticles(ParticleTypes.ITEM_SLIME, c.x, c.y + 0.1, c.z, 4, 0.4, 0.05, 0.4, 0);
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 0.9 * 0.9 || t.getY() < c.y - 0.3 || t.getY() > c.y + 1.0) continue;
                        Long cool = PAD_COOL.get(t.getUUID());
                        if (cool != null && now < cool) continue;
                        PAD_COOL.put(t.getUUID(), now + 12);
                        com.provinggrounds.events.BulletHitEvents.allow(t);
                        Vec3 v = t.getDeltaMovement();
                        t.setDeltaMovement(v.x, 1.6, v.z); // 約等於跳躍提升 XII
                        t.hurtMarked = true;
                        t.fallDistance = 0;
                        if (t instanceof ServerPlayer sp) SpecialWorld.noFallFor(sp, 200);
                        t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 100, 0, false, false, false)); // 單次彈射落地前不摔傷
                        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1.2f, 0.8f);
                    }
                }
                case FREEZE_BOMB -> {
                    if (now % 4 == 0) level.sendParticles(ParticleTypes.SNOWFLAKE, c.x, c.y + 0.1, c.z, 40, 2.5, 0.05, 2.5, 0.01);
                    if (now % 5 != 0) continue;
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 5 * 5 || Math.abs(t.getY() - c.y) > 2.5 || !t.onGround()) continue;
                        // 冰上移動速度大減（緩速 III 約 -45%）；腳下碎冰與踩冰聲
                        t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 12, 2, false, false, false));
                        if (t.getDeltaMovement().horizontalDistanceSqr() > 0.0004) {
                            level.sendParticles(ParticleTypes.ITEM_SNOWBALL, t.getX(), t.getY() + 0.1, t.getZ(), 5, 0.2, 0.05, 0.2, 0.02);
                            level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.GLASS_STEP, SoundSource.PLAYERS, 0.6f, 1.6f);
                        }
                    }
                }
                case FAKE_SOUND -> {
                    if (now % 12 != 0 || level.getRandom().nextInt(2) != 0) continue;
                    var r = level.getRandom();
                    double a = r.nextDouble() * Math.PI * 2, d = 3 + r.nextDouble() * 12;
                    Vec3 at = c.add(Math.cos(a) * d, 0, Math.sin(a) * d);
                    var s = switch (r.nextInt(4)) {
                        case 0 -> SoundEvents.STONE_STEP;
                        case 1 -> SoundEvents.PLAYER_SMALL_FALL;
                        case 2 -> SoundEvents.CROSSBOW_LOADING_MIDDLE;
                        default -> SoundEvents.GENERIC_EAT;
                    };
                    level.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, 1.1f, 0.9f + r.nextFloat() * 0.3f);
                    ServerPlayer owner = z.owner() == null ? null : server.getPlayerList().getPlayer(z.owner());
                    if (owner != null) com.provinggrounds.modes.br.ai.AISoundEventBus.noise(owner, at); // 讓 AI 以為那裡有人
                }
                default -> {}
            }
        }
    }

    /** 微型黑洞每 tick（SpecialProjectile 呼叫）：2 秒後開始吸半徑 7 格內的人與掉落物，10 秒後消失。 */
    public static void tickBlackHole(ServerLevel level, net.minecraft.world.entity.Entity core) {
        if (core.tickCount >= 200) { core.discard(); return; }
        Vec3 c = core.position();
        level.sendParticles(ParticleTypes.PORTAL, c.x, c.y, c.z, 6, 0.2, 0.2, 0.2, 0.3);
        level.sendParticles(ParticleTypes.SQUID_INK, c.x, c.y, c.z, 2, 0.1, 0.1, 0.1, 0);
        if (core.tickCount < 40) return;
        java.util.List<net.minecraft.world.entity.Entity> pulled = new java.util.ArrayList<>(Targets.around(level, c, 7));
        pulled.addAll(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, core.getBoundingBox().inflate(7)));
        for (net.minecraft.world.entity.Entity e : pulled) {
            Vec3 to = c.subtract(e.position().add(0, e.getBbHeight() * 0.5, 0));
            double dist = to.length();
            if (dist < 0.5) continue;
            double pull = 0.05 + 0.1 * (1 - Math.min(1, dist / 7));
            Vec3 v = e.getDeltaMovement().add(to.normalize().scale(pull));
            if (v.length() > 0.9) v = v.normalize().scale(0.9);
            com.provinggrounds.events.BulletHitEvents.allow(e);
            e.setDeltaMovement(v);
            e.hurtMarked = true;
            e.fallDistance = 0;
        }
        if (core.tickCount % 20 == 0) level.playSound(null, c.x, c.y, c.z, SoundEvents.PORTAL_AMBIENT, SoundSource.PLAYERS, 1.2f, 0.5f);
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 換彈癌發作：手上有槍就強制進入換彈（彈匣滿的先少一發，才會真的播放換彈）。 */
    private static void forceReload(LivingEntity t) {
        ItemStack gun = t.getMainHandItem();
        if (GunCompat.gunId(gun) == null) return;
        int max = GunCompat.magazineSize(gun);
        if (max > 0 && TaczBot.loaded(gun) >= max) TaczBot.setLoaded(gun, max - 1, false);
        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
        TaczBot.reload(t);
        Targets.msg(t, "換彈癌發作！", ChatFormatting.RED);
    }

    /** 震盪聲波彈落地：半徑 8 格內所有人耳鳴 5 秒（用閃光彈的耳鳴效果；AI 因此聽不到腳步與槍聲）。 */
    public static void sonicBurst(ServerLevel level, Vec3 at) {
        MobEffect deaf = ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("lrtactical", "deafened"));
        for (LivingEntity t : Targets.around(level, at, 8)) {
            if (deaf != null) t.addEffect(new MobEffectInstance(deaf, 100, 0, false, false, true));
            else Engines.concuss(t, 100); // 沒有槍械模組：退而求其次用震盪
        }
        level.sendParticles(ParticleTypes.SONIC_BOOM, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.3, at.z, 40, 3.5, 0.3, 3.5, 0.05);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.5f, 1.3f);
    }

    // ── 每 tick ──────────────────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 2 == 0) { // 盲狙：把玩家身上殘留的開鏡狀態關掉（AI 在 TaczBot.aim 擋）
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!(p instanceof AiPlayer) && p.hasEffect(SpecialRegistry.NO_ADS.get())) TaczBot.aim(p, false);
            }
        }
        tickZones(server, now);
        if (now % 5 != 0) return;
        Map<UUID, Integer> flags = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int f = p.hasEffect(SpecialRegistry.BIG_HEAD.get()) ? FLAG_BIG_HEAD : 0;
            if (f != 0) flags.put(p.getUUID(), f);
        }
        int hash = flags.hashCode();
        if (hash != lastFlagsHash || now % 100 == 0) {
            lastFlagsHash = hash;
            PGNetwork.sendToAll(new PlayerFlagsPacket(flags));
        }
    }

    static void cleanup(MinecraftServer server) {
        ZONES.clear();
        PAD_COOL.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) for (MobEffect e : effects()) p.removeEffect(e);
        lastFlagsHash = 0;
        PGNetwork.sendToAll(new PlayerFlagsPacket(Map.of()));
    }
}
