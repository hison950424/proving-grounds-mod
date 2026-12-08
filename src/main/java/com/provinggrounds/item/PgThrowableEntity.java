package com.provinggrounds.item;

import com.provinggrounds.compat.SmokeTweaks;
import com.provinggrounds.modes.br.ai.AiManager;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialWorld;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: PgThrowableEntity.java
 * 目的: 原生戰術投擲物實體（破片/碰炸/燃燒彈/閃光彈/煙霧彈）。
 *   每 tick 套用與 AiBallistics 一致的阻力（0.99）與重力（預設 0.07），支援反彈與直接引爆。
 */
public final class PgThrowableEntity extends ThrowableItemProjectile {

    public static final String INCENDIARY_TAG = "PgIncendiary";

    private static final EntityDataAccessor<Byte> DATA_KIND =
        SynchedEntityData.defineId(PgThrowableEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> DATA_LIFE =
        SynchedEntityData.defineId(PgThrowableEntity.class, EntityDataSerializers.INT);

    private float customGravity = 0.07f;
    private boolean shouldBounce = true;
    private double bounceFactor = 0.55;
    private boolean detonated;
    @Nullable
    private Vec3 originPos;

    public PgThrowableEntity(EntityType<? extends PgThrowableEntity> type, Level level) {
        super(type, level);
    }

    public PgThrowableEntity(Level level, LivingEntity owner, PgThrowableItem.Kind kind, ItemStack stack) {
        super(PGBlocks.PG_THROWABLE.get(), owner, level, stack);
        this.entityData.set(DATA_KIND, (byte) kind.ordinal());
        this.entityData.set(DATA_LIFE, kind.fuseTicks);
        this.customGravity = kind.gravity;
        this.shouldBounce = !kind.impactDetonate;
        this.originPos = owner.getEyePosition();
    }

    public static boolean isThrowingProjectile(@Nullable Entity e) {
        return e instanceof PgThrowableEntity;
    }

    public static boolean isSmokeProjectile(@Nullable Entity e) {
        return e instanceof PgThrowableEntity p && p.getKind() == PgThrowableItem.Kind.SMOKE_GRENADE;
    }

    /** 掐雷超時座標：玩家視線前方 0.5m（眼睛高度微下偏 0.15m），若牆面更近則自動夾緊於安全距離避免穿牆。 */
    public static Vec3 computeCookTimeoutPos(Vec3 eye, Vec3 lookDir, @Nullable BlockHitResult wallHit) {
        Vec3 dir = lookDir.lengthSqr() > 1e-6 ? lookDir.normalize() : new Vec3(0, 0, 1);
        Vec3 candidate = eye.add(dir.scale(0.50)).add(0.0, -0.15, 0.0);
        if (wallHit != null && wallHit.getType() == HitResult.Type.BLOCK) {
            double hitDist = wallHit.getLocation().distanceTo(eye);
            double safeDist = Math.max(0.08, Math.min(0.50, hitDist - 0.12));
            return eye.add(dir.scale(safeDist)).add(0.0, -0.12, 0.0);
        }
        return candidate;
    }

    public static void spawnDetonatedAt(Level level, @Nullable LivingEntity owner, PgThrowableItem.Kind kind, ItemStack stack) {
        if (level.isClientSide()) return;
        Vec3 spawnPos;
        if (owner != null) {
            Vec3 eye = owner.getEyePosition();
            Vec3 look = owner.getLookAngle().normalize();
            Vec3 target = eye.add(look.scale(0.50)).add(0.0, -0.15, 0.0);
            BlockHitResult hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            spawnPos = computeCookTimeoutPos(eye, look, hit);
        } else {
            spawnPos = Vec3.ZERO;
        }
        PgThrowableEntity entity = owner != null
            ? new PgThrowableEntity(level, owner, kind, stack)
            : new PgThrowableEntity(PGBlocks.PG_THROWABLE.get(), level);
        entity.setKind(kind);
        entity.setItem(stack);
        entity.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        entity.setDeltaMovement(Vec3.ZERO);
        if (kind == PgThrowableItem.Kind.SMOKE_GRENADE && level instanceof ServerLevel sl) {
            // 煙霧彈超時：零水平初速，立即觸發起煙並保留物理彈體垂直落向腳邊地面
            entity.deploySmoke(sl, spawnPos);
            entity.detonated = true;
            entity.setShouldBounce(false);
            entity.setGravity(kind.gravity);
            entity.setLife(26);
            entity.setDeltaMovement(0.0, -0.05, 0.0);
            level.addFreshEntity(entity);
            return;
        }
        entity.detonate();
    }

    /** 在指定座標生成原生煙霧彈或閃光彈（供 PlanGSpecials 煙幕／閃光絆線呼叫）。 */
    public static boolean spawnUtilityGrenade(ServerLevel level, PgThrowableItem.Kind kind, int lifeTicks,
                                              Vec3 pos, @Nullable LivingEntity thrower, Vec3 motion) {
        Item item = itemForKind(kind);
        PgThrowableEntity entity = thrower != null
            ? new PgThrowableEntity(level, thrower, kind, new ItemStack(item))
            : new PgThrowableEntity(PGBlocks.PG_THROWABLE.get(), level);
        entity.setKind(kind);
        entity.setItem(new ItemStack(item));
        entity.setLife(lifeTicks > 0 ? lifeTicks : (kind == PgThrowableItem.Kind.SMOKE_GRENADE ? SmokeTweaks.fuseTicks() : kind.fuseTicks));
        entity.setGravity(0.07f);
        entity.setShouldBounce(!kind.impactDetonate);
        entity.setBounceFactor(0.65);
        entity.setPos(pos.x, pos.y, pos.z);
        entity.setDeltaMovement(motion);
        level.addFreshEntity(entity);
        return true;
    }

    private static Item itemForKind(PgThrowableItem.Kind kind) {
        return switch (kind) {
            case M67 -> PGBlocks.M67.get();
            case RGN -> PGBlocks.RGN.get();
            case MOLOTOV -> PGBlocks.MOLOTOV.get();
            case FLASH_GRENADE -> PGBlocks.FLASH_GRENADE.get();
            case SMOKE_GRENADE -> PGBlocks.SMOKE_GRENADE.get();
            case ROPE_LADDER -> PGBlocks.ROPE_LADDER.get();
        };
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_KIND, (byte) 0);
        builder.define(DATA_LIFE, 50);
    }

