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

    /** 客戶端煙霧貼片（每張壽命約 1 秒，持續從目前位置生成，同時最多 N 張）。 */
    public static final class Patch {
        public double x, y, z; public int born, tile; public float size, ang0, spin, bob;
    }
    public static final int PATCH_LIFE = 20;
    public final java.util.ArrayList<Patch> patches = new java.util.ArrayList<>();
    private int spawnCounter;

    /** 客戶端每 tick：淘汰過期貼片、補生新貼片（方向用費氏螺旋輪流排，每個方向輪到時舊的剛好過期，所以靜止時永遠是完整球形）。 */
    private void clientTick() {
        int cap;
        try { cap = com.provinggrounds.config.PGClientConfig.CLIENT.smokePatches.get(); } catch (RuntimeException e) { cap = 30; }
        patches.removeIf(p -> tickCount - p.born >= PATCH_LIFE);
        if (age() > DURATION - PATCH_LIFE) return; // 快散了：不再補，剩下的 1 秒內淡出
        int perTick = age() < 10 ? 3 : 2; // 剛開始快一點堆起來
        double r6 = RADIUS * 0.85;
        for (int k = 0; k < perTick && patches.size() < cap; k++) {
            int i = spawnCounter++ % cap;
            double cos = 1 - 2 * (i + 0.5) / cap, th = i * 2.399963 + random.nextDouble() * 0.5, sin = Math.sqrt(1 - cos * cos);
            double rr = (i % 2 == 0) ? r6 * (0.75 + 0.25 * random.nextDouble()) : r6 * 0.7 * Math.cbrt(random.nextDouble());
            Patch p = new Patch();
            p.x = getX() + rr * sin * Math.cos(th); p.y = getY() + 2.0 + rr * cos * 0.55; p.z = getZ() + rr * sin * Math.sin(th);
            p.born = tickCount; p.tile = random.nextInt(3); p.size = 3.4f + random.nextFloat() * 1.8f;
            p.ang0 = random.nextFloat() * 6.2831855f; p.spin = (random.nextFloat() - 0.5f) * 0.5f; p.bob = random.nextFloat() * 6.2831855f;
            patches.add(p);
        }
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
        if (level().isClientSide()) { clientTick(); return; }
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
