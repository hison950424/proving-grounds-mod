package com.provinggrounds.gun;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.registry.PgDataComponents;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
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
    private static final FireRateGate FIRE_GATE = new FireRateGate();

    private PgWeaponFireService() {}

    public static void tryFire(ServerPlayer shooter, float aimYaw, float aimPitch, boolean ads, MuzzleLine muzzle) {
        if (shooter == null || !shooter.isAlive() || shooter.isSpectator()) return;
        if (ActionLock.blocksActions(shooter) || ArenaManager.blocksFire(shooter) || DiveLock.fireLocked(shooter)) return;
        if (PendingWheelSwitchManager.hasPending(shooter.getUUID())) return;
        if (EquipLock.SERVER.isLocked(shooter.getUUID(), shooter.tickCount)) return; // 舉槍完成前不能開火

        ItemStack held = shooter.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held) || GunDataHelper.isCycling(held)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null) return;

        long nowNs = System.nanoTime();
        long minIntervalNs = Math.round(def.fireIntervalMs() * RPM_JITTER_TOLERANCE * 1_000_000.0);
        int ammo = GunDataHelper.getAmmoCount(held);
        if (ammo <= 0) {
            if (!FIRE_GATE.tryAcquire(shooter.getUUID(), nowNs, minIntervalNs)) return;
            WeaponActionAudio.play(shooter, PgSounds.WEAPON_DRY_FIRE.get(), 0.55f, 1.0f);
            return;
        }
        if (!GunDataHelper.canFireState(held) || !FIRE_GATE.tryAcquire(shooter.getUUID(), nowNs, minIntervalNs)) {
            return;
        }

        // 開鏡：彈道緊貼螢幕中心。腰射：取槍管實際指向，不吸附到畫面中心。
        // 起點若隔著方塊（貼牆時槍口穿牆）退回眼睛
        MuzzleLine line = ads ? MuzzleLine.alongView(aimYaw, aimPitch) : muzzle.sanitized(aimYaw, aimPitch);
        long tick = shooter.level().getGameTime();
        if (!ads) {
            // 腰射彈道：垂直封頂＋左右定點飄移（伺服器權威；客戶端用同一套狀態機預測槍身 40% 跟隨）
            // 整條槍管線繞眼睛轉，與第一人稱槍身繞相機原點轉的方式一致
            SprayPattern.Shot spray = SprayPattern.fire(held.get(PgDataComponents.SPRAY_STATE.get()), tick,
                def.ballisticsProfile().spray(), def.fireIntervalMs());
            held.set(PgDataComponents.SPRAY_STATE.get(), spray.next());
            line = new MuzzleLine(
                SprayPattern.rotateInView(line.offset(), aimYaw, aimPitch, spray.pitch(), spray.yaw()),
                SprayPattern.rotateInView(line.dir(), aimYaw, aimPitch, spray.pitch(), spray.yaw()).normalize());
        }
        Vec3 eye = shooter.getEyePosition();
        Vec3 origin = eye.add(line.offset());
        if (shooter.level().clip(new ClipContext(eye, origin, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter))
                .getType() != HitResult.Type.MISS) {
            origin = eye;
        }
        // 散射用擊發前的累積值算；之後這一發才記進累積（開鏡開火也累積，但開鏡散射不吃它）
        double spreadDeg = currentSpreadDeg(shooter, held, def, ads);
        if (ads && def.pelletCount() <= 1) {
            // 開鏡單發彈：子彈正中準心（螢幕中心）不加任何隨機散布，首發與連射都和準心 1:1；
            // 開鏡後座只動玩家視角（客戶端 AdsRecoil），所以每發仍沿當下視角正中央射出。霰彈多彈丸保留散布
            spreadDeg = 0.0;
        } else if (!ads) {
            spreadDeg = RecoilAccumulation.hipSpreadDeg(def, statsOf(held, def), spreadDeg,
                RecoilAccumulation.current(held, def, tick));
        }
        float perShotScale = (float) statsOf(held, def).recoilMultiplier()
            * WeaponHandling.recoilPostureScale(ProneManager.isProne(shooter.getUUID()), shooter.isCrouching());
        executeShot(shooter.level(), shooter, held, def, origin, line.dir(), ads, spreadDeg);
        RecoilAccumulation.addShot(held, def, tick, perShotScale);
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
        int ammo = GunDataHelper.getAmmoCount(gunStack);
        if (ammo <= 0) return false;
        if (!FIRE_GATE.tryAcquire(shooter.getUUID(), nowNs, minIntervalNs)) return false;

        // AI 假人不套後座累積：沿用原本的圓錐散布
        executeShot(sl, shooter, gunStack, def, shooter.getEyePosition(), aimDir.normalize(), ads,
            currentSpreadDeg(shooter, gunStack, def, ads));
        return true;
    }

    private static WeaponDefinition.EffectiveStats statsOf(ItemStack held, WeaponDefinition def) {
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        return stats != null ? stats : def.computeEffectiveStats(java.util.List.of());
    }

    /** 擊發瞬間的散布角；要在 markShooting 解除衝刺之前呼叫。 */
    private static double currentSpreadDeg(LivingEntity shooter, ItemStack held, WeaponDefinition def, boolean ads) {
        return PgBulletBallistics.computeSpreadDeg(def, statsOf(held, def), ads, shooter.isCrouching(),
            ProneManager.isProne(shooter.getUUID()), shooter.isSprinting(), !shooter.onGround(),
            WallClimb.isSliding(shooter), GunDataHelper.isLaserActive(held));
    }

    private static void executeShot(ServerLevel level, LivingEntity shooter, ItemStack held,
                                    WeaponDefinition def, Vec3 origin, Vec3 aimDir, boolean ads, double spreadDeg) {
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

        WeaponDefinition.EffectiveStats stats = statsOf(held, def);
        boolean suppressed = silenced || stats.soundRangeMultiplier() < 0.62;
        float heat = GunDataHelper.addBarrelHeat(held, suppressed, System.currentTimeMillis());

        PgBulletBallistics.fireShot(level, shooter, def, origin, aimDir, spreadDeg, suppressed, heat);
        broadcastGunshotAudio(level, shooter, def, stats.soundRangeMultiplier());
    }

    public static void tryCycleFireMode(@Nullable ServerPlayer shooter) {
        if (shooter == null || !shooter.isAlive() || ActionLock.blocksActions(shooter)) return;
        ItemStack held = shooter.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held) || GunDataHelper.isReloading(held)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        if (def == null || def.fireModes().size() < 2) return; // 只有一種模式（Glock 純半自動）：沒有東西可切
        FireMode next = GunDataHelper.cycleFireMode(held);
        if (next == null) return;
        WeaponActionAudio.play(shooter, PgSounds.WEAPON_FIRE_MODE.get(), 0.65f, 1.0f);
        shooter.sendOverlayMessage(Component.literal("射擊模式：" + next.zhLabel).withStyle(ChatFormatting.AQUA));
    }

    /** 這把槍的開火音效（客戶端本人播放與伺服器廣播共用）；有專屬消音槍聲的槍（M416＋SOCOM556）依裝配狀態切換。 */
    public static SoundEvent fireSound(WeaponDefinition def, boolean suppressed) {
        if ("m416".equals(def.id())) {
            return suppressed ? PgSounds.WEAPON_M416_FIRE_SUPPRESSED.get() : PgSounds.WEAPON_M416_FIRE.get();
        }
        return suppressed ? PgSounds.WEAPON_SUPPRESSED_FIRE.get() : switch (def.id()) {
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
    }

    private static void broadcastGunshotAudio(ServerLevel level, LivingEntity shooter, WeaponDefinition def, double soundRangeMult) {
        boolean suppressed = soundRangeMult < 0.62;
        SoundEvent sound = fireSound(def, suppressed);
        float pitchJitter = 0.96f + level.getRandom().nextFloat() * 0.08f;
        float baseVol = suppressed ? 1.1f : switch (def.category()) {
            case SR -> 3.0f;
            case SG -> 2.4f;
            case DMR, AR -> 2.0f;
            case SMG, PISTOL -> 1.5f;
        };
        float finalVol = (float) Math.max(0.35, Math.min(4.0, baseVol * soundRangeMult));
        // 開槍者本人的槍聲由客戶端扣扳機當下播放（ClientGunInput），這裡只廣播給周圍其他人
        level.playSound(shooter instanceof ServerPlayer sp ? sp : null,
            shooter.getX(), shooter.getEyeY(), shooter.getZ(), sound, SoundSource.PLAYERS, finalVol, pitchJitter);
    }

    public static void clearEntity(@Nullable UUID id) {
        if (id != null) FIRE_GATE.clear(id);
    }
}
