package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: PgWeaponRuntime.java
 * 目的: 計畫書 v0.47.0 原生槍械雙端即時動作狀態中心（射擊窗口、開鏡進度與換彈中狀態查詢），
 *   供射速冷卻、輪盤延遲切換鎖定、身法判定與手臂姿勢計算統一讀取。
 */
public final class PgWeaponRuntime {

    private static final Identifier ADS_SLOW_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_ads_slow");
    private static final long SHOOT_ACTIVE_WINDOW_MS = 180L;

    private static final Map<UUID, Long> SERVER_LAST_SHOOT_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SERVER_ADS_UNTIL_MS = new ConcurrentHashMap<>();
    private static final Map<UUID, Float> SERVER_ADS_PROGRESS = new ConcurrentHashMap<>();

    private static volatile long clientLastShootMs;
    private static volatile boolean clientTriggerHeld;
    private static volatile float clientAdsProgress;

    private PgWeaponRuntime() {}

    public static void markShooting(@Nullable LivingEntity shooter) {
        if (shooter == null) return;
        long now = System.currentTimeMillis();
        if (shooter.level().isClientSide()) {
            clientLastShootMs = now;
        } else {
            SERVER_LAST_SHOOT_MS.put(shooter.getUUID(), now);
        }
        interruptSprint(shooter);
    }

    /** 玩家擊發：立即解除衝刺，並重新開始禁跑計時（AI 假人的移動由 AI 自己控制，不套用）。 */
    private static void interruptSprint(LivingEntity shooter) {
        if (!(shooter instanceof net.minecraft.world.entity.player.Player)
                || shooter instanceof com.provinggrounds.modes.br.ai.AiPlayer) return;
        SprintLockout.of(shooter.level().isClientSide()).onShot(shooter.getUUID(), shooter.tickCount);
        shooter.setSprinting(false);
    }

    public static boolean isShooting(@Nullable LivingEntity entity) {
        if (entity == null || !GunDataHelper.isNativeGun(entity.getMainHandItem())) return false;
        long now = System.currentTimeMillis();
        if (entity.level().isClientSide()) {
            return clientTriggerHeld || (now - clientLastShootMs) <= SHOOT_ACTIVE_WINDOW_MS;
        }
        Long last = SERVER_LAST_SHOOT_MS.get(entity.getUUID());
        return last != null && (now - last) <= SHOOT_ACTIVE_WINDOW_MS;
    }

    public static void setClientTriggerHeld(boolean held) {
        clientTriggerHeld = held;
    }

    public static void setClientAdsProgress(float progress) {
        clientAdsProgress = Math.max(0f, Math.min(1f, progress));
    }

    public static void setServerAdsState(@Nullable LivingEntity entity, boolean aiming) {
        if (entity == null) return;
        if (aiming) {
            SERVER_ADS_UNTIL_MS.put(entity.getUUID(), System.currentTimeMillis() + 300L);
            SERVER_ADS_PROGRESS.put(entity.getUUID(), 1.0f);
        } else {
            SERVER_ADS_UNTIL_MS.remove(entity.getUUID());
            SERVER_ADS_PROGRESS.remove(entity.getUUID());
        }
    }

    /** 伺服器端同步開鏡與對應移動減速（未持槍或停止開鏡時自動移除修正）。 */
    public static void syncServerAdsWithSpeed(@Nullable ServerPlayer player, boolean aiming) {
        if (player == null) return;
        boolean valid = aiming && player.isAlive() && GunDataHelper.isNativeGun(player.getMainHandItem())
            && !GunDataHelper.isReloading(player.getMainHandItem())
            && !EquipLock.SERVER.isLocked(player.getUUID(), player.tickCount);
        setServerAdsState(player, valid);
        var attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        attr.removeModifier(ADS_SLOW_ID);
        if (valid) {
            attr.addTransientModifier(new AttributeModifier(
                ADS_SLOW_ID, -0.22, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public static boolean isServerAds(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        Long until = SERVER_ADS_UNTIL_MS.get(entity.getUUID());
        return until != null && System.currentTimeMillis() <= until;
    }

    public static float adsProgress(@Nullable LivingEntity entity) {
        if (entity == null || !GunDataHelper.isNativeGun(entity.getMainHandItem())) return 0f;
        if (entity.level().isClientSide()) return clientAdsProgress;
        return isServerAds(entity) ? SERVER_ADS_PROGRESS.getOrDefault(entity.getUUID(), 1.0f) : 0f;
    }

    public static long clientLastShootTimeMs() {
        return clientLastShootMs;
    }

    public static boolean isReloading(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        ItemStack held = entity.getMainHandItem();
        return GunDataHelper.isNativeGun(held) && GunDataHelper.isReloading(held);
    }

    public static void clearEntity(@Nullable UUID id) {
        if (id == null) return;
        SERVER_LAST_SHOOT_MS.remove(id);
        SERVER_ADS_UNTIL_MS.remove(id);
        SERVER_ADS_PROGRESS.remove(id);
        SprintLockout.SERVER.clear(id);
    }
}
