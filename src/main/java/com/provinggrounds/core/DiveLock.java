package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientDiveData;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * 檔案: DiveLock.java
 * 目的: 計畫書 AN／AO：飛撲與窺探的戰鬥動作鎖定閘門。窺探（AO）中連投擲物也不行。
 *       計畫書 AN：移動方向飛撲滯空期間（不含原地跳趴）禁止開槍、開鏡、換彈、近戰、
 *       使用非投擲道具與補品；投擲物（provinggrounds:throwable 標籤＝lrtactical:throwable）放行；視角不鎖。
 *       不另設計時器：伺服器直接問 ProneManager 的飛撲旗標（計畫書 AM-01）；客戶端問伺服器同步下來的同一個旗標。
 *       落地／入水／攀爬／上載具是即時判斷，當 tick 就解除。
 * 執行者：雙端（互動、攻擊、使用物品事件在這裡攔；開槍／換彈／槍托走 GunCompat 阻擋器；開鏡與按鍵走 mixin）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class DiveLock {

    private DiveLock() {}

    /** 這個實體現在是否被飛撲鎖住。客戶端只認得自己（本地玩家）。 */
    public static boolean locked(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (!p.level().isClientSide) return WallClimb.isPeeking(p) || ProneManager.isMidairDiving(p);
        return p.isLocalPlayer() && (WallClimb.isPeeking(p) || (ClientDiveData.diving() && airborne(p)));
    }

    /** 這個人現在能不能用這件東西：只有飛撲中的投擲物放行，窺探中一律不行。 */
    public static boolean allows(Entity e, ItemStack stack) {
        return !WallClimb.isPeeking(e) && throwable(stack);
    }

    /** 還在空中（接觸地面／入水／攀爬／上載具／滑翔都算結束）。 */
    public static boolean airborne(LivingEntity e) {
        return !(e.onGround() || e.isInWater() || e.onClimbable() || e.isPassenger() || e.isFallFlying());
    }

    /** 飛撲中放行的投擲物。 */
    public static boolean throwable(ItemStack stack) {
        return !stack.isEmpty() && stack.is(HotbarRules.THROWABLE);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!locked(event.getEntity()) || allows(event.getEntity(), event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!locked(event.getEntity()) || allows(event.getEntity(), event.getItemStack())) return;
        event.setUseItem(Event.Result.DENY); // 手上的道具不能用在方塊上
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (locked(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (locked(event.getEntity())) event.setCanceled(true); // 近戰
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (locked(event.getEntity()) && !allows(event.getEntity(), event.getItem())) event.setCanceled(true); // 補品讀條等
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseTick(LivingEntityUseItemEvent.Tick event) {
        if (!locked(event.getEntity()) || allows(event.getEntity(), event.getItem())) return;
        event.getEntity().stopUsingItem();
        event.setCanceled(true);
    }
}
