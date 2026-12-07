package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialPreviewManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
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
        if (ActionLock.blocksActions(player) || DiveLock.weaponsLocked(player) || SpecialPreviewManager.isPreviewing(player)) {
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

        ReloadPlan plan = decideReload(currentAmmo, maxMag, reserve, chambered, infinite,
            def.tacticalReloadTicks(), def.emptyReloadTicks());
        if (!plan.allowed()) return false;

        String gunId = GunDataHelper.getGunId(held);
        if (gunId == null) return false;

        ACTIVE_CYCLE.remove(player.getUUID());
        GunDataHelper.clearCycleState(held);
        GunDataHelper.setReloadState(held, plan.totalTicks(), plan.totalTicks(), plan.emptyReload());
        ACTIVE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
        PgWeaponRuntime.setServerAdsState(player, false);

        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
            plan.emptyReload() ? PgSounds.WEAPON_RELOAD_EMPTY.get() : PgSounds.WEAPON_RELOAD_TACTICAL.get(),
            SoundSource.PLAYERS, 0.75f, 1.0f);
        return true;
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

        // 空倉換彈於約 65%（剩餘 <= 35%）先插入彈匣（不預先上膛），模擬完整彈匣裝填後才拉滑套；中途切槍將觸發防取消補拉滑套！
        boolean infinite = isInfiniteReserve(player);
        int magInsertRem = Math.max(1, (total * 35) / 100);
        if (empty && rem == magInsertRem && GunDataHelper.getAmmoCount(held) == 0) {
            int maxMag = GunDataHelper.getMaxMagazine(held);
            int avail = infinite ? maxMag : countReserveAmmo(player.getInventory(), def.ammoType());
            ReloadFillResult partialFill = computeReloadFill(0, maxMag, avail, infinite);
            if (partialFill.consumedReserve() > 0 && !infinite) {
                consumeReserveAmmo(player.getInventory(), def.ammoType(), partialFill.consumedReserve());
            }
            if (partialFill.newAmmo() > 0) {
                GunDataHelper.setAmmoPreserveChamber(held, partialFill.newAmmo());
            }
        }

        if (rem > 0) {
            GunDataHelper.setReloadState(held, rem, total, empty);
            return;
        }

        // 換彈倒數 100% 完成：戰術換彈補滿並保留上膛；空倉換彈直到此刻才將 chambered 設為 true！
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
        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
            PgSounds.WEAPON_RELOAD_COMPLETE.get(), SoundSource.PLAYERS, 0.75f, empty ? 0.98f : 1.05f);
    }

    /** 防快速切槍取消（Anti-Quick-Switch Cancel）：偵測帶彈卻未完成上膛或拉栓的槍枝，強制補跑完整動作後方解鎖開火。 */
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
                int ammo = GunDataHelper.getAmmoCount(held);
                boolean needsChamber = ammo > 0 && !GunDataHelper.isChambered(held);
                boolean needsBolt = ammo > 0 && GunDataHelper.needsBoltCycle(held);
                if (!needsChamber && !needsBolt) return;

                WeaponDefinition def = GunDataHelper.resolveWeapon(held);
                String gunId = GunDataHelper.getGunId(held);
                if (def == null || gunId == null) return;
                int ticks = needsChamber
                    ? def.animationProfile().chamberCycleTicks()
                    : def.animationProfile().boltCycleTicks();
                GunDataHelper.setCycleState(held, ticks, ticks);
                ACTIVE_CYCLE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
                PgWeaponRuntime.setServerAdsState(player, false);
                player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    PgSounds.WEAPON_RELOAD_EMPTY.get(), SoundSource.PLAYERS, 0.65f, 1.12f);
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
            player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                PgSounds.WEAPON_RELOAD_COMPLETE.get(), SoundSource.PLAYERS, 0.65f, 1.08f);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
            ACTIVE_CYCLE.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
            ACTIVE_CYCLE.remove(p.getUUID());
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
