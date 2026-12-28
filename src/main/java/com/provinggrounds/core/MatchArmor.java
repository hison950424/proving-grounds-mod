package com.provinggrounds.core;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 檔案: MatchArmor.java
 * 目的: 「全員同一套護甲」（團隊死鬥、迷你死鬥共用）。等級由管理員設定：0 無甲、1 白、2 藍、3 紫、4 紅。
 *   發出去的護甲帶 TAG 標記，離開時只收走自己發的，不會誤刪大逃殺或管理員的護甲。
 *   脫下來、丟掉都沒用：enforce 會穿回去，而且補穿的新護甲護盾是 0，不能拿來免費回盾。
 */
public final class MatchArmor {

    public static final String TAG = "pg_match_armor";
    public static final String[] NAMES = { "無甲", "白（30）", "藍（45）", "紫（60）", "紅（75）" };
    private static final EquipmentSlot[] SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };

    private MatchArmor() {}

    public static EvoShieldSystem.Tier tier(int level) {
        EvoShieldSystem.Tier[] all = EvoShieldSystem.Tier.values();
        return all[Math.max(0, Math.min(all.length - 1, level))];
    }

    public static boolean is(ItemStack s) {
        return !s.isEmpty() && s.hasTag() && s.getTag().getBoolean(TAG);
    }

    /** 清掉身上所有防具，換成這個等級的全新一套（護盾全滿）。 */
    public static void equip(ServerPlayer p, int level) {
        clear(p, false);
        EvoShieldSystem.Tier t = tier(level);
        for (EquipmentSlot slot : SLOTS) p.setItemSlot(slot, piece(t, slot));
        EvoShieldSystem.syncPlayerArmorState(p, true);
        p.inventoryMenu.broadcastChanges();
    }

    /** 佔點：護甲歸屬標記（值＝主人 UUID）。墓碑裡撿來的別人的護甲帶著別人的標記。 */
    public static final String OWNER_TAG = "pg_armor_owner";

    /**
     * 佔點：清掉身上所有防具，換成這個等級的全新一套（護盾全滿，但耐久上限先扣掉 capLoss）。
     * 胸甲帶主人標記，之後可以分辨「自己買的」與「撿來的」。
     */
    public static void equipOwned(ServerPlayer p, int level, double capLoss) {
        clear(p, false);
        EvoShieldSystem.Tier t = tier(level);
        for (EquipmentSlot slot : SLOTS) {
            ItemStack s = piece(t, slot);
            if (!s.isEmpty() && slot == EquipmentSlot.CHEST) {
                s.getOrCreateTag().putString(OWNER_TAG, p.getUUID().toString());
                EvoShieldSystem.setCapLoss(s, capLoss);
                EvoShieldSystem.setShield(s, EvoShieldSystem.maxShield(s));
            }
            p.setItemSlot(slot, s);
        }
        EvoShieldSystem.syncPlayerArmorState(p, true);
        p.inventoryMenu.broadcastChanges();
    }

    /** 這件護甲是不是 id 這個人自己買的。 */
    public static boolean ownedBy(ItemStack s, java.util.UUID id) {
        return !s.isEmpty() && s.hasTag() && id.toString().equals(s.getTag().getString(OWNER_TAG));
    }

    /** 身上胸甲的等級（0 無甲、1 白、2 藍、3 紫、4 紅）。 */
    public static int chestLevel(ServerPlayer p) {
        return EvoShieldSystem.tierOf(p.getItemBySlot(EquipmentSlot.CHEST)).ordinal();
    }

    /**
     * 佔點：定期檢查。胸甲沒穿時，先找背包裡的胸甲穿回去，沒有就依紀錄補一件護盾 0 的新胸甲（脫下來再穿回不會多回盾）；
     * 帽、褲、鞋跟胸甲同階；背包裡其他防具收掉。穿著別人墓碑裡撿來的胸甲不處理（回合結束才換回自己的）。
     */
    public static void enforceOwned(ServerPlayer p, int level, double capLoss) {
        boolean changed = false;
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (!(chest.getItem() instanceof ArmorItem)) {
            ItemStack back = ItemStack.EMPTY;
            Inventory inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize() && back.isEmpty(); i++) {
                ItemStack s = inv.getItem(i);
                if (worn(i, inv) || !(s.getItem() instanceof ArmorItem a) || a.getEquipmentSlot() != EquipmentSlot.CHEST) continue;
                back = s;
                inv.setItem(i, ItemStack.EMPTY);
            }
            if (back.isEmpty() && level > 0) {
                back = piece(tier(level), EquipmentSlot.CHEST);
                if (!back.isEmpty()) {
                    back.getOrCreateTag().putString(OWNER_TAG, p.getUUID().toString());
                    EvoShieldSystem.setCapLoss(back, capLoss);
                    EvoShieldSystem.setShield(back, 0);
                }
            }
            if (!back.isEmpty()) { p.setItemSlot(EquipmentSlot.CHEST, back); changed = true; }
        }
        if (followChest(p)) changed = true;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (worn(i, inv) || !(inv.getItem(i).getItem() instanceof ArmorItem)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            changed = true;
        }
        if (changed) {
            EvoShieldSystem.syncPlayerArmorState(p, true);
            p.inventoryMenu.broadcastChanges();
        }
    }

    /** 帽、褲、鞋跟胸甲同階（只有胸甲有護盾，其餘純外觀）。有改動回傳 true。 */
    public static boolean followChest(ServerPlayer p) {
        EvoShieldSystem.Tier t = EvoShieldSystem.tierOf(p.getItemBySlot(EquipmentSlot.CHEST));
        boolean changed = false;
        for (EquipmentSlot slot : SLOTS) {
            if (slot == EquipmentSlot.CHEST) continue;
            ItemStack worn = p.getItemBySlot(slot);
            if (EvoShieldSystem.tierOf(worn) == t && (t == EvoShieldSystem.Tier.NONE ? worn.isEmpty() : worn.getItem() instanceof ArmorItem)) continue;
            p.setItemSlot(slot, t == EvoShieldSystem.Tier.NONE ? ItemStack.EMPTY : piece(t, slot));
            changed = true;
        }
        return changed;
    }

    /** 定期檢查：身上一定是這一套、背包裡沒有其他防具。管理員中途換等級時直接換成新的（護盾全滿）。 */
    public static void enforce(ServerPlayer p, int level) {
        EvoShieldSystem.Tier t = tier(level);
        boolean changed = false;
        for (EquipmentSlot slot : SLOTS) {
            ItemStack worn = p.getItemBySlot(slot);
            if (is(worn) && EvoShieldSystem.tierOf(worn) == t) continue;
            if (t == EvoShieldSystem.Tier.NONE) {
                if (worn.getItem() instanceof ArmorItem) { p.setItemSlot(slot, ItemStack.EMPTY); changed = true; }
                continue;
            }
            if (is(worn)) { equip(p, level); return; } // 等級被管理員改掉
            ItemStack back = takeLoose(p, t, slot);    // 自己脫到背包：同一件穿回去，護盾量不變
            if (back.isEmpty()) {
                back = piece(t, slot);
                EvoShieldSystem.setShield(back, 0);
            }
            p.setItemSlot(slot, back);
            changed = true;
        }
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (worn(i, inv) || !(inv.getItem(i).getItem() instanceof ArmorItem)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            changed = true;
        }
        if (changed) {
            EvoShieldSystem.syncPlayerArmorState(p, true);
            p.inventoryMenu.broadcastChanges();
        }
    }

    /** 清掉防具（onlyMine：只清本類別發的）。 */
    public static void clear(ServerPlayer p, boolean onlyMine) {
        Inventory inv = p.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (onlyMine ? !is(s) : !(s.getItem() instanceof ArmorItem)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            changed = true;
        }
        ItemStack held = p.containerMenu.getCarried();
        if (onlyMine ? is(held) : held.getItem() instanceof ArmorItem) p.containerMenu.setCarried(ItemStack.EMPTY);
        if (!changed) return;
        EvoShieldSystem.syncPlayerArmorState(p, true);
        p.inventoryMenu.broadcastChanges();
    }

    /** 血量或護盾有缺（補血包能不能吃）。 */
    public static boolean hurt(ServerPlayer p) {
        return p.getHealth() < p.getMaxHealth() || EvoShieldSystem.totalMissingShield(p) > 0.01;
    }

    /** 補血包效果：血量與護盾全滿。 */
    public static void healFull(ServerPlayer p) {
        p.setHealth(p.getMaxHealth());
        EvoShieldSystem.repairAllFull(p);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
            net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.5f);
    }

    private static ItemStack piece(EvoShieldSystem.Tier t, EquipmentSlot slot) {
        Item item = EvoShieldSystem.armorItemFor(t, slot);
        if (item == null) return ItemStack.EMPTY;
        ItemStack s = EvoShieldSystem.initializeArmor(new ItemStack(item));
        s.getOrCreateTag().putBoolean(TAG, true);
        return s;
    }

    private static boolean worn(int i, Inventory inv) {
        return i >= inv.items.size() && i < inv.items.size() + inv.armor.size();
    }

    private static ItemStack takeLoose(ServerPlayer p, EvoShieldSystem.Tier t, EquipmentSlot slot) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (worn(i, inv) || !fits(s, t, slot)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            return s;
        }
        ItemStack held = p.containerMenu.getCarried();
        if (fits(held, t, slot)) {
            p.containerMenu.setCarried(ItemStack.EMPTY);
            return held;
        }
        return ItemStack.EMPTY;
    }

    private static boolean fits(ItemStack s, EvoShieldSystem.Tier t, EquipmentSlot slot) {
        return is(s) && s.getItem() instanceof ArmorItem a && a.getEquipmentSlot() == slot && EvoShieldSystem.tierOf(s) == t;
    }
}
