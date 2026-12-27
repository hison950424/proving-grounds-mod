package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.SpecialConfig;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: BlockBudget.java（伺服器）
 * 目的: 全場合計每 tick 生成與破壞方塊的上限（0.88.47，預設 300，設定 [special] block_ops_per_tick）。
 *   道具結構放置（DeployedStructures.placeCells）、道具到期拆除（SpecialWorld.expireSnow）、手榴彈／地雷炸方塊（BlockProtection.mineBlast）
 *   共用同一份額度：每個 tick 開始重設，做事前先 {@link #take} 領額度，領不到的部分排隊到下個 tick，且一律從中心點往外做。
 *   不受限的（需要一次完成）：對局結束的整場清除、穿牆術、單一方塊的耐久打壞。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class BlockBudget {
    private static int left = 300;

    private BlockBudget() {}

    public static int perTick() {
        try { return SpecialConfig.get().blockOpsPerTick.get(); } catch (RuntimeException e) { return 300; }
    }

    /** 領額度：回傳這次可以做幾格（0～want）。 */
    public static int take(int want) {
        int n = Math.max(0, Math.min(want, left));
        left -= n;
        return n;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase == TickEvent.Phase.START) left = perTick();
    }
}
