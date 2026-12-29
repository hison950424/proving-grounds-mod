package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import net.minecraft.world.level.ChunkPos;

/**
 * 檔案: LootSpawner.java
 * 目的: 分批清理 / 刷新戰利品箱（每 tick 處理 points_per_tick 個點位，避免卡頓）。
 *       清理：取得方塊實體 wipe() 清空（不觸發 loot 生成）→ setBlock(AIR)，不產生掉落物。
 *       刷新：每個點位先擲是否生成，再依權重擲階級，用 setLootTable 設定，玩家第一次打開才生成內容。
 *       點位處理完後掃描一次地圖範圍，discard() 殘留的掉落物。
 */
public class LootSpawner {

    public enum Mode { SPAWN, CLEAR }

    public static final ResourceLocation TABLE_LOW     = new ResourceLocation("br", "crates/low");
    public static final ResourceLocation TABLE_MID     = new ResourceLocation("br", "crates/mid");
    public static final ResourceLocation TABLE_HIGH    = new ResourceLocation("br", "crates/high");
    public static final ResourceLocation TABLE_AIRDROP = new ResourceLocation("br", "crates/airdrop");
    /** 鐵灣港城貨輪的物資貨櫃（第 29 批）：高階箱的內容，抽的次數較多。 */
    public static final ResourceLocation TABLE_CARGO   = new ResourceLocation("br", "crates/cargo");

    private final ServerLevel level;
    private final MapRegistry.BRMap map;
    private final Mode mode;
    private final Deque<BlockPos> queue;
    private final RandomSource random;
    private boolean swept = false;

    private int spawnedLow, spawnedMid, spawnedHigh, removedItems;
    private int spawnedInHot, hotPoints;
    /** 熱點大區域（第 21 批）；開局時算一次。 */
    private final List<com.provinggrounds.data.HotZones.Zone> hotZones;

    public LootSpawner(ServerLevel level, MapRegistry.BRMap map, Mode mode) {
        this.level = level;
        this.map = map;
        this.mode = mode;
        // 依區塊排序：同一個區塊的點位連在一起處理，區塊只要載入一次，減少開局卡頓
        List<BlockPos> sorted = new ArrayList<>(map.lootPoints);
        sorted.sort(Comparator.comparingLong((BlockPos p) -> ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4)));
        this.queue = new ArrayDeque<>(sorted);
        this.random = level.getRandom();
        this.hotZones = mode == Mode.SPAWN ? map.hotZones() : List.of();
    }

    private boolean inHot(BlockPos pos) {
        for (com.provinggrounds.data.HotZones.Zone z : hotZones) if (z.contains(pos.getX() + 0.5, pos.getZ() + 0.5)) return true;
        return false;
    }

    /** 這個點位生成箱子的機率：基本機率 ×（焦土廢城倍率）×（熱點倍率），最多 1。 */
    static double spawnChance(double base, boolean wasteland, double wastelandMul, boolean hot, double hotMul) {
        double c = base;
        if (wasteland) c *= wastelandMul;
        if (hot) c *= hotMul;
        return Math.min(1.0, Math.max(0.0, c));
    }

    public boolean isDone() { return swept; }
    public int remaining()  { return queue.size(); }
    public int spawnedTotal() { return spawnedLow + spawnedMid + spawnedHigh; }

    /** 處理一批。全部完成時回傳 true。 */
    public boolean tick() {
        if (swept) return true;
        int budget = PGConfig.SERVER.lootPointsPerTick.get();
        while (budget-- > 0 && !queue.isEmpty()) {
            processPoint(queue.poll());
        }
        if (queue.isEmpty()) {
            sweepItems();
            swept = true;
            ProvingGroundsMod.LOGGER.info("Loot {} done on map {}: low={} mid={} high={} itemsRemoved={} hotZones={} hotPoints={} hotCrates={}",
                mode, map.id, spawnedLow, spawnedMid, spawnedHigh, removedItems, hotZones.size(), hotPoints, spawnedInHot);
        }
        return swept;
    }

    /** 同步跑完（管理員 /pg reset 時用，點位多時會卡一下）。 */
    public void runToCompletion() {
        while (!tick()) { /* 持續處理 */ }
    }

    private void processPoint(BlockPos pos) {
        // 載入點位所在區塊（只會載入當前地圖範圍內的點位）
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        clearAt(pos);
        if (mode == Mode.SPAWN && map.pointActive(pos)) {
            PGConfig c = PGConfig.SERVER;
            boolean hot = inHot(pos);
            if (hot) hotPoints++;
            double chance = spawnChance(c.lootSpawnChance.get(), map.isWasteland(), c.wastelandSpawnMultiplier.get(), hot, map.hotSpawnMultiplier());
            if (random.nextDouble() < chance && spawnAt(pos, hot) && hot) spawnedInHot++;
        }
    }

    private void clearAt(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof CrateBlock)) return; // 不動管理員放的其他方塊
        if (level.getBlockEntity(pos) instanceof CrateBlockEntity crate) crate.wipe();
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    private boolean spawnAt(BlockPos pos, boolean hot) {
        if (!level.getBlockState(pos).canBeReplaced()) return false; // 點位被其他方塊佔住就跳過
        PGConfig c = PGConfig.SERVER;
        int wLow = c.lootWeightLow.get(), wMid = c.lootWeightMid.get();
        int wHigh = hot ? (int) Math.round(c.lootWeightHigh.get() * c.hotHighWeightMultiplier.get()) : c.lootWeightHigh.get();
        int total = wLow + wMid + wHigh;
        if (total <= 0) return false;
        int roll = random.nextInt(total);
        Block block;
        ResourceLocation table;
        if (roll < wLow)              { block = PGBlocks.CRATE_LOW.get();  table = TABLE_LOW;  spawnedLow++; }
        else if (roll < wLow + wMid)  { block = PGBlocks.CRATE_MID.get();  table = TABLE_MID;  spawnedMid++; }
        else                          { block = PGBlocks.CRATE_HIGH.get(); table = TABLE_HIGH; spawnedHigh++; }
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof CrateBlockEntity crate) {
            crate.setLootTable(table, random.nextLong());
        }
        return true;
    }

    /** 掃描地圖範圍（中心 ± 半徑，整個高度）的掉落物並移除。只處理已載入的實體。 */
    private void sweepItems() {
        double r = map.radius + 16;
        AABB box = new AABB(map.centerX - r, level.getMinBuildHeight(), map.centerZ - r,
                            map.centerX + r, level.getMaxBuildHeight(), map.centerZ + r);
        for (Entity e : level.getEntities(EntityType.ITEM, box, e -> true)) {
            e.discard();
            removedItems++;
        }
    }

    /** 預期本局箱數 = 點位數 × 生成機率。 */
    public static double expectedCrates(MapRegistry.BRMap map) {
        PGConfig c = PGConfig.SERVER;
        java.util.List<com.provinggrounds.data.HotZones.Zone> zs = map.hotZones();
        int hot = 0, cold = 0;
        for (BlockPos p : map.lootPoints) {
            if (!map.pointActive(p)) continue;
            if (zs.stream().anyMatch(z -> com.provinggrounds.data.HotLoot.inside(z, p))) hot++;
            else cold++;
        }
        return cold * spawnChance(c.lootSpawnChance.get(), map.isWasteland(), c.wastelandSpawnMultiplier.get(), false, 1.0)
            + hot * spawnChance(c.lootSpawnChance.get(), map.isWasteland(), c.wastelandSpawnMultiplier.get(), true, map.hotSpawnMultiplier());
    }
}
