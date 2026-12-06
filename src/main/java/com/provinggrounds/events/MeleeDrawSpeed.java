package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: MeleeDrawSpeed.java
 * 目的: 拔刀動畫播完才有跑速加成（所有模式，只在伺服器執行）。
 *   大逃殺有「拿近戰武器 = melee_speed_multiplier」的規則（BRMovement）。
 *   這裡記錄玩家「這一把刀是什麼時候拿出來的」（換格、換武器都重新計時），在拔刀時間（設定 melee_draw_ticks）內：
 *     - 加一個剛好抵銷刀子速度屬性的暫時修改（不寫進存檔），所以拔刀期間跟拿刀前一樣快；
 *     - drawn() 回傳 false，BRMovement 也先不套用近戰速度。
 *   動畫播完就移除抵銷修改、drawn() 回傳 true。
 *   執行者：每位線上玩家（PlayerTickEvent，伺服器端）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MeleeDrawSpeed {

    private static final Identifier CANCEL_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_melee_drawing");

    /** 玩家目前拿著的那一把（格子＋武器）與拿出來的時間（遊戲刻）。 */
    private record Held(int slot, String weapon, long since) {}
    private static final Map<UUID, Held> HELD = new HashMap<>();

    private MeleeDrawSpeed() {}

    /** 重新開始拔刀計時（例如攀爬收起武器結束後，重新拔出近戰武器）。 */
    public static void restartDraw(ServerPlayer p) {
        if (p != null) HELD.remove(p.getUUID());
    }

    /** 手上拿著近戰武器，而且拔刀動畫已經播完。 */
    public static boolean drawn(ServerPlayer p) {
        ItemStack stack = p.getMainHandItem();
        if (!stack.is(GunCompat.MELEE)) return false;
        Held h = HELD.get(p.getUUID());
        if (h == null || h.slot() != p.getInventory().getSelectedSlot() || !h.weapon().equals(weaponId(stack))) return false; // 這 tick 剛換：還沒拔完
        return p.level().getGameTime() - h.since() >= drawTicks(h.weapon());
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        ItemStack stack = p.getMainHandItem();
        AttributeInstance attr = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        if (!stack.is(GunCompat.MELEE)) {
            HELD.remove(p.getUUID());
            if (attr.getModifier(CANCEL_ID) != null) attr.removeModifier(CANCEL_ID);
            return;
        }
        long now = p.level().getGameTime();
        String weapon = weaponId(stack);
        int slot = p.getInventory().getSelectedSlot();
        Held h = HELD.get(p.getUUID());
        if (h == null || h.slot() != slot || !h.weapon().equals(weapon)) {
            h = new Held(slot, weapon, now);
            HELD.put(p.getUUID(), h);
        }
        boolean drawing = now - h.since() < drawTicks(weapon);
        AttributeModifier cur = attr.getModifier(CANCEL_ID);
        if (!drawing) {
            if (cur != null) attr.removeModifier(CANCEL_ID);
            return;
        }
        AttributeModifier want = cancelFor(stack);
        if (want == null) {
            if (cur != null) attr.removeModifier(CANCEL_ID);
        } else if (cur == null || cur.operation() != want.operation() || Math.abs(cur.amount() - want.amount()) > 1e-6) {
            if (cur != null) attr.removeModifier(CANCEL_ID);
            attr.addTransientModifier(want);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        HELD.remove(event.getEntity().getUUID());
    }

    /**
     * 算出剛好抵銷這把武器移動速度屬性的修改（只抵銷第一個；刀子只有一個速度屬性）：
     * 加法 / 乘基礎值 → 取負號；乘總值 (1 + a) → 乘 1 / (1 + a)。
     */
    private static AttributeModifier cancelFor(ItemStack stack) {
        AttributeModifier[] found = new AttributeModifier[1];
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attr, m) -> {
            if (found[0] != null || !attr.equals(Attributes.MOVEMENT_SPEED)) return;
            double a = m.amount();
            if (a == 0) return;
            double amount = m.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL ? 1.0 / (1.0 + a) - 1.0 : -a;
            found[0] = new AttributeModifier(CANCEL_ID, amount, m.operation());
        });
        return found[0];
    }

    private static String weaponId(ItemStack stack) {
        return String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static int drawTicks(String weapon) {
        try {
            for (String s : PGConfig.SERVER.meleeDrawTicks.get()) {
                int eq = s.lastIndexOf('=');
                if (eq > 0 && s.substring(0, eq).trim().equals(weapon)) {
                    try { return Math.max(0, Integer.parseInt(s.substring(eq + 1).trim())); } catch (NumberFormatException ignored) {}
                }
            }
            return PGConfig.SERVER.meleeDrawTicksDefault.get();
        } catch (IllegalStateException e) {
            return 20; // 設定還沒載入
        }
    }
}
