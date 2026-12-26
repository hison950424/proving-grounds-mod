package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;

/**
 * 檔案: SmokeTweaks.java
 * 目的: 調整 lrtactical 煙幕彈（雙端，只用反射與類別名稱）：丟出 fuse_seconds 秒就引爆、濃煙多持續幾秒、半徑加大。
 *   模組固定在實體第 40 tick 開始冒煙，所以生成時把實體的 tick 數往前撥；持續時間改實體的存活上限；
 *   加大的半徑由客戶端補粒子（ClientSmoke），AI 的視線判定也用同一個半徑。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class SmokeTweaks {

    /** 模組開始冒煙的實體 tick。 */
    public static final int RELEASE_TICK = 40;
    /** 原本的濃煙半徑（AI 判定用）。 */
    private static final double BASE_RADIUS = 4.0;

    private static Field life;
    private static boolean lifeFailed;

    private SmokeTweaks() {}

    public static boolean isSmoke(Entity e) {
        return isLrtSmoke(e) || e instanceof com.provinggrounds.item.SmokeCloudEntity; // 自製煙團的 tickCount 從 40 起算、getLife＝460，AI 判定直接適用
    }

    /** 只有 lrtactical 的煙幕彈（要調引信、壽命、補粒子的那種）。 */
    public static boolean isLrtSmoke(Entity e) {
        return "me.xjqsh.lrtactical.entity.SmokeGrenadeEntity".equals(e.getClass().getName());
    }

    private static double config(java.util.function.Supplier<Double> value, double fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static int fuseTicks() {
        return (int) Math.round(config(() -> PGConfig.SERVER.smokeFuseSeconds.get(), 0.5) * 20);
    }

    public static double extraRadius() {
        return config(() -> PGConfig.SERVER.smokeExtraRadius.get(), 2.0);
    }

    /** 這團煙實際的判定半徑：特殊道具煙幕彈用自己的半徑，其餘（lrtactical 與自製煙霧彈）照原本的固定值。 */
    public static double radiusOf(Entity e) {
        return e instanceof com.provinggrounds.item.SmokeCloudEntity c && c.special() ? c.radius() : radius();
    }

    /** 場上可能出現的最大煙半徑（搜尋範圍用）。 */
    public static double maxRadius() {
        double sp = 8.0;
        try { sp = com.provinggrounds.special.SpecialConfig.get().smokeRadius.get(); } catch (RuntimeException ignored) { }
        return Math.max(radius(), sp);
    }

    /** from 到 to 的視線有沒有穿過已經冒煙的煙團（球形，中心在實體上方 1.5 格）；AI 以外的偵察用。 */
    public static boolean segmentThroughSmoke(net.minecraft.world.level.Level level, net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(from, to).inflate(maxRadius() + 1);
        for (Entity s : level.getEntities((Entity) null, box, x -> isSmoke(x) && x.tickCount >= RELEASE_TICK)) {
            net.minecraft.world.phys.Vec3 ab = to.subtract(from), c = s.position().add(0, 1.5, 0);
            double len = ab.lengthSqr(), t = len < 1e-6 ? 0 : Math.max(0, Math.min(1, c.subtract(from).dot(ab) / len));
            double r = radiusOf(s);
            if (from.add(ab.scale(t)).distanceToSqr(c) < r * r) return true;
        }
        return false;
    }

    /** 加大後的濃煙半徑。 */
    public static double radius() {
        return BASE_RADIUS + extraRadius();
    }

    /** 這顆煙幕彈的煙還剩幾 tick（讀實體的存活上限）；讀不到回傳 0（當作不可靠）。 */
    public static int remainingTicks(Entity e) {
        try {
            Object max = e.getClass().getMethod("getLife").invoke(e);
            return max instanceof Number n ? Math.max(0, n.intValue() - e.tickCount) : 0;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return 0;
        }
    }

    @SubscribeEvent
    public static void onSpawn(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!isLrtSmoke(e) || e.tickCount > 1) return; // 只處理剛丟出來的
        e.tickCount = Math.max(0, RELEASE_TICK - fuseTicks());
        if (event.getLevel().isClientSide() || lifeFailed) return;
        try {
            if (life == null) {
                life = e.getClass().getSuperclass().getDeclaredField("life");
                life.setAccessible(true);
            }
            int now = life.getInt(e);
            if (now > 0) life.setInt(e, now + (int) Math.round(config(() -> PGConfig.SERVER.smokeExtraSeconds.get(), 3.0) * 20));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            lifeFailed = true;
            ProvingGroundsMod.LOGGER.warn("Smoke duration tweak unavailable: {}", ex.toString());
        }
    }
}
