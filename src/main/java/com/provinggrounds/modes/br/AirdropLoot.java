package com.provinggrounds.modes.br;

import com.provinggrounds.compat.AmmoCategories;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.WeaponMode;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 檔案: AirdropLoot.java
 * 目的: 空投箱的保底內容（伺服器端，打開時生成）：醫療品三階、三級背包、高倍鏡、空投槍＋2～3 組子彈、
 *       全套鑽石甲（每件各自 25% 升級獄髓）。戰利品表（br:crates/airdrop）抽到的槍、其他配件與投擲物保留。
 *       同一把槍和它的子彈放在相鄰格子，其餘位置打亂。數量與機率在 [battle_royale.airdrop]。
 */
public final class AirdropLoot {

    private AirdropLoot() {}

    public static void fill(Container box, RandomSource random) {
        Item ammoItem = item("tacz", "ammo");
        boolean guns = WeaponMode.current() != WeaponMode.THROWABLE; // 投擲物模式沒有槍：不放鏡與子彈
        List<List<ItemStack>> groups = new ArrayList<>(); // 保底（同一組放相鄰）
        List<ItemStack> extras = new ArrayList<>();       // 戰利品表抽到的其他東西，放得下才放
        int min = 2, max = 3, ai2 = 4, car = 2, surv = 1;
        double netherite = 0.25;
        List<? extends String> scopes = List.of("tacz:scope_standard_8x");
        try {
            PGConfig c = PGConfig.SERVER;
            ai2 = c.airdropAi2.get();
            car = c.airdropCar.get();
            surv = c.airdropSurv.get();
            min = c.airdropAmmoMin.get();
            max = Math.max(min, c.airdropAmmoMax.get());
            netherite = c.airdropNetheriteChance.get();
            scopes = c.airdropScopes.get();
        } catch (IllegalStateException ignored) {
            // 設定還沒載入：用預設值
        }

        boolean gunPlaced = false;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (s.isEmpty() || s.getItem() == ammoItem) continue; // 子彈重新配
            if (!gunPlaced && s.getTag() != null && s.getTag().contains("GunId")) {
                List<ItemStack> group = new ArrayList<>();
                group.add(s.copy());
                int stacks = min + random.nextInt(max - min + 1);
                for (int n = 0; n < stacks; n++) {
                    ItemStack ammo = AmmoCategories.ammoFor(s, random);
                    if (!ammo.isEmpty()) group.add(ammo);
                }
                groups.add(group);
                gunPlaced = true;
            } else {
                extras.add(s.copy());
            }
        }

        medical(groups, "lrtactical:ai2", ai2);
        medical(groups, "lrtactical:carfak", car);
        medical(groups, "lrtactical:surv12", surv);
        groups.add(List.of(new ItemStack(PGBlocks.ARMOR_BATTERY.get(), 2)));
        groups.add(List.of(new ItemStack(PGBlocks.BACKPACK_3.get())));
        if (guns && !scopes.isEmpty()) {
            Item attachment = item("tacz", "attachment");
            if (attachment != null) {
                ItemStack scope = new ItemStack(attachment);
                scope.getOrCreateTag().putString("AttachmentId", scopes.get(random.nextInt(scopes.size())));
                groups.add(List.of(scope));
            }
        }
        Item[][] armor = {
            { Items.DIAMOND_HELMET, Items.NETHERITE_HELMET }, { Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE },
            { Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS }, { Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS } };
        for (Item[] piece : armor) {
            groups.add(List.of(com.provinggrounds.core.EvoShieldSystem.initializeArmor(
                new ItemStack(random.nextFloat() < netherite ? piece[1] : piece[0]))));
        }

        // 放得下的前提下加入其他東西，再用空格補滿後整組打亂
        int used = groups.stream().mapToInt(List::size).sum();
        for (ItemStack s : extras) {
            if (used >= box.getContainerSize()) break;
            groups.add(List.of(s));
            used++;
        }
        for (int n = used; n < box.getContainerSize(); n++) groups.add(List.of(ItemStack.EMPTY));
        Collections.shuffle(groups, new Random(random.nextLong()));

        for (int i = 0; i < box.getContainerSize(); i++) box.setItem(i, ItemStack.EMPTY);
        int slot = 0;
        for (List<ItemStack> group : groups) {
            for (ItemStack s : group) {
                if (slot < box.getContainerSize()) box.setItem(slot++, s);
            }
        }
    }

    /** 醫療品依堆疊上限拆格。 */
    private static void medical(List<List<ItemStack>> groups, String id, int count) {
        Item consumable = item("lrtactical", "consumable");
        if (consumable == null) return;
        while (count > 0) {
            ItemStack s = new ItemStack(consumable);
            s.getOrCreateTag().putString("ConsumableId", id);
            int n = Math.max(1, Math.min(count, s.getMaxStackSize()));
            s.setCount(n);
            count -= n;
            groups.add(List.of(s));
        }
    }

    private static Item item(String namespace, String path) {
        Item found = ForgeRegistries.ITEMS.getValue(new ResourceLocation(namespace, path));
        return found == Items.AIR ? null : found;
    }
}
