package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: GunDatapackEvents.java
 * 目的: 註冊 JSON 武器／配件重載監聽器，並在玩家登入或 /reload 時主動同步定義給客戶端。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GunDatapackEvents {

    private GunDatapackEvents() {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(GunJsonReloadListeners.createAttachmentLoader());
        event.addListener(GunJsonReloadListeners.createWeaponLoader());
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) {
            GunDefinitionRegistry.syncToPlayer(event.getPlayer());
        } else {
            GunDefinitionRegistry.syncToAll(event.getPlayerList().getServer());
        }
    }
}
