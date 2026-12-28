package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * 檔案: SpecialMags.java
 * 目的: 特殊彈匣（TACZ 的 ammo_mod_* 擴容彈匣：穿甲 fmj、空尖 hp、燃燒 i、獨頭 slug）的傷害規則（第 8 批）。
 *   - 特殊彈匣只有大逃殺拿得到；團隊模式、迷你死鬥的選槍與商店都不給（{@link #isSpecial}）。
 *   - 槍包資料不改，所以數值用「相對 TACZ 已經套用的傷害倍率」換算：
 *       穿甲 fmj：TACZ damage ×0.9；目標 對護盾 ×1.25、對血量 ×0.90（相對普通子彈）
 *       空尖 hp ：TACZ damage ×1.3；目標 對護盾 ×0.80、對血量 ×1.20
 *       燃燒 i  ：TACZ damage ×1.1；目標 傷害不加成（×1.0），命中燃燒 5 秒、每秒 3 血（{@link BulletBurn}）
 *       獨頭 slug：不變
 *     換算結果（shield／hp）乘在 TACZ 算好的傷害上。TACZ 之後若改了這四個配件的 damage.multiplier，要同步改 TACZ_DAMAGE。
 *   - 判斷用射擊者「手上那把槍」目前裝的彈匣（子彈飛行中換槍的極端情況不處理）。
 * 執行者: 伺服器（events/ArmorEvents 呼叫）。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.provinggrounds.ProvingGroundsMod.MOD_ID)
public final class SpecialMags {

    /** 一種特殊彈匣的結果倍率（已換算成「乘在 TACZ 算好的傷害上」）。 */
    public record Effect(double shield, double hp, boolean burn) {}

    /** 目標倍率（相對普通子彈）：{ 對護盾, 對血量 }。 */
    private static final Map<String, double[]> TARGET = Map.of(
        "ammo_mod_fmj", new double[] { 1.25, 0.90 },
        "ammo_mod_hp", new double[] { 0.80, 1.20 },
        "ammo_mod_i", new double[] { 1.00, 1.00 });
    /** TACZ 資料裡這些配件已經套用的 damage.multiplier（ammo_mod_*_data.json）。 */
    private static final Map<String, Double> TACZ_DAMAGE = Map.of(
        "ammo_mod_fmj", 0.9, "ammo_mod_hp", 1.3, "ammo_mod_i", 1.1);

    private SpecialMags() {}

    /** 是不是特殊彈匣（ammo_mod_ 開頭，含高爆、過壓）。id 可以帶命名空間。 */
    public static boolean isSpecial(@Nullable String attachmentId) {
        return path(attachmentId).startsWith("ammo_mod_");
    }

    public static boolean isSpecial(ItemStack attachment) {
        if (attachment.isEmpty() || attachment.getTag() == null) return false;
        return isSpecial(attachment.getTag().getString("AttachmentId"));
    }

    private static String path(@Nullable String id) {
        if (id == null) return "";
        int i = id.indexOf(':');
        return i >= 0 ? id.substring(i + 1) : id;
    }

    /** 這個彈匣的效果；不是會改傷害的特殊彈匣（含獨頭）回傳 null。純計算，單元測試用。 */
    @Nullable
    public static Effect effectOf(@Nullable String attachmentId) {
        String p = path(attachmentId);
        double[] t = TARGET.get(p);
        if (t == null) return null;
        double tacz = TACZ_DAMAGE.get(p);
        return new Effect(t[0] / tacz, t[1] / tacz, p.equals("ammo_mod_i"));
    }

    private static final String BULLET_TAG = "pg_mag";

    /** 子彈生成的那一刻記下射擊者手上那把槍裝的彈匣（子彈飛行中換槍也不影響傷害）。 */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onBulletSpawn(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity e = event.getEntity();
        if (!"com.tacz.guns.entity.EntityKineticBullet".equals(e.getClass().getName())
            || !(e instanceof net.minecraft.world.entity.projectile.Projectile bullet)
            || !(bullet.getOwner() instanceof LivingEntity shooter)) return;
        ItemStack gun = shooter.getMainHandItem();
        String id = gun.isEmpty() || GunCompat.gunId(gun) == null ? null : GunCompat.installedAttachmentId(gun, "EXTENDED_MAG");
        e.getPersistentData().putString(BULLET_TAG, id == null ? "" : id);
    }

    /** 這發子彈的特殊彈匣效果（以生成時記的為準；沒記錄才看射擊者現在手上的槍）。 */
    @Nullable
    public static Effect of(@Nullable Entity bullet, @Nullable Entity shooter) {
        if (bullet != null && bullet.getPersistentData().contains(BULLET_TAG)) return effectOf(bullet.getPersistentData().getString(BULLET_TAG));
        return of(shooter);
    }

    /** 射擊者手上那把槍裝的特殊彈匣效果；不是槍、沒裝或不影響傷害回傳 null。 */
    @Nullable
    public static Effect of(@Nullable Entity shooter) {
        if (!(shooter instanceof LivingEntity le)) return null;
        ItemStack gun = le.getMainHandItem();
        if (gun.isEmpty() || GunCompat.gunId(gun) == null) return null;
        return effectOf(GunCompat.installedAttachmentId(gun, "EXTENDED_MAG"));
    }
}
