package com.provinggrounds.modes.br;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: PickupSound.java
 * 目的: 0.68.3：開背包或箱子不再有聲音；只有真的拿到東西（撿取、從地上或箱子拿）才播原版的撿取聲。
 *   容器點擊用前後的物品總數比較（count），拿到變多就播；同一 tick 只播一次。
 */
public final class PickupSound {

    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    private PickupSound() {}

    /** 身上（快捷欄＋背包）物品總數。 */
    public static int count(ServerPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) n += inv.getItem(i).getCount();
        return n;
    }

    public static void play(ServerPlayer p) {
        long now = p.serverLevel().getGameTime();
        Long last = LAST.put(p.getUUID(), now);
        if (last != null && last == now) return;
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS,
            0.2f, (p.getRandom().nextFloat() - p.getRandom().nextFloat()) * 1.4f + 2.0f);
    }

    public static void forget(UUID id) { LAST.remove(id); }
}
