package com.provinggrounds.special.entity;

import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * 檔案: BoomMelonEntity.java
 * 目的: 阿拉花瓜的爆炸小村民（計畫書 H 二-16）。自訂實體（繼承 PathfinderMob，不是原版 Animal，直接 addFreshEntity、
 *   不走 MobSpawnType 生成管線，不會被伺服器禁怪攔截）。外觀由 BoomMelonRenderer 畫成帶降落傘的小村民。
 *   行為（降落傘緩降、追敵、貼身自爆）由 AssaultSpecials.tickMelons 驅動；這裡只提供實體本體。
 */
public class BoomMelonEntity extends PathfinderMob {

    /** 降落傘還開著嗎（第一次碰地之後永久關閉；伺服器改、客戶端畫傘用）。 */
    private static final EntityDataAccessor<Boolean> CHUTE = SynchedEntityData.defineId(BoomMelonEntity.class, EntityDataSerializers.BOOLEAN);

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(CHUTE, true);
    }

    public boolean chuteOpen() { return entityData.get(CHUTE); }

    public void closeChute() { if (entityData.get(CHUTE)) entityData.set(CHUTE, false); }

    public BoomMelonEntity(EntityType<? extends BoomMelonEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 30.0).add(Attributes.MOVEMENT_SPEED, 0.1);
    }

    public static BoomMelonEntity create(net.minecraft.server.level.ServerLevel level) {
        return new BoomMelonEntity(SpecialRegistry.BOOM_MELON.get(), level);
    }

    /** 不寫進存檔：伺服器重開後沒有人控制牠。 */
    @Override
    public boolean shouldBeSaved() { return false; }

    @Override
    public boolean removeWhenFarAway(double dist) { return false; }
}
