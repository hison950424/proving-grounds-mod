package com.provinggrounds.item;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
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
    /** 比落點高多少以內還算同一平面（超過就是高處，不燒）。 */
    public static final double MAX_RISE = IncendiaryZones.MAX_RISE;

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

    /** 客戶端：第一次畫之前在地形上撒火焰（依實體 id 固定亂數，所以每個人看到的位置一樣）。 */
    public void build() {
        if (built) return;
        built = true;
        var rnd = new java.util.Random(getId() * 7919L + 13);
        Vec3 c = position();
        for (int i = 0; i < 110; i++) {
            double q = Math.sqrt(rnd.nextDouble()), th = rnd.nextDouble() * Math.PI * 2;
            double x = c.x + Math.cos(th) * q * RADIUS, z = c.z + Math.sin(th) * q * RADIUS;
            Double gy = groundY(x, z, c.y);
            if (gy == null || gy > c.y + MAX_RISE) continue; // 只往低處燒，不往高處燒
            Vec3 p = new Vec3(x, gy + 0.3, z);
            var hit = level().clip(new ClipContext(c.add(0, 0.4, 0), p, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(p) > 0.5) continue; // 牆擋住的地方不生火
            Flame f = new Flame();
            f.x = x; f.y = gy; f.z = z; f.q = (float) q;
            f.h = (0.5f - 0.2f * (float) q) * (0.85f + rnd.nextFloat() * 0.15f); // 中心 0.5、外圈 0.3，最高不超過 0.5
            f.w = f.h * (1.1f + rnd.nextFloat() * 0.5f);
            f.phase = rnd.nextFloat() * 10f; f.tile = rnd.nextInt(4);
            flames.add(f);
        }
        for (int i = 0; i < 16 && !flames.isEmpty(); i++) {
            Flame f = flames.get(rnd.nextInt(flames.size()));
            Spark s = new Spark();
            s.x = f.x; s.y = f.y + 0.1; s.z = f.z; s.dx = (rnd.nextFloat() - 0.5f) * 0.5f; s.dz = (rnd.nextFloat() - 0.5f) * 0.5f; s.phase = rnd.nextFloat() * 30f;
            sparks.add(s);
        }
    }

    /** 這一欄（x,z）附近的地面頂面高度；找不到回傳 null。 */
    private Double groundY(double x, double z, double cy) {
        for (int dy = 2; dy >= -3; dy--) {
            BlockPos below = BlockPos.containing(x, cy + dy - 0.05, z);
            var shape = level().getBlockState(below).getCollisionShape(level(), below);
            if (!shape.isEmpty() && level().getBlockState(below.above()).getCollisionShape(level(), below.above()).isEmpty()) return below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
        }
        return null;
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
