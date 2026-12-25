package com.provinggrounds.item;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: GrenadeEntity.java（計畫書 44）
 * 目的: 飛行中的定時手榴彈（所有 {@link GrenadeItem} 共用）：自訂重力、碰方塊反彈（保留比例由物品決定）、引信倒數、時間到呼叫物品的 explode。
 *   公開 getGravity／getLife 給 AI 彈道解算（AiBallistics 用反射讀）。直擊活人造成物品的 directDamage 並反彈。
 */
public class GrenadeEntity extends ThrowableItemProjectile {

    private int fuse = 50;

    public GrenadeEntity(EntityType<? extends GrenadeEntity> type, Level level) {
        super(type, level);
    }

    /** 從 owner 眼睛前方生成並丟出；speed 0＝直接掉在腳邊（手上爆用）。 */
    static GrenadeEntity create(Level level, LivingEntity owner, ItemStack stack, float speed, int fuse) {
        GrenadeEntity e = new GrenadeEntity(PGBlocks.GRENADE_ENTITY.get(), level);
        e.setOwner(owner);
        e.setItem(stack.copyWithCount(1));
        e.fuse = fuse;
        e.setPos(owner.getX(), owner.getEyeY() - 0.12, owner.getZ());
        if (speed > 0) e.setDeltaMovement(owner.getLookAngle().scale(speed).add(0.0, 0.08, 0.0));
        level.addFreshEntity(e);
        return e;
    }

    private GrenadeItem grenade() {
        return getItem().getItem() instanceof GrenadeItem g ? g : null;
    }

    @Override
    protected Item getDefaultItem() {
        return PGBlocks.FRAG_GRENADE.get();
    }

    /** 公開：AI 彈道用反射讀。 */
    @Override
    public float getGravity() {
        GrenadeItem g = grenade();
        return g == null ? 0.07f : g.gravity();
    }

    /** 公開：總壽命（存活 tick 上限）＝已存活＋剩餘引信。 */
    public int getLife() {
        return tickCount + fuse;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return target instanceof LivingEntity && super.canHitEntity(target);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() || isRemoved()) return;
        if (--fuse <= 0) detonate();
    }

    /** 立刻爆炸並移除。 */
    public void detonate() {
        if (isRemoved() || !(level() instanceof ServerLevel sl)) return;
        GrenadeItem g = grenade();
        discard();
        if (g != null) g.explode(sl, this);
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        GrenadeItem g = grenade();
        Vec3 d = getDeltaMovement();
        Direction.Axis axis = hit.getDirection().getAxis();
        double keep = g == null ? 0.7 : g.bounce();
        double nx = axis == Direction.Axis.X ? -d.x * keep : d.x * 0.85;
        double ny = axis == Direction.Axis.Y ? -d.y * keep : d.y * 0.85;
        double nz = axis == Direction.Axis.Z ? -d.z * keep : d.z * 0.85;
        Vec3 out = new Vec3(hit.getDirection().getStepX(), hit.getDirection().getStepY(), hit.getDirection().getStepZ()).scale(0.08);
        setPos(hit.getLocation().add(out));
        // 地面：反彈高度太小就貼地滾動並快速摩擦，不再一直彈
        if (axis == Direction.Axis.Y && hit.getDirection() == Direction.UP) {
            if (ny < 0.22) ny = 0;
            nx *= 0.6;
            nz *= 0.6;
        }
        Vec3 nd = new Vec3(nx, ny, nz);
        if (nd.length() < 0.06 || (Math.abs(nx) + Math.abs(nz) < 0.03 && ny == 0)) nd = Vec3.ZERO;
        setDeltaMovement(nd);
        if (!level().isClientSide() && d.length() > 0.2) {
            level().playSound(null, getX(), getY(), getZ(), com.provinggrounds.special.SpecialRegistry.GRENADE_BOUNCE.get(), SoundSource.PLAYERS, 0.8f, 0.9f + random.nextFloat() * 0.2f);
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        GrenadeItem g = grenade();
        if (level().isClientSide() || g == null || !(hit.getEntity() instanceof LivingEntity target)) return;
        if (g.directDamage() > 0) target.hurt(damageSources().thrown(this, getOwner()), g.directDamage());
        setDeltaMovement(getDeltaMovement().scale(-0.25));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Fuse", fuse);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        fuse = tag.getInt("Fuse");
    }
}
