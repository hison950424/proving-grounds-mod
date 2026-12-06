package com.provinggrounds.network;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.function.Supplier;

/**
 * 檔案: PgDist.java
 * 目的: 客戶端分發橋接（取代 1.20.1 DistExecutor.unsafeRunWhenOn），確保雙端安全執行。
 */
public final class PgDist {

    private PgDist() {}

    public static void runClient(Supplier<Runnable> toRun) {
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            toRun.get().run();
        }
    }
}
