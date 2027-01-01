package com.provinggrounds.item;

import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: GrenadeMode.java（計畫書 47）
 * 目的: 自製手榴彈的拋法（高拋／低拋）：伺服器按玩家記（不寫進物品 NBT，才能堆疊），沒設定＝高拋（AI 一律高拋）。
 *   同時擋掉拿著手榴彈時的原版左鍵功能（攻擊、破壞方塊），左鍵只用來切換拋法。
 */
@Mod.EventBusSubscriber(modid = com.provinggrounds.ProvingGroundsMod.MOD_ID)
public final class GrenadeMode {
    /** 低拋出手速度為高拋的 65%（原 50%，+30%）。 */
    public static final float LOW_SPEED_FACTOR = com.provinggrounds.core.ThrowPhysics.LOW_FACTOR;

    private static final Set<UUID> LOW = ConcurrentHashMap.newKeySet();

    private GrenadeMode() {}

    public static boolean isLow(Player p) {
        return p != null && LOW.contains(p.getUUID());
    }

    public static void set(Player p, boolean low) {
        if (low) LOW.add(p.getUUID()); else LOW.remove(p.getUUID());
    }

    private static boolean holding(Player p) {
        return p.getMainHandItem().getItem() instanceof GrenadeItem || p.getMainHandItem().getItem() instanceof RopeLadderItem;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        if (holding(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent e) {
        if (holding(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        LOW.remove(e.getEntity().getUUID());
    }
}
