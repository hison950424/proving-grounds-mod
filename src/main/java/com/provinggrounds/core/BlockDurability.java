package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 檔案: BlockDurability.java
 * 目的: 子彈打在木製方塊與鐵柵欄上累積傷害，達到硬度就破壞（計畫書 01 D）。傷害單位＝子彈「顯示傷害」。
 *   只在大逃殺可破壞範圍（BlockProtection.allowsDamage）生效；有方塊實體的方塊（箱子、墓碑、祭壇…）一律不處理；
 *   鐵門、鐵活板門、石頭與地形打不壞。10 秒（200 tick）沒再中彈就歸零。破壞經 destroyBlock，賽後由 BlockLedger 還原。
 *   硬度數值是起始值，要實測調整。
 */
public final class BlockDurability {

    private static final int RESET_TICKS = 200;

    private record Entry(float damage, long lastHit) {}

    private static final Map<BlockPos, Entry> DAMAGE = new HashMap<>();

    private BlockDurability() {}

    /** 這個方塊的硬度；0＝打不壞。純規則，方便單元測試。 */
    /** 子彈穿過樹葉時每發扣的耐久（樹葉耐久 12，約 2 發一格）。 */
    public static final float LEAF_BULLET_DAMAGE = 6f;
    private static long leafTick = -1;
    private static final java.util.Set<Long> LEAF_SEEN = new java.util.HashSet<>();

    /** 射線穿過一格樹葉：同一格同一 tick 只算一次（射線可能重複走到）。 */
    public static void bulletThroughLeaves(ServerLevel level, BlockPos pos, BlockState state) {
        long now = level.getServer().getTickCount();
        if (now != leafTick) { leafTick = now; LEAF_SEEN.clear(); }
        if (LEAF_SEEN.add(pos.asLong())) hit(level, pos, state, LEAF_BULLET_DAMAGE);
    }

    /** 迷宮樹葉的同 tick 去重（同 bulletThroughLeaves）；回傳 true＝這次要算。 */
    public static boolean mazeSeen(ServerLevel level, BlockPos pos) {
        long now = level.getServer().getTickCount();
        if (now != leafTick) { leafTick = now; LEAF_SEEN.clear(); }
        return LEAF_SEEN.add(pos.asLong());
    }

    /** 強化戰術玻璃的耐久（顯示傷害）；爆炸傷害另乘 2。 */
    public static final float REINFORCED_GLASS_HP = 300f;
    /** 爆炸對強化玻璃一格造成的傷害（已含 ×2）。 */
    public static final float REINFORCED_BLAST_DAMAGE = 120f;

    /** 泥土、沙、礫石類的耐久（顯示傷害），比木頭（200）好打；賽後由 BlockLedger 還原。 */
    public static final float EARTH_HP = 100f;
    /** 植物、花、火把的耐久。 */
    public static final float PLANT_HP = 10f;

    /**
     * 泥土類：原版 dirt 標籤（泥土、草地、菌絲、灰壤、粗泥、缺土、苔蘚塊、泥巴、紅樹泥根）、耕地、土徑；
     * 沙類：沙、紅沙（sand 標籤）；礫石。有方塊實體的變體（可疑的沙與礫石）在 hit 裡另外被擋。
     */
    public static boolean isEarth(BlockState s) {
        Block b = s.getBlock();
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || b == Blocks.GRAVEL
            || b == Blocks.FARMLAND || b == Blocks.DIRT_PATH;
    }

    /** 耐久：先看管理員的單一方塊例外（none＝打不壞），再看預設表（BlockBreakRules 決定哪些模式能打）。 */
    public static float hardnessOf(BlockState s) {
        BlockBreakRules.Override ov = BlockBreakRules.overrideFor(s);
        float base = baseHardness(s);
        if (ov == null) return base;
        if (ov.mask() == BlockBreakRules.NONE) return 0f;
        if (ov.hp() > 0) return ov.hp();
        return base > 0 ? base : BlockBreakRules.OVERRIDE_DEFAULT_HP;
    }

