package com.provinggrounds.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/**
 * 檔案: SmokeCloudEntity.java
 * 目的: 自製煙霧彈形成的煙團（雙端）：不是粒子，客戶端用貼片畫（SmokeCloudRenderer）。
 *   數值照使用者調整過的 lrtactical 煙幕彈：濃煙持續 420 tick（原 400 tick 壽命 ＋3 秒，煙從第 40 tick 才開始冒），半徑 6（原 4 ＋2）。
 *   為了讓 AI 的煙幕判定（AiSenses：tickCount ≥ 40、剩餘壽命 getLife － tickCount）直接適用，tickCount 從 40 起算、getLife 回傳 460。
 */
public class SmokeCloudEntity extends Entity {
    public static final int RELEASE_TICK = 40, DURATION = 420, LIFE = RELEASE_TICK + DURATION;
    public static final double RADIUS = 6.0;

    public SmokeCloudEntity(EntityType<? extends SmokeCloudEntity> type, Level level) {
        super(type, level);
        this.tickCount = RELEASE_TICK;
        this.noPhysics = true;
    }

    private int followId = -1;

    /** 跟著哪個實體（煙霧彈彈體）走；只在伺服器端記，位置靠一般實體同步送給客戶端。 */
    public void follow(int entityId) { followId = entityId; }

    /** AI 與 SmokeTweaks.remainingTicks 用反射讀。 */
    public int getLife() { return LIFE; }

    /** 已經冒煙多少 tick（客戶端畫淡入淡出用）。 */
    public int age() { return tickCount - RELEASE_TICK; }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) return;
        if (tickCount >= LIFE) { discard(); return; }
        if (followId >= 0) {
            Entity g = level().getEntity(followId);
            if (g == null || g.isRemoved()) { discard(); return; }
            setPos(g.getX(), g.getY(), g.getZ());
        }
    }

    @Override protected void defineSynchedData() {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) { tickCount = tag.getInt("Age") + RELEASE_TICK; }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.putInt("Age", age()); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean fireImmune() { return true; }
}
