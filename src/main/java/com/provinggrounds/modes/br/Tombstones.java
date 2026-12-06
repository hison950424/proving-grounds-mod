package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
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
        ServerLevel level = p.level();
        BlockPos pos = findSpot(level, BlockPos.containing(corpse));
        if (pos != null) level.setBlockAndUpdate(pos, PGBlocks.TOMBSTONE.get().defaultBlockState());
        if (pos == null || !(level.getBlockEntity(pos) instanceof TombstoneBlockEntity t)) {
            Backpack.dropEquipped(p);
            ItemStack sp = com.provinggrounds.special.SpecialSlot.get(p).copy();
            com.provinggrounds.special.SpecialSlot.clear(p);
            if (!sp.isEmpty()) PgServerCompat.dropItem(p, sp, true);
            p.getInventory().dropAll();
            return false;
        }
        t.setOwner(p.getGameProfile().name());
        List<ItemStack> leftovers = new ArrayList<>();
        Inventory inv = p.getInventory();
        // 照死者身上的位置放：快捷欄 → 墓碑快捷欄、背包 → 墓碑背包、防具 → 防具格、副手 → 副手格（見 TombstoneMenu）
        List<ItemStack> later = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.removeItemNoUpdate(i);
            if (s.isEmpty()) continue;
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

    /** 這格能不能放墓碑：空氣或可取代方塊，而且沒有既有墓碑。 */
    private static boolean isFree(ServerLevel level, BlockPos p) {
        if (p.getY() < level.getMinY() || p.getY() >= level.getMaxY() - 1) return false;
        BlockState state = level.getBlockState(p);
        return (state.isAir() || state.canBeReplaced()) && !state.is(PGBlocks.TOMBSTONE.get());
    }

    /** 下方有可站立的支撐（墓碑本身沒有碰撞，不算支撐，避免疊在別人身上）。 */
    private static boolean supported(ServerLevel level, BlockPos p) {
        BlockPos below = p.below();
        BlockState s = level.getBlockState(below);
        return !s.is(PGBlocks.TOMBSTONE.get()) && !s.getCollisionShape(level, below).isEmpty();
    }

    /**
     * 計畫書 AE-02 防重疊：先照舊往上找 8 格（但不疊在既有墓碑上），找不到、或死亡點那格已有墓碑時，
     * 以死亡點為中心做螺旋搜尋：半徑 1～5 格（由近到遠），每個水平位置先試同高度、再試上 1 格、下 1 格，
     * 取第一個「空氣／可取代、沒有墓碑、下方有支撐」的位置。全部都沒有才回傳 null（照原版掉落）。
     */
    @Nullable
    private static BlockPos findSpot(ServerLevel level, BlockPos start) {
        if (start.getY() < level.getMinY() || start.getY() >= level.getMaxY() - 1) return null;
        BlockPos.MutableBlockPos m = start.mutable();
        for (int i = 0; i < 8 && m.getY() < level.getMaxY() - 1; i++, m.move(0, 1, 0)) {
            if (isFree(level, m) && !level.getBlockState(m.below()).is(PGBlocks.TOMBSTONE.get())) return m.immutable();
        }
        for (int r = 1; r <= 5; r++) {
            List<int[]> ring = new ArrayList<>();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == r) ring.add(new int[] { dx, dz });
                }
            }
            ring.sort(java.util.Comparator.comparingInt(a -> a[0] * a[0] + a[1] * a[1]));
            for (int[] d : ring) {
                for (int dy : new int[] { 0, 1, -1 }) {
                    BlockPos c = start.offset(d[0], dy, d[1]);
                    if (isFree(level, c) && supported(level, c)) return c;
                }
            }
        }
        return null;
    }

    /** 墓碑往下掉（TombstoneBlock 的重力）：更新記錄的位置。 */
    public static void moved(ServerLevel level, BlockPos from, BlockPos to) {
        Ledger l = Ledger.get(level);
        l.remove(from);
        l.add(to);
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
        private static final SavedDataType<Ledger> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "tombstones"),
            Ledger::new,
            CompoundTag.CODEC.xmap(Ledger::load, l -> l.save(new CompoundTag())),
            null
        );
        final LinkedHashSet<BlockPos> entries = new LinkedHashSet<>();

        static Ledger get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
        }

        static Ledger load(CompoundTag tag) {
            Ledger l = new Ledger();
            for (long packed : tag.getLongArray("entries").orElse(new long[0])) l.entries.add(BlockPos.of(packed));
            return l;
        }

        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("entries", entries.stream().mapToLong(BlockPos::asLong).toArray());
            return tag;
        }

        void add(BlockPos pos) { if (entries.add(pos.immutable())) setDirty(); }

        void remove(BlockPos pos) { if (entries.remove(pos)) setDirty(); }

        void clear() { if (!entries.isEmpty()) { entries.clear(); setDirty(); } }
    }
}
