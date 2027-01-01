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
        return create(level, owner, stack, speed, fuse, false);
    }

    /** low＝低拋：從腰部高度出手、不加上拋量（速度由呼叫端決定）。 */
    static GrenadeEntity create(Level level, LivingEntity owner, ItemStack stack, float speed, int fuse, boolean low) {
        GrenadeEntity e = new GrenadeEntity(PGBlocks.GRENADE_ENTITY.get(), level);
        e.setOwner(owner);
        e.setItem(stack.copyWithCount(1));
        e.fuse = fuse;
        Vec3 o = com.provinggrounds.core.ThrowPhysics.origin(owner.getX(), owner.getEyeY(), owner.getZ(), low);
        e.setPos(o.x, o.y, o.z);
        if (speed > 0) e.setDeltaMovement(owner.getLookAngle().scale(speed).add(0.0, low ? 0.20 : 0.08, 0.0)); // 速度由呼叫端決定（掐雷手上爆用 throwSpeed），上拋量同 ThrowPhysics.velocity
        level.addFreshEntity(e);
        return e;
    }

    /** 在指定位置生成（不是從手上丟出）：絆線等用。fuse＝幾 tick 後引爆。 */
    public static GrenadeEntity spawnAt(Level level, LivingEntity owner, ItemStack stack, net.minecraft.world.phys.Vec3 pos, net.minecraft.world.phys.Vec3 motion, int fuse) {
        GrenadeEntity e = new GrenadeEntity(PGBlocks.GRENADE_ENTITY.get(), level);
        e.setOwner(owner);
        e.setItem(stack.copyWithCount(1));
        e.fuse = fuse;
        e.setPos(pos.x, pos.y, pos.z);
        e.setDeltaMovement(motion);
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
        if (!(target instanceof LivingEntity) || !target.isAlive() || target.isSpectator() || !target.canBeHitByProjectile()) return false;
        return !(target == getOwner() && tickCount < 8); // 剛出手不會打到自己
    }

    // ===== 自製物理（計畫書 47）：不用原版射線移動，改整個碰撞箱 move，牆角兩面同 tick 一起處理，落地後靜止不抽動 =====
    private static final double ROLL_FRICTION = 0.7, LAND_KEEP_XZ = 0.35, REST_SPEED = 0.02, BOUNCE_MIN_UP = 0.22;
    private int lastEntityHit = -100;
    /** 已經起煙、彈體留場中（fuse 變成煙的剩餘時間）。 */
    private boolean smoking;
    /** 渲染用的累積翻滾角（只在客戶端更新）；靜止時凍結，不歸零。 */
    private float spin, spinO;

    public float spin(float pt) { return net.minecraft.util.Mth.lerp(pt, spinO, spin); }

    private boolean resting() {
        return onGround() && getDeltaMovement().equals(Vec3.ZERO);
    }

    private final com.provinggrounds.core.NetLerp netLerp = new com.provinggrounds.core.NetLerp();

    /** 客戶端只跟著伺服器位置走，不自己預測（見 NetLerp）。 */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport) {
        netLerp.target(x, y, z, Math.max(2, steps));
    }

    @Override
    public void tick() {
        baseTick();
        spinO = spin;
        if (level().isClientSide()) {
            netLerp.step(this);
            Vec3 cv = getDeltaMovement();
            if (!resting()) spin += (float) Math.min(38.0, cv.length() * 140.0);
            return;
        }
        Vec3 v = getDeltaMovement();
        if (resting()) {
            // 腳下的方塊還在才算躺平，被炸掉就繼續掉
            if (level().noCollision(this, getBoundingBox().move(0, -0.03, 0))) setOnGround(false);
        } else {
            if (!level().isClientSide() && tickCount - lastEntityHit > 4) {
                Vec3 from = position(), end = from.add(v);
                net.minecraft.world.phys.HitResult blk = level().clip(new net.minecraft.world.level.ClipContext(from, end,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
                if (blk.getType() != net.minecraft.world.phys.HitResult.Type.MISS) end = blk.getLocation();
                EntityHitResult eh = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(level(), this, from, end,
                    getBoundingBox().expandTowards(v).inflate(1.0), this::canHitEntity);
                if (eh != null) { onHitEntity(eh); lastEntityHit = tickCount; v = getDeltaMovement(); }
            }
            double speed = v.length();
            Vec3 before = position();
            move(net.minecraft.world.entity.MoverType.SELF, v);
            double keep = grenade() == null ? com.provinggrounds.core.ThrowPhysics.BOUNCE : grenade().bounce();
            // 想走的位移與實際位移不同的軸＝被擋住（牆角兩面會同時被偵測到）
            Vec3 moved = position().subtract(before);
            boolean bx = Math.abs(moved.x - v.x) > 1e-5, by = Math.abs(moved.y - v.y) > 1e-5, bz = Math.abs(moved.z - v.z) > 1e-5;
            double nx = v.x, ny = v.y, nz = v.z;
            boolean ground = by && v.y < 0;
            boolean impact = bx || by || bz;
            if (impact && !level().isClientSide() && grenade() != null && grenade().impactDetonate()) { detonate(); return; }
            if (ground && !level().isClientSide() && grenade() != null && grenade().groundDetonate()) { detonate(); return; }
            if (impact) {
                double side = com.provinggrounds.core.ThrowPhysics.SIDE_KEEP;
                nx = bx ? -v.x * keep : v.x * side;
                ny = by ? -v.y * keep : v.y * side;
                nz = bz ? -v.z * keep : v.z * side;
                if (ground) {
                    boolean hard = -v.y > 0.35 || speed > 0.5;
                    if (ny < BOUNCE_MIN_UP) ny = 0;
                    double f = hard ? LAND_KEEP_XZ : ROLL_FRICTION;
                    nx *= f; nz *= f;
                }
                if (!level().isClientSide() && speed > 0.25) {
                    level().playSound(null, getX(), getY(), getZ(), com.provinggrounds.special.SpecialRegistry.GRENADE_BOUNCE.get(), SoundSource.PLAYERS, 0.5f, 0.9f + random.nextFloat() * 0.2f); // 音量 0.5（比 0.81.3 小一半）；傳播距離由 sounds.json 的 attenuation_distance 40 決定
                }
            }
            double drag = isInWaterOrBubble() ? 0.8 : 0.99;
            nx *= drag; nz *= drag; ny *= drag;
            if (ground && ny == 0 && Math.abs(nx) + Math.abs(nz) < REST_SPEED) {
                nx = 0; nz = 0; // 躺平：不加重力、不動
            } else {
                ny -= getGravity();
            }
            setDeltaMovement(nx, ny, nz);
            if (level().isClientSide()) spin += (float) Math.min(38.0, Math.sqrt(nx * nx + ny * ny + nz * nz) * 140.0);
        }
        if (level().isClientSide() || isRemoved()) return;
        if (--fuse <= 0) detonate();
    }

    /** 立刻爆炸並移除。 */
    public void detonate() {
        if (isRemoved() || !(level() instanceof ServerLevel sl)) return;
        if (smoking) { discard(); return; } // 煙已經散完（fuse 倒數到 0）
        GrenadeItem g = grenade();
        if (g != null && g.lingers()) { // 彈體留在場上：繼續物理（反彈、滾動），煙散完才移除
            smoking = true;
            fuse = SmokeCloudEntity.DURATION + 20;
            g.explode(sl, this);
            return;
        }
        discard();
        if (g != null) g.explode(sl, this);
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        GrenadeItem g = grenade();
        if (level().isClientSide() || g == null || !(hit.getEntity() instanceof LivingEntity target)) return;
        if (g.directDamage() > 0) target.hurt(damageSources().thrown(this, getOwner()), g.directDamage());
        if (g.impactDetonate()) { detonate(); return; }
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
