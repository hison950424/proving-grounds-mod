package com.provinggrounds.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: FireFieldEntity.java
 * 目的: 燃燒彈火場的「外觀實體」（雙端；傷害在 {@link IncendiaryZones}）。不是粒子也不是原版火方塊（不會燒地圖）：
 *   客戶端用貼片畫（FireFieldRenderer）：鋪在半徑 4 格內的地面、貼著地形高度；牆擋住的地方不生火；
 *   火焰高度中心 0.5 格、外圈 0.3 格（約草的一半高：擋得住趴下的視線，蹲下的視線不受影響）。
 *   最後 2 秒由外往內熄滅。壽命＝火場持續時間，落水或時間到就移除。
 */
public class FireFieldEntity extends Entity {
    public static final int LIFE = IncendiaryZones.DURATION, FADE = 40;
    public static final double RADIUS = IncendiaryZones.RADIUS;

    /** 一朵火焰（客戶端）：位置、離中心的比例 q（0 中心～1 外圈）、高度、寬度、動畫相位。 */
    public static final class Flame { public double x, y, z; public float q, h, w, phase; public int tile; }
    /** 火星：從某朵火焰上方冒出。 */
    public static final class Spark { public double x, y, z; public float dx, dz, phase; }
    public final List<Flame> flames = new ArrayList<>();
    public final List<Spark> sparks = new ArrayList<>();
    private boolean built;

    public FireFieldEntity(EntityType<? extends FireFieldEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public int age() { return tickCount; }

    /** 火場蔓延到的欄位（與伺服器同一套規則 {@link FireSpread}）。 */
    public java.util.Map<Long, Double> reach = new java.util.HashMap<>();

    public boolean covers(Entity e) { return FireSpread.covers(reach, e); }

    /** 客戶端：第一次畫之前，在蔓延得到的欄位裡撒火焰（依實體 id 固定亂數，所以每個人看到的位置一樣）。 */
    public void build() {
        if (built) return;
        built = true;
        var rnd = new java.util.Random(getId() * 7919L + 13);
        Vec3 c = position();
        reach = FireSpread.compute(level(), c, RADIUS);
        for (var en : reach.entrySet()) {
            int bx = (int) (en.getKey() >> 32), bz = (int) (long) en.getKey(); // 低 32 位元＝bz
            double gy = en.getValue();
            int n = 2 + rnd.nextInt(2);
            for (int i = 0; i < n; i++) {
                double x = bx + rnd.nextDouble(), z = bz + rnd.nextDouble();
                double dist = Math.hypot(x - c.x, z - c.z);
                if (dist > RADIUS) continue;
                float q = (float) (dist / RADIUS);
                Flame f = new Flame();
                f.x = x; f.y = gy; f.z = z; f.q = q;
                f.h = (0.5f - 0.2f * q) * (0.85f + rnd.nextFloat() * 0.15f); // 中心 0.5、外圈 0.3，最高不超過 0.5
                f.w = f.h * (1.7f + rnd.nextFloat() * 0.7f);
                f.phase = rnd.nextFloat() * 10f; f.tile = rnd.nextInt(4);
                flames.add(f);
            }
        }
        for (int i = 0; i < 16 && !flames.isEmpty(); i++) {
            Flame f = flames.get(rnd.nextInt(flames.size()));
            Spark s = new Spark();
            s.x = f.x; s.y = f.y + 0.1; s.z = f.z; s.dx = (rnd.nextFloat() - 0.5f) * 0.5f; s.dz = (rnd.nextFloat() - 0.5f) * 0.5f; s.phase = rnd.nextFloat() * 30f;
            sparks.add(s);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide() && tickCount >= LIFE) discard();
    }

    @Override protected void defineSynchedData() {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) { tickCount = tag.getInt("Age"); }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.putInt("Age", tickCount); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean fireImmune() { return true; }
}
