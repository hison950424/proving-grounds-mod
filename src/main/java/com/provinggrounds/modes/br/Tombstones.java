package com.provinggrounds.modes.br;

import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 檔案: Tombstones.java
 * 目的: 墓碑的建立與清除（BR 淘汰時）。
 *   建立：在屍體位置找一格空氣（往上找最多 8 格），放墓碑，把身上所有物品與背包欄收進去；
 *         找不到位置（例如掉進虛空）時才照原版掉落在地上。
 *   清除：每個墓碑的位置記在 world/data/provinggrounds_tombstones.dat；一局結束、強制停止、
 *         以及下一局開始時（處理當機殘留）照記錄清掉，內容直接消失。
 */
public final class Tombstones {

    private Tombstones() {}

    /** 把玩家身上所有東西收進墓碑。回傳是否成功（失敗時物品已照原版掉落）。 */
    public static boolean place(ServerPlayer p, Vec3 corpse) {
        ServerLevel level = p.serverLevel();
        BlockPos pos = findSpot(level, BlockPos.containing(corpse));
        if (pos != null) level.setBlockAndUpdate(pos, PGBlocks.TOMBSTONE.get().defaultBlockState());
        if (pos == null || !(level.getBlockEntity(pos) instanceof TombstoneBlockEntity t)) {
            Backpack.dropEquipped(p);
            ItemStack sp = com.provinggrounds.special.SpecialSlot.get(p).copy();
            com.provinggrounds.special.SpecialSlot.clear(p);
            if (!sp.isEmpty()) p.drop(sp, true, false);
            p.getInventory().dropAll();
            return false;
        }
        t.setOwner(p.getGameProfile().getName());
        List<ItemStack> leftovers = new ArrayList<>();
        Inventory inv = p.getInventory();
        for (ItemStack worn : inv.armor) { // 死者穿著的護甲掉落時護盾全滿
            if (!worn.isEmpty()) com.provinggrounds.core.EvoShieldSystem.setShield(worn, com.provinggrounds.core.EvoShieldSystem.maxShield(worn));
        }
        // 照死者身上的位置放：快捷欄 → 墓碑快捷欄、背包 → 墓碑背包、防具 → 防具格、副手 → 副手格（見 TombstoneMenu）
        List<ItemStack> later = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.removeItemNoUpdate(i);
            if (s.isEmpty()) continue;
            if (isLoosePiece(i, s)) continue; // 墓碑只放胸甲：頭盔、護腿、靴子直接消失
            int at;
            if (i <= 8) at = com.provinggrounds.block.TombstoneMenu.HOTBAR + i;
            else if (i <= 35) at = com.provinggrounds.block.TombstoneMenu.MAIN + (i - 9);
            else if (i <= 39) at = com.provinggrounds.block.TombstoneMenu.ARMOR + (39 - i); // 36 腳、37 腿、38 胸、39 頭
            else at = com.provinggrounds.block.TombstoneMenu.OFFHAND;
            if (!t.put(at, s)) later.add(s);
        }
        ItemStack pack = Backpack.container(p).getItem(0).copy();
        Backpack.clear(p);
        if (!pack.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.BACKPACK, pack)) later.add(pack);
        for (ItemStack s : later) if (!t.add(s)) leftovers.add(s);
        ItemStack special = com.provinggrounds.special.SpecialSlot.get(p).copy(); // 特殊物品也進墓碑
        com.provinggrounds.special.SpecialSlot.clear(p);
        if (!special.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.SPECIAL, special) && !t.add(special)) leftovers.add(special);
        for (ItemStack s : leftovers) HotbarRules.dropAtFeet(p, s); // 理論上不會發生（54 格 > 42 格）
        Ledger.get(level).add(pos);
        return true;
    }

    /**
     * 佔點：陣亡時只把指定的東西收進墓碑（槍、配件等留在身上，不經過這裡）。
     * chest：死者的胸甲（呼叫端已補滿護盾；沒有護甲傳 EMPTY）；items：投擲物、電池、補品等；special：特殊道具。
     * 放不下或找不到位置時，東西掉在屍體旁（佔點回合結束會清場，不會殘留）。
     */
    public static boolean placeDom(ServerPlayer p, Vec3 corpse, ItemStack chest, List<ItemStack> items, ItemStack special) {
        ServerLevel level = p.serverLevel();
        BlockPos pos = findSpot(level, BlockPos.containing(corpse));
        if (pos != null) level.setBlockAndUpdate(pos, PGBlocks.TOMBSTONE.get().defaultBlockState());
        List<ItemStack> spill = new ArrayList<>();
        if (pos == null || !(level.getBlockEntity(pos) instanceof TombstoneBlockEntity t)) {
            if (!chest.isEmpty()) spill.add(chest);
            spill.addAll(items);
            if (!special.isEmpty()) spill.add(special);
            for (ItemStack s : spill) if (!s.isEmpty()) HotbarRules.dropAtFeet(p, s);
            return false;
        }
        t.setOwner(p.getGameProfile().getName());
        if (!chest.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.ARMOR + 1, chest)) spill.add(chest);
        for (ItemStack s : items) if (!s.isEmpty() && !t.add(s)) spill.add(s);
        if (!special.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.SPECIAL, special) && !t.add(special)) spill.add(special);
        for (ItemStack s : spill) HotbarRules.dropAtFeet(p, s);
        Ledger.get(level).add(pos);
        return true;
    }

    /**
     * 掉線分身被殺（計畫書 7 D）：用掉線時存下來的物品建立墓碑（不需要玩家物件）。
     * items：Inventory 的格子編號 → 物品（0～8 快捷欄、9～35 背包、36～39 防具、40 副手）。放不下的掉在地上。
     */
    public static void placeOffline(ServerLevel level, Vec3 corpse, String owner, java.util.Map<Integer, ItemStack> items,
                                    ItemStack pack, ItemStack special) {
        BlockPos pos = findSpot(level, BlockPos.containing(corpse));
        if (pos != null) level.setBlockAndUpdate(pos, PGBlocks.TOMBSTONE.get().defaultBlockState());
        List<ItemStack> spill = new ArrayList<>();
        if (pos == null || !(level.getBlockEntity(pos) instanceof TombstoneBlockEntity t)) {
            spill.addAll(items.values());
            if (!pack.isEmpty()) spill.add(pack);
            if (!special.isEmpty()) spill.add(special);
        } else {
            t.setOwner(owner);
            List<ItemStack> later = new ArrayList<>();
            for (var e : items.entrySet()) {
                int i = e.getKey();
                ItemStack s = e.getValue();
                if (isLoosePiece(i, s)) continue;
                if (i >= 36 && i <= 39 && !s.isEmpty()) { // 穿著的護甲補滿護盾
                    s = s.copy();
                    com.provinggrounds.core.EvoShieldSystem.setShield(s, com.provinggrounds.core.EvoShieldSystem.maxShield(s));
                }
                int at;
                if (i <= 8) at = com.provinggrounds.block.TombstoneMenu.HOTBAR + i;
                else if (i <= 35) at = com.provinggrounds.block.TombstoneMenu.MAIN + (i - 9);
                else if (i <= 39) at = com.provinggrounds.block.TombstoneMenu.ARMOR + (39 - i);
                else at = com.provinggrounds.block.TombstoneMenu.OFFHAND;
                if (!t.put(at, s)) later.add(s);
            }
            if (!pack.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.BACKPACK, pack)) later.add(pack);
            for (ItemStack s : later) if (!t.add(s)) spill.add(s);
            if (!special.isEmpty() && !t.put(com.provinggrounds.block.TombstoneMenu.SPECIAL, special) && !t.add(special)) spill.add(special);
            Ledger.get(level).add(pos);
        }
        for (ItemStack s : spill) {
            net.minecraft.world.entity.item.ItemEntity ie = new net.minecraft.world.entity.item.ItemEntity(level, corpse.x, corpse.y + 0.5, corpse.z, s);
            level.addFreshEntity(ie);
        }
    }

    /** 身上防具格（36 腳、37 腿、39 頭）的護甲：不進墓碑。 */
    private static boolean isLoosePiece(int invIndex, ItemStack s) {
        return (invIndex == 36 || invIndex == 37 || invIndex == 39) && s.getItem() instanceof net.minecraft.world.item.ArmorItem;
    }

    /** 這格上下是不是已經有墓碑（0.89.2：墓碑不可上下疊在一起）。 */
    private static boolean nextToTombstone(ServerLevel level, BlockPos p) {
        return level.getBlockState(p.above()).getBlock() instanceof com.provinggrounds.block.TombstoneBlock
            || level.getBlockState(p.below()).getBlock() instanceof com.provinggrounds.block.TombstoneBlock;
    }

    /**
     * 往上找第一格可以放墓碑的位置（空氣或可取代的方塊，例如草、雪），且上下不能緊貼另一座墓碑。
     * 原地沒有合適位置（或會疊在別的墓碑上）就往旁邊找：半徑 1～3 格，由近到遠，每欄在腳下 1 格到上方 2 格內找有地面支撐的空格。
     */
    @Nullable
    private static BlockPos findSpot(ServerLevel level, BlockPos start) {
        start = CargoShip.tombstoneStart(start); // 死在貨輪上：改放碼頭，離港時才不會懸空
        if (start.getY() < level.getMinBuildHeight() || start.getY() >= level.getMaxBuildHeight() - 1) return null;
        BlockPos.MutableBlockPos m = start.mutable();
        for (int i = 0; i < 8 && m.getY() < level.getMaxBuildHeight() - 1; i++, m.move(0, 1, 0)) {
            BlockState state = level.getBlockState(m);
            if ((state.isAir() || state.canBeReplaced()) && !nextToTombstone(level, m) && !com.provinggrounds.lift.Lifts.inShaft(level, m) && !CargoShip.blocksTombstone(m)) return m.immutable();
        }
        java.util.List<int[]> ring = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (dx != 0 || dz != 0) ring.add(new int[] { dx, dz });
        ring.sort(java.util.Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        for (int[] o : ring) {
            for (int dy = -1; dy <= 2; dy++) {
                BlockPos c = start.offset(o[0], dy, o[1]);
                if (c.getY() <= level.getMinBuildHeight() || c.getY() >= level.getMaxBuildHeight() - 1) continue;
                BlockState st = level.getBlockState(c);
                if (!(st.isAir() || st.canBeReplaced()) || nextToTombstone(level, c) || com.provinggrounds.lift.Lifts.inShaft(level, c) || CargoShip.blocksTombstone(c)) continue; // 電梯井裡放墓碑會讓電梯停擺
                BlockState below = level.getBlockState(c.below());
                if (below.isAir() || below.canBeReplaced() || !below.getFluidState().isEmpty()) continue; // 要有地面撐著，不然墓碑會掉
                return c;
            }
        }
        return null;
    }

    /** 死屍偽裝：在腳邊放一座空的假墓碑（跟真的一起記錄，伺服器當掉也清得掉）。沒有位置回傳 null。 */
    @Nullable
    public static BlockPos placeFake(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos pos = findSpot(level, p.blockPosition());
        if (pos == null) return null;
        level.setBlockAndUpdate(pos, PGBlocks.TOMBSTONE.get().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof TombstoneBlockEntity t) {
            t.setOwner(p.getGameProfile().getName());
            t.markFake(p.getUUID());
        }
        Ledger.get(level).add(pos);
        return pos;
    }

    /** 收掉假墓碑；那一格不是假墓碑就不動。 */
    public static void removeFake(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof TombstoneBlockEntity t) || t.fakeOwner() == null) return;
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        Ledger.get(level).remove(pos);
    }

    /** 墓碑往下掉（TombstoneBlock 的重力）：更新記錄的位置。 */
    public static void moved(ServerLevel level, BlockPos from, BlockPos to) {
        Ledger l = Ledger.get(level);
        l.remove(from);
        l.add(to);
        com.provinggrounds.special.ReconSpecials.tombMoved(level, from, to);
    }

    /** 墓碑被拿空自動消失時：從記錄移除。 */
    public static void forget(Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) Ledger.get(sl).remove(pos);
    }

    /** 目前場上所有墓碑的位置（AI 搜墓碑用）。 */
    public static List<BlockPos> positions(ServerLevel level) {
        return new ArrayList<>(Ledger.get(level).entries);
    }

    /** 清除所有記錄中的墓碑（內容直接消失）。 */
    public static void cleanupAll(ServerLevel level) {
        Ledger ledger = Ledger.get(level);
        for (BlockPos pos : new ArrayList<>(ledger.entries)) {
            level.getChunk(pos); // 區塊沒載入時先載入
            if (level.getBlockEntity(pos) instanceof TombstoneBlockEntity t) t.wipe();
            if (level.getBlockState(pos).is(PGBlocks.TOMBSTONE.get())) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        ledger.clear();
    }

    /** 墓碑位置記錄（伺服器當機也不會留下殘骸）。 */
    static final class Ledger extends SavedData {
        private static final String FILE = "provinggrounds_tombstones";
        final LinkedHashSet<BlockPos> entries = new LinkedHashSet<>();

        static Ledger get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(Ledger::load, Ledger::new, FILE);
        }

        static Ledger load(CompoundTag tag) {
            Ledger l = new Ledger();
            for (long packed : tag.getLongArray("entries")) l.entries.add(BlockPos.of(packed));
            return l;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("entries", entries.stream().mapToLong(BlockPos::asLong).toArray());
            return tag;
        }

        void add(BlockPos pos) { if (entries.add(pos.immutable())) setDirty(); }

        void remove(BlockPos pos) { if (entries.remove(pos)) setDirty(); }

        void clear() { if (!entries.isEmpty()) { entries.clear(); setDirty(); } }
    }
}
