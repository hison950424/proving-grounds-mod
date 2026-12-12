package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.block.RopeLadderDamage;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.core.PgGlassHelper;
import com.provinggrounds.data.BlockLedger;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.events.FriendlyFireEvents;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.S2CHitMarkerPacket;
import com.provinggrounds.network.S2CImpactDecalPacket;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.Plan9Specials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: PgBulletBallistics.java
 * 目的: 計畫書 47-04 高頻分段拋物線彈道引擎：
 *   1. 每 tick 分割為 4 個子步長推進，首發即時執行第 0 步確保近距離零延遲命中。
 *   2. 經過 PgGlassHelper.isBreakableTacticalGlass 玻璃方塊時立即記錄並擊碎（含 15 秒復原排程），子彈無損穿透。
 *   3. 依目標 AABB 高度比例判定 HEAD(>=0.82) / CHEST(0.45..0.82) / LEGS(0.18..0.45) / FEET(<0.18)，
 *      無縫寫入 ArmorEvents 並觸發 EvoShieldSystem 對應部位護盾扣除與溢出傷害。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PgBulletBallistics {

    private static final class DamageKeys {
        static final ResourceKey<DamageType> BULLET =
            ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "bullet"));
    }

    private static final int SUBSTEPS_PER_TICK = 4;
    private static final int MAX_FLIGHT_TICKS = 60;
    private static final Random RNG = new Random();
    private static final List<BulletTrack> ACTIVE = new ArrayList<>();

    public record HitZone(EquipmentSlot slot, boolean headshot, String code) {}

    private static final class BulletTrack {
        final ServerLevel level;
        final UUID shooterId;
        final WeaponDefinition def;
        Vec3 pos;
        Vec3 vel;
        double traveled;
        int ticksAlive;
        /** 這顆子彈已經扣過耐久的繩梯鉤爪，穿過多節也只算一次。 */
        final Set<BlockPos> laddersHit = new HashSet<>();

        BulletTrack(ServerLevel level, UUID shooterId, WeaponDefinition def, Vec3 pos, Vec3 vel) {
            this.level = level;
            this.shooterId = shooterId;
            this.def = def;
            this.pos = pos;
            this.vel = vel;
        }
    }

    private PgBulletBallistics() {}

    // ── 純數學運算（可由 JUnit 單元測試直接驗證）────────────────────────────

    /** 依命中點相對目標 AABB 底部的高度比例判定四部位：頭 >=0.82、胸 0.45~<0.82、腿 0.18~<0.45、腳 <0.18。 */
    public static HitZone classifyHitZone(double hitY, double minY, double maxY) {
        double height = Math.max(0.05, maxY - minY);
        double ratio = (hitY - minY) / height;
        if (ratio >= 0.82) return new HitZone(EquipmentSlot.HEAD, true, "HEAD");
        if (ratio >= 0.45) return new HitZone(EquipmentSlot.CHEST, false, "CHEST");
        if (ratio >= 0.18) return new HitZone(EquipmentSlot.LEGS, false, "LEGS");
        return new HitZone(EquipmentSlot.FEET, false, "FEET");
    }

    /** 依武器分類與飛行距離計算傷害衰減係數。 */
    public static double distanceFalloff(WeaponCategory category, double distance) {
        if (distance <= 0) return 1.0;
        return switch (category) {
            case SR -> 1.0;
            case DMR -> smoothFalloff(distance, 60.0, 120.0, 0.78);
            case AR -> smoothFalloff(distance, 38.0, 95.0, 0.68);
            case SMG, PISTOL -> smoothFalloff(distance, 22.0, 62.0, 0.55);
            case SG -> smoothFalloff(distance, 12.0, 32.0, 0.35);
        };
    }

    private static double smoothFalloff(double dist, double start, double end, double minFactor) {
        if (dist <= start) return 1.0;
        if (dist >= end) return minFactor;
        double t = (dist - start) / Math.max(1.0, end - start);
        return 1.0 - t * (1.0 - minFactor);
    }

    /** 依開鏡與戰術身法狀態計算即時散布角（度），同時供 Stage 3 動態準心使用。 */
    public static double computeSpreadDeg(WeaponDefinition def, WeaponDefinition.EffectiveStats stats,
                                          boolean ads, boolean crouching, boolean prone,
                                          boolean sprinting, boolean airborne, boolean sliding) {
        return computeSpreadDeg(def, stats, ads, crouching, prone, sprinting, airborne, sliding, false);
    }

    /** 依開鏡、戰術身法與戰術紅外線狀態計算即時散布角（度）：
     *  - 非開鏡下蹲進入戰術側傾（Canted Stance），腰射散布降低 25%（預設 0.75）。
     *  - 開啟雷射時跑射散布懲罰再降低 15%。
     */
    public static double computeSpreadDeg(WeaponDefinition def, WeaponDefinition.EffectiveStats stats,
                                          boolean ads, boolean crouching, boolean prone,
                                          boolean sprinting, boolean airborne, boolean sliding,
                                          boolean laserActive) {
        double spread = ads ? stats.adsSpread() : stats.hipSpread();
        if (prone) spread *= 0.65;
        else if (crouching) spread *= (!ads ? def.ballisticsProfile().cantedSpreadMultiplier() : 0.80);
        if (sprinting) spread *= (laserActive ? 1.35 * 0.85 : 1.35);
        if (airborne) spread *= 1.65;
        if (sliding) spread *= 1.20;
        // 配件＋姿勢再怎麼疊，都不低於裸槍站立散射的 30%
        double floor = (ads ? def.adsSpread() : def.hipSpread()) * WeaponHandling.MIN_SPREAD_SCALE;
        return Math.max(0.01, Math.max(floor, spread));
    }

    /** 在目標方向周圍按圓錐散布角隨機偏移出彈道單位向量。 */
    public static Vec3 applyConeSpread(Vec3 forward, double spreadDeg, Random rng) {
        Vec3 dir = forward.normalize();
        if (spreadDeg <= 1e-4) return dir;
        double maxRad = Math.toRadians(spreadDeg);
        double angle = rng.nextDouble() * maxRad;
        double phi = rng.nextDouble() * Math.PI * 2.0;

        Vec3 ref = Math.abs(dir.y) > 0.98 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = dir.cross(ref).normalize();
        Vec3 v = dir.cross(u).normalize();
        double sinA = Math.sin(angle);
        return dir.scale(Math.cos(angle))
            .add(u.scale(Math.cos(phi) * sinA))
            .add(v.scale(Math.sin(phi) * sinA))
            .normalize();
    }

    // ── 伺服器端彈道發射與步進 ────────────────────────────────────────────────

    public static void fireShot(ServerLevel level, LivingEntity shooter, WeaponDefinition def,
                                Vec3 origin, Vec3 aimDir, double spreadDeg) {
        fireShot(level, shooter, def, origin, aimDir, spreadDeg, false, 0.0f);
    }

    public static void fireShot(ServerLevel level, LivingEntity shooter, WeaponDefinition def,
                                Vec3 origin, Vec3 aimDir, double spreadDeg,
                                boolean suppressed, float barrelHeat) {
        int pellets = Math.max(1, def.pelletCount());
        double speed = def.muzzleVelocity();
        WeaponDefinition.BallisticsHeatProfile profile = def.ballisticsProfile();
        String shellId = def.sockets().shellItemId();
        for (int i = 0; i < pellets; i++) {
            Vec3 pelletDir = applyConeSpread(aimDir, spreadDeg, RNG);
            Vec3 initialVel = pelletDir.scale(speed);
            BulletTrack track = new BulletTrack(level, shooter.getUUID(), def, origin, initialVel);
            if (advanceOneTick(track, shooter)) {
                ACTIVE.add(track);
            }
            com.provinggrounds.network.S2CBulletTracePacket pkt = new com.provinggrounds.network.S2CBulletTracePacket(
                shooter.getId(), def.id(), shellId,
                origin.x, origin.y, origin.z,
                initialVel.x, initialVel.y, initialVel.z,
                def.gravity(), profile.airDrag(),
                profile.tracerColorRgb(), profile.tracerLength(), profile.tracerWidth(),
                suppressed, i == 0, barrelHeat
            );
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(origin) <= 96.0 * 96.0) {
                    PGNetwork.sendTo(viewer, pkt);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        Iterator<BulletTrack> it = ACTIVE.iterator();
        while (it.hasNext()) {
            BulletTrack track = it.next();
            if (track.ticksAlive >= MAX_FLIGHT_TICKS || track.level.getServer() == null) {
                it.remove();
                continue;
            }
            LivingEntity shooter = resolveShooter(track);
            if (!advanceOneTick(track, shooter)) {
                it.remove();
            }
        }
    }

    @Nullable
    private static LivingEntity resolveShooter(BulletTrack track) {
        var ent = track.level.getEntity(track.shooterId);
        return ent instanceof LivingEntity le ? le : null;
    }

    /** 推進 1 tick（分 4 個子步長，套用空氣阻力與重力下墜）；回傳 true 代表子彈繼續飛行。 */
    private static boolean advanceOneTick(BulletTrack track, @Nullable LivingEntity shooter) {
        double dt = 1.0 / SUBSTEPS_PER_TICK;
        double stepDrag = Math.pow(track.def.ballisticsProfile().airDrag(), dt);
        for (int s = 0; s < SUBSTEPS_PER_TICK; s++) {
            Vec3 nextVel = track.vel.scale(stepDrag).add(0, -track.def.gravity() * dt, 0);
            Vec3 stepStart = track.pos;
            Vec3 stepEnd = stepStart.add(nextVel.scale(dt));

            // 1. 方塊射線（可擊碎穿透原生戰術玻璃與木柵欄）
            List<LadderContact> ladders = new ArrayList<>();
            BlockStepOutcome blockRes = traceBlocksThroughGlassAndFences(track.level, shooter, stepStart, stepEnd, ladders);

            // 2. 實體碰撞（取最早進入點，且必須比實心牆早）
            EntityHitResult entityHit = findClosestLivingHit(track.level, shooter, stepStart, blockRes.stopPos);
            // 繩梯受擊：只算子彈在打中人之前碰到的部分（射中梯子上的人不會連梯子一起扣）
            damageLadders(track, shooter, ladders, entityHit != null ? entityHit.distSqr : Double.MAX_VALUE, stepStart);
            if (entityHit != null) {
                track.traveled += stepStart.distanceTo(entityHit.hitPos);
                applyEntityHit(track, shooter, entityHit.target, entityHit.hitPos);
                return false;
            }

            if (blockRes.hitSolidWall) {
                track.level.sendParticles(ParticleTypes.SMOKE,
                    blockRes.stopPos.x, blockRes.stopPos.y, blockRes.stopPos.z, 2, 0.02, 0.02, 0.02, 0.01);
                if (blockRes.hitFace() != null) {
                    var unitN = blockRes.hitFace().getUnitVec3i();
                    S2CImpactDecalPacket decal = new S2CImpactDecalPacket(
                        blockRes.stopPos.x, blockRes.stopPos.y, blockRes.stopPos.z,
                        unitN.getX(), unitN.getY(), unitN.getZ()
                    );
                    for (ServerPlayer viewer : track.level.players()) {
                        if (viewer.distanceToSqr(blockRes.stopPos) <= 96.0 * 96.0) {
                            PGNetwork.sendTo(viewer, decal);
                        }
                    }
                }
                return false;
            }

            track.traveled += stepStart.distanceTo(stepEnd);
            track.pos = stepEnd;
            track.vel = nextVel;
        }
        track.ticksAlive++;
        return track.ticksAlive < MAX_FLIGHT_TICKS;
    }

    private record BlockStepOutcome(boolean hitSolidWall, Vec3 stopPos, @Nullable Direction hitFace) {}

    private record LadderContact(BlockPos pos, Vec3 hitPos) {}

    private static void damageLadders(BulletTrack track, @Nullable LivingEntity shooter, List<LadderContact> contacts,
                                      double beforeDistSqr, Vec3 start) {
        for (LadderContact c : contacts) {
            if (start.distanceToSqr(c.hitPos) >= beforeDistSqr) continue;
            BlockPos anchor = RopeLadderBlock.findAnchor(track.level, c.pos);
            if (anchor != null && track.laddersHit.add(anchor)) {
                RopeLadderBlock.damageAnchor(track.level, anchor, RopeLadderDamage.BULLET_DAMAGE, shooter);
            }
        }
    }

    private static BlockStepOutcome traceBlocksThroughGlassAndFences(ServerLevel level, @Nullable LivingEntity shooter,
                                                                      Vec3 start, Vec3 end, List<LadderContact> ladders) {
        Vec3 cursor = start;
        Vec3 dir = end.subtract(start);
        double len = dir.length();
        if (len < 1e-6) return new BlockStepOutcome(false, end, null);
        Vec3 unit = dir.scale(1.0 / len);

        for (int guard = 0; guard < 12; guard++) {
            BlockHitResult hit = level.clip(new ClipContext(
                cursor, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter));
            if (hit.getType() != HitResult.Type.BLOCK) {
                return new BlockStepOutcome(false, end, null);
            }
            BlockPos bp = hit.getBlockPos();
            BlockState bs = level.getBlockState(bp);
            boolean breakableGlass = PgGlassHelper.isBreakableTacticalGlass(bs) || BlockLedger.isGlass(bs);
            if (breakableGlass) {
                if (!BlockProtection.allowsGlassDamage(level, bp)) {
                    return new BlockStepOutcome(true, hit.getLocation(), hit.getDirection());
                }
                BlockLedger.get(level.getServer()).recordGlass(level, bp, bs);
                ArenaManager.onGlassBroken(level, bp, bs);
                level.destroyBlock(bp, false, shooter);
                level.playSound(null, bp, PgSounds.GLASS_SHATTER.get(), SoundSource.BLOCKS, 0.90f, 1.0f);
                cursor = hit.getLocation().add(unit.scale(0.08));
                if (cursor.distanceToSqr(start) >= len * len) return new BlockStepOutcome(false, end, null);
                continue;
            }
            if (bs.getBlock() instanceof RopeLadderBlock) {
                ladders.add(new LadderContact(bp.immutable(), hit.getLocation()));
                if (bs.getValue(RopeLadderBlock.ANCHOR)) { // 鉤爪擋子彈，垂掛段打得中但會穿過
                    return new BlockStepOutcome(true, hit.getLocation(), hit.getDirection());
                }
                cursor = hit.getLocation().add(unit.scale(0.08));
                if (cursor.distanceToSqr(start) >= len * len) return new BlockStepOutcome(false, end, null);
                continue;
            }
            if (BlockLedger.isBulletPassable(bs)) {
                cursor = hit.getLocation().add(unit.scale(0.08));
                if (cursor.distanceToSqr(start) >= len * len) return new BlockStepOutcome(false, end, null);
                continue;
            }
            return new BlockStepOutcome(true, hit.getLocation(), hit.getDirection());
        }
        return new BlockStepOutcome(false, end, null);
    }

    private record EntityHitResult(LivingEntity target, Vec3 hitPos, double distSqr) {}

    @Nullable
    private static EntityHitResult findClosestLivingHit(ServerLevel level, @Nullable LivingEntity shooter,
                                                      Vec3 start, Vec3 end) {
        AABB sweepBox = new AABB(start, end).inflate(0.35);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, sweepBox, e ->
            e.isAlive() && !e.isSpectator() && (shooter == null || e != shooter));

        EntityHitResult best = null;
        for (LivingEntity candidate : candidates) {
            if (shooter instanceof ServerPlayer spAtt && candidate instanceof ServerPlayer spVic
                && !FriendlyFireEvents.allowBulletFriendlyFire(spAtt, spVic)) {
                continue;
            }
            if (Plan9Specials.blocksBullet(candidate, shooter)) continue;

            AABB box = candidate.getBoundingBox().inflate(0.08);
            Optional<Vec3> clip = box.clip(start, end);
            if (clip.isEmpty() && box.contains(start)) {
                clip = Optional.of(start);
            }
            if (clip.isEmpty()) continue;

            Vec3 hitPos = clip.get();
            double d2 = start.distanceToSqr(hitPos);
            if (best == null || d2 < best.distSqr) {
                best = new EntityHitResult(candidate, hitPos, d2);
            }
        }
        return best;
    }

    private static void applyEntityHit(BulletTrack track, @Nullable LivingEntity shooter,
                                       LivingEntity target, Vec3 hitPos) {
        AABB box = target.getBoundingBox();
        HitZone zone = classifyHitZone(hitPos.y, box.minY, box.maxY);

        double falloff = distanceFalloff(track.def.category(), track.traveled);
        double damage = track.def.baseDamage() * (zone.headshot() ? track.def.headshotMultiplier() : 1.0) * falloff;
        if (damage <= 0.01) return;

        double shieldBefore = target instanceof Player
            ? EvoShieldSystem.getShield(target.getItemBySlot(zone.slot()))
            : 0.0;
        EvoShieldSystem.Tier tierBefore = target instanceof Player
            ? EvoShieldSystem.tierOf(target.getItemBySlot(zone.slot()))
            : EvoShieldSystem.Tier.NONE;

        ArmorEvents.recordNativeHit(target.getId(), zone.slot(), zone.headshot(), track.level.getGameTime());

        Holder<DamageType> bulletHolder = track.level.registryAccess()
            .lookupOrThrow(Registries.DAMAGE_TYPE)
            .getOrThrow(DamageKeys.BULLET);
        DamageSource source = new DamageSource(bulletHolder, shooter);

        target.setInvulnerableTime(0);
        boolean hurt = target.hurtServer(track.level, source, (float) damage);
        if (!hurt) return;

        double shieldAfter = target instanceof Player
            ? EvoShieldSystem.getShield(target.getItemBySlot(zone.slot()))
            : 0.0;

        if (shooter instanceof ServerPlayer sp) {
            byte kind;
            int color = tierBefore.color;
            if (zone.headshot()) {
                kind = S2CHitMarkerPacket.KIND_HEADSHOT;
            } else if (shieldBefore > 1e-6 && shieldAfter <= 1e-6) {
                kind = S2CHitMarkerPacket.KIND_ARMOR_BREAK;
            } else if (shieldBefore > 1e-6) {
                kind = S2CHitMarkerPacket.KIND_ARMOR;
            } else {
                kind = S2CHitMarkerPacket.KIND_BODY;
            }
            boolean lethal = !target.isAlive() || target.getHealth() <= 0.01f;
            PGNetwork.sendTo(sp, new S2CHitMarkerPacket(kind, color, lethal));
        }
    }
}
