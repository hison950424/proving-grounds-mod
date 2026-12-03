package com.provinggrounds.special;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: EntityScaleManager.java
 * 目的: 體型與大頭倍率的唯一數據源（計畫書 V-01～V-03）。
 *   bodyScale：巨大化 30、縮小化 1/30、正常 1，碰撞箱／眼高（Plan15Specials.onSize）、模型渲染、子彈判定全讀這裡。
 *   headScale：大頭模式 3 倍；客戶端模型放大與伺服器爆頭判定框共用同一個數字，身體走路碰撞箱不變。
 *   也負責體型恢復時卡在方塊裡的安全推擠與 1 秒（20 tick）窒息免疫。
 */
public final class EntityScaleManager {

    public static final float GIANT = 30f, SHRINK = 1f / 30f, NORMAL = 1f;
    public static final float BIG_HEAD = 3f;
    /** 頭部標準半寬 0.25；每多 1 倍頭，爆頭判定框每邊多 0.125 格（3 倍 → 0.25，和舊數值一致）。 */
    private static final double HEAD_EXTRA_PER_SCALE = 0.125;
    public static final int UNSTUCK_RADIUS = 3, UNSTUCK_UP = 2, IN_WALL_IMMUNE_TICKS = 20;

    private static final Map<UUID, Long> IMMUNE_UNTIL = new ConcurrentHashMap<>();

    private EntityScaleManager() {}

    /** 整體體型倍率（兩端都能問）。 */
    public static float bodyScale(Entity e) {
        return SpecialHooks.scaleOf(e);
    }

    /** 頭部倍率：大頭模式 3，否則 1（兩端都能問）。 */
    public static float headScale(Entity e) {
        if (SpecialHooks.hasFlag(e, PlanGSpecials.FLAG_BIG_HEAD)) return BIG_HEAD;
        return e instanceof LivingEntity l && !l.level().isClientSide && l.hasEffect(SpecialRegistry.BIG_HEAD.get()) ? BIG_HEAD : NORMAL;
    }

    /** 爆頭判定框每邊額外加寬的格數。 */
    public static double headExtra(Entity e) {
        return (headScale(e) - 1f) * HEAD_EXTRA_PER_SCALE;
    }

    /** 站得下一個正常大小（0.6×1.8）的人。 */
    public static boolean standsAt(ServerLevel level, Vec3 at) {
        return level.noCollision((Entity) null, new AABB(at.x - 0.3, at.y + 0.01, at.z - 0.3, at.x + 0.3, at.y + 1.8, at.z + 0.3));
    }

    /** 以 from 為中心半徑 3 格、往上 2 格找最近站得下的位置；找不到回傳 null。 */
    @Nullable
    public static Vec3 findSafeSpot(ServerLevel level, Vec3 from) {
        BlockPos base = BlockPos.containing(from);
        Vec3 best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = 0; dy <= UNSTUCK_UP; dy++) {
            for (int dx = -UNSTUCK_RADIUS; dx <= UNSTUCK_RADIUS; dx++) {
                for (int dz = -UNSTUCK_RADIUS; dz <= UNSTUCK_RADIUS; dz++) {
                    Vec3 at = new Vec3(base.getX() + 0.5 + dx, base.getY() + dy, base.getZ() + 0.5 + dz);
                    double d = at.distanceToSqr(from);
                    if (d >= bestD || !standsAt(level, at)) continue;
                    best = at;
                    bestD = d;
                }
            }
        }
        return best;
    }

    public static void grantInWallImmunity(Entity e) {
        IMMUNE_UNTIL.put(e.getUUID(), e.level().getGameTime() + IN_WALL_IMMUNE_TICKS);
    }

    public static boolean inWallImmune(Entity e) {
        Long until = IMMUNE_UNTIL.get(e.getUUID());
        if (until == null) return false;
        if (e.level().getGameTime() > until) {
            IMMUNE_UNTIL.remove(e.getUUID());
            return false;
        }
        return true;
    }

    public static void clear(UUID id) { IMMUNE_UNTIL.remove(id); }

    public static void clearAll() { IMMUNE_UNTIL.clear(); }
}
