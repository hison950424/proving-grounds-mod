package com.provinggrounds.special.entity;

import com.provinggrounds.core.NetLerp;
import com.provinggrounds.modes.br.ReconBalloons;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: ReconBalloonEntity.java
 * 目的: 無人偵查氣球（第 29 批，萬象大陸）：小型、不載人，所有人都看得到，可以被子彈、近戰、爆炸打下來（自己人打不到）。
 *   升空、停留、偵查都由伺服器的 {@link ReconBalloons} 控制，這裡只管受傷與位置同步。不存檔。
 */
public class ReconBalloonEntity extends net.minecraft.world.entity.Entity {

    /** 繩索底端（氣球站）的高度，客戶端畫繩子用。 */
    private static final EntityDataAccessor<Float> BASE = SynchedEntityData.defineId(ReconBalloonEntity.class, EntityDataSerializers.FLOAT);

    private final NetLerp lerp = new NetLerp();
    private float hp = 1;
    @Nullable private UUID owner;

    public ReconBalloonEntity(EntityType<? extends ReconBalloonEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static ReconBalloonEntity create(ServerLevel level, UUID owner, double x, double y, double z, float hp) {
        ReconBalloonEntity e = new ReconBalloonEntity(PGBlocks.RECON_BALLOON.get(), level);
        e.setPos(x, y, z);
        e.entityData.set(BASE, (float) y);
        e.owner = owner;
        e.hp = hp;
        return e;
    }

    @Override
    protected void defineSynchedData() { entityData.define(BASE, 0f); }

    public float baseY() { return entityData.get(BASE); }

    @Nullable public UUID owner() { return owner; }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) lerp.step(this);
        else if (!ReconBalloons.owns(this)) discard(); // 沒有人管的殘留氣球
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) { lerp.target(x, y, z, Math.max(3, steps)); }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || amount <= 0 || !(level() instanceof ServerLevel level)) return false;
        ServerPlayer by = source.getEntity() instanceof ServerPlayer p ? p : null;
        if (!ReconBalloons.canHit(this, by)) return false;
        hp -= amount;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.WOOL_HIT, SoundSource.BLOCKS, 1.5f, 0.8f);
        if (hp <= 0) ReconBalloons.shotDown(this, by);
        return true;
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean isAttackable() { return true; }
    @Override public boolean canBeCollidedWith() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean shouldRenderAtSqrDistance(double d) { return d < 384 * 384; }

    /** 連繩子一起算，低頭只看得到繩子時也不會消失。 */
    @Override
    public AABB getBoundingBoxForCulling() { return getBoundingBox().setMinY(Math.min(getY(), baseY())).inflate(0.5); }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
