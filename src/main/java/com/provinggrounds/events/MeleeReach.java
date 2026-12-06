package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: MeleeReach.java
 * 目的: 原生近戰武器的攻擊距離與傷害平衡。
 *   拿起近戰武器直接攻擊時，從攻擊者眼睛到目標碰撞箱最近點的距離超過 melee_reach_v1（預設 1.75 格）就取消傷害。
 *   傷害平衡：左鍵輕擊 melee_light_damage_v1（預設 20）、右鍵重擊 melee_heavy_damage_v1（預設 55，原始 >= 100 觸發）。
 *   背刺：從背後（對方面向的反方向左右 60 度內）傷害 × melee_backstab_multiplier_v1（預設 2，刺客 ×3）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MeleeReach {

    private MeleeReach() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker) || event.getSource().getDirectEntity() != attacker) return;
        if (!attacker.getMainHandItem().is(GunCompat.MELEE)) return;
        double reach;
        try { reach = PGConfig.SERVER.meleeReach.get(); } catch (IllegalStateException e) { return; }
        LivingEntity target = event.getEntity();
        if (distanceToBox(attacker.getEyePosition(), target.getBoundingBox()) > reach) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onHurt(LivingDamageEvent.Pre event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker) || event.getSource().getDirectEntity() != attacker) return;
        if (!attacker.getMainHandItem().is(GunCompat.MELEE)) return;
        try {
            boolean heavy = event.getNewDamage() >= 100f; // 右鍵重擊是左鍵的 10 倍
            double dmg = heavy ? PGConfig.SERVER.meleeHeavyDamage.get() : PGConfig.SERVER.meleeLightDamage.get();
            if (behind(attacker, event.getEntity())) {
                // 刺客背刺 ×3，其他職業照設定（預設 ×2）
                double mult = com.provinggrounds.modes.arena.ClassCombatEvents.isClass(attacker, com.provinggrounds.modes.arena.ArenaClass.ASSASSIN)
                    ? 3.0 : PGConfig.SERVER.meleeBackstabMultiplier.get();
                dmg *= mult;
            }
            event.setNewDamage((float) dmg);
        } catch (IllegalStateException ignored) {
            // 設定還沒載入：照原本
        }
    }

    /** 攻擊者在對方背後：從對方指向攻擊者的水平方向，和對方面向的反方向相差 60 度以內。 */
    private static boolean behind(ServerPlayer attacker, LivingEntity target) {
        Vec3 face = Vec3.directionFromRotation(0, target.getYHeadRot());
        Vec3 toAttacker = new Vec3(attacker.getX() - target.getX(), 0, attacker.getZ() - target.getZ());
        if (toAttacker.lengthSqr() < 1e-6) return false;
        return face.dot(toAttacker.normalize()) <= -0.5; // cos(120°)
    }

    /** 點到方框最近一點的距離（點在方框裡 = 0）。 */
    private static double distanceToBox(Vec3 p, AABB b) {
        double dx = Math.max(Math.max(b.minX - p.x, 0), p.x - b.maxX);
        double dy = Math.max(Math.max(b.minY - p.y, 0), p.y - b.maxY);
        double dz = Math.max(Math.max(b.minZ - p.z, 0), p.z - b.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
