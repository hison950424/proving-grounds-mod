package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: OffhandEvents.java
 * 目的: 任何時候、所有玩家都不能主動把物品放進副手（計畫書 4 的 A6）。
 *   1. F 鍵（主副手交換）：一律取消。
 *   2. 物品欄裡點副手格、拖曳：SlotMixin 讓副手格 mayPlace 回傳 false。
 *   3. 物品欄裡游標指著格子按 F：ContainerMenuMixin 取消。
 *   4. 其他繞過的方式（創造模式物品欄、指令等）：每 tick 檢查，副手有東西就移回背包（放不下就丟在腳下）。
 *   只有系統能放副手：系統放的物品帶 NBT 標記 SYSTEM_TAG（例如之後的不死圖騰），這種物品不會被移走。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class OffhandEvents {

    /** 系統放進副手的物品帶這個 NBT 標記（布林值 true）。 */
    public static final String SYSTEM_TAG = "pg_system_offhand";

    private OffhandEvents() {}

    /** 系統把物品放進副手（會加上標記，不會被移走）。 */
    public static void setSystemOffhand(ServerPlayer p, ItemStack stack) {
        if (!stack.isEmpty()) com.provinggrounds.data.helper.PgItemDataHelper.setBoolean(stack, SYSTEM_TAG, true);
        p.getInventory().setItem(Inventory.SLOT_OFFHAND, stack);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSwapHands(LivingSwapItemsEvent.Hands event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Inventory inv = p.getInventory();
        ItemStack off = inv.getItem(Inventory.SLOT_OFFHAND);
        if (off.isEmpty() || com.provinggrounds.data.helper.PgItemDataHelper.getBoolean(off, SYSTEM_TAG)) return;
        inv.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        if (!inv.add(off)) com.provinggrounds.core.PgServerCompat.dropItem(p, off, false);
        p.inventoryMenu.broadcastChanges();
    }
}
