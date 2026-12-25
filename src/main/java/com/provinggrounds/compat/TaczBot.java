package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * 檔案: TaczBot.java
 * 目的: 讓伺服器操作的 AI 像玩家一樣使用 TACZ 槍械（切槍、開鏡、開槍、拉栓、換彈）與查詢彈藥。
 *       全部反射呼叫；換彈照 TACZ 規則從身上的子彈扣，不會憑空產生。沒裝 TACZ 時什麼都不做。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class TaczBot {

    public enum Shot { FIRED, WAIT, NEED_DRAW, NEED_BOLT, NO_AMMO, SPRINTING, FAILED }

    private static Method fromLiving, draw, shoot, reload, aim, bolt, dataHolder, reloadState, stateType, isReloading;
    private static Method getIGun, ammoCount, inBarrel, getIAmmo, ammoOfGun, setAmmoCount, setInBarrel;
    private static java.lang.reflect.Constructor<?> entityResult;
    private static boolean entityResultTried;
    private static Field baseTimestamp;
    private static boolean ready, failed;

    private TaczBot() {}

    private static synchronized boolean init() {
        if (ready) return true;
        if (failed || !ModList.get().isLoaded("tacz")) return false;
        try {
            Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            fromLiving = op.getMethod("fromLivingEntity", LivingEntity.class);
            draw = op.getMethod("draw", Supplier.class);
            shoot = op.getMethod("shoot", Supplier.class, Supplier.class, long.class);
            reload = op.getMethod("reload");
            aim = op.getMethod("aim", boolean.class);
            bolt = op.getMethod("bolt");
            dataHolder = op.getMethod("getDataHolder");
            reloadState = op.getMethod("getSynReloadState");
            stateType = Class.forName("com.tacz.guns.api.entity.ReloadState").getMethod("getStateType");
            isReloading = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType").getMethod("isReloading");
            baseTimestamp = Class.forName("com.tacz.guns.entity.shooter.ShooterDataHolder").getField("baseTimestamp");
            Class<?> gun = Class.forName("com.tacz.guns.api.item.IGun");
            getIGun = gun.getMethod("getIGunOrNull", ItemStack.class);
            ammoCount = gun.getMethod("getCurrentAmmoCount", ItemStack.class);
            inBarrel = gun.getMethod("hasBulletInBarrel", ItemStack.class);
            setAmmoCount = gun.getMethod("setCurrentAmmoCount", ItemStack.class, int.class);
            setInBarrel = gun.getMethod("setBulletInBarrel", ItemStack.class, boolean.class);
            Class<?> ammo = Class.forName("com.tacz.guns.api.item.IAmmo");
            getIAmmo = ammo.getMethod("getIAmmoOrNull", ItemStack.class);
            ammoOfGun = ammo.getMethod("isAmmoOfGun", ItemStack.class, ItemStack.class);
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            ProvingGroundsMod.LOGGER.warn("TACZ AI support disabled: {}", e.toString());
        }
        return ready;
    }

    private static Object op(LivingEntity e) throws ReflectiveOperationException {
        return fromLiving.invoke(null, e);
    }

    /** 拿起主手的槍（切到槍的那一格後呼叫）。 */
    public static void draw(LivingEntity e) {
        if (!init()) return;
        try {
            Supplier<ItemStack> held = e::getMainHandItem;
            draw.invoke(op(e), held);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    public static void aim(LivingEntity e, boolean aiming) {
        if (aiming && com.provinggrounds.core.DiveLock.weaponsLocked(e)) return; // 身法中與落地冷卻中不能開鏡
        if (aiming && e.hasEffect(com.provinggrounds.special.SpecialRegistry.NO_ADS.get())) return; // 盲狙大師
        if (!init()) return;
        try {
            aim.invoke(op(e), aiming);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    public static void reload(LivingEntity e) {
        if (!init() || com.provinggrounds.core.DiveLock.weaponsLocked(e)) return;
        try {
            reload.invoke(op(e));
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    public static void bolt(LivingEntity e) {
        if (!init()) return;
        try {
            bolt.invoke(op(e));
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    public static boolean isReloading(LivingEntity e) {
        if (!init()) return false;
        try {
            Object state = reloadState.invoke(op(e));
            return state != null && (Boolean) isReloading.invoke(stateType.invoke(state));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /** 朝指定角度開一次槍。 */
    public static Shot shoot(LivingEntity e, float pitch, float yaw) {
        if (!init()) return Shot.FAILED;
        if (com.provinggrounds.core.DiveLock.fireLocked(e)) return Shot.WAIT; // 身法中與落地冷卻中不開火
        try {
            Object operator = op(e);
            long timestamp = System.currentTimeMillis() - baseTimestamp.getLong(dataHolder.invoke(operator));
            Supplier<Float> p = () -> pitch;
            Supplier<Float> y = () -> yaw;
            String r = String.valueOf(shoot.invoke(operator, p, y, timestamp));
            return switch (r) {
                case "SUCCESS" -> Shot.FIRED;
                case "NOT_DRAW" -> Shot.NEED_DRAW;
                case "NEED_BOLT" -> Shot.NEED_BOLT;
                case "NO_AMMO" -> Shot.NO_AMMO;
                case "IS_SPRINTING" -> Shot.SPRINTING;
                case "COOL_DOWN", "IS_RELOADING", "IS_DRAWING", "IS_BOLTING", "IS_MELEE", "NETWORK_FAIL", "OVERHEATED" -> Shot.WAIT;
                default -> Shot.FAILED;
            };
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return Shot.FAILED;
        }
    }

    private static final java.util.Map<net.minecraft.resources.ResourceLocation, Integer> MAG_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** 這把槍的基礎彈匣容量（讀 TACZ 槍械資料）；查不到回傳 0，由呼叫端依槍種給預設值。 */
    public static int magCapacity(ItemStack gun) {
        if (!init() || gun.isEmpty()) return 0;
        try {
            Object g = getIGun.invoke(null, gun);
            if (g == null) return 0;
            net.minecraft.resources.ResourceLocation id = (net.minecraft.resources.ResourceLocation) g.getClass().getMethod("getGunId", ItemStack.class).invoke(g, gun);
            Integer cached = MAG_CACHE.get(id);
            if (cached != null) return cached;
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Object opt = api.getMethod("getCommonGunIndex", net.minecraft.resources.ResourceLocation.class).invoke(null, id);
            int cap = 0;
            if (opt instanceof java.util.Optional<?> o && o.isPresent()) {
                Object data = o.get().getClass().getMethod("getGunData").invoke(o.get());
                cap = (Integer) data.getClass().getMethod("getAmmoAmount").invoke(data);
            }
            MAG_CACHE.put(id, cap);
            return cap;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return 0;
        }
    }

    /** 槍裡（彈匣＋槍膛）的子彈數。 */
    public static int loaded(ItemStack gun) {
        if (!init() || gun.isEmpty()) return 0;
        try {
            Object g = getIGun.invoke(null, gun);
            if (g == null) return 0;
            int n = (Integer) ammoCount.invoke(g, gun);
            return n + ((Boolean) inBarrel.invoke(g, gun) ? 1 : 0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /** 直接設定彈匣與槍膛的子彈（忘記換彈：0 發、槍膛空）。 */
    public static void setLoaded(ItemStack gun, int count, boolean barrel) {
        if (!init() || gun.isEmpty()) return;
        try {
            Object g = getIGun.invoke(null, gun);
            if (g == null) return;
            setAmmoCount.invoke(g, gun, count);
            setInBarrel.invoke(g, gun, barrel);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    /** 組一個 TACZ 的「打中 target 的頭」結果（大頭模式，TaczBigHeadMixin 用）；做不出來回傳 null。 */
    @javax.annotation.Nullable
    public static Object headshotResult(net.minecraft.world.entity.Entity target, net.minecraft.world.phys.Vec3 at) {
        try {
            if (!entityResultTried) {
                entityResultTried = true;
                entityResult = Class.forName("com.tacz.guns.entity.EntityKineticBullet$EntityResult")
                    .getConstructor(net.minecraft.world.entity.Entity.class, net.minecraft.world.phys.Vec3.class, boolean.class);
            }
            return entityResult == null ? null : entityResult.newInstance(target, at, true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** 實際射出的子彈量到的飛行資料，依槍的 ID 記錄。 */
    private static final java.util.Map<net.minecraft.resources.ResourceLocation, double[]> BALLISTICS = new java.util.concurrent.ConcurrentHashMap<>();
    private static Field bulletGravity, bulletFriction;
    private static boolean bulletFieldsTried;

    /**
     * 這把槍子彈的實際飛行資料 {每 tick 初速（格）、每 tick 下墜、每 tick 阻力、出膛點相對眼睛的高度}。
     * 取自真正射出的子彈實體（含伺服器的全域彈速倍率與配件影響）；這把槍還沒開過第一槍時回傳 null（直瞄）。
     */
    @javax.annotation.Nullable
    public static double[] ballistics(ItemStack gun) {
        var id = GunCompat.gunId(gun);
        return id == null ? null : BALLISTICS.get(id);
    }

    /** 子彈生成時量一次它的初速、重力、阻力與出膛位置。 */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onBulletSpawn(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        var entity = event.getEntity();
        if (!"com.tacz.guns.entity.EntityKineticBullet".equals(entity.getClass().getName())
            || !(entity instanceof net.minecraft.world.entity.projectile.Projectile bullet)
            || !(bullet.getOwner() instanceof LivingEntity shooter)) return;
        var id = GunCompat.gunId(shooter.getMainHandItem());
        double speed = entity.getDeltaMovement().length();
        if (id == null || speed < 0.1) return;
        if (!bulletFieldsTried) {
            bulletFieldsTried = true;
            try {
                bulletGravity = entity.getClass().getDeclaredField("gravity");
                bulletGravity.setAccessible(true);
                bulletFriction = entity.getClass().getDeclaredField("friction");
                bulletFriction.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException e) {
                ProvingGroundsMod.LOGGER.warn("AI ballistics unavailable, aiming straight: {}", e.toString());
            }
        }
        if (bulletGravity == null || bulletFriction == null) return;
        try {
            double originDy = Math.max(-0.35, Math.min(0.1, entity.getY() - shooter.getEyeY()));
            BALLISTICS.put(id, new double[] { speed, bulletGravity.getFloat(entity), bulletFriction.getFloat(entity), originDy });
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    /** 這疊物品是不是這把槍的子彈。 */
    public static boolean isAmmoFor(ItemStack gun, ItemStack ammo) {
        if (!init() || gun.isEmpty() || ammo.isEmpty()) return false;
        try {
            Object a = getIAmmo.invoke(null, ammo);
            return a != null && (Boolean) ammoOfGun.invoke(a, gun, ammo);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
