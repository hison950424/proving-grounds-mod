package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.item.GrenadeItem;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: EquipLock.java（計畫書 47 第 6 節）
 * 目的: 手持物品的「收起舊的、取出新的」要花時間，期間新物品不能用（玩家與 AI 一樣）。
 *   做法：伺服器偵測到快捷欄切換（或手上物品直接換成另一種），就用原版「物品冷卻」把新物品鎖住——
 *   冷卻已由原版同步給客戶端，右鍵使用、放方塊、吃喝全部沿用原版擋法，AI 走同一套；左鍵攻擊另外在這裡擋。
 *   時間（tick）：手榴彈取 10／收 5；其他非槍物品取 8／收 4；空手不加；槍與近戰刀照 TaCZ／lrtactical 原本的時間，不另加。
 *   創造模式沒有取出／收起冷卻。空格換空格不鎖。全模式、全時段都套用（倒地也不例外）。
 */
@Mod.EventBusSubscriber(modid = com.provinggrounds.ProvingGroundsMod.MOD_ID)
public final class EquipLock {
    public static final int GRENADE_DRAW = 10, GRENADE_PUT = 5, ITEM_DRAW = 8, ITEM_PUT = 4;

    private record Last(int slot, ItemStack stack) {}
    private static final Map<UUID, Last> LAST = new ConcurrentHashMap<>();

    private EquipLock() {}

    /** 這個物品是不是不受本規則管（槍與近戰刀各自有動畫與等待）。 */
    public static boolean exempt(ItemStack s) {
        return s.isEmpty() || HotbarRules.isGun(s) || s.is(GunCompat.MELEE) || GunCompat.isLrtacticalMelee(s);
    }

    public static int putAway(ItemStack old) {
        if (exempt(old)) return 0; // 空手、槍、刀都不另外等
        return old.getItem() instanceof GrenadeItem ? GRENADE_PUT : ITEM_PUT;
    }

    public static int draw(ItemStack now) {
        return now.getItem() instanceof GrenadeItem ? GRENADE_DRAW : ITEM_DRAW;
    }

    /** 鎖定的剩餘 tick（只看冷卻，給客戶端與 AI 用）。 */
    public static boolean locked(net.minecraft.world.entity.player.Player p) {
        ItemStack h = p.getMainHandItem();
        return !exempt(h) && p.getCooldowns().isOnCooldown(h.getItem());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p)) return;
        ItemStack now = p.getMainHandItem();
        Last last = LAST.get(p.getUUID());
        LAST.put(p.getUUID(), new Last(p.getInventory().selected, now.copy()));
        if (last == null) return;
        boolean switched = last.slot != p.getInventory().selected
            || (!last.stack.isEmpty() && !now.isEmpty() && !ItemStack.isSameItem(last.stack, now));
        if (!switched || e.player.isCreative() || exempt(now) || (last.stack.isEmpty() && now.isEmpty())) return;
        if (!p.getCooldowns().isOnCooldown(now.getItem())) p.getCooldowns().addCooldown(now.getItem(), putAway(last.stack) + draw(now));
    }

    /**
     * 掐雷中（拔銷已完成）切換快捷欄：直接丟出（用當下的高拋／低拋，引信照已燒的時間）。
     * 原版切格只會清掉使用狀態、不會呼叫 releaseUsing，所以要在 tick 開頭（使用狀態被清掉之前）自己放。拔銷未完成就切換＝取消。
     */
    @SubscribeEvent
    public static void onTickStartThrow(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !(e.player instanceof ServerPlayer p) || !p.isUsingItem()) return;
        ItemStack use = p.getUseItem();
        if (!(use.getItem() instanceof GrenadeItem g) || ItemStack.isSameItem(p.getItemInHand(p.getUsedItemHand()), use)) return;
        int left = p.getUseItemRemainingTicks();
        if (use.getUseDuration() - left >= g.prepareTicks()) g.releaseUsing(use, p.level(), p, left);
        p.stopUsingItem();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        LAST.remove(e.getEntity().getUUID());
    }

    /** 左鍵打人、打方塊：取出完成前不行（槍與刀、空手除外）。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent e) {
        if (locked(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        if (locked(e.getEntity())) e.setCanceled(true);
    }
}