    @Override
    protected Item getDefaultItem() {
        // 注意：super.defineSynchedData() 建構期間尚未定義 DATA_KIND，此處必須回傳固定物品，不可存取 entityData！
        return PGBlocks.M67.get();
    }

    public PgThrowableItem.Kind getKind() {
        byte raw = this.entityData.get(DATA_KIND);
        int ord = raw & 0xFF;
        PgThrowableItem.Kind[] vals = PgThrowableItem.Kind.values();
        return ord >= 0 && ord < vals.length ? vals[ord] : PgThrowableItem.Kind.M67;
    }

    public void setKind(PgThrowableItem.Kind kind) {
        this.entityData.set(DATA_KIND, (byte) kind.ordinal());
    }

    public int getLife() {
        return this.entityData.get(DATA_LIFE);
    }

    public void setLife(int life) {
        this.entityData.set(DATA_LIFE, Math.max(1, life));
    }

    public float getGravityValue() {
        return customGravity;
    }

    public void setGravity(float gravity) {
        this.customGravity = gravity;
    }

    public void setShouldBounce(boolean bounce) {
        this.shouldBounce = bounce;
    }

    public void setBounceFactor(double factor) {
        this.bounceFactor = factor;
    }

    @Override
    protected double getDefaultGravity() {
        return customGravity;
    }

