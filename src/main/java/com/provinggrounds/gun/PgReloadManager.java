package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialPreviewManager;
import net.minecraft.util.Prediction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: PgReloadManager.java
 * 目的: 計畫書 47-05 戰術換彈 vs 空倉換彈雙軌狀態機：
 *   - 彈匣余彈 > 0 且未滿：戰術換彈（tactical_reload_ticks）。
 *   - 彈匣余彈 == 0：空倉換彈（empty_reload_ticks）。
 *   - 換彈期間切槍、按 Q 拔出特殊道具、攀爬／飛撲或動作鎖定時立即中斷並保留原剩餘彈數（不消耗備彈）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PgReloadManager {

    public record ReloadPlan(boolean allowed, boolean emptyReload, int totalTicks, int neededAmmo) {}

    public record ReloadFillResult(int newAmmo, int consumedReserve) {}

    private record ActiveReload(int slot, String gunId) {}

    private static final Map<UUID, ActiveReload> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveReload> ACTIVE_CYCLE = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> GUN_SLOT = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> MANEUVERED = ConcurrentHashMap.newKeySet();

    private PgReloadManager() {}

    // ── 純邏輯運算（供 JUnit 測試直接驗證雙軌規格） ──────────────────────────

    public static ReloadPlan decideReload(int currentAmmo, int maxMagazine, int reserveAvailable,
                                          int tacticalReloadTicks, int emptyReloadTicks) {
        return decideReload(currentAmmo, maxMagazine, reserveAvailable, currentAmmo > 0, tacticalReloadTicks, emptyReloadTicks);
    }

    public static ReloadPlan decideReload(int currentAmmo, int maxMagazine, int reserveAvailable,
                                          boolean chambered, int tacticalReloadTicks, int emptyReloadTicks) {
        return decideReload(currentAmmo, maxMagazine, reserveAvailable, chambered, false,
            tacticalReloadTicks, emptyReloadTicks);
    }

    public static ReloadPlan decideReload(int currentAmmo, int maxMagazine, int reserveAvailable,
                                          boolean chambered, boolean infiniteAmmo,
                                          int tacticalReloadTicks, int emptyReloadTicks) {
        int effReserve = infiniteAmmo ? maxMagazine : reserveAvailable;
        if (maxMagazine <= 0 || effReserve <= 0 || currentAmmo >= maxMagazine) {
            return new ReloadPlan(false, false, 0, 0);
        }
        int clampedAmmo = Math.max(0, currentAmmo);
        boolean empty = clampedAmmo == 0 || !chambered;
        int ticks = Math.max(1, empty ? emptyReloadTicks : tacticalReloadTicks);
        return new ReloadPlan(true, empty, ticks, maxMagazine - clampedAmmo);
    }

    public static ReloadFillResult computeReloadFill(int currentAmmo, int maxMagazine, int reserveAvailable) {
        return computeReloadFill(currentAmmo, maxMagazine, reserveAvailable, false);
    }

    public static ReloadFillResult computeReloadFill(int currentAmmo, int maxMagazine, int reserveAvailable,
                                                     boolean infiniteAmmo) {
        int clampedAmmo = Math.max(0, Math.min(maxMagazine, currentAmmo));
        int need = Math.max(0, maxMagazine - clampedAmmo);
        if (infiniteAmmo) {
            return new ReloadFillResult(clampedAmmo + need, 0);
        }
        int consume = Math.min(need, Math.max(0, reserveAvailable));
        return new ReloadFillResult(clampedAmmo + consume, consume);
    }

    public static boolean isInfiniteReserve(@Nullable net.minecraft.world.entity.player.Player player) {
        return player != null && (player.isCreative() || player.hasInfiniteMaterials());
    }

    // ── 伺服器換彈觸發、Tick 與中斷保護 ──────────────────────────────────────

    public static boolean startReload(@Nullable ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        if (ActionLock.blocksActions(player) || DiveLock.weaponsLocked(player) || SpecialPreviewManager.isPreviewing(player)
                || EquipLock.SERVER.isLocked(player.getUUID(), player.tickCount)) {
            return false;
        }
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held) || GunDataHelper.isCycling(held)) return false;

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) return false;

        int currentAmmo = GunDataHelper.getAmmoCount(held);
        int maxMag = GunDataHelper.getMaxMagazine(held);
        boolean infinite = isInfiniteReserve(player);
        int reserve = infinite ? maxMag : countReserveAmmo(player.getInventory(), def.ammoType());
        boolean chambered = GunDataHelper.isChambered(held);

        float weight = WeaponHandling.weightOf(def);
        ReloadPlan plan = decideReload(currentAmmo, maxMag, reserve, chambered, infinite,
            WeaponHandling.scaleTicks(def.tacticalReloadTicks(), weight),
            WeaponHandling.scaleTicks(def.emptyReloadTicks(), weight));
        if (!plan.allowed()) return false;

        String gunId = GunDataHelper.getGunId(held);
        if (gunId == null) return false;

        ACTIVE_CYCLE.remove(player.getUUID());
        GunDataHelper.clearCycleState(held);
        GunDataHelper.setReloadState(held, plan.totalTicks(), plan.totalTicks(), plan.emptyReload());
        ACTIVE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
        PgWeaponRuntime.setServerAdsState(player, false);

        // M416：本人聽客戶端依換彈動畫關鍵幀逐段觸發的音效（聲畫同步），伺服器完整音軌只給旁人
        boolean m416 = M416ReloadCues.handlesLocally(def);
        WeaponActionAudio.play(player, reloadSound(def, plan.emptyReload()), m416 ? 1.0f : 0.75f,
            WeaponHandling.actionSoundPitch(weight), !m416);
        return true;
    }

    /** 換彈音效：M416 有對齊長槍動畫的專屬音軌（播放音高同樣是重量換算，音效檔已預先補償），其他槍用通用音軌。 */
    public static net.minecraft.sounds.SoundEvent reloadSound(WeaponDefinition def, boolean empty) {
        if ("m416".equals(def.id())) {
            return empty ? PgSounds.WEAPON_M416_RELOAD_EMPTY.get() : PgSounds.WEAPON_M416_RELOAD_TACTICAL.get();
        }
        return empty ? PgSounds.WEAPON_RELOAD_EMPTY.get() : PgSounds.WEAPON_RELOAD_TACTICAL.get();
    }

    /** 退彈：只有槍裡有子彈、且沒有在換彈／上膛時才開始；子彈在動作完成時才退回背包。 */
    public static boolean startUnload(@Nullable ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        if (ActionLock.blocksActions(player) || DiveLock.weaponsLocked(player) || SpecialPreviewManager.isPreviewing(player)
                || EquipLock.SERVER.isLocked(player.getUUID(), player.tickCount)) {
            return false;
        }
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held) || GunDataHelper.isCycling(held)) return false;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        String gunId = GunDataHelper.getGunId(held);
        if (def == null || gunId == null || GunDataHelper.getAmmoCount(held) <= 0) return false;

        float weight = WeaponHandling.weightOf(def);
        boolean rack = GunDataHelper.isChambered(held);
        int ticks = WeaponHandling.scaleTicks(ReloadTimeline.unloadTicks(rack), weight);
        ACTIVE_CYCLE.remove(player.getUUID());
        GunDataHelper.clearCycleState(held);
        GunDataHelper.setUnloadState(held, ticks, rack);
        ACTIVE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
        PgWeaponRuntime.setServerAdsState(player, false);

        WeaponActionAudio.play(player, rack ? PgSounds.WEAPON_UNLOAD.get() : PgSounds.WEAPON_UNLOAD_MAG.get(), 0.75f, WeaponHandling.actionSoundPitch(weight));
        return true;
    }

    /** 清空槍內子彈並退回背包（放不下就掉在腳邊）；創造模式只清空。 */
    private static void finishUnload(ServerPlayer player, ItemStack held, WeaponDefinition def) {
        int rounds = GunDataHelper.getAmmoCount(held);
        GunDataHelper.setAmmoCount(held, 0);
        GunDataHelper.setChambered(held, false);
        GunDataHelper.setNeedsBoltCycle(held, false);
        if (rounds <= 0 || isInfiniteReserve(player)) return;
        ItemStack ammo = GunDataHelper.createAmmoStack(def.ammoType(), rounds);
        player.getInventory().add(ammo);
        if (!ammo.isEmpty()) player.drop(ammo, false, Prediction.SERVER_ONLY);
    }

    public static void cancelReload(@Nullable ServerPlayer player, @Nullable ItemStack stack) {
        if (player != null) {
            ACTIVE.remove(player.getUUID());
            ACTIVE_CYCLE.remove(player.getUUID());
        }
        if (stack != null && GunDataHelper.isNativeGun(stack)) {
            if (GunDataHelper.isReloading(stack)) GunDataHelper.clearReloadState(stack);
            if (GunDataHelper.isCycling(stack)) GunDataHelper.clearCycleState(stack);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity().level().isClientSide()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        ActiveReload active = ACTIVE.get(player.getUUID());
        ItemStack held = player.getMainHandItem();
        trackEquip(player, held);
        if (PgWeaponRuntime.isServerAds(player) && (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held) || GunDataHelper.isCycling(held))) {
            PgWeaponRuntime.syncServerAdsWithSpeed(player, false);
        }

        if (active == null) {
            if (GunDataHelper.isNativeGun(held) && GunDataHelper.isReloading(held)) {
                GunDataHelper.clearReloadState(held);
            }
            tickForcedCycle(player, held);
            return;
        }

        // 檢查中斷條件：切換快捷欄、取出 Q 特殊道具、攀爬／飛撲／行動封鎖、死亡
        boolean sameGun = player.getInventory().getSelectedSlot() == active.slot()
            && GunDataHelper.isNativeGun(held)
            && active.gunId().equals(GunDataHelper.getGunId(held));
        boolean interrupted = !sameGun
            || !player.isAlive()
            || player.isSpectator()
            || ActionLock.blocksActions(player)
            || DiveLock.weaponsLocked(player)
            || SpecialPreviewManager.isPreviewing(player);

        if (interrupted || !GunDataHelper.isReloading(held)) {
            ACTIVE.remove(player.getUUID());
            clearInventoryGunReloadState(player.getInventory(), active.gunId());
            return;
        }

        int rem = GunDataHelper.getReloadRemainingTicks(held) - 1;
        int total = GunDataHelper.getReloadTotalTicks(held);
        boolean empty = GunDataHelper.isEmptyReload(held);

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) {
            ACTIVE.remove(player.getUUID());
            GunDataHelper.clearReloadState(held);
            return;
        }

        if (GunDataHelper.isUnloading(held)) {
            if (rem > 0) {
                GunDataHelper.setReloadState(held, rem, total, empty);
            } else {
                ACTIVE.remove(player.getUUID());
                GunDataHelper.clearReloadState(held);
                finishUnload(player, held, def);
            }
            return;
        }

        if (rem > 0) {
            GunDataHelper.setReloadState(held, rem, total, empty);
            return;
        }

        // 換彈倒數 100% 完成才裝彈：中途打斷彈數不變、不消耗備彈，空倉的下次按 R 重新播完整的退匣→插匣→上膛
        boolean infinite = isInfiniteReserve(player);
        ACTIVE.remove(player.getUUID());
        GunDataHelper.clearReloadState(held);

        int maxMag = GunDataHelper.getMaxMagazine(held);
        int cur = GunDataHelper.getAmmoCount(held);
        if (cur < maxMag) {
            int avail = infinite ? maxMag : countReserveAmmo(player.getInventory(), def.ammoType());
            ReloadFillResult res = computeReloadFill(cur, maxMag, avail, infinite);
            if (res.consumedReserve() > 0 && !infinite) {
                consumeReserveAmmo(player.getInventory(), def.ammoType(), res.consumedReserve());
            }
            if (res.newAmmo() > cur) {
                GunDataHelper.setAmmoPreserveChamber(held, res.newAmmo());
            }
        }
        if (GunDataHelper.getAmmoCount(held) > 0) {
            GunDataHelper.setChambered(held, true);
            GunDataHelper.setNeedsBoltCycle(held, false);
        }
        // 彈匣拍擊與滑套聲已包含在開始時播放的換彈音軌裡（與動畫關鍵幀對齊），完成時不再疊一聲
    }

    /** 切到另一把槍或身法結束恢復持槍：啟動伺服器端抬槍（raise）鎖。 */
    private static void trackEquip(ServerPlayer player, ItemStack held) {
        if (DiveLock.maneuvering(player)) {
            MANEUVERED.add(player.getUUID());
            return;
        }
        boolean maneuvered = MANEUVERED.remove(player.getUUID());
        int slot = GunDataHelper.isNativeGun(held) ? player.getInventory().getSelectedSlot() : -1;
        Integer prev = GUN_SLOT.put(player.getUUID(), slot);
        if (slot < 0) return;
        boolean switched = prev == null || prev != slot;
        if (!switched && !maneuvered) return;
        float weight = WeaponHandling.weightOf(GunDataHelper.resolveWeapon(held));
        int ticks = WeaponHandling.raiseLockTicks(weight); // 與客戶端同一套鎖定時間
        EquipLock.SERVER.lock(player.getUUID(), player.tickCount, ticks - EquipLock.SERVER_GRACE_TICKS);
    }

    /**
     * 帶彈卻沒上膛的槍（發槍／補彈程式直接寫入彈數、舊存檔）直接補上膛，不播動畫與音效；
     * 只有拉栓武器還欠一次拉栓時才補跑拉栓循環。
     */
    private static void tickForcedCycle(ServerPlayer player, ItemStack held) {
        ActiveCycleCycle: {
            ActiveReload active = ACTIVE_CYCLE.get(player.getUUID());
            boolean holdingGun = GunDataHelper.isNativeGun(held);
            if (active == null) {
                if (holdingGun && GunDataHelper.isCycling(held)) {
                    GunDataHelper.clearCycleState(held);
                }
                if (!holdingGun || !player.isAlive() || player.isSpectator()
                    || ActionLock.blocksActions(player) || DiveLock.weaponsLocked(player) || SpecialPreviewManager.isPreviewing(player)) {
                    return;
                }
                if (GunDataHelper.getAmmoCount(held) > 0 && !GunDataHelper.isChambered(held)) {
                    GunDataHelper.setChambered(held, true);
                }
                if (!GunDataHelper.needsBoltCycle(held)) return;

                WeaponDefinition def = GunDataHelper.resolveWeapon(held);
                String gunId = GunDataHelper.getGunId(held);
                if (def == null || gunId == null) return;
                int ticks = def.animationProfile().boltCycleTicks();
                GunDataHelper.setCycleState(held, ticks, ticks);
                ACTIVE_CYCLE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
                PgWeaponRuntime.setServerAdsState(player, false);
                WeaponActionAudio.play(player, PgSounds.WEAPON_RELOAD_COMPLETE.get(), 0.65f, 1.0f);
                return;
            }

            boolean sameGun = player.getInventory().getSelectedSlot() == active.slot()
                && holdingGun
                && active.gunId().equals(GunDataHelper.getGunId(held));
            boolean interrupted = !sameGun
                || !player.isAlive()
                || player.isSpectator()
                || ActionLock.blocksActions(player)
                || DiveLock.weaponsLocked(player)
                || SpecialPreviewManager.isPreviewing(player);
            if (interrupted || !GunDataHelper.isCycling(held)) {
                ACTIVE_CYCLE.remove(player.getUUID());
                clearInventoryGunCycleState(player.getInventory());
                break ActiveCycleCycle;
            }

            int rem = GunDataHelper.getCycleRemainingTicks(held) - 1;
            int total = GunDataHelper.getCycleTotalTicks(held);
            if (rem > 0) {
                GunDataHelper.setCycleState(held, rem, total);
                return;
            }

            ACTIVE_CYCLE.remove(player.getUUID());
            GunDataHelper.clearCycleState(held);
            if (GunDataHelper.getAmmoCount(held) > 0) {
                GunDataHelper.setChambered(held, true);
                GunDataHelper.setNeedsBoltCycle(held, false);
            }
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
            ACTIVE_CYCLE.remove(p.getUUID());
            GUN_SLOT.remove(p.getUUID());
            MANEUVERED.remove(p.getUUID());
            EquipLock.SERVER.clear(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
            ACTIVE_CYCLE.remove(p.getUUID());
            GUN_SLOT.remove(p.getUUID());
            MANEUVERED.remove(p.getUUID());
            EquipLock.SERVER.clear(p.getUUID());
        }
    }

    private static void clearInventoryGunReloadState(Inventory inv, String targetGunId) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (GunDataHelper.isNativeGun(st) && GunDataHelper.isReloading(st)) {
                GunDataHelper.clearReloadState(st);
            }
        }
    }

    private static void clearInventoryGunCycleState(Inventory inv) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (GunDataHelper.isNativeGun(st) && GunDataHelper.isCycling(st)) {
                GunDataHelper.clearCycleState(st);
            }
        }
    }

    public static int countReserveAmmo(Inventory inv, AmmoType type) {
        int sum = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof PgAmmoItem ammo && ammo.ammoType() == type) {
                sum += st.getCount();
            }
        }
        return sum;
    }

    private static void consumeReserveAmmo(Inventory inv, AmmoType type, int amount) {
        int remaining = amount;
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof PgAmmoItem ammo && ammo.ammoType() == type) {
                int take = Math.min(remaining, st.getCount());
                st.shrink(take);
                remaining -= take;
            }
        }
    }
}
