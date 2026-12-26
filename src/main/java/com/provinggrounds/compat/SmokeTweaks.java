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
        return isLrtSmoke(e) || (e instanceof com.provinggrounds.item.SmokeCloudEntity c && !c.visualOnly()); // 自製煙團的 tickCount 從 40 起算、getLife＝460，AI 判定直接適用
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