    @Override
    public void tick() {
        Vec3 prevVel = getDeltaMovement();
        super.tick();
        if (!isRemoved() && !isNoGravity()) {
            // 對齊 ThrowableItemProjectile 原生阻力 0.99 與自訂重力
            setDeltaMovement(getDeltaMovement().scale(1.0));
        }
        if (level().isClientSide()) {
            if (getKind() == PgThrowableItem.Kind.SMOKE_GRENADE && tickCount % 2 == 0) {
                level().addParticle(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 0, 0.02, 0);
            } else if (getKind() == PgThrowableItem.Kind.MOLOTOV) {
                level().addParticle(ParticleTypes.FLAME, getX(), getY() + 0.1, getZ(), 0, 0.01, 0);
            }
            return;
        }
        if (detonated) {
            if (tickCount >= getLife()) discard();
            return;
        }
        if (tickCount >= getLife()) {
            if (getKind() == PgThrowableItem.Kind.ROPE_LADDER) {
                refundRopeLadder(position());
                discard();
                return;
            }
            detonate();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (level().isClientSide() || detonated) return;
        PgThrowableItem.Kind k = getKind();
        if (k == PgThrowableItem.Kind.ROPE_LADDER) return; // 拋繩梯不因擦撞實體提前展開
        if (k.impactDetonate && tickCount >= 4) {
            detonate();
        } else {
            Vec3 v = getDeltaMovement();
            setDeltaMovement(-v.x * 0.4, Math.max(0.08, Math.abs(v.y) * 0.4), -v.z * 0.4);
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (level().isClientSide() || detonated) return;
        PgThrowableItem.Kind k = getKind();
        if (k == PgThrowableItem.Kind.ROPE_LADDER) {
            detonated = true;
            Vec3 origin = originPos != null ? originPos : position();
            boolean deployed = level() instanceof ServerLevel sl
                && com.provinggrounds.block.RopeLadderBlock.deployFromImpact(sl, result, origin);
            if (!deployed) {
                refundRopeLadder(result.getLocation());
            }
            discard();
            return;
        }
        if (k.impactDetonate && tickCount >= 4) {
            detonate();
            return;
        }
        if (!shouldBounce) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        Vec3 v = getDeltaMovement();
        Direction face = result.getDirection();
        double nx = face.getAxis() == Direction.Axis.X ? -v.x * bounceFactor : v.x * 0.82;
        double ny = face.getAxis() == Direction.Axis.Y ? -v.y * bounceFactor : v.y * 0.82;
        double nz = face.getAxis() == Direction.Axis.Z ? -v.z * bounceFactor : v.z * 0.82;
        if (Math.abs(ny) < 0.05 && face == Direction.UP) ny = 0;
        setPos(result.getLocation().add(face.getStepX() * 0.05, face.getStepY() * 0.05, face.getStepZ() * 0.05));
        setDeltaMovement(nx, ny, nz);
        if (v.lengthSqr() > 0.04) {
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_HIT, SoundSource.PLAYERS, 0.45f, 1.4f);
        }
    }

    public void detonate() {
        if (detonated || level().isClientSide()) return;
        detonated = true;
        if (!(level() instanceof ServerLevel sl)) {
            discard();
            return;
        }
        PgThrowableItem.Kind k = getKind();
        Vec3 pos = position();
        switch (k) {
            case M67, RGN -> explodeFrag(sl, pos, k);
            case MOLOTOV -> spawnIncendiary(sl, pos);
            case FLASH_GRENADE -> flashNearby(sl, pos);
            case SMOKE_GRENADE -> deploySmoke(sl, pos);
            case ROPE_LADDER -> {}
        }
        discard();
    }

    private void refundRopeLadder(Vec3 at) {
        ItemStack back = new ItemStack(PGBlocks.ROPE_LADDER.get());
        if (getOwner() instanceof ServerPlayer sp && sp.isAlive()) {
            if (!sp.getInventory().add(back) && level() instanceof ServerLevel sl) {
                sl.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(sl, sp.getX(), sp.getY() + 0.5, sp.getZ(), back));
            }
        } else if (level() instanceof ServerLevel sl) {
            spawnAtLocation(sl, back);
        }
        level().playSound(null, at.x, at.y, at.z, SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.7f, 1.3f);
    }

    private void explodeFrag(ServerLevel sl, Vec3 pos, PgThrowableItem.Kind k) {
        Entity owner = getOwner();
        float power = k == PgThrowableItem.Kind.RGN ? 3.2f : 3.8f;
        sl.explode(this, sl.damageSources().explosion(this, owner), null,
            pos.x, pos.y + 0.1, pos.z, power, false, Level.ExplosionInteraction.NONE);
    }

