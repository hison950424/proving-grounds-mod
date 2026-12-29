package com.provinggrounds.block;

import com.provinggrounds.item.BackpackItem;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PackMenu.java
 * 目的: 仿 PUBG 的背包選單（計劃書 34，0.68.0）：把附近所有物資箱與地上掉落物合成「附近」清單，加上自己的背包、裝備與武器欄。
 *   格子編號固定（伺服器與客戶端一致）：
 *     0～26 主背包（Inventory 9～35）｜27～35 快捷欄（Inventory 0～8）｜36～39 防具（頭胸腿腳）｜40 副手｜41 背包欄｜42 特殊道具欄
 *     43～ 附近：依序每個群組（物資箱 27 格、地面物品 N 格）
 *   所有格子座標放在畫面外（-10000），畫面完全由 ui/PackScreen 自己排版（清單與裝備欄），點擊直接送一般的 clicked，
 *   所以背包規則（HotbarRules、容量、配件退回）照舊生效。地面物品格只能拿、不能放。
 */
public class PackMenu extends AbstractContainerMenu {

    public static final int MAIN = 0, HOTBAR = 27, ARMOR = 36, OFFHAND = 40, BACKPACK = 41, SPECIAL = 42, NEARBY = 43;
    private static final int HIDE = -10000;
    private static final EquipmentSlot[] ARMOR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };

    /** 附近的一組：地面物品或一個物資箱。 */
    public record Group(boolean ground, int size, String title) {}

    public final List<Group> groups;
    private final List<Container> containers;

    /** 客戶端（MenuType 呼叫）。 */
    public PackMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, readGroups(buf));
    }

    private PackMenu(int id, Inventory inv, List<Group> groups) {
        this(id, inv, emptyContainers(groups), groups);
    }

    /** 伺服器。 */
    /** 動態箱子欄位數：開著背包時走近的箱子與墓碑即時綁進來（0.70.11），走遠就解開。 */
    public static final int DYN = 6, DYN_SIZE = 54;
    private Player user;
    private final net.minecraft.world.inventory.DataSlot[] kinds;

    /** 預設的群組：DYN 個動態箱子欄位＋地面物品。 */
    public static List<Group> dynGroups() {
        List<Group> g = new ArrayList<>();
        for (int i = 0; i < DYN; i++) g.add(new Group(false, DYN_SIZE, ""));
        g.add(new Group(true, GroundContainer.CAP, "地面物品"));
        return g;
    }

    public static List<Container> dynContainers() {
        List<Container> c = new ArrayList<>();
        for (int i = 0; i < DYN; i++) c.add(new DynContainer());
        c.add(new GroundContainer(List.of()));
        return c;
    }

    /** 第 g 組目前是什麼：0 沒有、1 物資箱、2 墓碑。 */
    public int kind(int g) { return g < kinds.length && kinds[g] != null ? kinds[g].get() : 0; }

    public PackMenu(int id, Inventory inv, List<Container> containers, List<Group> groups) {
        super(PGBlocks.PACK_MENU.get(), id);
        this.containers = containers;
        this.groups = groups;
        Player owner = inv.player;
        this.user = owner;
        this.kinds = new net.minecraft.world.inventory.DataSlot[groups.size()];
        for (int i = 0; i < 27; i++) addSlot(new Slot(inv, 9 + i, HIDE, HIDE));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, HIDE, HIDE));
        for (int i = 0; i < 4; i++) {
            EquipmentSlot es = ARMOR_SLOTS[i];
            addSlot(new Slot(inv, 39 - i, HIDE, HIDE) {
                @Override
                public void setByPlayer(ItemStack stack) {
                    ItemStack old = getItem();
                    super.setByPlayer(stack);
                    owner.onEquipItem(es, old, stack);
                }

                @Override
                public int getMaxStackSize() { return 1; }

                @Override
                public boolean mayPlace(ItemStack stack) { return stack.canEquip(es, owner); }

                @Override
                public boolean mayPickup(Player p) {
                    ItemStack s = getItem();
                    return (s.isEmpty() || p.isCreative() || !EnchantmentHelper.hasBindingCurse(s)) && super.mayPickup(p);
                }
            });
        }
        addSlot(new Slot(inv, 40, HIDE, HIDE));
        addSlot(new Slot(Backpack.container(owner), 0, HIDE, HIDE) {
            @Override
            public boolean mayPlace(ItemStack s) { return s.getItem() instanceof BackpackItem; }

            @Override
            public int getMaxStackSize() { return 1; }
        });
        addSlot(new Slot(SpecialSlot.container(owner), 0, HIDE, HIDE) {
            @Override
            public boolean mayPlace(ItemStack s) { return SpecialSlot.isSpecial(s); }

            @Override
            public int getMaxStackSize() { return 1; }

            @Override
            public boolean mayPickup(Player p) { return !com.provinggrounds.special.DomGear.isGearStack(getItem()) && super.mayPickup(p); }
        });
        for (int g = 0; g < groups.size(); g++) {
            Container c = containers.get(g);
            boolean ground = groups.get(g).ground();
            for (int i = 0; i < groups.get(g).size(); i++) {
                addSlot(new Slot(c, i, HIDE, HIDE) {
                    @Override
                    public boolean mayPlace(ItemStack s) { return !ground && (!(container instanceof DynContainer d) || d.canPlace(getContainerSlot())); }
                });
            }
        }
        for (int g = 0; g < groups.size(); g++) if (!groups.get(g).ground()) { kinds[g] = net.minecraft.world.inventory.DataSlot.standalone(); addDataSlot(kinds[g]); }
        if (owner instanceof net.minecraft.server.level.ServerPlayer) refreshBlocks();
    }

    private static List<Container> emptyContainers(List<Group> groups) {
        List<Container> out = new ArrayList<>();
        for (Group g : groups) out.add(new SimpleContainer(g.size()));
        return out;
    }

    public static void write(FriendlyByteBuf buf, List<Group> groups) {
        buf.writeVarInt(groups.size());
        for (Group g : groups) { buf.writeBoolean(g.ground()); buf.writeVarInt(g.size()); buf.writeUtf(g.title()); }
    }

    private static List<Group> readGroups(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<Group> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Group(buf.readBoolean(), buf.readVarInt(), buf.readUtf()));
        return out;
    }

    /** 第 g 組的第一個格子編號。 */
    public int groupStart(int g) {
        int s = NEARBY;
        for (int i = 0; i < g; i++) s += groups.get(i).size();
        return s;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        boolean moved;
        if (index >= NEARBY) moved = moveItemStackTo(stack, MAIN, HOTBAR + 9, false);                  // 附近 → 自己（BR 中由 HotbarRules 先處理）
        else if (index >= ARMOR || index < HOTBAR + 3 && index >= HOTBAR) moved = moveItemStackTo(stack, MAIN, MAIN + 27, false); // 裝備、槍 → 背包
        else moved = moveItemStackTo(stack, NEARBY, slots.size(), false);                              // 背包 → 附近的箱子
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY); else slot.setChanged();
        return copy;
    }

    /** 每 tick：重掃附近的箱子與墓碑（走近的新箱子綁進空欄位並開蓋，走遠超過 5.5 格的解開並關蓋）與地面物品。 */
    @Override
    public void broadcastChanges() {
        if (user instanceof net.minecraft.server.level.ServerPlayer sp2 && sp2.level() instanceof net.minecraft.server.level.ServerLevel lv) {
            refreshBlocks();
            for (Container c : containers) {
                if (c instanceof GroundContainer gc) gc.refresh(com.provinggrounds.events.NearbyOpen.scanGround(lv, sp2));
            }
        }
        super.broadcastChanges();
    }

    /** 眼睛到箱子的距離平方；空投箱是 3×3×3，量到最近的一面（不然站在邊上、中心遠超過範圍會反覆解除綁定）。 */
    private static double boundDistSqr(net.minecraft.server.level.ServerLevel lv, net.minecraft.world.phys.Vec3 eye, net.minecraft.core.BlockPos pos) {
        if (lv.getBlockState(pos).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(pos).inflate(1.0);
            double x = Math.max(box.minX, Math.min(eye.x, box.maxX)), y = Math.max(box.minY, Math.min(eye.y, box.maxY)), z = Math.max(box.minZ, Math.min(eye.z, box.maxZ));
            return eye.distanceToSqr(x, y, z);
        }
        return eye.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos));
    }

    private void refreshBlocks() {
        if (!(user instanceof net.minecraft.server.level.ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel lv)) return;
        net.minecraft.world.phys.Vec3 eye = sp.getEyePosition();
        for (int g = 0; g < groups.size(); g++) {
            if (!(containers.get(g) instanceof DynContainer d) || d.pos == null) continue;
            boolean there = d.stillThere(lv);
            if (!there || boundDistSqr(lv, eye, d.pos) > 5.5 * 5.5) {
                if (there) d.target.stopOpen(sp);
                d.unbind();
                kinds[g].set(0);
            }
        }
        for (com.provinggrounds.events.NearbyOpen.Found f : com.provinggrounds.events.NearbyOpen.scanBlocks(lv, sp)) {
            boolean bound = false;
            DynContainer free = null;
            int freeG = -1;
            for (int g = 0; g < groups.size(); g++) {
                if (!(containers.get(g) instanceof DynContainer d)) continue;
                if (f.pos().equals(d.pos)) bound = true;
                else if (d.pos == null && free == null) { free = d; freeG = g; }
            }
            if (bound || free == null) continue;
            free.bind(f.pos(), f.container(), f.tomb());
            f.container().startOpen(sp);
            kinds[freeG].set(f.tomb() ? 2 : 1);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        for (Container c : containers) if (c instanceof DynContainer d && d.pos != null) d.target.stopOpen(player);
    }

    /** 動態箱子欄位：綁到一個物資箱或墓碑的內容（沒綁時是空的、不能放）。 */
    public static final class DynContainer implements Container {
        private Container target;
        private net.minecraft.core.BlockPos pos;
        private boolean tomb;

        void bind(net.minecraft.core.BlockPos p, Container c, boolean tomb) { pos = p; target = c; this.tomb = tomb; }

        void unbind() { pos = null; target = null; }

        boolean canPlace(int i) { return target != null && i < target.getContainerSize(); }

        boolean stillThere(net.minecraft.server.level.ServerLevel lv) {
            var be = lv.getBlockEntity(pos);
            if (be == null) return false;
            return tomb ? be instanceof TombstoneBlockEntity t && t.contents() == target : be == target;
        }

        private boolean ok(int i) { return target != null && i >= 0 && i < target.getContainerSize(); }

        @Override public int getContainerSize() { return DYN_SIZE; }
        @Override public boolean isEmpty() { return target == null || target.isEmpty(); }
        @Override public ItemStack getItem(int i) { return ok(i) ? target.getItem(i) : ItemStack.EMPTY; }
        @Override public ItemStack removeItem(int i, int n) { return ok(i) ? target.removeItem(i, n) : ItemStack.EMPTY; }
        @Override public ItemStack removeItemNoUpdate(int i) { return ok(i) ? target.removeItemNoUpdate(i) : ItemStack.EMPTY; }
        @Override public void setItem(int i, ItemStack s) { if (ok(i)) target.setItem(i, s); }
        @Override public void setChanged() { if (target != null) target.setChanged(); }
        @Override public boolean stillValid(Player p) { return true; }
        @Override public void clearContent() {}
    }

    /** 地面物品容器：格子對應到附近的掉落物實體，拿走就讓實體消失。 */
    public static final class GroundContainer implements Container {
        /** 地面物品最多同時列幾個。 */
        public static final int CAP = 48;
        private final ItemEntity[] items = new ItemEntity[CAP];

        public GroundContainer(List<ItemEntity> initial) { refresh(initial); }

        /** 即時更新：已經在清單的留在原格（不會跳位置）、不見的清掉、新的放進空格。 */
        public void refresh(List<ItemEntity> found) {
            for (int i = 0; i < CAP; i++) if (items[i] != null && (!items[i].isAlive() || !found.contains(items[i]))) items[i] = null;
            for (ItemEntity e : found) {
                boolean has = false;
                for (ItemEntity x : items) if (x == e) { has = true; break; }
                if (has) continue;
                for (int i = 0; i < CAP; i++) if (items[i] == null) { items[i] = e; break; }
            }
        }

        private ItemEntity at(int i) { return items[i] != null && items[i].isAlive() ? items[i] : null; }

        @Override public int getContainerSize() { return CAP; }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < CAP; i++) if (at(i) != null && !at(i).getItem().isEmpty()) return false;
            return true;
        }

        @Override
        public ItemStack getItem(int i) {
            ItemEntity e = at(i);
            return e == null ? ItemStack.EMPTY : e.getItem();
        }

        @Override
        public ItemStack removeItem(int i, int n) {
            ItemEntity e = at(i);
            if (e == null) return ItemStack.EMPTY;
            ItemStack st = e.getItem();
            ItemStack out = com.provinggrounds.events.ManualPickup.strip(st.split(n));
            if (st.isEmpty()) e.discard(); else e.setItem(st);
            return out;
        }

        @Override
        public ItemStack removeItemNoUpdate(int i) {
            ItemEntity e = at(i);
            if (e == null) return ItemStack.EMPTY;
            ItemStack st = com.provinggrounds.events.ManualPickup.strip(e.getItem().copy());
            e.discard();
            return st;
        }

        @Override
        public void setItem(int i, ItemStack stack) {
            ItemEntity e = at(i);
            if (e == null) return;
            if (stack.isEmpty()) e.discard(); else e.setItem(stack);
        }

        @Override public void setChanged() {}
        @Override public boolean stillValid(Player p) { return true; }
        @Override public void clearContent() {}
    }
}
