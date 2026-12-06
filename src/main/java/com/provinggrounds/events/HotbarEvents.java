package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: HotbarEvents.java
 * 目的: 快捷欄規則（計畫書 B2）的 Forge 事件入口：
 *   - 地面撿取：取消原版撿取，改用 HotbarRules.insert 照規則放（放不下的留在地上）
 *   - F 鍵（不開畫面時）交換主手與副手：會讓槍進副手、或讓不對的物品進專用格時取消
 *   - 每半秒整理一次（/give、關閉畫面時游標上的物品被塞回背包等其他入口的保險）
 *   容器畫面內的點擊由 ContainerMenuMixin 處理。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class HotbarEvents {

    private HotbarEvents() {}

    // 優先度要比 BREvents.onPickup（HIGH，處理復活牌與倒地）低：被它取消的撿取不會再進來，復活牌不會被放進背包
    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer p) || !HotbarRules.active(p)) return;
        event.setCanPickup(net.minecraft.util.TriState.FALSE);
        HotbarRules.pickup(p, event.getItemEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSwapHands(LivingSwapItemsEvent.Hands event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !HotbarRules.active(p)) return;
        int selected = p.getInventory().getSelectedSlot();
        if (!HotbarRules.allowedAt(p, HotbarRules.OFFHAND, event.getItemSwappedToOffHand())
                || !HotbarRules.allowedAt(p, selected, event.getItemSwappedToMainHand())) {
            event.setCanceled(true);
            HotbarRules.message(p, "這個物品不能換到副手／這一格");
        }
    }

    @SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        HotbarRules.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!HotbarRules.active(p)) {
            com.provinggrounds.core.PendingWheelSwitchManager.clearServer(p);
            HotbarRules.forgetRefill(p.getUUID());
            return;
        }
        com.provinggrounds.core.PendingWheelSwitchManager.tickServer(p); // AU-02：須於 autoRefill 前執行，確保用完歸零時直接替換目標物
        HotbarRules.autoRefill(p); // 每 tick：第 4、5 格用完自動補（要即時）
        HotbarRules.normalize(p);  // 每 tick 即時清理（防止 原生槍械 卸彈／改裝塞進專用格或鎖定背包格）
    }
}
