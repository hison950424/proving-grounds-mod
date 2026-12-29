package com.provinggrounds.special.entity;

import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: MineEntity.java
 * 目的: 地雷引擎（計畫書 4 的 B4）：偵查地雷（藍）、地雷（棕）、燃燒地雷（紅橘）、震爆地雷（白）。
 *   - 只有放置者與隊友看得到（MineRenderer 只對同隊畫出來；不能被點到、不能被打到）。
 *   - 敵人進入 mine_trigger_radius_v2（3 格）內觸發，mine_delay_seconds（0.5 秒）後依型別產生效果，效果半徑 mine_effect_radius（3.5 格）。
 *   - 批 14：靜電線圈（靠近後展開電弧領域）與三種絆線的節點也是這個實體，可以被打掉，靠近過的敵人看得到。
 *   - 每場開始與結束清除（SpecialWorld.cleanup）。
 */
public class MineEntity extends Entity {

    private static final EntityDataAccessor<Byte> TYPE = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> OWNER = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);

    /** 發現過這個裝置的敵人（逗號隔開的 UUID，"*" = 所有人都看得到）。 */
    private static final EntityDataAccessor<String> REVEALED = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);
    /** 靜電線圈的電弧領域半徑與持續 tick。 */
    private static final double FIELD_RADIUS = 6;
    private static final int FIELD_TICKS = 200;

    private int fuse = -1;
    /** 線圈、絆線的生命值；打掉就拆除，不會發動。 */
    private float hp = 10f;
    /** 絆線另一端的節點。 */
    @Nullable private UUID partner;
    /** 電弧領域剩餘 tick（-1 = 還在待機）。 */
    private int field = -1;

    public MineEntity(EntityType<? extends MineEntity> type, Level level) {
        super(type, level);
        noPhysics = false;
    }

    public static MineEntity create(ServerLevel level, SpecialType type, ServerPlayer owner, Vec3 pos) {
        MineEntity m = new MineEntity(SpecialRegistry.MINE.get(), level);
        m.setPos(pos.x, pos.y, pos.z);
        m.entityData.set(TYPE, (byte) type.ordinal());
        m.entityData.set(OWNER, owner.getStringUUID());
        m.entityData.set(TEAM, owner.getTeam() != null ? owner.getTeam().getName() : "");
        return m;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(TYPE, (byte) SpecialType.LAND_MINE.ordinal());
        entityData.define(TEAM, "");
        entityData.define(OWNER, "");
        entityData.define(REVEALED, "");
    }

    public SpecialType mineType() {
        int i = entityData.get(TYPE);
        SpecialType[] all = SpecialType.values();
        return i >= 0 && i < all.length ? all[i] : SpecialType.LAND_MINE;
    }

    public String team() { return entityData.get(TEAM); }

    @Nullable
    public UUID owner() {
        try { return UUID.fromString(entityData.get(OWNER)); } catch (IllegalArgumentException e) { return null; }
    }

    /** 地雷的顏色（藍／棕／紅橘／白）。 */
    public int color() {
        return switch (mineType()) {
            case RECON_MINE -> 0x3070F0;
            case FIRE_MINE -> 0xF06020;
            case SHOCK_MINE -> 0xF0F0F0;
            case STATIC_COIL, FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE -> mineType().color;
            default -> 0x704020;
        };
    }

    @Override
    public void tick() {
        super.tick();
        if (!onGround() && !isNoGravity()) { // 絆線節點黏在牆上，不會掉
            setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            move(net.minecraft.world.entity.MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(0.9));
        }
        if (!(level() instanceof ServerLevel level)) return;
        SpecialConfig s = SpecialConfig.get();
        ServerPlayer owner = ownerPlayer();
        if (field >= 0) {
            tickField(level, owner);
            return;
        }
        if (fuse < 0) {
            if (tickCount < 30) return; // 放下後 1.5 秒武裝完成
            // 沒有任何對戰在進行、放置者也不在對戰區（主大廳）：清掉
            if (tickCount % 20 == 0 && !BattleRoyaleMode.get().isRunning() && !com.provinggrounds.modes.arena.ArenaManager.isRunning()
                && (owner == null || !Engines.inCombat(owner))) {
                discard();
                return;
            }
            if (mineType().isTripwire()) {
                tickTripwire(level, owner);
                return;
            }
            if (mineType() == SpecialType.STATIC_COIL) {
                watchCoil(level, owner, s.mineTriggerRadius.get());
                return;
            }
            if ((tickCount + getId()) % 5 != 0) return; // 每 5 tick 偵測一次（地雷沒有上限，計畫書 7 C11；錯開每顆的時間）
            double r = s.mineTriggerRadius.get();
            for (LivingEntity e : Engines.livingAround(level, position(), r)) {
                if (!(e instanceof ServerPlayer p) || !Engines.inCombat(p)) continue;
                if (owner != null ? Engines.ally(owner, p) : p.getUUID().equals(owner())) continue;
                fuse = SpecialConfig.ticks(s.mineDelaySeconds);
                level.playSound(null, getX(), getY(), getZ(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1f, 1.6f);
                break;
            }
            return;
        }
        if (fuse-- > 0) return;
        if (mineType() == SpecialType.STATIC_COIL) { // 不爆炸：展開電弧領域，線圈本身還在，可以打掉
            field = FIELD_TICKS;
            entityData.set(REVEALED, TrapRules.EVERYONE);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.BLOCKS, 0.8f, 2f);
            return;
        }
        detonate(level, owner);
        discard();
    }

    // ── 靜電線圈與絆線（批 14） ───────────────────────────────────────────────

    /** 會觸發這個裝置的人：對戰中的敵人，以及村民。 */
    private boolean triggers(@Nullable ServerPlayer owner, LivingEntity e) {
        if (!(e instanceof ServerPlayer p)) return true; // Targets.valid 只會有玩家與村民
        return Engines.inCombat(p) && !(owner != null ? Engines.ally(owner, p) : p.getUUID().equals(owner()));
    }

    /** 每 tick 用「上一 tick 到這一 tick」的移動線段判定，高速跑過也不會漏掉。 */
    private void watchCoil(ServerLevel level, @Nullable ServerPlayer owner, double r) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(r + 4, 3, r + 4), Targets::valid)) {
            double dy = e.getY() - getY();
            if (dy < -2 || dy > 3 || !triggers(owner, e)) continue;
            double dist = TrapRules.sweepDistance(e, position()) - e.getBbWidth() * 0.5 - 0.15;
            if (dist <= r + 1) reveal(e); // 靠近到觸發距離 +1 格：只有他看得到
            if (dist > r) continue;
            fuse = SpecialConfig.ticks(SpecialConfig.get().mineDelaySeconds);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1f, 1.6f);
            return;
        }
    }

    /** 半徑 6 格：每秒電 1 點、輕微震盪、打斷打藥與扶人、祭壇讀條。 */
    private void tickField(ServerLevel level, @Nullable ServerPlayer owner) {
        Vec3 c = position();
        if (field % 4 == 0) ZoneFx.zone(level, c, ZoneFx.DISC, FIELD_RADIUS, 0, ZoneFx.YELLOW, 6);
        if (field % 20 == 0) {
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(FIELD_RADIUS, 3, FIELD_RADIUS), Targets::valid)) {
                if (e.position().distanceToSqr(c) > FIELD_RADIUS * FIELD_RADIUS || !triggers(owner, e)) continue;
                if (e instanceof ServerPlayer p) BattleRoyaleMode.get().interruptProgress(p);
                e.stopUsingItem();
                e.hurt(Engines.source(level, owner, mineType()), 1.0f);
                Engines.concuss(e, 25);
                level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 0.4f, 2f);
            }
        }
        if (--field <= 0) discard();
    }

    public void setPartner(UUID id) { partner = id; }

    /** 雷射線的端點。 */
    public Vec3 wireEnd() { return position().add(0, 0.05, 0); }

    private int wireColor() {
        return switch (mineType()) {
            case QUAKE_TRIPWIRE -> 0xA7F;
            case ROOT_TRIPWIRE -> 0x4DA;
            default -> 0xF22;
        };
    }

    /** 兩個節點各是一個實體、互相記對方；一端不見就整條拆除，只由其中一端偵測與畫線。 */
    private void tickTripwire(ServerLevel level, @Nullable ServerPlayer owner) {
        if (partner == null) return;
        if (!(level.getEntity(partner) instanceof MineEntity other) || other.isRemoved()) {
            discard();
            return;
        }
        if (getUUID().compareTo(partner) > 0) return;
        Vec3 a = wireEnd(), b = other.wireEnd();
        if (tickCount % 4 == 0) { // 雷射線：放置者、隊友、發現過的人才看得到
            for (ServerPlayer v : level.players()) {
                if (v.distanceToSqr(a) <= 48 * 48 && (visibleTo(v) || other.visibleTo(v))) ZoneFx.beam(v, 0x7000 + getId(), a, b, wireColor(), 6);
            }
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(a, b).inflate(3), Targets::valid)) {
            if (!triggers(owner, e)) continue;
            double dist = TrapRules.bodyToSegment(e, a, b);
            if (dist <= 1.1) { // 靠近到 1 格：只有他看得到
                reveal(e);
                other.reveal(e);
            }
            if (dist > 0.45) continue;
            other.discard(); // 觸發後整條用掉
            discard();
            Tripwires.trigger(level, mineType(), e, owner);
            return;
        }
    }

    /** 這位敵人發現了這個裝置：之後一直看得到（AI 記進自己的避障記憶，不告訴隊友）。 */
    private void reveal(LivingEntity e) {
        String now = entityData.get(REVEALED);
        if (TrapRules.revealedTo(now, e.getUUID())) return;
        entityData.set(REVEALED, TrapRules.add(now, e.getUUID()));
        if (e instanceof com.provinggrounds.modes.br.ai.AiPlayer ai) ai.avoidTrap(position(), 1200);
        else if (e instanceof ServerPlayer sp) sp.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.MASTER, 0.35f, 1.8f);
    }

    /** 線圈與絆線可以被子彈、近戰、爆炸打掉；一般地雷不行。 */
    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (!mineType().isDevice() || isRemoved() || amount <= 0 || !(level() instanceof ServerLevel level)) return false;
        hp -= amount;
        if (hp <= 0) {
            ZoneFx.burst(level, position().add(0, 0.3, 0), 0.6, ZoneFx.GRAY, 8);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 1.2f);
            discard();
        }
        return true;
    }

    private void detonate(ServerLevel level, @Nullable ServerPlayer owner) {
        SpecialConfig s = SpecialConfig.get();
        double r = s.mineEffectRadius.get();
        Vec3 c = position();
        boolean ff = s.friendlyFire.get();
        switch (mineType()) {
            case RECON_MINE -> {
                for (LivingEntity e : Engines.livingAround(level, c, r)) {
                    if (e instanceof ServerPlayer p && owner != null && !Engines.ally(owner, p)) {
                        GlowManager.add(p, GlowManager.Audience.ONE, owner, true, s.glowSeconds.get());
                    }
                }
                level.sendParticles(ParticleTypes.GLOW, c.x, c.y + 0.3, c.z, 30, r * 0.4, 0.3, r * 0.4, 0.02);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.5f, 0.8f);
            }
            case LAND_MINE -> {
                for (LivingEntity e : Engines.livingAround(level, c, r)) {
                    if (!ff && Engines.ally(owner, e)) continue;
                    if (com.provinggrounds.special.DeployedStructures.shielded(level, c.add(0, 0.3, 0), e)) continue; // 被碉堡擋住不受傷
                    double k = Math.max(0, 1 - e.position().distanceTo(c) / r);
                    e.hurt(Engines.source(level, owner, SpecialType.LAND_MINE), (float) (s.landMineDamage.get() * k));
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SpecialConfig.ticks(s.landMineSlowSeconds), 1, false, false, true));
                }
                if (BattleRoyaleMode.get().isRunning()) { // 只有大逃殺會炸壞方塊
                    com.provinggrounds.core.BlockProtection.mineBlast(level, c.add(0, 0.2, 0), Math.min(r, 3.0));
                }
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 0.3, c.z, 1, 0, 0, 0, 0);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1.5f, 1.0f);
            }
            case FIRE_MINE -> {
                for (LivingEntity e : Engines.livingAround(level, c, r)) {
                    if (!ff && Engines.ally(owner, e)) continue;
                    SpecialWorld.burn(e, owner, SpecialConfig.ticks(s.fireMineSeconds), s.fireMineDamage.get().floatValue(), SpecialType.FIRE_MINE);
                }
                com.provinggrounds.special.DeployedStructures.ignite(level, c, r);
                level.sendParticles(ParticleTypes.FLAME, c.x, c.y + 0.3, c.z, 80, r * 0.4, 0.3, r * 0.4, 0.05);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.5f, 0.8f);
            }
            case SHOCK_MINE -> Engines.shockwave(level, c, r, owner, SpecialType.SHOCK_MINE);
            default -> {}
        }
    }

    @Nullable
    private ServerPlayer ownerPlayer() {
        UUID id = owner();
        return id == null || getServer() == null ? null : getServer().getPlayerList().getPlayer(id);
    }

    @Override
    public boolean isPickable() { return mineType().isDevice(); }

    @Override
    public boolean isAttackable() { return mineType().isDevice(); }

    @Override
    public boolean canBeCollidedWith() { return false; }

    @Override
    public boolean isPushable() { return false; }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(TYPE, tag.getByte("Type"));
        entityData.set(TEAM, tag.getString("Team"));
        entityData.set(OWNER, tag.getString("Owner"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putByte("Type", entityData.get(TYPE));
        tag.putString("Team", entityData.get(TEAM));
        tag.putString("Owner", entityData.get(OWNER));
    }

    /** 這個人看不看得到：放置者與隊友；線圈與絆線放下的前 1 秒所有人都看得到，之後只有發現過的敵人。 */
    public boolean visibleTo(@Nullable Entity viewer) {
        if (viewer == null) return false;
        if (viewer.getStringUUID().equals(entityData.get(OWNER))) return true;
        if (mineType().isDevice() && (tickCount < TrapRules.VISIBLE_TICKS || TrapRules.revealedTo(entityData.get(REVEALED), viewer.getUUID()))) return true;
        String t = team();
        return !t.isEmpty() && viewer.getTeam() != null && t.equals(viewer.getTeam().getName());
    }
}
