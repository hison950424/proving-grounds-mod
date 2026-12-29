package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientDiveData;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: DiveLock.java
 * 目的: 計畫書 AN／AO／AP：飛撲、窺探、翻爬與衝刺的戰鬥動作鎖定閘門。三層：
 *       locked        ＝全部動作（飛撲滯空、窺探），道具也鎖。
 *       weaponsLocked ＝武器（開槍、開鏡、換彈、揮擊）：locked＋翻爬中＋飛撲落地後 5 tick（AP-09）＋翻爬／窺探衝刺滯空（AP-10，落地當 tick 解除）。
 *       fireLocked    ＝開火與揮擊：weaponsLocked＋團隊死鬥重生區保護中（AP-08，可以開鏡）。
 *       手上拿著特殊道具（SpecialPreviewManager）也算 weaponsLocked，但不算 maneuvering（收起後武器立刻能用，不重播舉槍）。
 *       另提供飛撲與衝刺滯空的水平速度上限 13 格／秒（AP-11，由 DashSpeedCapMixin 套在移動上）。
 *       窺探（AO）中連投擲物也不行。
 *       計畫書 AN：移動方向飛撲滯空期間（不含原地跳趴）禁止開槍、開鏡、換彈、近戰、
 *       使用非投擲道具與補品；投擲物（provinggrounds:throwable 標籤）放行；視角不鎖。
 *       不另設計時器：伺服器直接問 ProneManager 的飛撲旗標（計畫書 AM-01）；客戶端問伺服器同步下來的同一個旗標。
 *       落地／入水／攀爬／上載具是即時判斷，當 tick 就解除。
 * 執行者：雙端（互動、攻擊、使用物品事件在這裡攔；開槍／換彈／槍托走 GunCompat 阻擋器；開鏡與按鍵走 mixin）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class DiveLock {

    /** AP-09：飛撲碰地後的武器冷卻（tick）。 */
    public static final int LAND_COOLDOWN = 0; // 0.63.1：原 5 tick 減半成 2；0.89.5 改為 0（落地即可拿槍，空中仍鎖）
    /** AT-05：平地飛撲 3.5 格校準水平速度上限（取代舊版 13 格／秒）。 */
    public static final double MAX_HORIZONTAL = WallMovementMath.DIVE_HORIZ_SPEED;
    /** 衝刺剛開始的幾 tick 不看接地旗標（可能還是舊值）。 */
    private static final int DASH_GRACE = 2;
    /** 保險：一直碰不到地也最多鎖這麼久。 */
    private static final int DASH_MAX = 200;

    // 伺服器：用伺服器 tick；客戶端：用自己的 tick 計數。網路執行緒也會讀。
    private static final Map<UUID, Integer> LAND_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> DASH_SINCE = new ConcurrentHashMap<>();
    private static volatile int clientTick;
    private static volatile int clientLandUntil;
    private static volatile int clientDashSince = -1;

    private DiveLock() {}

    private static boolean local(Player p) { return p.level().isClientSide() && p.isLocalPlayer(); }

    /** AP-09：飛撲結束且碰地。 */
    public static void startLandCooldown(Player p) {
        if (!p.level().isClientSide()) {
            var srv = p.getServer();
            if (srv != null) LAND_UNTIL.put(p.getUUID(), srv.getTickCount() + LAND_COOLDOWN);
        } else if (p.isLocalPlayer()) {
            clientLandUntil = clientTick + LAND_COOLDOWN;
        }
    }

    /** AP-10：翻爬取消／窺探脫離的衝刺開始（落地前不能用武器）。 */
    public static void startDash(Player p) {
        if (!p.level().isClientSide()) {
            var srv = p.getServer();
            if (srv != null) DASH_SINCE.put(p.getUUID(), srv.getTickCount());
        } else if (p.isLocalPlayer()) {
            clientDashSince = clientTick;
        }
    }

    private static boolean cooling(Player p) {
        if (p.level().isClientSide()) {
            // 伺服器同步的飛撲旗標還在、人已經碰地：客戶端控制器下一 tick 才會開始倒數，中間不能漏
            return p.isLocalPlayer() && p.isAlive() && (clientTick < clientLandUntil || (ClientDiveData.diving() && p.onGround()));
        }
        if (ProneManager.divePendingLanding(p)) return true;
        Integer until = LAND_UNTIL.get(p.getUUID());
        var srv = p.getServer();
        return until != null && srv != null && srv.getTickCount() < until;
    }

    /** 翻爬／窺探衝刺滯空中。碰地（或入水、抓梯子、上載具）的當下就回傳 false。 */
    public static boolean dashing(Player p) {
        boolean client = p.level().isClientSide();
        if (client && !p.isLocalPlayer()) return false;
        Integer since = client ? (clientDashSince < 0 ? null : Integer.valueOf(clientDashSince)) : DASH_SINCE.get(p.getUUID());
        var srv = client ? null : p.getServer();
        if (since == null || (!client && srv == null)) return false;
        int age = (client ? clientTick : srv.getTickCount()) - since;
        if (!p.isAlive() || p.isSpectator() || age > DASH_MAX || (age >= DASH_GRACE && !airborne(p))) {
            if (client) clientDashSince = -1; else DASH_SINCE.remove(p.getUUID());
            return false;
        }
        return true;
    }

    /** 死亡、重生、登出、切模式：清掉冷卻與衝刺鎖。 */
    public static void clear(UUID id) {
        LAND_UNTIL.remove(id);
        DASH_SINCE.remove(id);
    }

    /** 對局開始／重置。 */
    public static void clearAll() {
        LAND_UNTIL.clear();
        DASH_SINCE.clear();
    }

    public static void clearClient() {
        clientLandUntil = 0;
        clientDashSince = -1;
        clientRetracting = false;
    }

    public static boolean weaponsLocked(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (p.level().isClientSide() && !p.isLocalPlayer()) return false;
        if (p.level().isClientSide() && clientRetracting) return true; // 身法收尾：雙手收出畫面、槍還沒舉起
        if (p.level().isClientSide() ? com.provinggrounds.ui.ClientEquipAnim.gunPutting(p) : EquipLock.gunPutting(p)) return true; // 換槍時舊的非槍物品還沒收完（0.83.3）
        return maneuvering(p) || com.provinggrounds.special.SpecialPreviewManager.isPreviewing(p); // 手上拿著特殊道具
    }

    private static volatile boolean clientRetracting;

    /** 只在客戶端：飛撲收尾「先收手再舉槍」期間同樣不能開火、開鏡（由 ClientWallClimb 設定）。 */
    public static void setClientRetracting(boolean on) { clientRetracting = on; }

    /** 正在做身法（滑牆、窺探、攀爬、蹬牆跳、飛撲與其收尾）：武器收起。不含特殊道具預瞄。 */
    public static boolean maneuvering(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (p.level().isClientSide() && !p.isLocalPlayer()) return false;
        return locked(p) || WallClimb.isClimbing(p) || WallClimb.isJumpPushing(p) || cooling(p) || dashing(p);
    }

    /** 開火與揮擊鎖定（目前與 weaponsLocked 相同；呼叫端語意分開，方便日後各自調整）。 */
    public static boolean fireLocked(@Nullable Entity e) {
        return weaponsLocked(e);
    }

    /** AP-11：這個人現在要不要受水平速度上限（飛撲滯空或衝刺滯空）。 */
    public static boolean speedCapped(Player p) {
        if (dashing(p)) return true;
        if (p.level().isClientSide()) return p.isLocalPlayer() && ClientDiveData.diving() && airborne(p);
        return ProneManager.isMidairDiving(p);
    }

    /** 水平分量超過上限就照原方向等比例縮小。 */
    public static Vec3 capHorizontal(Vec3 v) {
        double h = Math.hypot(v.x, v.z);
        if (h <= MAX_HORIZONTAL || h < 1.0e-9) return v;
        double k = MAX_HORIZONTAL / h;
        return new Vec3(v.x * k, v.y, v.z * k);
    }

    @Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = net.minecraftforge.api.distmarker.Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {}

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase == TickEvent.Phase.START) clientTick++;
        }
    }

    /** 落地當 tick 就把衝刺鎖拿掉（避免落地後又跳起來時還算在衝刺）。 */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        dashing(event.player);
        // 身法結束後客戶端會叫 TACZ 重新舉槍：伺服器不要把「收起上一把槍」的時間也算進等待
        if (event.player instanceof net.minecraft.server.level.ServerPlayer sp && maneuvering(sp)
            && com.provinggrounds.compat.GunCompat.holdsGun(sp)) {
            com.provinggrounds.compat.TaczRedraw.expect(sp, 1500L);
        }
    }

    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) clear(p.getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onGameMode(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangeGameModeEvent event) {
        clear(event.getEntity().getUUID());
    }

    /** 這個實體現在是否被飛撲鎖住。客戶端只認得自己（本地玩家）。 */
    public static boolean locked(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (Zipline.isRiding(p)) return true; // 掛在滑索上：雙手舉過頭，視為空手（第 26 批）
        if (!p.level().isClientSide()) return WallClimb.isPeeking(p) || ProneManager.isMidairDiving(p);
        return p.isLocalPlayer() && (WallClimb.isPeeking(p) || (ClientDiveData.diving() && airborne(p)));
    }

    /** 這個人現在能不能用這件東西：只有飛撲中的投擲物放行，窺探中一律不行。 */
    public static boolean allows(Entity e, ItemStack stack) {
        return !WallClimb.isPeeking(e) && !Zipline.isRiding(e) && throwable(stack);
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
        boolean blocked = (locked(event.getEntity()) && !allows(event.getEntity(), event.getItemStack()))
            || (com.provinggrounds.compat.GunCompat.isLrtacticalMelee(event.getEntity().getMainHandItem()) && fireLocked(event.getEntity()));
        if (!blocked) return;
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
        if (weaponsLocked(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (fireLocked(event.getEntity())) event.setCanceled(true); // 近戰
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
