package com.provinggrounds.gun;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PgGunOps.java
 * 目的: 計畫書 v0.47.0 47-07 統一原生槍械高階操作介面（全面接手原外掛適配層）：
 *   1. 驅動戰術 AI（開鏡、開槍、戰術／空倉換彈、子彈速度與下墜參數查詢、子彈口徑匹配）。
 *   2. 戰利品箱與空投／復活裝備的子彈自動配給。
 */
public final class PgGunOps {

    public enum Shot { FIRED, WAIT, NEED_DRAW, NEED_BOLT, NO_AMMO, SPRINTING, FAILED }

    private PgGunOps() {}

    public static void draw(LivingEntity e) {
        if (e instanceof ServerPlayer sp && GunDataHelper.isReloading(sp.getMainHandItem())) {
            PgReloadManager.cancelReload(sp, sp.getMainHandItem());
        }
    }

    public static void setLoaded(ItemStack gun, int ammo, boolean chamber) {
        if (!GunDataHelper.isNativeGun(gun)) return;
        GunDataHelper.setAmmoCount(gun, Math.max(0, ammo));
    }

    public static void aim(LivingEntity e, boolean aiming) {
        if (e == null) return;
        if (aiming && (e.hasEffect(SpecialRegistry.NO_ADS.get()) || DiveLock.weaponsLocked(e))) {
            aiming = false;
        }
        if (e instanceof ServerPlayer sp && !(sp instanceof AiPlayer)) {
            PgWeaponRuntime.syncServerAdsWithSpeed(sp, aiming);
        } else {
            PgWeaponRuntime.setServerAdsState(e, aiming);
        }
    }

    public static void reload(LivingEntity e) {
        if (e == null || DiveLock.weaponsLocked(e)) return;
        if (e instanceof ServerPlayer sp) {
            PgReloadManager.startReload(sp);
        }
    }

    public static void bolt(LivingEntity e) {
        // 原生槍枝由 PgWeaponFireService 依 RPM 控制射擊間隔，不需額外手動拉栓動作
    }

    public static boolean isReloading(LivingEntity e) {
        return PgWeaponRuntime.isReloading(e);
    }

    public static Shot shoot(LivingEntity e, float pitch, float yaw) {
        if (e == null || e.level().isClientSide) return Shot.FAILED;
        if (DiveLock.fireLocked(e)) return Shot.WAIT;
        ItemStack held = e.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) return Shot.FAILED;
        if (GunDataHelper.isReloading(held)) return Shot.WAIT;
        if (GunDataHelper.getAmmoCount(held) <= 0) return Shot.NO_AMMO;

        Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
        boolean ok = PgWeaponFireService.tryFireEntity(e, held, dir, PgWeaponRuntime.isServerAds(e));
        return ok ? Shot.FIRED : Shot.WAIT;
    }

    public static int loaded(ItemStack gun) {
        return GunDataHelper.isNativeGun(gun) ? GunDataHelper.getAmmoCount(gun) : 0;
    }

    /** 回傳 {初速 blocks/tick, 重力 blocks/tick^2, 空氣阻力, 出膛偏移}；直接讀取 JSON 武器定義。 */
    @Nullable
    public static double[] ballistics(ItemStack gun) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) return null;
        return new double[] { def.muzzleVelocity(), def.gravity(), 0.0, 0.0 };
    }

    public static boolean isAmmoFor(ItemStack gun, ItemStack ammo) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null || ammo == null || ammo.isEmpty()) return false;
        return ammo.getItem() instanceof PgAmmoItem pgAmmo && pgAmmo.ammoType() == def.ammoType();
    }

    public static ItemStack ammoFor(ItemStack gun, RandomSource random) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) return ItemStack.EMPTY;
        int max = 64;
        int min = Math.min(max, Math.max(8, def.magazineSize()));
        int count = min + random.nextInt(Math.max(1, max - min + 1));
        return GunDataHelper.createAmmoStack(def.ammoType(), Math.min(64, count));
    }

    public static ItemStack fullStackFor(ItemStack gun) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) return ItemStack.EMPTY;
        return GunDataHelper.createAmmoStack(def.ammoType(), 64);
    }

    public static void addAmmoForGuns(Container container, RandomSource random) {
        List<AmmoType> wanted = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            WeaponDefinition def = GunDataHelper.resolveWeapon(container.getItem(i));
            if (def != null) wanted.add(def.ammoType());
        }
        for (AmmoType type : wanted) {
            int count = 20 + random.nextInt(32);
            ItemStack ammo = GunDataHelper.createAmmoStack(type, count);
            List<Integer> empty = new ArrayList<>();
            for (int i = 0; i < container.getContainerSize(); i++) {
                if (container.getItem(i).isEmpty()) empty.add(i);
            }
            if (empty.isEmpty()) return;
            container.setItem(empty.get(random.nextInt(empty.size())), ammo);
        }
    }

    public static List<String> report() {
        int w = GunDefinitionRegistry.allWeapons().size();
        int a = GunDefinitionRegistry.allAttachments().size();
        return List.of(String.format("原生 JSON 槍械引擎已啟用：%d 把武器定義、%d 種配件定義。", w, a));
    }

    /** 將外部槍種名稱或舊版分類字元正規化，配合 ArenaClass / WeaponMode 使用。 */
    public static boolean isNativeGun(ItemStack stack) {
        return GunCompat.holdsGunItem(stack);
    }
}
