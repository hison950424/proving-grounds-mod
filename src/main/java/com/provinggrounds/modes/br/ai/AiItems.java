package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunClass;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

import java.util.Set;

/**
 * 檔案: AiItems.java
 * 目的: AI 查看自己身上物品的小工具（槍的分類、備彈、醫療品、投擲物、護甲分數）。
 *       只看玩家本來就能用的格子（鎖住的背包格不算）。
 */
final class AiItems {

    static final Set<String> EXPLOSIVES = Set.of("provinggrounds:frag_grenade", "lrtactical:m67", "provinggrounds:impact_grenade", "lrtactical:rgn", "suffuse:m24", "suffuse:m24_cluster");
    static final Set<String> FIRE = Set.of("provinggrounds:incendiary_grenade", "lrtactical:molotov");
    static final Set<String> FLASH = Set.of("provinggrounds:flash_grenade", "lrtactical:flash_grenade");
    static final Set<String> SMOKE = Set.of("provinggrounds:smoke_grenade", "lrtactical:smoke_grenade");

    private AiItems() {}

    static boolean usable(AiPlayer p, int slot) {
        return slot < 9 || slot > 35 || !Backpack.locked(p, slot);
    }

    static boolean isGun(ItemStack s) {
        return !s.isEmpty() && GunCompat.classify(s) != GunClass.NONE;
    }

    /** 槍種：pistol／rifle／smg／shotgun／sniper／mg／rpg（查不到時當 rifle）。 */
    static String gunType(ItemStack gun) {
        String t = GunCompat.gunType(gun);
        return t != null ? t : GunCompat.classify(gun) == GunClass.PISTOL ? "pistol" : "rifle";
    }

    /** 查不到彈匣容量時，依槍種給預設值。 */
    static int defaultMag(String type) {
        return switch (type) {
            case "sniper" -> 5;
            case "shotgun" -> 6;
            case "pistol" -> 12;
            case "dmr" -> 15;
            case "rpg" -> 1;
            case "mg" -> 60;
            default -> 30;
        };
    }

    /** 彈匣容量：優先讀槍械資料，查不到用槍種預設。 */
    static int magSize(ItemStack gun) {
        int cap = TaczBot.magCapacity(gun);
        return cap > 0 ? cap : defaultMag(gunType(gun));
    }

    /** 純規則：交戰中是否該換彈（剩彈低於彈匣的 30%）。 */
    static boolean lowForCombat(int loaded, int mag) { return loaded < mag * 0.3; }

    /** 純規則：脫戰時是否該補彈（低於彈匣的 70%）。 */
    static boolean lowForIdle(int loaded, int mag) { return loaded < mag * 0.7; }

    static boolean needsReload(ItemStack gun) { return lowForCombat(TaczBot.loaded(gun), magSize(gun)); }

    /** 想維持的交戰距離。 */
    static double preferredRange(String type) {
        return switch (type) {
            case "shotgun" -> 6;
            case "pistol" -> 12;
            case "smg" -> 13;
            case "sniper" -> 50;
            case "rpg" -> 24;
            case "mg" -> 24;
            default -> 28;
        };
    }

    /** 槍上裝的是高倍鏡（TACZ 的 scope_ 系列；sight_ 是紅點之類）。 */
    static boolean scoped(ItemStack gun) {
        String id = GunCompat.installedAttachmentId(gun, "SCOPE");
        return id != null && id.contains("scope");
    }

    /** 這個配件裝到這把槍上算不算升級：該部位空著、步槍／狙擊把紅點換成倍鏡、擴容彈匣換更高級。 */
    static boolean attachmentUpgrade(ItemStack gun, ItemStack attachment) {
        if (!isGun(gun) || !GunCompat.canAttach(gun, attachment)) return false;
        String type = GunCompat.attachmentType(attachment), id = GunCompat.attachmentId(attachment);
        if (type == null || id == null) return false;
        String now = GunCompat.installedAttachmentId(gun, type);
        if (now == null) return false;
        if (now.isEmpty()) return true;
        if (type.equals("SCOPE")) {
            String kind = gunType(gun);
            return (kind.equals("rifle") || kind.equals("sniper")) && id.contains("scope") && !now.contains("scope");
        }
        return type.equals("EXTENDED_MAG") && magLevel(id) > magLevel(now);
    }

