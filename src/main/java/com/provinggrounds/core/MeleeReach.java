package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: MeleeReach.java
 * 目的: 計畫書 AP-03：所有近戰武器（#provinggrounds:melee）的攻擊距離統一 2.25 格。
 *       距離＝攻擊者眼睛到目標碰撞箱最近點。lrtactical 的命中判定由 LrMeleeReachMixin 改。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MeleeReach {

    public static final double REACH = 2.25;
    /** 伺服器驗證真人玩家時的容差（客戶端與伺服器位置有延遲差）。 */
    public static final double NET_SLACK = 0.75;

    private MeleeReach() {}

    public static boolean holdingMelee(LivingEntity e) {
        return e.getMainHandItem().is(GunCompat.MELEE);
    }

    public static boolean within(LivingEntity attacker, Entity target, double slack) {
        Vec3 eye = attacker.getEyePosition();
        AABB b = target.getBoundingBox();
        double dx = eye.x - Mth.clamp(eye.x, b.minX, b.maxX);
        double dy = eye.y - Mth.clamp(eye.y, b.minY, b.maxY);
        double dz = eye.z - Mth.clamp(eye.z, b.minZ, b.maxZ);
        double r = REACH + slack;
        return dx * dx + dy * dy + dz * dz <= r * r + 1e-6;
    }

    /** 拿著近戰武器走原版攻擊時同樣受限。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent event) {
        var p = event.getEntity();
        if (holdingMelee(p) && !within(p, event.getTarget(), p.level().isClientSide ? 0 : NET_SLACK)) event.setCanceled(true);
    }
}