    private static float baseHardness(BlockState s) {
        if (PgGlassHelper.isReinforcedGlass(s)) return REINFORCED_GLASS_HP;
        if (s.is(BlockTags.LEAVES)) return 12f;
        if (s.is(BlockTags.WOODEN_TRAPDOORS) || (s.is(BlockTags.FENCE_GATES))) return 100f;
        if (s.is(BlockTags.WOODEN_FENCES)) return 120f;
        if (s.is(BlockTags.WOODEN_DOORS)) return 150f;
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)) return 200f;
        if (s.getBlock() instanceof IronBarsBlock && s.getBlock().getClass() == IronBarsBlock.class) return 400f;
        // 脆／軟方塊（計畫書 49）：子彈打幾發就破
        if (s.is(BlockTags.WOOL_CARPETS)) return 10f;
        Block b = s.getBlock();
        if (isEarth(s)) return EARTH_HP; // 泥土、沙、礫石：比木頭好打
        if (b == Blocks.SEA_LANTERN || b == Blocks.GLOWSTONE || b == Blocks.REDSTONE_LAMP || b == Blocks.SHROOMLIGHT
            || b == Blocks.OCHRE_FROGLIGHT || b == Blocks.VERDANT_FROGLIGHT || b == Blocks.PEARLESCENT_FROGLIGHT) return 30f;
        if (s.is(BlockTags.WOOL) || s.is(BlockTags.WART_BLOCKS) || b == Blocks.SPONGE || b == Blocks.WET_SPONGE || b == Blocks.HAY_BLOCK
            || b == Blocks.PUMPKIN || b == Blocks.CARVED_PUMPKIN || b == Blocks.JACK_O_LANTERN || b == Blocks.MELON
            || b == Blocks.BROWN_MUSHROOM_BLOCK || b == Blocks.RED_MUSHROOM_BLOCK || b == Blocks.MUSHROOM_STEM || b == Blocks.CACTUS) return 60f;
        if (BlockBreakRules.isPlant(s)) return PLANT_HP; // 植物與火把：一兩發
        float snow = BlockBreakRules.snowIceHp(s);
        if (snow > 0) return snow;
        return 0f;
    }

    /** 子彈打到方塊：累積傷害，達到硬度就破壞。回傳是否破壞了。 */
    public static boolean hit(ServerLevel level, BlockPos pos, BlockState state, float damage) {
        float hardness = hardnessOf(state);
        if (hardness <= 0 || damage <= 0 || state.hasBlockEntity()) return false;
        if (!BlockBreakRules.allows(level, pos, state)) return false; // 方塊破壞設定表：這個模式這類方塊能不能打
        BlockPos key = state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos; // 門上下兩格共用
        long now = level.getGameTime();
        if (DAMAGE.size() > 512) DAMAGE.values().removeIf(e -> now - e.lastHit > RESET_TICKS);
        Entry old = DAMAGE.get(key);
        float total = (old != null && now - old.lastHit <= RESET_TICKS ? old.damage : 0f) + damage;
        if (total >= hardness) {
            DAMAGE.remove(key);
            level.destroyBlockProgress(key.hashCode(), key, -1);
            if (PgGlassHelper.isReinforcedGlass(state)) com.provinggrounds.data.BlockLedger.get(level.getServer()).recordGlass(level, key, state); // 強化玻璃：比賽外也記錄
            com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, key, state); // 團隊模式：排程復原（死鬥幾秒後、佔點每回合）；大逃殺不受影響
            BlockProtection.endBulletHit(); // 解除 TACZ 的保護才破壞
            NoDropZones.mark(level, key);
            level.destroyBlock(key, false);
            return true;
        }
        DAMAGE.put(key.immutable(), new Entry(total, now));
        level.destroyBlockProgress(key.hashCode(), key, Math.min(9, (int) (total / hardness * 10)));
        return false;
    }

    /** 比賽開始、結束或強制停止時清空。 */
    public static void clear() {
        DAMAGE.clear();
    }

    /** 清掉過期的紀錄（測試用）。 */
    static int size() {
        Iterator<Entry> it = DAMAGE.values().iterator();
        int n = 0;
        while (it.hasNext()) { it.next(); n++; }
        return n;
    }
}
