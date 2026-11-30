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
public final class TaczBot {

    public enum Shot { FIRED, WAIT, NEED_DRAW, NEED_BOLT, NO_AMMO, SPRINTING, FAILED }

    private static Method fromLiving, draw, shoot, reload, aim, bolt, dataHolder, reloadState, stateType, isReloading;
    private static Method getIGun, ammoCount, inBarrel, getIAmmo, ammoOfGun;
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
        if (!init()) return;
        try {
            aim.invoke(op(e), aiming);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    public static void reload(LivingEntity e) {
        if (!init()) return;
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

    private static final java.util.Map<Object, double[]> BALLISTICS = new java.util.concurrent.ConcurrentHashMap<>();

    /** 這把槍的子彈飛行資料 {每 tick 速度（格）、每 tick 下墜、每 tick 阻力}；查不到回傳 null。算提前量用。 */
    @javax.annotation.Nullable
    public static double[] ballistics(ItemStack gun) {
        if (!init() || gun.isEmpty()) return null;
        try {
            Object g = getIGun.invoke(null, gun);
            if (g == null) return null;
            Object id = g.getClass().getMethod("getGunId", ItemStack.class).invoke(g, gun);
            double[] cached = BALLISTICS.get(id);
            if (cached != null) return cached;
            Object opt = Class.forName("com.tacz.guns.api.TimelessAPI")
                .getMethod("getCommonGunIndex", net.minecraft.resources.ResourceLocation.class).invoke(null, id);
            if (!(opt instanceof java.util.Optional<?> o) || o.isEmpty()) return null;
            Object data = o.get().getClass().getMethod("getGunData").invoke(o.get());
            Object bullet = data.getClass().getMethod("getBulletData").invoke(data);
            double[] out = {
                ((Number) bullet.getClass().getMethod("getSpeed").invoke(bullet)).doubleValue() / 20.0,
                ((Number) bullet.getClass().getMethod("getGravity").invoke(bullet)).doubleValue(),
                ((Number) bullet.getClass().getMethod("getFriction").invoke(bullet)).doubleValue() };
            BALLISTICS.put(id, out);
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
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