    private void spawnIncendiary(ServerLevel sl, Vec3 pos) {
        sl.playSound(null, pos.x, pos.y, pos.z, com.provinggrounds.registry.PgSounds.THROWABLE_MOLOTOV_BREAK.get(), SoundSource.PLAYERS, 1.25f, 1.0f);
        AreaEffectCloud cloud = new AreaEffectCloud(sl, pos.x, pos.y, pos.z);
        cloud.addTag(INCENDIARY_TAG);
        if (getOwner() instanceof LivingEntity living) cloud.setOwner(living);
        cloud.setRadius(4.0f);
        cloud.setRadiusPerTick(-0.005f);
        cloud.setDuration(140);
        cloud.setWaitTime(0);
        cloud.setCustomParticle(ParticleTypes.FLAME);
        sl.addFreshEntity(cloud);
        sl.sendParticles(ParticleTypes.LAVA, pos.x, pos.y + 0.2, pos.z, 20, 1.8, 0.3, 1.8, 0.05);
        for (LivingEntity target : sl.getEntitiesOfClass(LivingEntity.class, cloud.getBoundingBox().inflate(4.2, 1.5, 4.2))) {
            target.igniteForSeconds(5);
        }
    }

    private void flashNearby(ServerLevel sl, Vec3 pos) {
        sl.playSound(null, pos.x, pos.y, pos.z, com.provinggrounds.registry.PgSounds.THROWABLE_FLASH_EXPLODE.get(), SoundSource.PLAYERS, 1.35f, 1.0f);
        sl.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), pos.x, pos.y + 0.25, pos.z, 1, 0, 0, 0, 0);
        double maxRange = 18.0;
        List<LivingEntity> nearby = sl.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(maxRange));
        for (LivingEntity target : nearby) {
            if (!target.isAlive() || target.isSpectator()) continue;
            Vec3 eye = target.getEyePosition();
            double dist = eye.distanceTo(pos);
            if (dist > maxRange) continue;
            BlockHitResult hit = sl.clip(new ClipContext(pos.add(0, 0.2, 0), eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            if (hit.getType() != HitResult.Type.MISS) continue;
            Vec3 look = target.getLookAngle().normalize();
            Vec3 toFlash = pos.subtract(eye).normalize();
            double dot = look.dot(toFlash); // 1 = 正視, -1 = 背對
            double angleScale = dot > 0.35 ? 1.0 : (dot > -0.2 ? 0.55 : 0.25);
            double distScale = Math.max(0.25, 1.0 - dist / maxRange);
            int blindTicks = Math.max(15, (int) Math.round(90 * angleScale * distScale));
            int deafTicks = Math.max(20, (int) Math.round(110 * angleScale * distScale));
            target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, blindTicks, 0, false, true, true));
            target.addEffect(new MobEffectInstance(SpecialRegistry.CONCUSSION, deafTicks, 0, false, true, true));
        }
        AiManager.notifyFlashDetonated(sl, pos);
    }

    private void deploySmoke(ServerLevel sl, Vec3 pos) {
        sl.playSound(null, pos.x, pos.y, pos.z, com.provinggrounds.registry.PgSounds.THROWABLE_SMOKE_DEPLOY.get(), SoundSource.PLAYERS, 1.35f, 1.0f);
        ServerPlayer ownerPlayer = getOwner() instanceof ServerPlayer sp ? sp : null;
        SpecialWorld.addSmokeAt(sl, pos, ownerPlayer, Math.max(4.8, SmokeTweaks.radius()), SmokeTweaks.smokeDurationTicks());
        // 僅於罐體引爆點保留微弱噴氣煙絲，主體遮蔽由 ClientZones 自繪棉花團狀體積雲負責
        sl.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y + 0.2, pos.z, 8, 0.25, 0.15, 0.25, 0.02);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putByte("PgKind", (byte) getKind().ordinal());
        output.putInt("PgLife", getLife());
        output.putFloat("PgGravity", customGravity);
        output.putBoolean("PgBounce", shouldBounce);
        output.putDouble("PgBounceFactor", bounceFactor);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        this.entityData.set(DATA_KIND, input.getByteOr("PgKind", (byte) 0));
        this.entityData.set(DATA_LIFE, Math.max(1, input.getIntOr("PgLife", 50)));
        this.customGravity = input.getFloatOr("PgGravity", customGravity);
        this.shouldBounce = input.getBooleanOr("PgBounce", shouldBounce);
        this.bounceFactor = input.getDoubleOr("PgBounceFactor", bounceFactor);
    }
}
