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
    public static final int GRENADE_DRAW = 10, GRENADE_PUT = 8, ITEM_DRAW = 8, ITEM_PUT = 4;

    /** 每位玩家的切換狀態：上一 tick 拿的、正在收起的物品（shown）與收起結束時間（phaseEnd）。 */
    private static final class State {
        int slot; ItemStack stack = ItemStack.EMPTY; ItemStack shown = ItemStack.EMPTY; long phaseEnd;
    }
    /** 手榴彈的伺服器端「還不能用」時間（遊戲 tick）。第一人稱動畫交給 TaCZ，不再用原版物品冷卻（會出現冷卻遮罩）。 */
    private static final Map<UUID, Long> GRENADE_READY = new ConcurrentHashMap<>();

    public static void lockGrenade(net.minecraft.world.entity.player.Player p, int ticks) { GRENADE_READY.put(p.getUUID(), p.tickCount + (long) ticks); }

    public static boolean grenadeLocked(net.minecraft.world.entity.player.Player p) {
        Long r = GRENADE_READY.get(p.getUUID());
        return r != null && p.tickCount < r;
    }

    /**
     * 槍的伺服器端「舊物品還沒收完」時間（0.83.3）：TaCZ 的取槍時間從切換當下就開始算，但我們要先把舊的非槍物品（手榴彈 8、其他 4 tick）收完，
     * 這段期間槍不能開火、換彈、揮擊、開鏡（由 DiveLock.weaponsLocked → GunCompat 阻擋器與開鏡 mixin 套用）。
     */
    private static final Map<UUID, Long> GUN_READY = new ConcurrentHashMap<>();

    public static boolean gunPutting(net.minecraft.world.entity.player.Player p) {
        if (!HotbarRules.isGun(p.getMainHandItem())) return false;
        Long r = GUN_READY.get(p.getUUID());
        return r != null && p.tickCount < r;
    }

    private static final Map<UUID, State> LAST = new ConcurrentHashMap<>();

    private EquipLock() {}

    /** 這個物品是不是不受本規則管（槍與近戰刀各自有動畫與等待）。 */
    public static boolean exempt(ItemStack s) {
        return s.isEmpty() || HotbarRules.isGun(s) || s.is(GunCompat.MELEE) || GunCompat.isLrtacticalMelee(s);
    }

    /** 取出完成前要鎖住左右鍵的物品：除了空手與槍（槍照 TaCZ 自己的取槍時間，它在伺服器端就不准開火）之外全部，含近戰刀。 */
    public static boolean lockable(ItemStack s) {
        return !s.isEmpty() && !HotbarRules.isGun(s);
    }

    /** 有自己的 TaCZ 動畫（取出／收起時間比照手榴彈）的物品。 */
    public static boolean tacz(ItemStack s) {
        return s.getItem() instanceof GrenadeItem || s.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem
            || s.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem || s.getItem() instanceof com.provinggrounds.item.RopeLadderItem;
    }

    public static int putAway(ItemStack old) {
        if (exempt(old)) return 0; // 空手、槍、刀都不另外等
        return tacz(old) ? GRENADE_PUT : ITEM_PUT;
    }

    public static int draw(ItemStack now) {
        return tacz(now) ? GRENADE_DRAW : ITEM_DRAW;
    }

    /** 鎖定的剩餘 tick（只看冷卻，給客戶端與 AI 用）。 */
    public static boolean locked(net.minecraft.world.entity.player.Player p) {
        ItemStack h = p.getMainHandItem();
        if (h.getItem() instanceof GrenadeItem) return grenadeLocked(p);
        return lockable(h) && p.getCooldowns().isOnCooldown(h.getItem());
    }

    /**
     * 切換流程（與客戶端 ClientEquipAnim 同一套）：切換快捷欄後，先**強制播完**「收起目前顯示的物品」，收完才看當下選的是哪一格、
     * 再取出那一格。收起期間再切格不重算收起時間，只更新要取出的物品；所以新物品的鎖定＝收起剩餘時間＋取出時間。
     */
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p)) return;
        update(p);
    }

    /**
     * 立刻處理切換（0.81.4 修漏洞）：切換快捷欄的封包與右鍵／左鍵封包常在同一個 tick 處理，
     * 但原本要等這一 tick 的玩家 tick 結尾才加鎖，那一下的點擊會直接穿過去。所以每個互動事件開頭都先呼叫這裡。
     */
    public static void update(ServerPlayer p) {
        ItemStack now = p.getMainHandItem();
        long tick = p.tickCount;
        State st = LAST.computeIfAbsent(p.getUUID(), k -> { State n = new State(); n.slot = p.getInventory().selected; n.stack = now.copy(); n.shown = now.copy(); return n; });
        boolean switched = st.slot != p.getInventory().selected
            || (!st.stack.isEmpty() && !now.isEmpty() && !ItemStack.isSameItem(st.stack, now));
        if (switched) {
            if (tick >= st.phaseEnd) { // 目前沒有收起流程：開始收起剛才顯示的物品
                st.shown = st.stack.copy();
                st.phaseEnd = tick + putAway(st.shown);
            }
            if (!p.isCreative() && HotbarRules.isGun(now) && st.phaseEnd > tick) GUN_READY.put(p.getUUID(), st.phaseEnd);
            if (!p.isCreative() && lockable(now) && !(st.shown.isEmpty() && now.isEmpty())) {
                int lock = (int) Math.max(0, st.phaseEnd - tick) + draw(now);
                if (now.getItem() instanceof GrenadeItem) lockGrenade(p, lock); else p.getCooldowns().addCooldown(now.getItem(), lock);
            }
        }
        st.slot = p.getInventory().selected;
        st.stack = now.copy();
    }

    /** 唯讀：有還沒處理的切換（給網路執行緒上的封包檢查用，不改任何狀態）。 */
    public static boolean pendingSwitch(net.minecraft.world.entity.player.Player p) {
        State st = LAST.get(p.getUUID());
        if (st == null || p.isCreative()) return false;
        ItemStack now = p.getMainHandItem();
        boolean switched = st.slot != p.getInventory().selected
            || (!st.stack.isEmpty() && !now.isEmpty() && !ItemStack.isSameItem(st.stack, now));
        return switched && (lockable(now) || (HotbarRules.isGun(now) && st.phaseEnd > p.tickCount));
    }

    /** 這個玩家現在不能用左右鍵（已鎖定，或剛切換還沒來得及加鎖）。 */
    public static boolean blocked(net.minecraft.world.entity.player.Player p) {
        return locked(p) || pendingSwitch(p);
    }

    /**
     * 死亡／重生：清掉這個玩家的鎖定與切換狀態。這些時間都是用 player.tickCount 算的，重生後會是全新的 ServerPlayer、tickCount 從 0 重算，
     * 舊的「還不能用到第 N tick」會一直留著（N＝上一世的存活 tick，可能幾千），重生後手榴彈就長時間被鎖住。
     */
    private static void clear(java.util.UUID id) {
        LAST.remove(id);
        GRENADE_READY.remove(id);
        GUN_READY.remove(id);
    }

    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) clear(p.getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        clear(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone e) {
        clear(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        LAST.remove(e.getEntity().getUUID());
        GRENADE_READY.remove(e.getEntity().getUUID());
        GUN_READY.remove(e.getEntity().getUUID());
    }

    /** 左鍵打人、打方塊：取出完成前不行（槍與刀、空手除外）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) update(sp);
        if (locked(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        if (e.getEntity() instanceof ServerPlayer sp) update(sp);
        if (locked(e.getEntity())) e.setCanceled(true);
    }

    /** 右鍵：空中使用、對方塊使用、對實體使用（原版冷卻也會擋，這裡是同一 tick 切換的保險）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (e.getEntity() instanceof ServerPlayer sp) update(sp);
        if (locked(e.getEntity())) { e.setCanceled(true); e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getEntity() instanceof ServerPlayer sp) update(sp);
        if (locked(e.getEntity()) && lockable(e.getItemStack())) { e.setCanceled(true); e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract e) {
        if (e.getEntity() instanceof ServerPlayer sp) update(sp);
        if (locked(e.getEntity()) && lockable(e.getItemStack())) { e.setCanceled(true); e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL); }
    }

    /** 開始吃喝、讀條、舉盾等持續使用（醫療品與電池走這條）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseStart(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Start e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            update(sp);
            if (locked(sp) && lockable(e.getItem())) e.setCanceled(true);
        }
    }
}
