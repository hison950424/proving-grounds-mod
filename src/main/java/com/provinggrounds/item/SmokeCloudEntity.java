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
    public static final double RADIUS = 7.0;

    // 0.88.22：半徑與持續時間可調（特殊道具「煙幕彈」共用整套煙團：外觀、起霧、擋視線、擋擊中提示、AI 判定）；special＝半徑用自己的（遊戲判定讀 SmokeTweaks.radiusOf）
    private static final net.minecraft.network.syncher.EntityDataAccessor<Float> DATA_RADIUS =
        net.minecraft.network.syncher.SynchedEntityData.defineId(SmokeCloudEntity.class, net.minecraft.network.syncher.EntityDataSerializers.FLOAT);
    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> DATA_DURATION =
        net.minecraft.network.syncher.SynchedEntityData.defineId(SmokeCloudEntity.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> DATA_SPECIAL =
        net.minecraft.network.syncher.SynchedEntityData.defineId(SmokeCloudEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);

    public double radius() { return entityData.get(DATA_RADIUS); }
    public int duration() { return entityData.get(DATA_DURATION); }
    public boolean special() { return entityData.get(DATA_SPECIAL); }

    /** 伺服器端生成後呼叫：改半徑、持續時間（tick）、是不是特殊道具的煙。 */
    public void configure(double radius, int durationTicks, boolean special) {
        entityData.set(DATA_RADIUS, (float) radius);
        entityData.set(DATA_DURATION, Math.max(PATCH_LIFE * 2, durationTicks));
        entityData.set(DATA_SPECIAL, special);
    }

    public SmokeCloudEntity(EntityType<? extends SmokeCloudEntity> type, Level level) {
        super(type, level);
        this.tickCount = RELEASE_TICK;
        this.noPhysics = true;
    }

    /** 客戶端煙霧貼片（每張壽命約 2 秒；每個方向槽位在舊的快淡出時先補上新的，新的完全顯現後舊的才消失，不留空隙）。 */
    public static final class Patch {
        public double x, y, z; public int born, life, slot, tile; public float size, ang0, spin, bob;
    }
    public static final int PATCH_LIFE = 40, OVERLAP = 6;
    public final java.util.ArrayList<Patch> patches = new java.util.ArrayList<>();

    private Patch spawn(int slot, int slots, int life) {
        // 0.88.30：貼片集中在地面到 2.5 格高（人的視線 1.6 格在最濃處），外殼補一圈貼地的邊緣；每 4 個槽位 3 個在低層、1 個在上層
        double r6 = radius() * 0.85;
        double th = slot * 2.399963 + random.nextDouble() * 0.5;
        boolean upper = slot % 4 == 2;
        double rr = isShell(slot) ? r6 * (0.85 + 0.15 * random.nextDouble()) : r6 * 0.8 * Math.sqrt(random.nextDouble());
        double h = upper ? 2.5 + random.nextDouble() * Math.max(0.5, r6 * 0.35) : 0.15 + random.nextDouble() * 2.35;
        if (upper) rr *= 0.9; // 上層略收，煙團頂部圓一點
        Patch p = new Patch();
        p.x = getX() + rr * Math.cos(th); p.y = getY() + h; p.z = getZ() + rr * Math.sin(th);
        p.born = tickCount; p.life = life; p.slot = slot; p.tile = random.nextInt(3); p.size = (upper ? 3.4f : 3.8f) + random.nextFloat() * 1.8f;
        p.ang0 = random.nextFloat() * 6.2831855f; p.spin = (random.nextFloat() - 0.5f) * 0.5f; p.bob = random.nextFloat() * 6.2831855f;
        return p;
    }

    /** 偶數槽位在外殼（擋住外面視線），奇數在內部。 */
    private static boolean isShell(int slot) { return slot % 2 == 0; }

    /** 客戶端每 tick：淘汰過期貼片、依槽位補生。結束時外殼先停補、內部再撐 40 tick，所以煙從外圈往內收、中心留到最後。 */
    private void clientTick() {
        int slots;
        try { slots = com.provinggrounds.config.PGClientConfig.CLIENT.smokePatches.get() - 4; } catch (RuntimeException e) { slots = 26; } // 保留 4 張給換手重疊，同時不超過上限
        slots = Math.max(10, slots);
        patches.removeIf(p -> tickCount - p.born >= p.life);
        int age = age();
        for (int i = 0; i < slots; i++) {
            int stopAt = isShell(i) ? duration() - 2 * PATCH_LIFE : duration() - PATCH_LIFE; // 之後不再補生
            if (age > stopAt) continue;
            Patch newest = null;
            for (Patch p : patches) if (p.slot == i && (newest == null || p.born > newest.born)) newest = p;
            if (newest == null) {
                if (age < i * PATCH_LIFE / slots) continue; // 每張間隔＝存活時間÷總數，均勻錯開（0.89.4：原本開頭一次冒 30 張，飛行中煙會斷斷續續）
                patches.add(spawn(i, slots, PATCH_LIFE)); // 壽命相同、換手週期固定，之後的生成時間也一直保持均勻
            } else if (tickCount - newest.born >= newest.life - OVERLAP) {
                patches.add(spawn(i, slots, PATCH_LIFE));
            }
        }
    }

    private int followId = -1;

    /** 跟著哪個實體（煙霧彈彈體）走；只在伺服器端記，位置靠一般實體同步送給客戶端。 */
    public void follow(int entityId) { followId = entityId; }

    /** AI 與 SmokeTweaks.remainingTicks 用反射讀。 */
    public int getLife() { return RELEASE_TICK + duration(); }

    /** 已經冒煙多少 tick（客戶端畫淡入淡出用）。 */
    public int age() { return tickCount - RELEASE_TICK; }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) { clientTick(); return; }
        if (tickCount >= RELEASE_TICK + duration()) { discard(); return; }
        if (followId >= 0) {
            Entity g = level().getEntity(followId);
            if (g == null || g.isRemoved()) { discard(); return; }
            setPos(g.getX(), g.getY(), g.getZ());
        }
    }

    @Override protected void defineSynchedData() {
        entityData.define(DATA_RADIUS, (float) RADIUS);
        entityData.define(DATA_DURATION, DURATION);
        entityData.define(DATA_SPECIAL, false);
    }
    @Override protected void readAdditionalSaveData(CompoundTag tag) { tickCount = tag.getInt("Age") + RELEASE_TICK; }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.putInt("Age", age()); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean fireImmune() { return true; }
}
