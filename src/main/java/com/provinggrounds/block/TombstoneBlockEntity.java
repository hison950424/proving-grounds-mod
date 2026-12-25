package com.provinggrounds.block;

import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * 檔案: TombstoneBlockEntity.java
 * 目的: 墓碑的內容與墓主名稱。用 TombstoneMenu（跟物品欄一樣的分區）打開，格子編號見 TombstoneMenu。
 *   存檔保留 54 格（舊版墓碑的資料也讀得進來），畫面只用前 43 格。
 *   關掉畫面時如果裡面已經空了，墓碑就自動移除。
 */
public class TombstoneBlockEntity extends BlockEntity implements MenuProvider {

    public static final int SIZE = 54;

    private String owner = "";
    /** 死屍偽裝留下的假墓碑：使用者（null = 真墓碑）。 */
    @Nullable private java.util.UUID fakeOwner;
    /** 墓碑內容；armorTaken＝死後第一次有人整套換走護甲了（之後換甲不再補滿）。 */
    public static class Items extends SimpleContainer {
        public boolean armorTaken;
        Items(int size) { super(size); }
    }

    private final Items items = new Items(SIZE) {
        @Override
        public void setChanged() {
            super.setChanged();
            TombstoneBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return level != null && level.getBlockEntity(worldPosition) == TombstoneBlockEntity.this
                && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64;
        }

        @Override
        public void stopOpen(Player player) {
            super.stopOpen(player);
            removeIfEmpty();
        }
    };

    public TombstoneBlockEntity(BlockPos pos, BlockState state) {
        super(PGBlocks.TOMBSTONE_BE.get(), pos, state);
    }

    /** 墓碑內容（AI 搜墓碑用；關閉時呼叫 stopOpen，空了會自動移除）。 */
    public SimpleContainer contents() {
        return items;
    }

    /** 墓碑主人的名字（空字串＝沒有）。 */
    public String ownerName() { return owner; }

    public void setOwner(String name) {
        owner = name;
        setChanged();
    }

    public void markFake(java.util.UUID by) {
        fakeOwner = by;
        setChanged();
    }

    @Nullable
    public java.util.UUID fakeOwner() { return fakeOwner; }

    /** 放到指定的格子（墓碑建立時用）；那格已經有東西回傳 false。 */
    public boolean put(int index, ItemStack stack) {
        if (index < 0 || index >= SIZE || !items.getItem(index).isEmpty()) return false;
        items.setItem(index, stack);
        return true;
    }

    /** 放進第一個空的背包／快捷欄格子；放不下回傳 false。 */
    public boolean add(ItemStack stack) {
        for (int i = TombstoneMenu.MAIN; i < TombstoneMenu.SIZE; i++) {
            if (items.getItem(i).isEmpty()) {
                items.setItem(i, stack);
                return true;
            }
        }
        return false;
    }

    private void removeIfEmpty() {
        if (level == null || level.isClientSide || !items.isEmpty()) return;
        level.setBlockAndUpdate(worldPosition, Blocks.AIR.defaultBlockState());
        Tombstones.forget(level, worldPosition);
    }

    /** 清除（一局結束時）：內容直接消失。 */
    public void wipe() {
        items.clearContent();
    }

    @Override
    public Component getDisplayName() {
        return Component.literal(owner.isEmpty() ? "墓碑" : owner + " 的墓碑");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new TombstoneMenu(id, inv, items);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("owner", owner);
        if (items.armorTaken) tag.putBoolean("armor_taken", true);
        if (fakeOwner != null) tag.putUUID("fake_owner", fakeOwner);
        NonNullList<ItemStack> list = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        for (int i = 0; i < SIZE; i++) list.set(i, items.getItem(i));
        ContainerHelper.saveAllItems(tag, list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        owner = tag.getString("owner");
        items.armorTaken = tag.getBoolean("armor_taken");
        fakeOwner = tag.hasUUID("fake_owner") ? tag.getUUID("fake_owner") : null;
        NonNullList<ItemStack> list = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, list);
        for (int i = 0; i < SIZE; i++) items.setItem(i, list.get(i));
    }
}
