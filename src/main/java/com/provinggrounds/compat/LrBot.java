package com.provinggrounds.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 檔案: LrBot.java
 * 目的: 讓 AI 用 lrtactical 近戰武器揮刀（呼叫模組自己的攻擊方法，傷害與玩家相同）。反射呼叫。
 */
public final class LrBot {

    private static Method of, attack;
    private static Object left;
    private static boolean ready, failed;

    private LrBot() {}

    private static synchronized boolean init() {
        if (ready) return true;
        if (failed || !ModList.get().isLoaded("lrtactical")) return false;
        try {
            Class<?> melee = Class.forName("me.xjqsh.lrtactical.api.item.IMeleeWeapon");
            Class<?> action = Class.forName("me.xjqsh.lrtactical.api.melee.MeleeAction");
            of = melee.getMethod("of", ItemStack.class);
            attack = melee.getMethod("attack", Player.class, ItemStack.class, action, List.class);
            for (Object a : action.getEnumConstants()) if (((Enum<?>) a).name().equals("LEFT")) left = a;
            ready = left != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
        }
        return ready;
    }

    /** 用手上的近戰武器打目標一下；不是 lrtactical 武器時用原版攻擊。 */
    public static void swing(Player p, Entity target) {
        if (com.provinggrounds.core.DiveLock.fireLocked(p)) return; // 計畫書 AN／AP：飛撲中與落地冷卻中不能近戰
        ItemStack held = p.getMainHandItem();
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        if (!com.provinggrounds.core.MeleeReach.within(p, target, 0)) return; // 計畫書 AP-03：超過 2.25 格揮空
        if (init()) {
            try {
                Object weapon = of.invoke(null, held);
                if (weapon != null) {
                    attack.invoke(weapon, p, held, left, List.of(target));
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
        }
        p.attack(target);
    }
}
