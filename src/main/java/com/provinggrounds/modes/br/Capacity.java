package com.provinggrounds.modes.br;

import com.provinggrounds.compat.GunCompat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

/**
 * 檔案: Capacity.java
 * 目的: 容量制背包（計劃書 34 階段 1，只用於大逃殺）。
 *   容量＝150＋150×背包等級（無／一／二／三級＝150／300／450／600）。物品依重量表計入，超過就不能再撿或從箱子拿。
 *   不計容量：快捷欄 1～3 的槍與近戰、穿著的防具、背包欄、副手、特殊道具欄、擊退盾、降落傘。
 *   純規則：重量表與計算寫成靜態函式，測試可直接呼叫 weightOf／capacityFor。
 */
public final class Capacity {

    public static final int BASE = 250, PER_LEVEL = 150;
    public static final double OTHER_WEIGHT = 10;
    public static final String MSG_OVER = "超出背包容量，無法拿取";

    private Capacity() {}

    public static int capacityFor(int backpackLevel) {
        return BASE + PER_LEVEL * Math.max(0, Math.min(3, backpackLevel));
    }

    /** 客戶端：自己正在沒有搜刮的模式（團隊死鬥、佔點、槍王之王）。由 ClientArenaState 更新。 */
    public static volatile boolean clientFixed;

    /** 沒有搜刮的模式（團隊死鬥等）容量固定、不分背包等級；大逃殺才依背包等級。 */
    public static boolean fixedCapacity(Player p) {
        if (p.level().isClientSide) return clientFixed;
        return p instanceof ServerPlayer sp && !HotbarRules.activeBr(sp);
    }

    public static int capacity(Player p) {
        return fixedCapacity(p) ? BASE : capacityFor(Backpack.level(p));
    }

    /** 容量規則對這個玩家生效：大逃殺與團隊模式的參賽者（HotbarRules.active）。 */
    public static boolean active(Player p) {
        return p instanceof ServerPlayer sp && HotbarRules.active(sp);
    }

    /** 單個物品的重量。 */
    public static double weightOf(ItemStack s) {
        if (s.isEmpty()) return 0;
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
        if (s.is(GunCompat.AMMO)) {
            String cat = s.hasTag() ? s.getTag().getString("AmmoId") : "";
            return switch (cat) {
                case "provinggrounds:light" -> 0.4;
                case "provinggrounds:medium" -> 0.5;
                case "provinggrounds:shotgun" -> 1.25;
                case "provinggrounds:heavy" -> 1.5;
                default -> 2.0;
            };
        }
        if (s.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem b) return b.isLarge() ? 20 : 8;
        if (s.getItem() instanceof com.provinggrounds.item.MedicalItem m) return m.isLarge() ? 20 : 8;
        if (s.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem) return 25;
        if (s.getItem() instanceof com.provinggrounds.item.BackpackItem b) return 40 + 20 * Math.max(0, b.level() - 1);
        if (s.getItem() instanceof com.provinggrounds.item.RopeLadderItem) return 15;
        if (s.getItem() instanceof ArmorItem) return 60;
        if (s.is(HotbarRules.HEALING)) {
            String c = s.hasTag() ? s.getTag().getString("ConsumableId") : "";
            return c.equals("lrtactical:surv12") ? 20 : 8;
        }
        if (s.is(HotbarRules.THROWABLE)) {
            String t = s.hasTag() ? s.getTag().getString("ThrowableId") : "";
            if (t.equals("suffuse:m24_cluster")) return 25;
            if (t.equals("lrtactical:smoke_grenade") || t.equals("lrtactical:flash_grenade") || id.endsWith(":smoke_grenade") || id.endsWith(":flash_grenade")) return 12;
            return 12; // 破片、瞬爆、燃燒等其餘投擲物與煙霧、閃光一致
        }
        if (s.is(GunCompat.MELEE)) return 30;
        if (id.contains("flash_shield") || id.contains("shield")) return 60;
        if (s.is(GunCompat.ATTACHMENT)) {
            String type = String.valueOf(GunCompat.attachmentType(s)).toUpperCase(java.util.Locale.ROOT);
            return switch (type) {
                case "SCOPE", "EXTENDED_MAG" -> 10;
                case "MUZZLE", "GRIP", "STOCK", "LASER" -> 8;
                default -> 5;
            };
        }
        return OTHER_WEIGHT;
    }

    /** 這個物品堆疊（含數量）算不算容量。快捷欄 1～3 的槍／近戰不算。 */
    public static boolean counted(int slot, ItemStack s) {
        if (s.isEmpty()) return false;
        if (slot >= 36) return false;                  // 防具、副手
        if (HotbarRules.isGun(s)) return false;        // 槍本身
        HotbarRules.Kind k = HotbarRules.kind(s);
        if (k == HotbarRules.Kind.SPECIAL || k == HotbarRules.Kind.SHIELD) return false;
        if (slot == HotbarRules.PISTOL && k == HotbarRules.Kind.MELEE) return false; // 近戰欄
        return true;
    }

    /** 目前身上用掉的容量。 */
    public static double used(Player p) {
        Inventory inv = p.getInventory();
        double sum = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (counted(i, s)) sum += weightOf(s) * s.getCount();
        }
        return sum;
    }

    /** 超出的容量（沒超出為 0），小數無條件進位成整數。 */
    public static int over(Player p) {
        return (int) Math.ceil(Math.max(0, used(p) - capacity(p)));
    }

    /** 還能再拿幾個這種物品；規則不生效或這種物品不計容量時回傳 stack 的數量。 */
    public static int fits(Player p, ItemStack stack) {
        if (stack.isEmpty() || !active(p)) return stack.getCount();
        if (HotbarRules.isGun(stack)) return stack.getCount();
        HotbarRules.Kind k = HotbarRules.kind(stack);
        if (k == HotbarRules.Kind.SPECIAL || k == HotbarRules.Kind.SHIELD) return stack.getCount();
        if (k == HotbarRules.Kind.MELEE && p.getInventory().getItem(HotbarRules.PISTOL).isEmpty()) return stack.getCount();
        if (k == HotbarRules.Kind.BACKPACK && Backpack.level(stack) > Backpack.level(p)) return stack.getCount(); // 會被換上的背包
        double room = capacity(p) - used(p);
        return fitCount(room, weightOf(stack), stack.getCount());
    }

    /** 純函式：剩餘空間放得下幾個（最多 want 個）。 */
    public static int fitCount(double room, double weight, int want) {
        if (weight <= 0) return want;
        return (int) Math.max(0, Math.min(want, Math.floor((room + 1e-6) / weight)));
    }
}
