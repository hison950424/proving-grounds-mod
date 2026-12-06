package com.provinggrounds.compat;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.item.PgThrowableEntity;
import net.minecraft.world.entity.Entity;

/**
 * 檔案: SmokeTweaks.java
 * 目的: 調整原生 M18 煙幕彈參數（雙端）：丟出 fuse_seconds 秒後引爆、濃煙持續時間與加大半徑。
 */
public final class SmokeTweaks {

    public static final int RELEASE_TICK = 10;
    private static final double BASE_RADIUS = 4.5;
    private static final int BASE_DURATION_TICKS = 160;

    private SmokeTweaks() {}

    public static boolean isSmoke(Entity e) {
        return PgThrowableEntity.isSmokeProjectile(e);
    }

    private static double config(java.util.function.Supplier<Double> value, double fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static int fuseTicks() {
        return Math.max(2, (int) Math.round(config(() -> PGConfig.SERVER.smokeFuseSeconds.get(), 0.5) * 20));
    }

    public static double extraRadius() {
        return config(() -> PGConfig.SERVER.smokeExtraRadius.get(), 2.0);
    }

    /** 加大後的濃煙半徑。 */
    public static double radius() {
        return BASE_RADIUS + extraRadius();
    }

    /** 濃煙持續 tick 數（含 extraSeconds 設定）。 */
    public static int smokeDurationTicks() {
        return BASE_DURATION_TICKS + Math.max(0, (int) Math.round(config(() -> PGConfig.SERVER.smokeExtraSeconds.get(), 3.0) * 20));
    }
}
