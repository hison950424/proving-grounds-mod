package com.provinggrounds.gun;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.ActionLock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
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
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held) || GunDataHelper.isCycling(held)) return;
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
            shooter.level().playSound(null, shooter.getX(), shooter.getEyeY(), shooter.getZ(),
                PgSounds.WEAPON_DRY_FIRE.get(), SoundSource.PLAYERS, 0.55f, 1.0f);
            return;
        }
        if (!GunDataHelper.canFireState(held)) {
            return;
        }

        LAST_FIRE_NS.put(shooter.getUUID(), nowNs);
        Vec3 aimDir = Vec3.directionFromRotation(aimPitch, aimYaw);
        executeShot(shooter.level(), shooter, held, def, aimDir, ads);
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
        int nextAmmo = Math.max(0, ammo - 1);
        GunDataHelper.setAmmoCount(held, nextAmmo);
        if (nextAmmo <= 0) {
            GunDataHelper.setChambered(held, false);
            GunDataHelper.setNeedsBoltCycle(held, false);
        } else if (def.animationProfile().requiresBoltCycle() && shooter instanceof ServerPlayer) {
            GunDataHelper.setNeedsBoltCycle(held, true);
        }
        PgWeaponRuntime.markShooting(shooter);
        PgWeaponRuntime.setServerAdsState(shooter, ads);
        GunCompat.notifyNativeShoot(shooter);
        boolean silenced = GunCompat.isSilenced(held);
        com.provinggrounds.modes.br.ai.BulletWatch.onNativeShotFired(shooter, silenced);

        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) stats = def.computeEffectiveStats(java.util.List.of());
        boolean suppressed = silenced || stats.soundRangeMultiplier() < 0.62;
        float heat = GunDataHelper.addBarrelHeat(held, suppressed, System.currentTimeMillis());

        boolean crouching = shooter.isCrouching();
        boolean prone = ProneManager.isProne(shooter.getUUID());
        boolean sprinting = shooter.isSprinting();
        boolean airborne = !shooter.onGround();
        boolean sliding = WallClimb.isSliding(shooter);
        boolean laserActive = GunDataHelper.isLaserActive(held);

        double spreadDeg = PgBulletBallistics.computeSpreadDeg(
            def, stats, ads, crouching, prone, sprinting, airborne, sliding, laserActive);
        Vec3 muzzleOrigin = shooter.getEyePosition();

        PgBulletBallistics.fireShot(level, shooter, def, muzzleOrigin, aimDir, spreadDeg, suppressed, heat);
        broadcastGunshotAudio(level, shooter, def, stats.soundRangeMultiplier());
    }

    public static void tryCycleFireMode(@Nullable ServerPlayer shooter) {
        if (shooter == null || !shooter.isAlive() || ActionLock.blocksActions(shooter)) return;
        ItemStack held = shooter.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held)) return;
        FireMode next = GunDataHelper.cycleFireMode(held);
        if (next == null) return;
        shooter.level().playSound(null, shooter.getX(), shooter.getEyeY(), shooter.getZ(),
            PgSounds.WEAPON_FIRE_MODE.get(), SoundSource.PLAYERS, 0.65f, 1.0f);
        shooter.sendOverlayMessage(Component.literal("射擊模式：" + next.zhLabel).withStyle(ChatFormatting.AQUA));
    }

    private static void broadcastGunshotAudio(ServerLevel level, LivingEntity shooter, WeaponDefinition def, double soundRangeMult) {
        boolean suppressed = soundRangeMult < 0.62;
        SoundEvent sound = suppressed ? PgSounds.WEAPON_SUPPRESSED_FIRE.get() : switch (def.id()) {
            case "glock_17", "glock19" -> PgSounds.WEAPON_GLOCK19_FIRE.get();
            case "m4a1" -> PgSounds.WEAPON_M4A1_FIRE.get();
            case "akm" -> PgSounds.WEAPON_AKM_FIRE.get();
            case "mp5" -> PgSounds.WEAPON_MP5_FIRE.get();
            case "vector" -> PgSounds.WEAPON_VECTOR_FIRE.get();
            case "mk14_ebr" -> PgSounds.WEAPON_MK14_FIRE.get();
            case "awm" -> PgSounds.WEAPON_AWM_FIRE.get();
            case "m870" -> PgSounds.WEAPON_M870_FIRE.get();
            default -> switch (def.category()) {
                case SR -> PgSounds.WEAPON_SNIPER_FIRE.get();
                case DMR -> PgSounds.WEAPON_DMR_FIRE.get();
                case SG -> PgSounds.WEAPON_SHOTGUN_FIRE.get();
                case SMG -> PgSounds.WEAPON_SMG_FIRE.get();
                case PISTOL -> PgSounds.WEAPON_PISTOL_FIRE.get();
                case AR -> PgSounds.WEAPON_RIFLE_FIRE.get();
            };
        };
        float pitchJitter = 0.96f + level.getRandom().nextFloat() * 0.08f;
        float baseVol = suppressed ? 1.1f : switch (def.category()) {
            case SR -> 3.0f;
            case SG -> 2.4f;
            case DMR, AR -> 2.0f;
            case SMG, PISTOL -> 1.5f;
        };
        float finalVol = (float) Math.max(0.35, Math.min(4.0, baseVol * soundRangeMult));
        if (shooter instanceof ServerPlayer sp) {
            // 雙軌音效分離：
            // 1) 開槍者本人改收非空間衰減（Attenuation.NONE / relative=true）第一人稱專屬聲道，移動不飄音
            var soundId = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(sound);
            if (soundId != null) {
                float localVol = suppressed ? 0.80f : 1.0f;
                com.provinggrounds.network.PGNetwork.sendTo(sp,
                    new com.provinggrounds.network.S2CLocalGunshotAudioPacket(soundId, localVol, pitchJitter));
            }
            // 2) 周圍觀察者維持世界座標 3D 空間定位音效（傳入 sp 排除開槍者本人避免雙重播音）
            level.playSound(sp, shooter.getX(), shooter.getEyeY(), shooter.getZ(), sound, SoundSource.PLAYERS, finalVol, pitchJitter);
        } else {
            level.playSound(null, shooter.getX(), shooter.getEyeY(), shooter.getZ(), sound, SoundSource.PLAYERS, finalVol, pitchJitter);
        }
    }

    public static void clearEntity(@Nullable UUID id) {
        if (id != null) LAST_FIRE_NS.remove(id);
    }
}
