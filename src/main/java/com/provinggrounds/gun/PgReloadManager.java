package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialPreviewManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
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

    private PgReloadManager() {}

    // ── 純邏輯運算（供 JUnit 測試直接驗證雙軌規格） ──────────────────────────

    public static ReloadPlan decideReload(int currentAmmo, int maxMagazine, int reserveAvailable,
                                          int tacticalReloadTicks, int emptyReloadTicks) {
        if (maxMagazine <= 0 || reserveAvailable <= 0 || currentAmmo >= maxMagazine) {
            return new ReloadPlan(false, false, 0, 0);
        }
        int clampedAmmo = Math.max(0, currentAmmo);
        boolean empty = clampedAmmo == 0;
        int ticks = Math.max(1, empty ? emptyReloadTicks : tacticalReloadTicks);
        return new ReloadPlan(true, empty, ticks, maxMagazine - clampedAmmo);
    }

    public static ReloadFillResult computeReloadFill(int currentAmmo, int maxMagazine, int reserveAvailable) {
        int clampedAmmo = Math.max(0, Math.min(maxMagazine, currentAmmo));
        int need = Math.max(0, maxMagazine - clampedAmmo);
        int consume = Math.min(need, Math.max(0, reserveAvailable));
        return new ReloadFillResult(clampedAmmo + consume, consume);
    }

    // ── 伺服器換彈觸發、Tick 與中斷保護 ──────────────────────────────────────

    public static boolean startReload(@Nullable ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        if (ActionLock.blocksActions(player) || DiveLock.weaponsLocked(player) || SpecialPreviewManager.isPreviewing(player)) {
            return false;
        }
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held)) return false;

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) return false;

        int currentAmmo = GunDataHelper.getAmmoCount(held);
        int maxMag = GunDataHelper.getMaxMagazine(held);
        int reserve = countReserveAmmo(player.getInventory(), def.ammoType());

        ReloadPlan plan = decideReload(currentAmmo, maxMag, reserve, def.tacticalReloadTicks(), def.emptyReloadTicks());
        if (!plan.allowed()) return false;

        String gunId = GunDataHelper.getGunId(held);
        if (gunId == null) return false;

        GunDataHelper.setReloadState(held, plan.totalTicks(), plan.totalTicks(), plan.emptyReload());
        ACTIVE.put(player.getUUID(), new ActiveReload(player.getInventory().getSelectedSlot(), gunId));
        PgWeaponRuntime.setServerAdsState(player, false);

        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            plan.emptyReload() ? SoundEvents.PISTON_CONTRACT : SoundEvents.IRON_DOOR_CLOSE,
            SoundSource.PLAYERS, 0.55f, plan.emptyReload() ? 1.25f : 1.55f);
        return true;
    }

    public static void cancelReload(@Nullable ServerPlayer player, @Nullable ItemStack stack) {
        if (player != null) {
            ACTIVE.remove(player.getUUID());
        }
        if (stack != null && GunDataHelper.isNativeGun(stack) && GunDataHelper.isReloading(stack)) {
            GunDataHelper.clearReloadState(stack);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity().level().isClientSide()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        ActiveReload active = ACTIVE.get(player.getUUID());
        ItemStack held = player.getMainHandItem();
        if (PgWeaponRuntime.isServerAds(player) && (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held))) {
            PgWeaponRuntime.syncServerAdsWithSpeed(player, false);
        }

        if (active == null) {
            // 若玩家手上的物品仍帶有殘留換彈讀條（例如斷線重連或外部切換），安全清除
            if (GunDataHelper.isNativeGun(held) && GunDataHelper.isReloading(held)) {
                GunDataHelper.clearReloadState(held);
            }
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

        if (rem > 0) {
            GunDataHelper.setReloadState(held, rem, total, empty);
            return;
        }

        // 換彈倒數完成：從背包扣除備彈並補入彈匣
        ACTIVE.remove(player.getUUID());
        GunDataHelper.clearReloadState(held);

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) return;
        int maxMag = GunDataHelper.getMaxMagazine(held);
        int cur = GunDataHelper.getAmmoCount(held);
        int avail = countReserveAmmo(player.getInventory(), def.ammoType());
        ReloadFillResult res = computeReloadFill(cur, maxMag, avail);
        if (res.consumedReserve() > 0) {
            consumeReserveAmmo(player.getInventory(), def.ammoType(), res.consumedReserve());
            GunDataHelper.setAmmoCount(held, res.newAmmo());
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.55f, empty ? 1.35f : 1.75f);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p.getUUID());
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
