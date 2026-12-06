package com.provinggrounds.gun;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.special.ActionLock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: PgWeaponFireService.java
 * 目的: 計畫書 47-03 伺服器權威開火、射速 RPM 冷卻底線檢驗與射擊模式切換服務。
 */
public final class PgWeaponFireService {

    /** 容許 18% 網路抖動餘裕以確保高射速全自動穩定，同時嚴防外掛倍速改包。 */
    private static final double RPM_JITTER_TOLERANCE = 0.82;
    private static final Map<UUID, Long> LAST_FIRE_NS = new ConcurrentHashMap<>();

    private PgWeaponFireService() {}

    public static void tryFire(ServerPlayer shooter, float aimYaw, float aimPitch, boolean ads) {
        if (shooter == null || !shooter.isAlive() || shooter.isSpectator()) return;
        if (ActionLock.blocksActions(shooter) || ArenaManager.blocksFire(shooter) || DiveLock.fireLocked(shooter)) return;
        if (PendingWheelSwitchManager.hasPending(shooter.getUUID())) return;

        ItemStack held = shooter.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) return;

        long nowNs = System.nanoTime();
        long minIntervalNs = Math.round(def.fireIntervalMs() * RPM_JITTER_TOLERANCE * 1_000_000.0);
        Long prevNs = LAST_FIRE_NS.get(shooter.getUUID());
        if (prevNs != null && (nowNs - prevNs) < minIntervalNs) {
            return;
        }

        int ammo = GunDataHelper.getAmmoCount(held);
        if (ammo <= 0) {
            LAST_FIRE_NS.put(shooter.getUUID(), nowNs);
            shooter.level().playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(),
                SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.35f, 1.65f);
            return;
        }

        LAST_FIRE_NS.put(shooter.getUUID(), nowNs);
        Vec3 aimDir = Vec3.directionFromRotation(aimPitch, aimYaw);
        executeShot(shooter.serverLevel(), shooter, held, def, aimDir, ads);
    }

    /** 供 Stage 4 戰術 AI 直接驅動開火使用。 */
    public static boolean tryFireEntity(LivingEntity shooter, ItemStack gunStack, Vec3 aimDir, boolean ads) {
        if (shooter == null || !(shooter.level() instanceof ServerLevel sl) || !shooter.isAlive()) return false;
        if (ActionLock.blocksActions(shooter) || DiveLock.fireLocked(shooter)) return false;
        if (!GunDataHelper.isNativeGun(gunStack) || GunDataHelper.isReloading(gunStack)) return false;
        WeaponDefinition def = GunDataHelper.resolveWeapon(gunStack);
        if (def == null) return false;

        long nowNs = System.nanoTime();
        long minIntervalNs = Math.round(def.fireIntervalMs() * RPM_JITTER_TOLERANCE * 1_000_000.0);
        Long prevNs = LAST_FIRE_NS.get(shooter.getUUID());
        if (prevNs != null && (nowNs - prevNs) < minIntervalNs) return false;

        int ammo = GunDataHelper.getAmmoCount(gunStack);
        if (ammo <= 0) return false;

        LAST_FIRE_NS.put(shooter.getUUID(), nowNs);
        executeShot(sl, shooter, gunStack, def, aimDir.normalize(), ads);
        return true;
    }

    private static void executeShot(ServerLevel level, LivingEntity shooter, ItemStack held,
                                    WeaponDefinition def, Vec3 aimDir, boolean ads) {
        int ammo = GunDataHelper.getAmmoCount(held);
        GunDataHelper.setAmmoCount(held, Math.max(0, ammo - 1));
        PgWeaponRuntime.markShooting(shooter);
        PgWeaponRuntime.setServerAdsState(shooter, ads);
        GunCompat.notifyNativeShoot(shooter);
        com.provinggrounds.modes.br.ai.BulletWatch.onNativeShotFired(shooter, GunCompat.isSilenced(held));

        WeaponDefinition.EffectiveStats stats = def.computeEffectiveStats(GunDataHelper.resolveInstalledAttachmentDefs(held));
        boolean crouching = shooter.isCrouching();
        boolean prone = ProneManager.isProne(shooter.getUUID());
        boolean sprinting = shooter.isSprinting();
        boolean airborne = !shooter.onGround();
        boolean sliding = WallClimb.isSliding(shooter);

        double spreadDeg = PgBulletBallistics.computeSpreadDeg(
            def, stats, ads, crouching, prone, sprinting, airborne, sliding);
        Vec3 muzzleOrigin = shooter.getEyePosition();

        PgBulletBallistics.fireShot(level, shooter, def, muzzleOrigin, aimDir, spreadDeg);
        broadcastGunshotAudio(level, shooter, def, stats.soundRangeMultiplier());
    }

    public static void tryCycleFireMode(@Nullable ServerPlayer shooter) {
        if (shooter == null || !shooter.isAlive() || ActionLock.blocksActions(shooter)) return;
        ItemStack held = shooter.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held)) return;
        FireMode next = GunDataHelper.cycleFireMode(held);
        if (next == null) return;
        shooter.level().playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(),
            SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.55f, 1.35f);
        shooter.displayClientMessage(Component.literal("射擊模式：" + next.zhLabel).withStyle(ChatFormatting.AQUA), true);
    }

    private static void broadcastGunshotAudio(ServerLevel level, LivingEntity shooter, WeaponDefinition def, double soundRangeMult) {
        SoundEvent sound = switch (def.category()) {
            case SR, DMR -> SoundEvents.GENERIC_EXPLODE;
            case SG -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST;
            case SMG, PISTOL -> SoundEvents.FIREWORK_ROCKET_BLAST;
            case AR -> SoundEvents.FIREWORK_ROCKET_BLAST_FAR;
        };
        float pitch = switch (def.category()) {
            case SR -> 1.45f;
            case DMR -> 1.65f;
            case SG -> 0.85f;
            case AR -> 1.15f;
            case SMG -> 1.45f;
            case PISTOL -> 1.65f;
        };
        float baseVol = switch (def.category()) {
            case SR -> 2.8f;
            case SG -> 2.2f;
            case DMR, AR -> 1.8f;
            case SMG, PISTOL -> 1.3f;
        };
        float finalVol = (float) Math.max(0.25, Math.min(4.0, baseVol * soundRangeMult));
        float finalPitch = (float) (soundRangeMult < 0.6 ? Math.min(2.0, pitch + 0.35) : pitch);
        level.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(), sound, SoundSource.PLAYERS, finalVol, finalPitch);
    }

    public static void clearEntity(@Nullable UUID id) {
        if (id != null) LAST_FIRE_NS.remove(id);
    }
}
