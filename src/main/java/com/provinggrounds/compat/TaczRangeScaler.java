package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;

/**
 * 檔案: TaczRangeScaler.java
 * 目的: 依槍種放大 TACZ 子彈最遠飛行射程（配合雙端 32 區塊／512 格追蹤與渲染距離）：
 *   - 狙擊槍（sniper）／重武器（rpg，爆炸性）：無限（存活 6000 tick）
 *   - 其他槍（機槍、步槍、衝鋒槍、手槍、霰彈）：不限射程，子彈最多存活 10 秒，靠 GunBalance 的線性距離減傷平衡（計劃書 42）
 *   僅透過反射操作 EntityKineticBullet.life（保留 TACZ 原生距離傷害衰減與彈道下墜），符合 checkGunModIsolation 隔離規則。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class TaczRangeScaler {

    private static final String BULLET_CLASS = "com.tacz.guns.entity.EntityKineticBullet";
    /** 「無限射程」：子彈存活 6000 tick（5 分鐘），實際只受區塊未載入、撞到東西或出世界限制。 */
    public static final double UNLIMITED = Double.POSITIVE_INFINITY;
    public static final int UNLIMITED_LIFE = 6000;
    /** 其他槍的子彈最多存在 10 秒（實際上等於無限，又不會堆積）。 */
    public static final int BULLET_LIFE = 200;
    private static Field lifeField;
    private static boolean fieldAttempted;

    private TaczRangeScaler() {}

    /** 依槍種回傳目標最遠射程（格）。 */
    public static double targetRangeForGunType(String gunType) {
        if (gunType == null) return 0.0;
        return switch (gunType.toLowerCase(java.util.Locale.ROOT)) {
            case "sniper", "dmr", "rpg" -> UNLIMITED;
            default -> 0.0; // 其他槍不限射程，靠距離減傷平衡（子彈最多存活 BULLET_LIFE）
        };
    }

    @SubscribeEvent
    public static void onBulletSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (!BULLET_CLASS.equals(entity.getClass().getName())) return;
        Field lf = resolveLifeField(entity.getClass());
        if (lf == null) return;

        String gunType = null;
        if (entity instanceof Projectile proj && proj.getOwner() instanceof LivingEntity shooter) {
            gunType = GunCompat.gunType(shooter.getMainHandItem());
        }
        double targetRange = targetRangeForGunType(gunType);
        int wantLife = targetRange == UNLIMITED ? UNLIMITED_LIFE : BULLET_LIFE;

        try {
            int curLife = lf.getInt(entity);
            if (wantLife > curLife) {
                lf.setInt(entity, wantLife);
            }
        } catch (IllegalAccessException | RuntimeException ignored) {}
    }

    private static Field resolveLifeField(Class<?> cls) {
        if (fieldAttempted) return lifeField;
        fieldAttempted = true;
        try {
            Field f = cls.getDeclaredField("life");
            f.setAccessible(true);
            lifeField = f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            ProvingGroundsMod.LOGGER.debug("TACZ bullet life field unavailable: {}", e.toString());
        }
        return lifeField;
    }
}
