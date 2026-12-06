package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

/**
 * 檔案: GunDatapackEvents.java
 * 目的: 註冊 JSON 武器／配件重載監聽器，並在玩家登入或 /reload 時主動同步定義給客戶端。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GunDatapackEvents {

    private GunDatapackEvents() {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "attachments"),
            GunJsonReloadListeners.createAttachmentLoader());
        event.addListener(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "weapons"),
            GunJsonReloadListeners.createWeaponLoader());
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
