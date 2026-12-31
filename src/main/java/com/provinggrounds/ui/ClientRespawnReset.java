package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientRespawnReset.java（只在客戶端）
 * 目的: 重生或進入世界時換成新的 LocalPlayer（tickCount 從 0 開始），把用 tickCount 算時間的客戶端狀態清掉
 *   （手榴彈手臂／舉起動畫、切換物品流程、投擲物放開右鍵鎖），否則舊的時間比新 tickCount 大，手榴彈會被判「還不能用」很久。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRespawnReset {
    private ClientRespawnReset() {}

    @SubscribeEvent
    public static void onClone(ClientPlayerNetworkEvent.Clone e) { reset(); }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn e) { reset(); }

    private static void reset() {
        ClientEquipAnim.reset();
        ClientGrenadeHand.reset();
        ClientGrenadeRelease.reset();
        ClientZipline.reset();
        DeltaBar.resetAll();
    }
}
