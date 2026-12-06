package com.provinggrounds.item;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.MeleeReach;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * 檔案: PgMeleeOps.java
 * 目的: 供 AI 與伺服器邏輯使用的原生近戰揮擊驅動（取代舊版外部模組近戰反射橋接）。
 */
public final class PgMeleeOps {

    private PgMeleeOps() {}

    /** 用主手武器揮擊目標；受飛撲鎖定與近戰攻擊距離限制。 */
    public static void swing(Player attacker, Entity target) {
        if (attacker == null || target == null || DiveLock.fireLocked(attacker)) return;
        attacker.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        if (!MeleeReach.within(attacker, target, 0)) return;
        if (attacker instanceof ServerPlayer sp) {
            double dmg = 20.0;
            try {
                dmg = PGConfig.SERVER.meleeLightDamage.get();
            } catch (IllegalStateException ignored) {}
            target.hurt(sp.damageSources().playerAttack(sp), (float) dmg);
        } else {
            attacker.attack(target);
        }
    }
}
