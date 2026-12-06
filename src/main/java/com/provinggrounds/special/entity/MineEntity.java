package com.provinggrounds.special.entity;

import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.*;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: MineEntity.java
 * 目的: 地雷引擎（計畫書 4 的 B4）：偵查地雷（藍）、地雷（棕）、燃燒地雷（紅橘）、震爆地雷（白）。
 *   - 只有放置者與隊友看得到（MineRenderer 只對同隊畫出來；不能被點到、不能被打到）。
 *   - 敵人進入 mine_trigger_radius_v2（3 格）內觸發，mine_delay_seconds（0.5 秒）後依型別產生效果，效果半徑 mine_effect_radius（3.5 格）。
 *   - 每場開始與結束清除（SpecialWorld.cleanup）。
 */
public class MineEntity extends Entity {

    private static final EntityDataAccessor<Byte> TYPE = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> OWNER = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);

    /** 看得到這顆地雷的敵人（單一發現者永久顯形，計畫書 G 第三章）。 */
    private static final EntityDataAccessor<String> REVEALED = SynchedEntityData.defineId(MineEntity.class, EntityDataSerializers.STRING);

    private int fuse = -1;
    /** 生命值：任何傷害都能打掉（打掉不爆炸）。 */
    private float hp = 10f;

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
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TYPE, (byte) SpecialType.LAND_MINE.ordinal());
        builder.define(TEAM, "");
        builder.define(OWNER, "");
        builder.define(REVEALED, "");
    }

    @Override
    public boolean hurtServer(ServerLevel lv, net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (isRemoved() || amount <= 0) return false;
        hp -= amount;
        if (hp <= 0) { // 被打爆：直接消失，不爆炸
            com.provinggrounds.special.ZoneFx.burst(lv, position().add(0, 0.3, 0), 0.6, com.provinggrounds.special.ZoneFx.GRAY, 8);
            lv.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK.value(), SoundSource.BLOCKS, 0.8f, 1.2f);
            discard();
        }
        return true;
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
            case STATIC_COIL -> 0x40C0F0;
            case FLASH_TRIPWIRE -> 0xFF4040;
            case QUAKE_TRIPWIRE -> 0xA070F0;
            case ROOT_TRIPWIRE -> 0x50E0B0;
            default -> 0x704020;
        };
    }

    @Override
    public void tick() {
        super.tick();
        if (!onGround()) {
            setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            move(net.minecraft.world.entity.MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(0.9));
        }
        if (!(level() instanceof ServerLevel level)) return;
        SpecialConfig s = SpecialConfig.get();
        ServerPlayer owner = ownerPlayer();
        if (field >= 0) { // 靜電線圈：電弧領域進行中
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
            if (mineType().isTripwire()) { // 絆線節點：偵測與畫線交給 tickTripwire
                tickTripwire(level, owner);
                return;
            }
            // 每 tick 偵測：用「上一 tick 到這一 tick」的移動線段判定，衝刺、高速跑過也不會漏掉
            double r = s.mineTriggerRadius.get();
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(r + 4, 3, r + 4), Targets::valid)) {
                if (!(e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) { // 村民一律敵對
                    if (!(e instanceof ServerPlayer p) || !Engines.inCombat(p)) continue;
                    if (owner != null ? Engines.ally(owner, p) : p.getUUID().equals(owner())) continue;
                }
                double dy = e.getY() - getY();
                if (dy < -2 || dy > 3) continue;
                double reach = e.getBbWidth() * 0.5 + 0.15;
                double dist = TrapRules.sweepDistance(e, position());
                if (dist <= r + 1.0 + reach) reveal(e); // 靠近到「觸發距離 +1 格」：只有他看得到這顆地雷
                if (dist <= r + reach) {
                    fuse = SpecialConfig.ticks(s.mineDelaySeconds);
                    level.playSound(null, getX(), getY(), getZ(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1f, 1.6f);
                    break;
                }
            }
            return;
        }
        if (fuse-- > 0) return;
        if (mineType() == SpecialType.STATIC_COIL) { // 不爆炸：展開 10 秒電弧領域，線圈本身還在（可被打掉）
            field = 200;
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.BLOCKS, 0.8f, 2f);
            return;
        }
        detonate(level, owner);
        discard();
    }

    // ── 絆線（閃光／震盪／定身；兩個節點各是一個 MineEntity，互相記對方；一端被打掉整條拆除） ──
    @Nullable private UUID partner;
    private final java.util.Map<UUID, Long> tripCool = new java.util.HashMap<>();
    private static final net.minecraft.core.particles.DustParticleOptions LASER =
        new net.minecraft.core.particles.DustParticleOptions(net.minecraft.util.ARGB.colorFromFloat(1f, 1f, 0.1f, 0.1f), 0.6f);

    public void setPartner(UUID id) { partner = id; }

    private int wireColor() {
        return switch (mineType()) {
            case QUAKE_TRIPWIRE -> 0xA7F;
            case ROOT_TRIPWIRE -> 0x4DA;
            default -> 0xF22;
        };
    }

    private void tickTripwire(ServerLevel level, @Nullable ServerPlayer owner) {
        if (partner == null) return;
        if (!(level.getEntity(partner) instanceof MineEntity other) || other.isRemoved()) { // 另一端被打掉：整條拆除
            discard();
            return;
        }
        if (getUUID().compareTo(partner) > 0) return; // 只由其中一端偵測、畫線
        Vec3 a = position().add(0, 0.1, 0), b = other.position().add(0, 0.1, 0);
        if (tickCount % 4 == 0) { // 雷射線：放置者、隊友、發現過的人才看得到
            for (ServerPlayer v : level.players()) {
                if (v.distanceToSqr(a.x, a.y, a.z) > 48 * 48 || !(visibleTo(v) || other.visibleTo(v))) continue;
                com.provinggrounds.special.ZoneFx.beam(v, 0x7000 + getId(), a, b, wireColor(), 6); // 正長方體雷射（客戶端畫，顏色分種類）
            }
        }
        long now = level.getGameTime();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(a, b).inflate(3), Targets::valid)) {
            if (!(e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) {
                if (!(e instanceof ServerPlayer p) || !Engines.inCombat(p)) continue;
                if (owner != null ? Engines.ally(owner, p) : p.getUUID().equals(owner())) continue;
            }
            double dist = TrapRules.bodyToSegment(e, a, b);
            if (dist <= 1.0 + 0.1) { reveal(e); other.reveal(e); } // 靠近到 1 格：只有他永遠看得到
            Long cool = tripCool.get(e.getUUID());
            if (dist <= 0.45 && (cool == null || now >= cool)) { // 碰到線：依種類觸發
                tripCool.put(e.getUUID(), now + 60);
                PlanGSpecials.tripTrap(level, mineType(), e, owner != null ? owner : level.getServer().getPlayerList().getPlayer(owner()));
                other.discard(); // 計畫書 H 二-17(2)：觸發後節點 A、B 與雷射線整組銷毀
                discard();
                return;
            }
        }
    }

    /** 電弧領域剩餘 tick（-1 = 還在待機）。 */
    private int field = -1;

    /** 半徑 6 格：每秒電 1 點、輕微視角抖動、打斷打藥與救援讀條。 */
    private void tickField(ServerLevel level, @Nullable ServerPlayer owner) {
        Vec3 c = position();
        if (field % 4 == 0) com.provinggrounds.special.ZoneFx.zone(level, c, com.provinggrounds.special.ZoneFx.DISC, 6.0, 0, com.provinggrounds.special.ZoneFx.YELLOW, 6); // 電弧領域（客戶端畫）
        if (field % 20 == 0) {
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(6, 3, 6), Targets::valid)) {
                if (e.position().distanceToSqr(c) > 36) continue;
                if (!(e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) {
                    if (!(e instanceof ServerPlayer p) || !Engines.inCombat(p)) continue;
                    if (owner != null ? Engines.ally(owner, p) : p.getUUID().equals(owner())) continue;
                    BattleRoyaleMode.get().interruptProgress(p); // 打藥、救援、開箱讀條全部中斷
                }
                e.hurt(Engines.source(level, owner), 1.0f);
                Engines.concuss(e, 25);
                level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 0.4f, 2f);
            }
        }
        if (--field <= 0) discard();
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
                    } else if (e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager) {
                        e.addEffect(new MobEffectInstance(MobEffects.GLOWING, SpecialConfig.ticks(s.glowSeconds), 0, false, false));
                    }
                }
                com.provinggrounds.special.ZoneFx.burst(level, c.add(0, 0.3, 0), r, 0x6FF, 16); // 偵查地雷的探測波
                level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.5f, 0.8f);
            }
            case LAND_MINE -> {
                for (LivingEntity e : Engines.livingAround(level, c, r)) {
                    if (!ff && Engines.ally(owner, e)) continue;
                    double k = Math.max(0, 1 - e.position().distanceTo(c) / r);
                    e.hurt(Engines.source(level, owner), (float) (s.landMineDamage.get() * k));
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, SpecialConfig.ticks(s.landMineSlowSeconds), 1, false, false, true));
                }
                if (BattleRoyaleMode.get().isRunning()) { // 只有大逃殺會炸壞方塊
                    com.provinggrounds.core.BlockProtection.mineBlast(level, c.add(0, 0.2, 0), Math.min(r, 3.0));
                }
                com.provinggrounds.special.ZoneFx.burst(level, c.add(0, 0.5, 0), Math.max(2.5, r * 0.8), com.provinggrounds.special.ZoneFx.ORANGE, 12);
                com.provinggrounds.special.ZoneFx.ring(level, c, r, com.provinggrounds.special.ZoneFx.WHITE, 12);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.5f, 1.0f);
            }
            case FIRE_MINE -> {
                for (LivingEntity e : Engines.livingAround(level, c, r)) {
                    if (!ff && Engines.ally(owner, e)) continue;
                    SpecialWorld.burn(e, owner, SpecialConfig.ticks(s.fireMineSeconds), s.fireMineDamage.get().floatValue());
                }
                com.provinggrounds.special.ZoneFx.zone(level, c, com.provinggrounds.special.ZoneFx.DISC, r, 1.2, com.provinggrounds.special.ZoneFx.ORANGE, 30);
                com.provinggrounds.special.ZoneFx.burst(level, c.add(0, 0.5, 0), r * 0.7, com.provinggrounds.special.ZoneFx.RED, 12);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.5f, 0.8f);
            }
            case SHOCK_MINE -> Engines.shockwave(level, c, r, owner);
            default -> {}
        }
    }

    @Nullable
    private ServerPlayer ownerPlayer() {
        UUID id = owner();
        var srv = level().getServer();
        return id == null || srv == null ? null : srv.getPlayerList().getPlayer(id);
    }

    /** 這位敵人發現地雷了：永久對他顯形（AI 把它記進自己的避障記憶，不告訴隊友）。 */
    private void reveal(LivingEntity e) {
        String now = entityData.get(REVEALED);
        if (TrapRules.revealedTo(now, e.getUUID())) return;
        entityData.set(REVEALED, TrapRules.add(now, e.getUUID()));
        if (e instanceof com.provinggrounds.modes.br.ai.AiPlayer ai) ai.avoidTrap(position());
        else if (e instanceof ServerPlayer sp) PgServerCompat.playNotify(sp, SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.MASTER, 0.35f, 1.8f);
    }

    @Override
    public boolean isPickable() { return true; } // 可以被子彈、近戰打到

    @Override
    public boolean isAttackable() { return true; }

    @Override
    public boolean canBeCollidedWith(@Nullable Entity other) { return false; }

    @Override
    public boolean isPushable() { return false; }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        entityData.set(TYPE, input.getByteOr("Type", (byte) 0));
        entityData.set(TEAM, input.getStringOr("Team", ""));
        entityData.set(OWNER, input.getStringOr("Owner", ""));
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putByte("Type", entityData.get(TYPE));
        output.putString("Team", entityData.get(TEAM));
        output.putString("Owner", entityData.get(OWNER));
    }

    /** 客戶端：這個地雷要不要畫出來（只有放置者與隊友看得到）。 */
    public boolean visibleTo(@Nullable Entity viewer) {
        if (viewer == null) return false;
        if (viewer.getStringUUID().equals(entityData.get(OWNER))) return true;
        if (tickCount < TrapRules.VISIBLE_TICKS || TrapRules.revealedTo(entityData.get(REVEALED), viewer.getUUID())) return true;
        String t = team();
        return !t.isEmpty() && viewer.getTeam() != null && t.equals(viewer.getTeam().getName());
    }
}