    /** 擴容彈匣等級（ID 裡最後一個數字）。 */
    private static int magLevel(String id) {
        for (int i = id.length() - 1; i >= 0; i--) {
            if (Character.isDigit(id.charAt(i))) return id.charAt(i) - '0';
        }
        return 0;
    }

    static boolean isCloseRange(String type) {
        return type.equals("shotgun") || type.equals("smg") || type.equals("pistol");
    }

    /** 身上這把槍的備彈數。 */
    static int reserve(AiPlayer p, ItemStack gun) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (isCreativeAmmoBox(s)) return 9999; // 團隊模式給的無限彈藥箱：TACZ 換彈時會自己取用
            if (usable(p, i) && TaczBot.isAmmoFor(gun, s)) n += s.getCount();
        }
        return n;
    }

    /** 團隊死鬥、佔點發的無限彈藥箱（tacz:ammo_box，AllTypeCreative）。 */
    static boolean isCreativeAmmoBox(ItemStack s) {
        return s.hasTag() && s.getTag().getBoolean("AllTypeCreative")
            && "tacz:ammo_box".equals(String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem())));
    }

    static boolean hasAmmo(AiPlayer p, ItemStack gun) {
        return isGun(gun) && (TaczBot.loaded(gun) > 0 || reserve(p, gun) > 0);
    }

    static boolean isBattery(ItemStack s) {
        return !s.isEmpty() && s.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem;
    }

    static boolean isCore(ItemStack s) {
        return !s.isEmpty() && s.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem && !(s.getItem() instanceof com.provinggrounds.item.MedicalItem);
    }

    /** 背包裡有沒有進化核心（AI 安全時、可用時才用）。 */
    static int findCore(AiPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) if (usable(p, i) && isCore(inv.getItem(i))) return i;
        return -1;
    }

    static boolean isMedical(ItemStack s) {
        return !s.isEmpty() && s.is(HotbarRules.HEALING) && !isBattery(s) && !isCore(s);
    }

    static int countBatteries(AiPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) if (usable(p, i) && isBattery(inv.getItem(i))) n += inv.getItem(i).getCount();
        return n;
    }

    /** 醫療品回復量（AI-2／CAR／Surv12）。 */
    static float healAmount(ItemStack s) {
        if (s.getItem() instanceof com.provinggrounds.item.MedicalItem m) return m.isLarge() ? 100 : m.heal();
        String id = s.hasTag() ? s.getTag().getString("ConsumableId") : "";
        return switch (id) {
            case "lrtactical:ai2" -> 30;
            case "lrtactical:carfak" -> 65;
            case "lrtactical:surv12" -> 100;
            default -> 0;
        };
    }

    /** AI 會用的投擲物（不含戰術拋繩梯：AI 不會丟，所以不撿也不留）。 */
    static boolean isThrowable(ItemStack s) {
        return !s.isEmpty() && s.is(HotbarRules.THROWABLE) && !isRopeLadder(s);
    }

    static boolean isRopeLadder(ItemStack s) {
        return s.getItem() instanceof com.provinggrounds.item.RopeLadderItem;
    }

    static String throwableId(ItemStack s) {
        if (s.getItem() instanceof com.provinggrounds.item.GrenadeItem g) return g.throwableId(); // 自製手榴彈（計畫書 44）
        return !s.isEmpty() && s.is(HotbarRules.THROWABLE) && s.hasTag() ? s.getTag().getString("ThrowableId") : "";
    }

    /** 找符合種類的投擲物所在格子；沒有回傳 -1。 */
    static int findThrowable(AiPlayer p, Set<String> ids) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (usable(p, i) && ids.contains(throwableId(inv.getItem(i)))) return i;
        }
        return -1;
    }

    static int countMedical(AiPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) if (usable(p, i) && isMedical(inv.getItem(i))) n += inv.getItem(i).getCount();
        return n;
    }

    static int countThrowables(AiPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) if (usable(p, i) && isThrowable(inv.getItem(i))) n += inv.getItem(i).getCount();
        return n;
    }

    /** 護甲好壞分數（不是護甲回傳 0；使用 Evo 護盾階級與殘餘護盾分數）。 */
    static double armorScore(ItemStack s) {
        return com.provinggrounds.core.EvoShieldSystem.armorScore(s);
    }
}
