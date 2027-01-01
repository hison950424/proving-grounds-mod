package com.provinggrounds.data;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.admin.build.BuildingCanvas;
import com.provinggrounds.admin.build.WildCovers;
import com.provinggrounds.admin.build.WildStructures;
import com.provinggrounds.block.AltarBlock;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.LobbyManager;
import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.CoverSpot;
import com.provinggrounds.data.BRMapLayout.MicroPoi;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapLayout.SmallBuilding;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: BRMapGenerator.java
 * 目的: 伺服器端程序化大逃殺地圖生成器（指令 /pg map generate）。
 *   - 支援一次生成或原地重建 7 張三層高密度大逃殺地圖（300 / 400 / 500 / 600 / 700 / 霓虹深城 300 / 焦土廢城 400 格）：
 *     1. 自然地景＋大小城區平台＋放射／環狀公路／支線小路＋跨河橋樑；
 *     2. 第一層大城區（52 棟無木箱建築）＋第二層小型衛星房區（2～3 棟小建築圍合＋低矮院牆）；
 *     3. 第三層路旁檢查哨／野戰營地微據點＋復活祭壇廣場（AltarBlock + AltarLedger）；
 *     4. 高密度野外成片樹林、巨石岩脊、長條戰術矮牆、車輛與貨櫃掩體，最後自動繪製俯視圖。
 */
public final class BRMapGenerator {

    private static final int GRID = 5000;
    private static final int CHUNK_BUDGET_MS = 18;
    private static final int SMALL_PER_TICK = 3;
    private static final int MICRO_PER_TICK = 4;
    private static final int COVER_BUDGET_MS = 14;

    /** 局部區域重製旗標（可自由組合）：大區域／小區域／野區微據點／小掩體。 */
    public static final int LAYER_MAJOR = 1;
    public static final int LAYER_SMALL = 2;
    public static final int LAYER_WILD  = 4;
    public static final int LAYER_COVER = 8;
    public static final int LAYER_ALL   = LAYER_MAJOR | LAYER_SMALL | LAYER_WILD | LAYER_COVER;

    /** 只搬復活祭壇（單獨使用，不與其他區域混用；LAYER_ALL 不含它，完整重製本來就會重放祭壇）。 */
    public static final int LAYER_ALTAR = 16;

    /** 遮罩整理：只搬祭壇、部分區域，或（沒勾、全勾）完整重製。 */
    public static int normalizeMask(int mask) {
        if (mask == LAYER_ALTAR) return LAYER_ALTAR;
        int m = mask & LAYER_ALL;
        return m == 0 ? LAYER_ALL : m;
    }

    private enum Phase { TERRAIN, CLEAR_REGIONS, MAJOR_BUILDINGS, SMALL_BUILDINGS, ALTARS_AND_WILD, RELIGHT, WAIT_RENDER }

    private record QueueItem(Preset preset, @Nullable Integer replaceMapId, @Nullable int[] forcedCenter, int layerMask) {}

    private static final class Job {
        final ServerLevel level;
        final Preset preset;
        final CommandSourceStack src;
        final int mapId;
        final Plan plan;
        final boolean isRegen;
        final int layerMask;
        final List<CoverSpot> coversToBuild;
        final Deque<ChunkPos> terrainChunks = new ArrayDeque<>();
        final int totalChunks;
        int doneChunks;
        final List<BRMapLayout.ClearArea> clearBoxes;
        int clearBoxIdx;
        int replantIdx;
        int clearColIdx;
        int clearedCols;
        int totalClearCols;
        int majorIdx;
        int smallIdx;
        boolean yardWallsDone;
        int lootAdded;
        double extraLootRatio = -1.0;
        double extraLootOwed;
        /** 熱點加密（第 34 批）：完整重製，或這張圖本來就加密過才做；舊地圖只做局部重製時維持舊規則。 */
        boolean hotScheme;
        HotLootStep hotStep;
        boolean altarsPlaced;
        int microIdx;
        int coverIdx;
        /** 霓虹深城的天橋：大建築都蓋好、野區佈置完之後才一條一條接上。 */
        java.util.List<CyberSkybridges.Bridge> bridges;
        int bridgeIdx;
        /** 霓虹深城的滑索：天橋之後一條一條蓋（兩端各一個馬達座，方塊實體互相記著位置）。 */
        java.util.List<CyberZiplines.Line> ziplines;
        int zipIdx;
        boolean relightStarted;
        boolean renderStarted;
        Phase phase = Phase.TERRAIN;
        final long startMs = System.currentTimeMillis();

        Job(ServerLevel level, Preset preset, CommandSourceStack src, int mapId, Plan plan, boolean isRegen, int layerMask,
            List<BRMapLayout.ClearArea> clearAreas, java.util.Set<CoverSpot> keptCovers, int clearRadius) {
            this.level = level;
            this.preset = preset;
            this.src = src;
            this.mapId = mapId;
            this.plan = plan;
            this.isRegen = isRegen;
            this.clearBoxes = clearAreas;
            this.layerMask = normalizeMask(layerMask);
            this.coversToBuild = !hasLayer(LAYER_ALTAR) ? plan.covers
                : plan.covers.stream().filter(c -> !keptCovers.contains(c)).toList();

            boolean partial = isRegen && this.layerMask != LAYER_ALL;
            if (partial) {
                for (BRMapLayout.ClearArea a : clearBoxes) totalClearCols += (a.maxX() - a.minX() + 1) * (a.maxZ() - a.minZ() + 1);
                this.totalChunks = 0;
                this.phase = Phase.CLEAR_REGIONS;
                this.altarsPlaced = !hasLayer(LAYER_ALTAR); // 其他局部重製不更動既有復活祭壇
                return;
            }

            // 原地重製：舊地圖比新的大（例如霓虹深城 300→200）時，外圈舊建築也要一併重鋪成地形
            int reach = Math.max(preset.radius(), clearRadius) + 16;
            int minCX = (plan.centerX - reach) >> 4;
            int maxCX = (plan.centerX + reach) >> 4;
            int minCZ = (plan.centerZ - reach) >> 4;
            int maxCZ = (plan.centerZ + reach) >> 4;
            for (int cx = minCX; cx <= maxCX; cx++) {
                for (int cz = minCZ; cz <= maxCZ; cz++) {
                    double nx = Math.max(cx << 4, Math.min(plan.centerX, (cx << 4) + 16));
                    double nz = Math.max(cz << 4, Math.min(plan.centerZ, (cz << 4) + 16));
                    if (Math.hypot(nx - plan.centerX, nz - plan.centerZ) <= reach) {
                        terrainChunks.add(new ChunkPos(cx, cz));
                    }
                }
            }
            this.totalChunks = terrainChunks.size();
        }

        boolean hasLayer(int bit) {
            return (layerMask & bit) != 0;
        }
    }

    private static final Deque<QueueItem> QUEUE = new ArrayDeque<>();
    @Nullable private static Job current;
    @Nullable private static CommandSourceStack queueSource;

    private BRMapGenerator() {}

    public static boolean isRunning() {
        return current != null || !QUEUE.isEmpty();
    }

    public static String statusText() {
        if (current == null) return "目前沒有在生成大逃殺地圖。";
        return String.format("%s #%d「%s」（半徑 %d）：階段 %s｜地形 %d/%d｜大建築 %d/%d｜小房區建物 %d/%d｜佇列尚餘 %d 張",
            current.isRegen ? "正在原地重建" : "正在生成",
            current.mapId, current.preset.displayName(), current.preset.radius(), current.phase.name(),
            current.doneChunks, current.totalChunks,
            current.majorIdx, current.plan.buildings.size(),
            current.smallIdx, current.plan.smallBuildings.size(), QUEUE.size());
    }

    @Nullable
    public static Preset matchPreset(MapRegistry.BRMap map) {
        if (map == null) return null;
        return BRMapPresets.byDisplayName(map.name);
    }

    static int[] centerOf(MapRegistry.BRMap m) {
        return m.gridCenter();
    }

    public static String layerMaskLabel(int mask) {
        int m = normalizeMask(mask);
        if (m == LAYER_ALTAR) return "只搬祭壇";
        if (m == LAYER_ALL) return "全部區域";
        List<String> parts = new ArrayList<>();
        if ((m & LAYER_MAJOR) != 0) parts.add("大區域");
        if ((m & LAYER_SMALL) != 0) parts.add("小區域");
        if ((m & LAYER_WILD)  != 0) parts.add("野區");
        if ((m & LAYER_COVER) != 0) parts.add("小掩體");
        return String.join("＋", parts);
    }

    @Nullable
    public static String startSingle(MinecraftServer server, Preset preset, CommandSourceStack src) {
        String guard = checkReady(src);
        if (guard != null) return guard;
        QUEUE.clear();
        queueSource = src;
        MapRegistry.BRMap imported = importedCastle(MapRegistry.get(server), preset);
        if (imported != null) {
            return String.format("地圖 #%d 還是舊版的山吹城。要直接覆蓋成新的機關城，請先備份世界，再執行 /pg map generate regen %d yamabuki。", imported.id, imported.id);
        }
        launchNext(server, itemFor(MapRegistry.get(server), preset, new java.util.HashSet<>()), src);
        return null;
    }

    /** 存檔裡的山吹城還是舊的外部匯入圖：回傳它（不要另開同名新編號，要用 regen 在原地覆蓋）。 */
    @Nullable
    private static MapRegistry.BRMap importedCastle(MapRegistry reg, Preset p) {
        if (!CastleGorge.is(p)) return null;
        for (MapRegistry.BRMap m : reg.all()) if (matchPreset(m) == p && !m.themed() && !m.lootPoints.isEmpty()) return m;
        return null;
    }

    /** 已登記、還沒蓋過（沒有物資點）的同名空位就原地蓋；沒有才開新編號。 */
    private static QueueItem itemFor(MapRegistry reg, Preset p, java.util.Set<Integer> used) {
        for (MapRegistry.BRMap m : reg.all()) {
            if (m.lootPoints.isEmpty() && m.name.trim().equals(p.displayName()) && used.add(m.id)) {
                return new QueueItem(p, m.id, centerOf(m), LAYER_ALL);
            }
        }
        return new QueueItem(p, null, null, LAYER_ALL);
    }

    @Nullable
    public static String startAll(MinecraftServer server, CommandSourceStack src) {
        String guard = checkReady(src);
        if (guard != null) return guard;
        QUEUE.clear();
        // 已登記但還沒蓋過的同名空位（例如預設表的 #3 緋櫻古城、#5 極光要塞）原地蓋，不再另開新編號
        MapRegistry reg = MapRegistry.get(server);
        java.util.Set<Integer> usedSlots = new java.util.HashSet<>();
        for (Preset p : BRMapPresets.all()) if (importedCastle(reg, p) == null) QUEUE.add(itemFor(reg, p, usedSlots));
        queueSource = src;
        QueueItem first = QUEUE.poll();
        if (first != null) {
            say(src, String.format("[生成地圖] 已排程依序生成全部 %d 張三層高密度地圖（300 / 400 / 500 / 600 / 700 格）。",
                BRMapPresets.all().size()), ChatFormatting.AQUA);
            launchNext(server, first, src);
        }
        return null;
    }

    /** 自動找出目前已存在的主題地圖並在原地重建成高密度版本（保留編號與位置）。 */
    @Nullable
    public static String startRegenAll(MinecraftServer server, CommandSourceStack src) {
        return startRegenAllLayers(server, LAYER_ALL, src);
    }

    /** 依指定的區域遮罩，依序在原地重建全部已存在的主題地圖（先刪舊區域再重做）。 */
    @Nullable
    public static String startRegenAllLayers(MinecraftServer server, int layerMask, CommandSourceStack src) {
        String guard = checkReady(src);
        if (guard != null) return guard;
        int mask = normalizeMask(layerMask);
        MapRegistry reg = MapRegistry.get(server);
        List<QueueItem> matched = new ArrayList<>();
        for (MapRegistry.BRMap m : reg.all()) {
            Preset p = matchPreset(m);
            // 舊存檔的山吹城是外部匯入圖：不跟著「全部重製」一起蓋掉，要指定編號才重做
            if (p != null && (m.themed() || m.lootPoints.isEmpty())) {
                int[] center = centerOf(m);
                matched.add(new QueueItem(p, m.id, center, mask));
            }
        }
        if (matched.isEmpty()) {
            return "找不到已生成的主題地圖；請先使用 /pg map generate all 生成，或指定編號 /pg map generate regen <編號> <預設>。";
        }
        if (mask != LAYER_ALL) {
            for (QueueItem q : matched) {
                String err = partialGuard(server, q.replaceMapId(), q.preset(), q.forcedCenter());
                if (err != null) return err;
            }
        }
        QUEUE.clear();
        QUEUE.addAll(matched);
        queueSource = src;
        QueueItem first = QUEUE.poll();
        if (first != null) {
            say(src, String.format("[重建地圖] 找到 %d 張現有主題地圖，開始依序原地重製（%s）…",
                matched.size(), layerMaskLabel(mask)), ChatFormatting.AQUA);
            launchNext(server, first, src);
        }
        return null;
    }

    /** 指定現有地圖編號在原地重蓋成指定預設（保留編號與現有中心）。 */
    @Nullable
    public static String startRegenOne(MinecraftServer server, int mapId, Preset preset, CommandSourceStack src) {
        return startRegenLayers(server, mapId, preset, LAYER_ALL, src);
    }

    /** 指定單張地圖與區域遮罩進行原地重製（會先刪除選定區域的舊建築與物資點，再重新生成）。 */
    @Nullable
    public static String startRegenLayers(MinecraftServer server, int mapId, Preset preset, int layerMask, CommandSourceStack src) {
        String guard = checkReady(src);
        if (guard != null) return guard;
        MapRegistry.BRMap m = MapRegistry.get(server).getMap(mapId);
        if (m == null) return "找不到地圖 #" + mapId + "。";
        if (matchPreset(m) == null) {
            return String.format("地圖 #%d「%s」不是程式生成的主題地圖，為避免蓋掉已拒絕重製。確定要蓋的話，請先把它改名為「%s」（/pg map set %d <x> <z> <半徑> %s）。",
                mapId, m.name, preset.displayName(), mapId, preset.displayName());
        }
        int mask = normalizeMask(layerMask);
        int[] center = centerOf(m);
        if (mask != LAYER_ALL) {
            String err = partialGuard(server, mapId, preset, center);
            if (err != null) return err;
        }
        QUEUE.clear();
        queueSource = src;
        launchNext(server, new QueueItem(preset, mapId, center, mask), src);
        return null;
    }

    /** 局部重製要知道舊佈局才清得乾淨；沒有可用的快照就要求先完整重製。 */
    @Nullable
    private static String partialGuard(MinecraftServer server, int mapId, Preset preset, int[] center) {
        if (BRLayoutStore.get(server).find(mapId, preset, center[0], center[1]) != null) return null;
        return String.format("地圖 #%d「%s」沒有可用的佈局紀錄（舊版生成、規則已更新，或上次重製沒有做完），請先勾選全部四個區域完整重製一次，之後就能只重製部分區域。",
            mapId, preset.displayName());
    }

    @Nullable
    private static String checkReady(CommandSourceStack src) {
        if (!GameManager.get().isInLobby() || BattleRoyaleMode.get().isRunning()) {
            return "大逃殺進行中，請回到大廳後再生成地圖。";
        }
        if (isRunning()) return statusText();
        if (MapRelightJob.isRunning()) return "光照修復作業進行中，請等完成後再開始生成。";
        if (MapRenderJob.isRunning()) return "俯視圖繪製進行中，請等完成後再開始生成。";
        if (MarkerScanJob.isRunning()) return "掃描作業進行中，請等完成後再開始生成。";
        return null;
    }

    public static boolean cancel(CommandSourceStack src) {
        if (!isRunning()) return false;
        QUEUE.clear();
        if (current != null) {
            say(src, String.format("[生成地圖] 已取消「%s」（#%d）與後續排程；這張地圖只做到一半，請再完整重製一次。",
                current.preset.displayName(), current.mapId), ChatFormatting.YELLOW);
            current = null;
        }
        queueSource = null;
        com.provinggrounds.core.TaskProgress.clear(src.getServer());
        return true;
    }

    public static void reset() {
        QUEUE.clear();
        current = null;
        queueSource = null;
    }

    public static void tickCurrent() {
        if (current == null) {
            if (!QUEUE.isEmpty() && queueSource != null && !MapRenderJob.isRunning()) {
                launchNext(queueSource.getServer(), QUEUE.poll(), queueSource);
            }
            return;
        }
        if (tickJob(current)) {
            MinecraftServer server = current.level.getServer();
            current = null;
            if (!QUEUE.isEmpty() && queueSource != null && !MapRenderJob.isRunning()) {
                launchNext(server, QUEUE.poll(), queueSource);
            } else if (QUEUE.isEmpty()) {
                queueSource = null;
            }
        }
    }

    private static void launchNext(MinecraftServer server, QueueItem item, CommandSourceStack src) {
        Preset preset = item.preset();
        MapRegistry reg = MapRegistry.get(server);
        boolean isRegen = item.replaceMapId() != null;
        int mask = normalizeMask(item.layerMask());
        boolean partial = isRegen && mask != LAYER_ALL;
        int id;
        int[] slot;
        int clearRadius = 0;
        BRLayoutStore store = BRLayoutStore.get(server);
        long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        Plan oldPlan = null;
        if (partial) {
            oldPlan = store.find(item.replaceMapId(), preset, item.forcedCenter()[0], item.forcedCenter()[1]);
            if (oldPlan == null) {
                say(src, partialGuard(server, item.replaceMapId(), preset, item.forcedCenter()), ChatFormatting.RED);
                return;
            }
        }
        if (isRegen) {
            id = item.replaceMapId();
            slot = item.forcedCenter() != null ? item.forcedCenter() : freeSlot(reg, preset.radius());
            MapRegistry.BRMap oldMap = reg.getMap(id);
            if (!partial) {
                // 舊半徑取登錄值與該主題歷史最大半徑中較大者（登錄值可能已被上一次重製改小，外圈殘留仍在）
                clearRadius = Math.max(oldMap != null ? (int) Math.ceil(oldMap.radius) : 0, legacyRadius(preset));
            }
            if (oldMap != null && !partial) {
                reg.setCastleSeed(oldMap, 0L); // 做完才寫回
                reg.clearPoints(oldMap);
                AltarLedger ledger = AltarLedger.get(server);
                for (BlockPos ap : new ArrayList<>(ledger.entries())) {
                    if (oldMap.contains(ap.getX() + 0.5, ap.getZ() + 0.5)) {
                        ledger.remove(ap);
                    }
                }
            }
            if (!partial) {
                reg.setMap(id, preset.displayName(), slot[0], slot[1], preset.radius());
            }
        } else {
            id = 1;
            for (MapRegistry.BRMap m : reg.all()) id = Math.max(id, m.id + 1);
            slot = freeSlot(reg, preset.radius());
            reg.setMap(id, preset.displayName(), slot[0], slot[1], preset.radius());
        }

        Plan plan;
        List<BRMapLayout.ClearArea> clearAreas = List.of();
        if (partial) {
            BRMapLayout.Rebuild rebuild = mask == LAYER_ALTAR ? BRMapLayout.relocateAltars(oldPlan, seed) : BRMapLayout.rebuildLayers(oldPlan, (mask & LAYER_MAJOR) != 0,
                (mask & LAYER_SMALL) != 0, (mask & LAYER_WILD) != 0, (mask & LAYER_COVER) != 0, seed);
            if (rebuild == null) {
                say(src, String.format("[搬移祭壇] 地圖 #%d「%s」找不到足夠的空地，這張圖維持原狀。", id, preset.displayName()), ChatFormatting.RED);
                return;
            }
            plan = rebuild.plan();
            if (mask == LAYER_ALTAR) {
                AltarLedger ledger = AltarLedger.get(server);
                for (BlockPos a : oldPlan.altars) ledger.remove(a);
            }
            clearAreas = rebuild.areas();
        } else {
            plan = BRMapLayout.rollPlan(preset, seed, slot[0], slot[1]);
        }
        store.remove(id); // 做完才寫回；中途取消或當機就必須完整重製
        // 地形與地表都要用這次佈局的種子
        Job job = new Job(server.overworld(), plan.preset, src, id, plan, isRegen, mask, clearAreas,
            oldPlan == null ? java.util.Set.of() : new java.util.HashSet<>(oldPlan.covers), clearRadius);
        MapRegistry.BRMap target = reg.getMap(id);
        job.hotScheme = !partial || target != null && target.hotDoubled;
        if (partial) {
            MapRegistry.BRMap oldMap = reg.getMap(id);
            if (oldMap != null) {
                int removed = reg.removePointsIn(oldMap, lp -> isInClearBoxes(job, lp.getX(), lp.getZ()));
                say(src, String.format("[局部重製] #%d「%s」選定【%s】：已清除該區域舊物資點 %d 個，開始刪除舊區域方塊後重新生成…",
                    id, preset.displayName(), layerMaskLabel(mask), removed), ChatFormatting.YELLOW);
            }
        } else {
            say(src, String.format("[生成地圖] %s #%d「%s」：中心 (%d, %d)、半徑 %d｜%d 大城區(%d 棟)＋%d 小房區(%d 棟)＋%d 微據點＋%d 野外掩體＋%d 祭壇…",
                isRegen ? "開始原地重製（先清空重鋪）" : "開始建立", id, preset.displayName(), slot[0], slot[1], preset.radius(),
                plan.districts.size(), plan.buildings.size(), plan.compounds.size(), plan.smallBuildings.size(),
                plan.microPois.size(), plan.covers.size(), plan.altars.size()), ChatFormatting.YELLOW);
        }
        current = job;
    }

    /** 曾經蓋過、後來縮小的主題：重製時一律清到歷史最大半徑（霓虹深城 300→200）。 */
    private static int legacyRadius(Preset preset) {
        return "neon".equals(preset.key()) ? 300 : 0;
    }

    /** 找一個 16 格對齊且與現有所有地圖不相鄰的空曠格點。 */
    private static int[] freeSlot(MapRegistry reg, int radius) {
        for (int ring = 1; ring <= 25; ring++) {
            for (int i = -ring; i <= ring; i++) {
                for (int k = -ring; k <= ring; k++) {
                    if (Math.max(Math.abs(i), Math.abs(k)) != ring) continue;
                    int cx = ((i * GRID) >> 4) << 4;
                    int cz = ((k * GRID) >> 4) << 4;
                    boolean ok = true;
                    for (MapRegistry.BRMap m : reg.all()) {
                        double d = Math.hypot(m.centerX - cx, m.centerZ - cz);
                        if (d < m.radius + radius + 1200) {
                            ok = false;
                            break;
                        }
                    }
                    if (ok) return new int[] { cx, cz };
                }
            }
        }
        return new int[] { (GRID * 26) & ~15, 0 };
    }

    // ── 分階段每 Tick 推進 ──────────────────────────────────────────────────

    private static boolean tickJob(Job job) {
        return switch (job.phase) {
            case TERRAIN -> tickTerrain(job);
            case CLEAR_REGIONS -> tickClearRegions(job);
            case MAJOR_BUILDINGS -> tickMajorBuildings(job);
            case SMALL_BUILDINGS -> tickSmallBuildings(job);
            case ALTARS_AND_WILD -> tickAltarsAndWild(job);
            case RELIGHT -> tickRelight(job);
            case WAIT_RENDER -> tickWaitRender(job);
        };
    }

    /** 局部區域重製專用：先精準清除選定區域的舊建築／殘骸並還原地表（不影響未勾選的區域）。 */
    private static boolean tickClearRegions(Job job) {
        progress(job, String.format("清除舊區域方塊 %d%%（%s）",
            (int) Math.round(100.0 * ratio(job.clearedCols, job.totalClearCols)), layerMaskLabel(job.layerMask)),
            0.35f * ratio(job.clearedCols, job.totalClearCols));
        long deadline = System.nanoTime() + CHUNK_BUDGET_MS * 1_000_000L;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        while (job.clearBoxIdx < job.clearBoxes.size() && System.nanoTime() < deadline) {
            BRMapLayout.ClearArea box = job.clearBoxes.get(job.clearBoxIdx);
            int w = box.maxX() - box.minX() + 1;
            int d = box.maxZ() - box.minZ() + 1;
            int total = w * d;
            if (job.clearColIdx == 0) {
                AABB aabb = new AABB(box.minX(), job.level.getMinBuildHeight(), box.minZ(),
                    box.maxX() + 1, 138, box.maxZ() + 1);
                for (Entity e : job.level.getEntities((Entity) null, aabb, e -> !(e instanceof Player))) {
                    if (!isProtectedByUnselected(job, e.getBlockX(), e.getBlockZ())) e.discard();
                }
            }
            while (job.clearColIdx < total && System.nanoTime() < deadline) {
                int wx = box.minX() + (job.clearColIdx % w);
                int wz = box.minZ() + (job.clearColIdx / w);
                job.clearColIdx++;
                job.clearedCols++;
                if (isProtectedByUnselected(job, wx, wz)) continue;
                restoreColumnTerrain(job, wx, wz, mp);
            }
            if (job.clearColIdx >= total) {
                job.clearBoxIdx++;
                job.clearColIdx = 0;
            }
        }
        if (job.clearBoxIdx >= job.clearBoxes.size()) {
            if (job.replantIdx < job.clearBoxes.size()) {
                replantBox(job, job.clearBoxes.get(job.replantIdx++)); // 一個 tick 補一個範圍，避免卡頓
                return false;
            }
            job.phase = Phase.MAJOR_BUILDINGS;
            say(job.src, String.format("[#%d %s] 舊區域清除完畢，開始重新生成【%s】…",
                job.mapId, job.preset.displayName(), layerMaskLabel(job.layerMask)), ChatFormatting.GRAY);
        }
        return false;
    }

    private static boolean isInClearBoxes(Job job, int wx, int wz) {
        if (isProtectedByUnselected(job, wx, wz)) return false;
        for (BRMapLayout.ClearArea b : job.clearBoxes) {
            if (wx >= b.minX() && wx <= b.maxX() && wz >= b.minZ() && wz <= b.maxZ()) return true;
        }
        return false;
    }

    /** 保護未被勾選重製的區域（避免重製野區／掩體時誤刪大城區、小房區或祭壇）。 */
    private static boolean isProtectedByUnselected(Job job, int wx, int wz) {
        if (job.hasLayer(LAYER_ALTAR)) {
            // 搬祭壇會改到緊鄰城區與聚落的坡地，所以只保護基地本身，不留外圈，否則會剩一圈斷崖
            for (BRMapLayout.DistrictBox d : job.plan.districts) {
                if (wx >= d.minX() && wx <= d.maxX() && wz >= d.minZ() && wz <= d.maxZ()) return true;
            }
            for (CompoundBox c : job.plan.compounds) {
                if (wx >= c.minX() && wx <= c.maxX() && wz >= c.minZ() && wz <= c.maxZ()) return true;
            }
            for (MicroPoi m : job.plan.microPois) {
                if (Math.abs(wx - m.x()) <= m.halfX() + 1 && Math.abs(wz - m.z()) <= m.halfZ() + 1) return true;
            }
            return false;
        }
        if (!job.hasLayer(LAYER_MAJOR)) {
            for (BRMapLayout.DistrictBox d : job.plan.districts) {
                if (wx >= d.minX() - 2 && wx <= d.maxX() + 2 && wz >= d.minZ() - 2 && wz <= d.maxZ() + 2) return true;
            }
            for (PlacedBuilding b : job.plan.buildings) {
                if (wx >= b.minX() - 1 && wx <= b.maxX() + 1 && wz >= b.minZ() - 1 && wz <= b.maxZ() + 1) return true;
            }
        }
        if (!job.hasLayer(LAYER_SMALL)) {
            for (CompoundBox c : job.plan.compounds) {
                if (wx >= c.minX() - 2 && wx <= c.maxX() + 2 && wz >= c.minZ() - 2 && wz <= c.maxZ() + 2) return true;
            }
            for (SmallBuilding sb : job.plan.smallBuildings) {
                if (wx >= sb.minX() - 1 && wx <= sb.maxX() + 1 && wz >= sb.minZ() - 1 && wz <= sb.maxZ() + 1) return true;
            }
        }
        if (!job.hasLayer(LAYER_WILD)) {
            for (MicroPoi m : job.plan.microPois) {
                if (Math.abs(wx - m.x()) <= m.halfX() + 2 && Math.abs(wz - m.z()) <= m.halfZ() + 2) return true;
            }
        }
        // 局部重製時一律保護復活祭壇本體與廣場
        if (job.layerMask != LAYER_ALL) {
            for (BlockPos a : job.plan.altars) {
                if (Math.abs(wx - a.getX()) <= 4 && Math.abs(wz - a.getZ()) <= 4) return true;
            }
        }
        return false;
    }

    /** 將單一 (wx, wz) 柱還原為該座標的自然／廣場／道路地表，並清空地表以上所有舊方塊。 */
    private static void restoreColumnTerrain(Job job, int wx, int wz, BlockPos.MutableBlockPos mp) {
        ServerLevel level = job.level;
        Plan plan = job.plan;
        ColSpec c = columnSpec(plan, job.preset.seed(), wx, wz);
        int sy = c.sy();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();

        // 先清掉地表以上的舊建築與地下 6 格殘留（徹底清除舊版曾插到地底的玻璃片／鐵柵欄）
        int clearTop = Math.min(level.getMaxBuildHeight() - 1, Math.max(160, sy + 64));
        // 往下補到 12 格：新舊佈局的平地高度不同，墊高時底下不能留空洞
        for (int y = sy - 12; y <= clearTop; y++) {
            mp.set(wx, y, wz);
            BlockState want;
            if (y < sy) want = c.sub();
            else if (y == sy) want = c.top();
            else if (c.wt() != Plan.NO_WATER && y <= c.wt()) {
                want = job.preset.theme() == BRMapPresets.Theme.ARCTIC && y == c.wt() ? Blocks.PACKED_ICE.defaultBlockState() : water;
            }
            else if (c.deckY() > 0 && y == c.deckY()) want = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
            else if (c.rail() && y == c.deckY() + 1) want = Blocks.STONE_BRICK_WALL.defaultBlockState();
            else want = air;
            if (level.getBlockState(mp) != want) {
                level.removeBlockEntity(mp);
                level.setBlock(mp, want, flags);
            }
        }
    }

    /** 一欄地形的設計：地面高度、水面高度、各層方塊、橋面高度與欄杆。 */
    record ColSpec(int sy, int wt, BlockState top, BlockState sub, BlockState deep, int deckY, boolean rail) {}

    static ColSpec columnSpec(Plan plan, long seed, int wx, int wz) {
        int waterLevel = plan.preset.waterLevel();
        RegionBiome biome = plan.biomeAtWorld(wx, wz);
        int sy = plan.surfaceY(wx, wz);
        int wt = plan.waterTop(wx, wz);
        RoadSeg nearRoad = plan.nearestRoad(wx, wz);
        // 路面寬度依位置在標準寬度上下變化（BRRoadNet.effHalf）；roadDist<=0 就在路上
        double roadDist = nearRoad == null ? Double.MAX_VALUE : pointToSegmentDist(
            wx + 0.5, wz + 0.5, nearRoad.x0() + 0.5, nearRoad.z0() + 0.5, nearRoad.x1() + 0.5, nearRoad.z1() + 0.5)
            - BRRoadNet.effHalf(nearRoad, wx, wz, seed);
        double dSigned = BRFloors.districtSigned(plan, wx, wz);
        double cSigned = BRFloors.compoundSigned(plan, wx, wz);
        // 道路與支線停止於城區／小房區廣場外緣，不直接插進區內地板
        boolean neonGrid = plan.preset.theme() == BRMapPresets.Theme.NEON; // 霓虹深城：街道穿過城區，照畫
        boolean road = roadDist <= 0.0 && (dSigned > 1.0 || neonGrid) && cSigned > 0.5;
        if (road && nearRoad.kind() != BRRoadNet.MAIN) {
            // 獸徑時有時無；小路不鋪進野外據點的建築範圍
            if (nearRoad.kind() == BRRoadNet.TRAIL && BRRoadNet.trailBroken(wx, wz, seed)) road = false;
            else if (insideMicro(plan, wx, wz)) road = false;
        }
        boolean gorge = CastleGorge.is(plan.preset);
        if (gorge && wt != Plan.NO_WATER) road = false; // 山吹城的橋由 CastleWorks 蓋，淺灘直接涉水
        int kind = road ? nearRoad.kind() : BRRoadNet.MAIN;
        boolean countryPath = road && kind != BRRoadNet.MAIN;
        boolean roadEdge = road && !countryPath && roadDist > -0.9;
        boolean inWater = wt != Plan.NO_WATER;
        boolean inland = inWater && plan.inlandWater(wx, wz);
        double dT = BRFloors.districtT(plan, wx, wz, dSigned, seed, roadDist);
        double cT = BRFloors.compoundT(wx, wz, cSigned, seed, roadDist);

        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState top;
        BlockState sub;
        BlockState deep = stone;
        int deckY = 0;
        boolean rail = false;
        if (road && (inWater || sy <= waterLevel)) {
            // 橋：海上橋面高出海面 2 格；河湖上橋面與岸邊齊平（比水面高 1 格）
            deckY = inland ? wt + 1 : waterLevel + 2;
            rail = (roadEdge || countryPath && roadDist > -0.7) && ((wx + wz) & 1) == 0;
            top = bedBlock(plan, seed, wx, wz, inland, true);
            sub = stone;
        } else if (inWater || sy <= waterLevel) {
            top = bedBlock(plan, seed, wx, wz, inland, false);
            sub = inland ? Blocks.DIRT.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
        } else if (countryPath) {
            top = BRFloors.pathBlock(kind, biome, roadDist, naturalTopBlock(biome, sy, wx, wz, seed), wx, wz, seed);
            sub = kind == BRRoadNet.BRANCH ? Blocks.COBBLESTONE.defaultBlockState() : naturalSubBlock(biome);
        } else if (road) {
            // 霓虹深城：半寬 3 以上的大道與環道畫中線（線寬固定 1～2 格），次要街道不畫
            boolean centerLine = neonGrid ? nearRoad.halfWidth() >= 3 && roadDist <= -(nearRoad.halfWidth() - 0.9) && Math.abs((wx + wz) % 6) < 3
                : roadDist <= -2.1 && Math.abs((wx + wz) % 6) < 3;
            top = centerLine
                ? Blocks.WHITE_CONCRETE.defaultBlockState()
                : (roadEdge ? Blocks.SMOOTH_STONE.defaultBlockState() : BRFloors.asphalt(wx, wz, seed));
            sub = Blocks.COBBLESTONE.defaultBlockState();
        } else if (dT <= 0.0) {
            top = BRFloors.districtFloor(biome, wx, wz, seed, dT, naturalTopBlock(biome, sy, wx, wz, seed));
            sub = stone;
        } else if (dT <= 7.0) {
            // 區域地板與周邊自然方塊間進行 7 格漸層交融（廣場磚 → 過渡碎石/粗泥 → 自然草地/沙）
            double fade = 1.0 - dT / 7.0;
            double jitter = (BRMapPresets.hash01(wx, wz, seed ^ 0x919L) - 0.5) * 0.42
                + (BRMapPresets.noise2D(wx * 0.16, wz * 0.16, seed ^ 0x91AL) - 0.5) * 0.32;
            double v = fade + jitter;
            top = v >= 0.72 ? BRFloors.districtFloor(biome, wx, wz, seed, dT, naturalTopBlock(biome, sy, wx, wz, seed))
                : v >= 0.34 ? districtTransitionBlock(biome, wx, wz, seed)
                : naturalTopBlock(biome, sy, wx, wz, seed);
            sub = naturalSubBlock(biome);
            deep = naturalDeepBlock(biome, sy);
        } else if (cT <= 0.0) {
            top = BRFloors.compoundYard(biome, wx, wz, seed, cT, naturalTopBlock(biome, sy, wx, wz, seed));
            sub = naturalSubBlock(biome);
        } else if (cT <= 4.5) {
            double fade = 1.0 - cT / 4.5;
            double v = fade + (BRMapPresets.hash01(wx, wz, seed ^ 0x920L) - 0.5) * 0.55;
            top = v >= 0.45 ? BRFloors.compoundYard(biome, wx, wz, seed, cT, naturalTopBlock(biome, sy, wx, wz, seed))
                : naturalTopBlock(biome, sy, wx, wz, seed);
            sub = naturalSubBlock(biome);
            deep = naturalDeepBlock(biome, sy);
        } else {
            boolean sill = plan.rawY(wx, wz) < sy;
            top = sill ? Blocks.GRAVEL.defaultBlockState() : naturalTopBlock(biome, sy, wx, wz, seed);
            sub = naturalSubBlock(biome);
            deep = naturalDeepBlock(biome, sy);
            if (!sill && plan.preset.theme() == BRMapPresets.Theme.WASTELAND
                && BRWasteland.puddle(plan.preset, wx - plan.centerX, wz - plan.centerZ)
                && plan.surfaceY(wx + 1, wz) == sy && plan.surfaceY(wx - 1, wz) == sy
                && plan.surfaceY(wx, wz + 1) == sy && plan.surfaceY(wx, wz - 1) == sy) {
                // 輻射水窪：地面往下挖 1 格再灌水，底是萊姆色陶瓦
                return new ColSpec(sy - 1, sy, Blocks.LIME_TERRACOTTA.defaultBlockState(), sub, deep, deckY, rail);
            }
            if (!sill) {
                // 陡坡與崖壁露出岩石（不是整面泥土草皮）：落差越大越確定
                int d1 = Math.max(Math.max(Math.abs(plan.surfaceY(wx + 1, wz) - sy), Math.abs(plan.surfaceY(wx - 1, wz) - sy)),
                    Math.max(Math.abs(plan.surfaceY(wx, wz + 1) - sy), Math.abs(plan.surfaceY(wx, wz - 1) - sy)));
                if (d1 >= 2 || d1 == 1 && BRMapPresets.hash01(wx, wz, seed ^ 0x5C1L) < 0.12) {
                    BlockState rock = rockBlock(biome, wx, wz, seed);
                    top = rock;
                    sub = rock;
                    deep = rock;
                }
                // 赤砂帝國的流沙地塊：只換沙漠野地的沙面（不碰岩壁、據點範圍），遊戲裡站上去會減速（MapHazards）
                if (plan.preset.theme() == BRMapPresets.Theme.DESERT && top.is(Blocks.SAND) && !insideMicro(plan, wx, wz) && !plan.wetNear(wx, wz, 3) // 離綠洲水邊 3 格內不放：混凝土粉末碰到水會硬化成實心
                    && BRQuicksand.patch(plan.preset, wx - plan.centerX, wz - plan.centerZ)) {
                    top = BRQuicksand.block().defaultBlockState();
                }
            }
        }
        if (gorge && !inWater && gorgeCliff(plan, wx, wz, sy)) {
            // 山吹城的峭壁：整面用不能攀爬的岩石，露出來的邊緣也算
            BlockState rock = com.provinggrounds.block.CastleBlocks.rock();
            return new ColSpec(sy, wt, rock, rock, rock, 0, false);
        }
        return new ColSpec(sy, wt, top, sub, deep, deckY, rail);
    }

    /** 旁邊 8 格有比自己低 4 格以上的地面（水面算水面高度）：這一欄是峭壁。 */
    static boolean gorgeCliff(Plan plan, int wx, int wz, int sy) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int wt = plan.waterTop(wx + dx, wz + dz);
                if (sy - (wt != Plan.NO_WATER ? wt : plan.surfaceY(wx + dx, wz + dz)) >= 4) return true;
            }
        }
        return false;
    }

    /** 這一格在野外據點的建築範圍內（含外圈 1 格）。 */
    private static boolean insideMicro(Plan plan, int wx, int wz) {
        for (BRMapLayout.MicroPoi m : plan.microPois) {
            if (Math.abs(wx - m.x()) <= m.halfX() + 1 && Math.abs(wz - m.z()) <= m.halfZ() + 1) return true;
        }
        return false;
    }

    /** 水底與橋下的底質：海是沙；河湖是沙、礫石、黏土混合（寒帶多礫石）。 */
    private static BlockState bedBlock(Plan plan, long seed, int wx, int wz, boolean inland, boolean underBridge) {
        if (underBridge) return Blocks.GRAVEL.defaultBlockState();
        if (!inland) return Blocks.SAND.defaultBlockState();
        double p = BRMapPresets.hash01(wx, wz, seed ^ 0xB3DL);
        double patch = BRMapPresets.noise2D(wx * 0.07, wz * 0.07, seed ^ 0xB3EL);
        if (plan.preset.theme() == BRMapPresets.Theme.ARCTIC) return p < 0.7 ? Blocks.GRAVEL.defaultBlockState() : Blocks.STONE.defaultBlockState();
        if (patch > 0.78) return Blocks.CLAY.defaultBlockState();
        return p < 0.4 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
    }

    private static void progress(Job job, String stage, float frac) {
        com.provinggrounds.core.TaskProgress.update(job.level.getServer(),
            String.format("生成地圖 #%d「%s」", job.mapId, job.preset.displayName()), stage, frac);
    }

    private static float ratio(int done, int total) {
        return total <= 0 ? 1f : Math.min(1f, done / (float) total);
    }

    private static boolean tickTerrain(Job job) {
        progress(job, String.format("建立地形 %d / %d 區塊", job.doneChunks, job.totalChunks),
            0.35f * ratio(job.doneChunks, job.totalChunks));
        long deadline = System.nanoTime() + CHUNK_BUDGET_MS * 1_000_000L;
        while (!job.terrainChunks.isEmpty() && System.nanoTime() < deadline) {
            ChunkPos cp = job.terrainChunks.poll();
            generateTerrainChunk(job, cp);
            job.doneChunks++;
            if (job.doneChunks % 250 == 0 && !job.terrainChunks.isEmpty()) {
                say(job.src, String.format("[#%d %s] 地形建立進度 %d / %d 區塊",
                    job.mapId, job.preset.displayName(), job.doneChunks, job.totalChunks), ChatFormatting.GRAY);
            }
        }
        if (job.terrainChunks.isEmpty()) {
            job.phase = Phase.MAJOR_BUILDINGS;
            say(job.src, String.format("[#%d %s] 地形完成，開始建造 %d 棟大城區建築…",
                job.mapId, job.preset.displayName(), job.plan.buildings.size()), ChatFormatting.GRAY);
        }
        return false;
    }

    private static boolean tickMajorBuildings(Job job) {
        if (!job.hasLayer(LAYER_MAJOR)) {
            job.phase = Phase.SMALL_BUILDINGS;
            return false;
        }
        progress(job, String.format("建造大城區建築 %d / %d", job.majorIdx, job.plan.buildings.size()),
            0.35f + 0.20f * ratio(job.majorIdx, job.plan.buildings.size()));
        if (job.majorIdx >= job.plan.buildings.size()) {
            job.phase = Phase.SMALL_BUILDINGS;
            say(job.src, String.format("[#%d %s] 大城區完成，開始建造 %d 個小房區聚落（%d 棟建築）…",
                job.mapId, job.preset.displayName(), job.plan.compounds.size(), job.plan.smallBuildings.size()), ChatFormatting.GRAY);
            return false;
        }
        PlacedBuilding b = job.plan.buildings.get(job.majorIdx++);
        BuildingCanvas canvas = new BuildingCanvas(job.level, new BlockPos(b.originX(), b.y(), b.originZ()), b.facing());
        b.bp().builder().build(canvas);
        canvas.finalizeShapes();
        topUpLoot(job, b.bp().lootCount(), canvas);
        registerLoot(job, canvas);
        registerSpares(job, canvas);

        if (job.majorIdx % 8 == 0) {
            say(job.src, String.format("[#%d %s] 大城區建築進度 %d / %d（物資點 %d）",
                job.mapId, job.preset.displayName(), job.majorIdx, job.plan.buildings.size(), job.lootAdded), ChatFormatting.GRAY);
        }
        return false;
    }

    private static boolean tickSmallBuildings(Job job) {
        if (!job.hasLayer(LAYER_SMALL)) {
            job.phase = Phase.ALTARS_AND_WILD;
            return false;
        }
        progress(job, String.format("建造小房區建築 %d / %d", job.smallIdx, job.plan.smallBuildings.size()),
            0.55f + 0.17f * ratio(job.smallIdx, job.plan.smallBuildings.size()));
        for (int k = 0; k < SMALL_PER_TICK && job.smallIdx < job.plan.smallBuildings.size(); k++) {
            SmallBuilding sb = job.plan.smallBuildings.get(job.smallIdx++);
            BuildingCanvas canvas = new BuildingCanvas(job.level, new BlockPos(sb.originX(), sb.y(), sb.originZ()), sb.facing());
            WildStructures.buildSmall(sb.kind(), canvas, sb.biome());
            canvas.finalizeShapes();
            topUpLoot(job, sb.kind().lootCount, canvas);
            registerLoot(job, canvas);
            registerSpares(job, canvas);
        }
        if (job.smallIdx >= job.plan.smallBuildings.size()) {
            if (!job.yardWallsDone) {
                for (CompoundBox c : job.plan.compounds) {
                    buildCompoundLowWalls(job.level, c, job.preset.seed());
                }
                job.yardWallsDone = true;
            }
            job.phase = Phase.ALTARS_AND_WILD;
        }
        return false;
    }

    private static boolean tickAltarsAndWild(Job job) {
        int wildTotal = job.plan.microPois.size() + job.coversToBuild.size();
        progress(job, String.format("佈置祭壇與野區 %d / %d", job.microIdx + job.coverIdx, wildTotal),
            0.72f + 0.13f * ratio(job.microIdx + job.coverIdx, wildTotal));
        if (!job.altarsPlaced) {
            AltarLedger ledger = AltarLedger.get(job.level.getServer());
            for (BlockPos altarPos : job.plan.altars) {
                buildAltarPlaza(job.level, altarPos, job.plan.biomeAtWorld(altarPos.getX(), altarPos.getZ()));
                ledger.add(altarPos);
            }
            job.altarsPlaced = true;
            say(job.src, String.format("[#%d %s] 已設置 %d 座祭壇，正在佈置 %d 個野區微據點與 %d 處樹林／野外掩體…",
                job.mapId, job.preset.displayName(), job.plan.altars.size(), job.hasLayer(LAYER_WILD) ? job.plan.microPois.size() : 0, job.coversToBuild.size()), ChatFormatting.GRAY);
            return false;
        }
        if (job.hasLayer(LAYER_WILD)) {
            for (int k = 0; k < MICRO_PER_TICK && job.microIdx < job.plan.microPois.size(); k++) {
                MicroPoi m = job.plan.microPois.get(job.microIdx++);
                BuildingCanvas canvas = new BuildingCanvas(job.level, new BlockPos(m.x(), m.y(), m.z()), m.facing());
                WildStructures.buildMicroPoi(m.kind(), canvas, m.biome());
                canvas.finalizeShapes();
                registerLoot(job, canvas);
                registerSpares(job, canvas);
            }
            if (job.microIdx < job.plan.microPois.size()) return false;
        } else {
            job.microIdx = job.plan.microPois.size();
        }

        if (job.hasLayer(LAYER_COVER) || job.hasLayer(LAYER_ALTAR)) {
            long deadline = System.nanoTime() + COVER_BUDGET_MS * 1_000_000L;
            while (job.coverIdx < job.coversToBuild.size() && System.nanoTime() < deadline) {
                buildOutdoorCover(job.level, job.plan, job.coversToBuild.get(job.coverIdx++), job.preset.seed());
            }
            if (job.coverIdx < job.coversToBuild.size()) return false;
        } else {
            job.coverIdx = job.coversToBuild.size();
        }
        if (job.preset.theme() == BRMapPresets.Theme.NEON && job.hasLayer(LAYER_MAJOR)) {
            if (job.bridges == null) {
                job.bridges = CyberSkybridges.plan(job.plan.buildings.stream().toList(), job.plan.centerX, job.plan.centerZ, job.preset.radius() - 14.0);
            }
            if (job.bridgeIdx < job.bridges.size()) {
                progress(job, String.format("建造天橋 %d / %d", job.bridgeIdx, job.bridges.size()), 0.84f);
                CyberSkybridges.Bridge br = job.bridges.get(job.bridgeIdx++);
                CyberSkybridges.build((x, y, z, b) -> job.level.setBlock(new BlockPos(x, y, z), b.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE), List.of(br), job.plan.buildings);
                return false;
            }
        }
        if (job.preset.theme() == BRMapPresets.Theme.NEON && job.hasLayer(LAYER_MAJOR)) {
            if (job.ziplines == null) {
                job.ziplines = CyberZiplines.plan(job.plan.buildings.stream().toList(), job.bridges == null ? List.of() : job.bridges,
                    job.plan.altars, job.plan.centerX, job.plan.centerZ, job.preset.radius() - 14.0, (x, z) -> job.plan.surfaceY(x, z),
                    (x, z) -> job.plan.roadDistance(x, z) < 5.0);
            }
            if (job.zipIdx == 0 && !job.ziplines.isEmpty()) ProvingGroundsMod.LOGGER.info("Neon ziplines planned: {} (bridges {})", job.ziplines.size(), job.bridges == null ? 0 : job.bridges.size());
            if (job.zipIdx < job.ziplines.size()) {
                progress(job, String.format("建造滑索 %d / %d", job.zipIdx, job.ziplines.size()), 0.86f);
                CyberZiplines.Line zl = job.ziplines.get(job.zipIdx++);
                CyberZiplines.build((x, y, z, b) -> job.level.setBlock(new BlockPos(x, y, z), b.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE), List.of(zl), com.provinggrounds.registry.PGBlocks.ZIPLINE_ANCHOR.get());
                BlockPos pa = zl.a().pos(), pb = zl.b().pos();
                if (job.level.getBlockEntity(pa) instanceof com.provinggrounds.block.ZiplineAnchorBlockEntity ea) ea.setPartner(pb);
                if (job.level.getBlockEntity(pb) instanceof com.provinggrounds.block.ZiplineAnchorBlockEntity eb) eb.setPartner(pa);
                return false;
            }
        }
        if (job.preset.theme() == BRMapPresets.Theme.GORGE) {
            // 山吹城的城牆、橋、城門與機關台：局部重製也整組重蓋，避免清除範圍把它們挖掉一塊
            progress(job, "建造城牆、橋與機關", 0.85f);
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            CastleWorks.build(job.preset, job.plan.centerX, job.plan.centerZ, (x, y, z, s) -> {
                mp.set(x, y, z);
                if (job.level.getBlockState(mp) != s) job.level.setBlock(mp, s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            });
            MapRegistry reg = MapRegistry.get(job.level.getServer());
            MapRegistry.BRMap map = reg.getMap(job.mapId);
            if (map != null) reg.setCastleSeed(map, job.preset.seed());
        }
        if (job.hotScheme && !tickHotLoot(job)) return false;
        BRLayoutStore.get(job.level.getServer()).put(job.mapId, job.plan);
        job.phase = Phase.RELIGHT;
        return false;
    }

    private static boolean tickRelight(Job job) {
        if (!job.relightStarted) {
            job.relightStarted = true;
            MapRegistry.BRMap map = MapRegistry.get(job.level.getServer()).getMap(job.mapId);
            if (map == null) {
                job.phase = Phase.WAIT_RENDER;
                return false;
            }
            MapRelightJob.startInternal(job.level, map, job.src);
            return false;
        }
        if (MapRelightJob.isRunning()) return false;
        job.phase = Phase.WAIT_RENDER;
        return false;
    }

    /** 依整張圖的目標密度替這棟補物資點；空間不夠沒補到的數量留給下一棟。 */
    private static void topUpLoot(Job job, int base, BuildingCanvas canvas) {
        if (job.extraLootRatio < 0) job.extraLootRatio = job.plan.extraLootRatio();
        job.extraLootOwed += base * job.extraLootRatio;
        int want = (int) Math.min(job.extraLootOwed, base * 1.2);
        job.extraLootOwed -= canvas.addExtraLoot(want, job.preset.seed());
    }

    private static void registerLoot(Job job, BuildingCanvas canvas) {
        MapRegistry reg = MapRegistry.get(job.level.getServer());
        MapRegistry.BRMap map = reg.getMap(job.mapId);
        if (map == null) return;
        for (BlockPos lp : canvas.lootPoints()) {
            if (map.contains(lp.getX() + 0.5, lp.getZ() + 0.5) && reg.addPoint(map, lp)) {
                job.lootAdded++;
            }
        }
    }

    /** 記下這棟的備用點：最多是原有點數的 2 倍，等熱點位置定下來再決定用哪些。 */
    private static void registerSpares(Job job, BuildingCanvas canvas) {
        if (!job.hotScheme) return;
        MapRegistry reg = MapRegistry.get(job.level.getServer());
        MapRegistry.BRMap map = reg.getMap(job.mapId);
        if (map == null) return;
        int base = canvas.lootPoints().size();
        List<BlockPos> spots = canvas.spareLoot(base * 2, job.preset.seed());
        reg.addSpares(map, HotLoot.ranked(spots, base));
    }

    /** 熱點加密的進度：先把候選格子一批一批確認過（要讀區塊），全部看完才挑。 */
    private static final class HotLootStep {
        List<BlockPos> base;
        List<HotZones.Zone> zones;
        final Deque<HotLoot.Spare> todo = new ArrayDeque<>();
        final List<HotLoot.Spare> good = new ArrayList<>();
        List<int[]> keepClear = List.of();
    }

    /** 全部蓋完之後：由原有物資點算出熱點，再把熱點內的物資點加密。做完回傳 true。 */
    private static boolean tickHotLoot(Job job) {
        MapRegistry reg = MapRegistry.get(job.level.getServer());
        MapRegistry.BRMap map = reg.getMap(job.mapId);
        if (map == null) return true;
        progress(job, "加密熱點物資點", 0.86f);
        HotLootStep st = job.hotStep;
        if (st == null) {
            job.hotStep = st = new HotLootStep();
            st.base = map.basePoints();
            int n = st.base.size();
            double[] xs = new double[n], zs = new double[n];
            for (int i = 0; i < n; i++) { xs[i] = st.base.get(i).getX() + 0.5; zs[i] = st.base.get(i).getZ() + 0.5; }
            // 第 43 批：加密的對象是「每個大城區」（候選熱點）；每場開局再從中抽幾處當這場的熱點
            List<double[]> centers = new ArrayList<>();
            for (BRMapLayout.DistrictBox d : job.plan.districts) {
                if (d.name() != null && !d.name().isBlank()) centers.add(new double[] { d.centerX() + 0.5, d.centerZ() + 0.5 });
            }
            st.zones = HotZones.candidates(centers, xs, zs, map.centerX, map.centerZ, map.radius);
            for (HotLoot.Spare s : map.hotSpares()) for (HotZones.Zone z : st.zones) if (HotLoot.inside(z, s.pos())) { st.todo.add(s); break; }
            if (job.preset.theme() == BRMapPresets.Theme.NEON) st.keepClear = neonOpenings(job);
            return false;
        }
        long deadline = System.nanoTime() + COVER_BUDGET_MS * 1_000_000L;
        while (!st.todo.isEmpty() && System.nanoTime() < deadline) {
            HotLoot.Spare s = st.todo.poll();
            if (map.contains(s.pos().getX() + 0.5, s.pos().getZ() + 0.5) && crateSpotOk(job.level, s.pos(), st.keepClear)) st.good.add(s);
        }
        if (!st.todo.isEmpty()) return false;
        double mul = com.provinggrounds.config.PGConfig.SERVER.hotPointMultiplier.get();
        List<BlockPos> extra = HotLoot.pick(st.base, st.good, st.zones, mul, p -> true);
        reg.setHotLoot(map, st.zones, extra);
        for (int i = 0; i < st.zones.size(); i++) {
            HotZones.Zone z = st.zones.get(i);
            long before = st.base.stream().filter(p -> HotLoot.inside(z, p)).count(), add = extra.stream().filter(p -> HotLoot.inside(z, p)).count();
            ProvingGroundsMod.LOGGER.info("Hot candidate {} on map {}: center ({}, {}) r={} points {} + {}", i + 1, job.mapId, (int) z.x(), (int) z.z(), (int) z.r(), before, add);
            say(job.src, String.format("[#%d %s] 候選熱點 %d：物資點 %d → %d 個", job.mapId, job.preset.displayName(), i + 1, before, before + add), ChatFormatting.GRAY);
        }
        job.lootAdded += extra.size();
        return true;
    }

    /** 天橋與城牆等後來才蓋的東西可能占到備用點：放的時候再看一次現在的世界。 */
    private static boolean crateSpotOk(ServerLevel level, BlockPos p, List<int[]> keepClear) {
        for (int[] b : keepClear) {
            if (p.getX() >= b[0] && p.getX() <= b[3] && p.getY() >= b[1] && p.getY() <= b[4] && p.getZ() >= b[2] && p.getZ() <= b[5]) return false;
        }
        BlockState at = level.getBlockState(p);
        return (at.isAir() || at.getBlock() instanceof com.provinggrounds.block.CrateBlock)
            && !level.getBlockState(p.above()).blocksMotion() && level.getBlockState(p.below()).blocksMotion();
    }

    /** 霓虹深城：天橋開口與屋頂滑索吊臂口往樓內 3 格保持淨空（這些開口是大樓蓋好之後才打通的）。{ x0,y0,z0,x1,y1,z1 } */
    private static List<int[]> neonOpenings(Job job) {
        List<CyberSkybridges.Bridge> bridges = job.bridges != null ? job.bridges
            : CyberSkybridges.plan(job.plan.buildings.stream().toList(), job.plan.centerX, job.plan.centerZ, job.preset.radius() - 14.0);
        List<CyberZiplines.Line> lines = job.ziplines != null ? job.ziplines
            : CyberZiplines.plan(job.plan.buildings.stream().toList(), bridges, job.plan.altars, job.plan.centerX, job.plan.centerZ,
                job.preset.radius() - 14.0, (x, z) -> job.plan.surfaceY(x, z), (x, z) -> job.plan.roadDistance(x, z) < 5.0);
        List<int[]> out = new ArrayList<>();
        for (CyberSkybridges.Bridge br : bridges) for (CyberSkybridges.Gate g : br.gates()) {
            out.add(g.alongX() ? opening(g.wallX(), br.deckY(), g.wallZ(), g.out(), 0) : opening(g.wallX(), br.deckY(), g.wallZ(), 0, g.out()));
        }
        for (CyberZiplines.Line l : lines) for (CyberZiplines.End e : List.of(l.a(), l.b())) {
            if (e.roof()) out.add(opening(e.edgeX(), e.baseY(), e.edgeZ(), e.nx(), e.nz()));
        }
        return out;
    }

    /** 牆上開口（floorY＝地板方塊、nx/nz＝往外的方向）：往內 3 格、往外 3 格、左右各 2 格。 */
    static int[] opening(int x, int floorY, int z, int nx, int nz) {
        int sx = nx != 0 ? 3 : 2, sz = nz != 0 ? 3 : 2;
        return new int[] { x - sx, floorY + 1, z - sz, x + sx, floorY + 3, z + sz };
    }

    private static boolean tickWaitRender(Job job) {
        if (!job.renderStarted) {
            job.renderStarted = true;
            MinecraftServer server = job.level.getServer();
            MapRegistry.BRMap map = MapRegistry.get(server).getMap(job.mapId);
            double secs = (System.currentTimeMillis() - job.startMs) / 1000.0;

            if (map != null) {
                java.util.List<MapRegistry.RegionLabel> labels = new java.util.ArrayList<>();
                for (BRMapLayout.DistrictBox d : job.plan.districts) {
                    if (d.name() != null && !d.name().isBlank()) {
                        labels.add(new MapRegistry.RegionLabel(d.name(), d.centerX() + 0.5, d.centerZ() + 0.5));
                    }
                }
                MapRegistry.get(server).setLabels(map, labels);
                com.provinggrounds.network.MapLabelsPacket.broadcast(server, map);
            }
            progress(job, "繪製俯視圖…", 0.95f);

            MutableComponent doneMsg = Component.literal(String.format(
                "[生成地圖] 地圖 #%d「%s」（半徑 %d 格）%s完成（%.1f 秒）：%d 大城區建物＋%d 小房區建物＋%d 微據點、%d 物資點、%d 祭壇 [點此傳送]。",
                job.mapId, job.preset.displayName(), job.preset.radius(), job.isRegen ? "原地重建" : "建造", secs,
                job.plan.buildings.size(), job.plan.smallBuildings.size(), job.plan.microPois.size(),
                job.lootAdded, job.plan.altars.size()))
                .withStyle(ChatFormatting.GREEN)
                .withStyle(s -> s
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                        "/tp @s " + job.plan.centerX + " 120 " + job.plan.centerZ))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("傳送至地圖 #" + job.mapId + " 中央上空"))));
            job.src.sendSuccess(() -> doneMsg, true);
            ProvingGroundsMod.LOGGER.info("Generated BR map #{} ({}) at ({}, {}), radius={}, major={}, small={}, micro={}, loot={}, altars={}",
                job.mapId, job.preset.key(), job.plan.centerX, job.plan.centerZ, job.preset.radius(),
                job.plan.buildings.size(), job.plan.smallBuildings.size(), job.plan.microPois.size(),
                job.lootAdded, job.plan.altars.size());

            LobbyManager.get().broadcastLobbyMapImage(server);
            if (map != null && !MapRenderJob.isRunning()) {
                MapRenderJob.start(server, map, job.src);
            }
            return false;
        }
        if (MapRenderJob.isRunning()) return false;
        LobbyManager.get().broadcastLobbyMapImage(job.level.getServer());
        com.provinggrounds.core.TaskProgress.done(job.level.getServer(),
            String.format("生成地圖 #%d「%s」", job.mapId, job.preset.displayName()), "完成");
        return true;
    }

    // ── 野外植被 ────────────────────────────────────────────────────────

    private static BlockState matState(BRVegetation.Cell cell) {
        BRVegetation.Mat m = cell.mat();
        return switch (m) {
            case FARMLAND -> Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7);
            case DIRT_PATH -> Blocks.DIRT_PATH.defaultBlockState();
            case COARSE_DIRT -> Blocks.COARSE_DIRT.defaultBlockState();
            case WHEAT -> Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE, 7);
            case CARROTS -> Blocks.CARROTS.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE, 7);
            case POTATOES -> Blocks.POTATOES.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE, 7);
            case BEETROOTS -> Blocks.BEETROOTS.defaultBlockState().setValue(net.minecraft.world.level.block.BeetrootBlock.AGE, 3);
            case OAK_FENCE -> Blocks.OAK_FENCE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceBlock.NORTH, (cell.data() & 1) != 0)
                .setValue(net.minecraft.world.level.block.FenceBlock.EAST, (cell.data() & 2) != 0)
                .setValue(net.minecraft.world.level.block.FenceBlock.SOUTH, (cell.data() & 4) != 0)
                .setValue(net.minecraft.world.level.block.FenceBlock.WEST, (cell.data() & 8) != 0);
            case CARVED_PUMPKIN -> Blocks.CARVED_PUMPKIN.defaultBlockState();
            case COAL_BLOCK -> Blocks.COAL_BLOCK.defaultBlockState();
            case COBBLESTONE -> Blocks.COBBLESTONE.defaultBlockState();
            case STONE -> Blocks.STONE.defaultBlockState();
            case ANDESITE -> Blocks.ANDESITE.defaultBlockState();
            case MOSSY_COBBLESTONE -> Blocks.MOSSY_COBBLESTONE.defaultBlockState();
            case SANDSTONE -> Blocks.SANDSTONE.defaultBlockState();
            case CUT_SANDSTONE -> Blocks.CUT_SANDSTONE.defaultBlockState();
            case RED_SANDSTONE -> Blocks.RED_SANDSTONE.defaultBlockState();
            case TERRACOTTA -> Blocks.TERRACOTTA.defaultBlockState();
            case STONE_BRICKS -> Blocks.STONE_BRICKS.defaultBlockState();
            case MOSSY_STONE_BRICKS -> Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
            case CRACKED_STONE_BRICKS -> Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
            case OAK_LOG_X -> axis(Blocks.OAK_LOG, net.minecraft.core.Direction.Axis.X);
            case OAK_LOG_Z -> axis(Blocks.OAK_LOG, net.minecraft.core.Direction.Axis.Z);
            case SPRUCE_LOG_X -> axis(Blocks.SPRUCE_LOG, net.minecraft.core.Direction.Axis.X);
            case SPRUCE_LOG_Z -> axis(Blocks.SPRUCE_LOG, net.minecraft.core.Direction.Axis.Z);
            case BIRCH_LOG_X -> axis(Blocks.BIRCH_LOG, net.minecraft.core.Direction.Axis.X);
            case BIRCH_LOG_Z -> axis(Blocks.BIRCH_LOG, net.minecraft.core.Direction.Axis.Z);
            case ACACIA_LOG_X -> axis(Blocks.ACACIA_LOG, net.minecraft.core.Direction.Axis.X);
            case ACACIA_LOG_Z -> axis(Blocks.ACACIA_LOG, net.minecraft.core.Direction.Axis.Z);
            case WOOL_RED -> Blocks.RED_WOOL.defaultBlockState();
            case WOOL_GREEN -> Blocks.GREEN_WOOL.defaultBlockState();
            case WOOL_GRAY -> Blocks.GRAY_WOOL.defaultBlockState();
            case WOOL_BROWN -> Blocks.BROWN_WOOL.defaultBlockState();
            case OAK_LOG -> Blocks.OAK_LOG.defaultBlockState();
            case BIRCH_LOG -> Blocks.BIRCH_LOG.defaultBlockState();
            case SPRUCE_LOG -> Blocks.SPRUCE_LOG.defaultBlockState();
            case DARK_OAK_LOG -> Blocks.DARK_OAK_LOG.defaultBlockState();
            case CHERRY_LOG -> Blocks.CHERRY_LOG.defaultBlockState();
            case ACACIA_LOG -> Blocks.ACACIA_LOG.defaultBlockState();
            case OAK_LEAF -> leafState(Blocks.OAK_LEAVES);
            case BIRCH_LEAF -> leafState(Blocks.BIRCH_LEAVES);
            case SPRUCE_LEAF -> leafState(Blocks.SPRUCE_LEAVES);
            case DARK_OAK_LEAF -> leafState(Blocks.DARK_OAK_LEAVES);
            case CHERRY_LEAF -> leafState(Blocks.CHERRY_LEAVES);
            case ACACIA_LEAF -> leafState(Blocks.ACACIA_LEAVES);
            case CACTUS -> Blocks.CACTUS.defaultBlockState();
            case DEAD_BUSH -> Blocks.DEAD_BUSH.defaultBlockState();
            case GRASS -> Blocks.GRASS.defaultBlockState();
            case FERN -> Blocks.FERN.defaultBlockState();
            case SUGAR_CANE -> Blocks.SUGAR_CANE.defaultBlockState();
            case POPPY -> Blocks.POPPY.defaultBlockState();
            case DANDELION -> Blocks.DANDELION.defaultBlockState();
            case CORNFLOWER -> Blocks.CORNFLOWER.defaultBlockState();
            case AZURE_BLUET -> Blocks.AZURE_BLUET.defaultBlockState();
            case OXEYE_DAISY -> Blocks.OXEYE_DAISY.defaultBlockState();
            case ALLIUM -> Blocks.ALLIUM.defaultBlockState();
            case PINK_TULIP -> Blocks.PINK_TULIP.defaultBlockState();
            case GINKGO_LEAF -> leafState(com.provinggrounds.block.CastleBlocks.ginkgoLeaves());
            case YAMABUKI -> com.provinggrounds.block.CastleBlocks.yamabuki();
            case WATER -> Blocks.WATER.defaultBlockState();
        };
    }

    private static BlockState axis(Block log, net.minecraft.core.Direction.Axis a) {
        return log.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, a);
    }

    /** 樹葉一律設為不會自然凋落（persistent）。 */
    private static BlockState leafState(Block leaves) {
        return leaves.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
    }

    private static boolean isLog(BRVegetation.Mat m) {
        return m.name().endsWith("_LOG");
    }

    /** 取代地表的方塊只能蓋在泥土、沙、雪、草皮上（不蓋石頭、水、道路方塊）。 */
    private static boolean isNaturalGround(BlockState cur) {
        return cur.is(net.minecraft.tags.BlockTags.DIRT) || cur.is(net.minecraft.tags.BlockTags.SAND)
            || cur.is(Blocks.SNOW_BLOCK) || cur.is(Blocks.RED_SAND) || cur.is(Blocks.FARMLAND);
    }

    private static boolean isLeaf(BRVegetation.Mat m) {
        return m.name().endsWith("_LEAF");
    }

    /** 這個位置現有方塊能不能被該材質蓋掉：樹幹可蓋掉空氣與樹葉，其餘只蓋空氣（樹葉也可疊樹葉）。 */
    private static boolean canReplace(BlockState cur, BRVegetation.Cell cell) {
        BRVegetation.Mat m = cell.mat();
        if ((cell.data() & BRVegetation.GROUND) != 0) return isNaturalGround(cur);
        if (cur.isAir()) return true;
        boolean curLeaf = cur.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock;
        if (isLog(m)) return curLeaf || !cur.blocksMotion() && cur.getFluidState().isEmpty();
        return curLeaf && isLeaf(m);
    }

    /** 農作物只能種在耕地上：下面那格不是耕地（農田那格因為底下是石頭等不能換成耕地）就整株不種。 */
    private static boolean cropSupported(BRVegetation.Cell cell, BlockState below) {
        return !BRVegetation.isCrop(cell.mat()) || below.is(Blocks.FARMLAND);
    }

    /** 整張新地形的植被：直接寫進區塊的 section（只寫本區塊內的方塊，樹冠跨區塊由鄰居各自寫自己那一份）。 */
    private static void plantChunk(Job job, ChunkPos cp, LevelChunkSection[] sections, int minSectionY) {
        Plan plan = job.plan;
        int minX = cp.getMinBlockX(), maxX = cp.getMaxBlockX(), minZ = cp.getMinBlockZ(), maxZ = cp.getMaxBlockZ();
        BRVegetation.Region reg = new BRVegetation.Region(plan, minX - BRVegetation.CANOPY, maxX + BRVegetation.CANOPY,
            minZ - BRVegetation.CANOPY, maxZ + BRVegetation.CANOPY);
        boolean[] touched = new boolean[sections.length];
        List<BRVegetation.Plant> all = new ArrayList<>(BRVegetation.sites(reg, minX, maxX, minZ, maxZ));
        all.addAll(BRVegetation.smalls(reg, minX, maxX, minZ, maxZ));
        all.addAll(BRVegetation.trees(reg, minX, maxX, minZ, maxZ));
        for (BRVegetation.Plant pl : all) {
            for (BRVegetation.Cell cell : BRVegetation.cells(pl)) {
                if (cell.x() < minX || cell.x() > maxX || cell.z() < minZ || cell.z() > maxZ) continue;
                int si = (cell.y() >> 4) - minSectionY;
                if (si < 0 || si >= sections.length) continue;
                LevelChunkSection sec = sections[si];
                int lx = cell.x() & 15, ly = cell.y() & 15, lz = cell.z() & 15;
                if (!canReplace(sec.getBlockState(lx, ly, lz), cell)) continue;
                if (BRVegetation.isCrop(cell.mat())) {
                    int sb = ((cell.y() - 1) >> 4) - minSectionY;
                    if (sb < 0 || sb >= sections.length || !cropSupported(cell, sections[sb].getBlockState(lx, (cell.y() - 1) & 15, lz))) continue;
                }
                sec.setBlockState(lx, ly, lz, matState(cell), false);
                touched[si] = true;
            }
        }
        for (int i = 0; i < sections.length; i++) if (touched[i]) sections[i].recalcBlockCounts();
    }

    /** 局部重製清掉舊區域後補回植被（只種在被清掉、沒被保護的地方）。 */
    private static void replantBox(Job job, BRMapLayout.ClearArea box) {
        ServerLevel level = job.level;
        Plan plan = job.plan;
        BRVegetation.Region reg = new BRVegetation.Region(plan, box.minX() - BRVegetation.CANOPY, box.maxX() + BRVegetation.CANOPY,
            box.minZ() - BRVegetation.CANOPY, box.maxZ() + BRVegetation.CANOPY);
        List<BRVegetation.Plant> all = new ArrayList<>(BRVegetation.sites(reg, box.minX(), box.maxX(), box.minZ(), box.maxZ()));
        all.addAll(BRVegetation.smalls(reg, box.minX(), box.maxX(), box.minZ(), box.maxZ()));
        all.addAll(BRVegetation.trees(reg, box.minX(), box.maxX(), box.minZ(), box.maxZ()));
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        for (BRVegetation.Plant pl : all) {
            // 錨點要在被清掉的範圍；樹冠伸出去的部分只補在沒受保護、目前是空的地方
            if (pl.x() < box.minX() || pl.x() > box.maxX() || pl.z() < box.minZ() || pl.z() > box.maxZ()) continue;
            if (isProtectedByUnselected(job, pl.x(), pl.z())) continue;
            for (BRVegetation.Cell cell : BRVegetation.cells(pl)) {
                if (isProtectedByUnselected(job, cell.x(), cell.z())) continue;
                mp.set(cell.x(), cell.y(), cell.z());
                if (!canReplace(level.getBlockState(mp), cell)) continue;
                if (BRVegetation.isCrop(cell.mat()) && !cropSupported(cell, level.getBlockState(mp.below()))) continue;
                level.setBlock(mp, matState(cell), flags);
            }
        }
    }

    // ── 地形區塊寫入 ────────────────────────────────────────────────────────

    private static void generateTerrainChunk(Job job, ChunkPos cp) {
        ServerLevel level = job.level;
        LevelChunk chunk = level.getChunk(cp.x, cp.z);

        for (BlockPos p : new ArrayList<>(chunk.getBlockEntities().keySet())) chunk.removeBlockEntity(p);
        AABB box = new AABB(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
            cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Player))) e.discard();

        int minSectionY = level.getMinSection();
        int maxClearY = 136;
        Plan plan = job.plan;

        int[][] topY = new int[16][16];
        int[][] waterTopArr = new int[16][16];
        int[][] deckArr = new int[16][16];
        boolean[][] railArr = new boolean[16][16];
        BlockState[][] topBlock = new BlockState[16][16];
        BlockState[][] subBlock = new BlockState[16][16];
        BlockState[][] deepBlock = new BlockState[16][16];

        for (int lx = 0; lx < 16; lx++) {
            int wx = cp.getMinBlockX() + lx;
            for (int lz = 0; lz < 16; lz++) {
                int wz = cp.getMinBlockZ() + lz;
                ColSpec c = columnSpec(plan, job.preset.seed(), wx, wz);
                topY[lx][lz] = c.sy();
                waterTopArr[lx][lz] = c.wt();
                deckArr[lx][lz] = c.deckY();
                railArr[lx][lz] = c.rail();
                topBlock[lx][lz] = c.top();
                subBlock[lx][lz] = c.sub();
                deepBlock[lx][lz] = c.deep();
            }
        }

        LevelChunkSection[] sections = chunk.getSections();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState bridgeDeck = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState bridgeRail = Blocks.STONE_BRICK_WALL.defaultBlockState();

        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection sec = sections[si];
            int secY = minSectionY + si;
            int baseY = secY << 4;
            if (baseY > maxClearY && sec.hasOnlyAir()) continue;

            for (int ly = 0; ly < 16; ly++) {
                int wy = baseY + ly;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        int sy = topY[lx][lz];
                        BlockState bs;
                        if (wy <= level.getMinBuildHeight()) {
                            bs = bedrock;
                        } else if (wy < 0) {
                            bs = deepslate;
                        } else if (wy <= sy - 4) {
                            bs = deepBlock[lx][lz];
                        } else if (wy < sy) {
                            bs = subBlock[lx][lz];
                        } else if (wy == sy) {
                            bs = topBlock[lx][lz];
                        } else if (waterTopArr[lx][lz] != Plan.NO_WATER && wy <= waterTopArr[lx][lz]) {
                            bs = (job.preset.theme() == BRMapPresets.Theme.ARCTIC && wy == waterTopArr[lx][lz])
                                ? Blocks.PACKED_ICE.defaultBlockState()
                                : water;
                        } else if (deckArr[lx][lz] > 0 && wy == deckArr[lx][lz]) {
                            bs = bridgeDeck;
                        } else if (railArr[lx][lz] && wy == deckArr[lx][lz] + 1) {
                            bs = bridgeRail;
                        } else {
                            bs = air;
                        }
                        if (!bs.isAir() || !sec.getBlockState(lx, ly, lz).isAir()) {
                            sec.setBlockState(lx, ly, lz, bs, false);
                        }
                    }
                }
            }
            sec.recalcBlockCounts();
        }

        plantChunk(job, cp, sections, minSectionY);

        Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));
        chunk.initializeLightSources();
        chunk.setUnsaved(true);
        // 直接改寫 section 不會觸發原版逐格同步；若已有玩家載入此區塊，立即重送完整區塊避免幽靈方塊與推回
        List<net.minecraft.server.level.ServerPlayer> watchers = level.getChunkSource().chunkMap.getPlayers(cp, false);
        if (!watchers.isEmpty()) {
            var pkt = new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                chunk, level.getChunkSource().getLightEngine(), null, null);
            for (var p : watchers) p.connection.send(pkt);
        }
    }

    private static double pointToSegmentDist(double px, double pz, double x0, double z0, double x1, double z1) {
        double vx = x1 - x0, vz = z1 - z0;
        double lenSq = vx * vx + vz * vz;
        if (lenSq <= 1e-6) return Math.hypot(px - x0, pz - z0);
        double t = Math.max(0.0, Math.min(1.0, ((px - x0) * vx + (pz - z0) * vz) / lenSq));
        return Math.hypot(px - (x0 + t * vx), pz - (z0 + t * vz));
    }

    private static BlockState districtTransitionBlock(RegionBiome biome, int wx, int wz, long seed) {
        double p = BRMapPresets.hash01(wx, wz, seed ^ 0xDDBL);
        return switch (biome) {
            case DESERT_SAND, RED_CANYON -> p < 0.55 ? Blocks.SANDSTONE.defaultBlockState() : Blocks.CUT_SANDSTONE.defaultBlockState();
            case ARCTIC_SNOW -> p < 0.55 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            case INDUSTRIAL_YARD -> p < 0.55 ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            case NEON_CITY, NEON_SLUM -> p < 0.6 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
            case ASH_WASTE, SCORCHED_RUINS -> p < 0.5 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            default -> p < 0.5 ? Blocks.COBBLESTONE.defaultBlockState() : (p < 0.82 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
        };
    }

    private static BlockState naturalTopBlock(RegionBiome biome, int y, int wx, int wz, long seed) {
        double patch = BRMapPresets.hash01(wx, wz, seed ^ 0x555L);
        return switch (biome) {
            case DESERT_SAND -> Blocks.SAND.defaultBlockState();
            case RED_CANYON -> (y >= 77 || patch < 0.28)
                ? Blocks.TERRACOTTA.defaultBlockState() : Blocks.RED_SAND.defaultBlockState();
            case ARCTIC_SNOW -> y >= 81
                ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.SNOW_BLOCK.defaultBlockState();
            case SAKURA_HIGHLAND -> patch < 0.14
                ? Blocks.MOSS_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
            case INDUSTRIAL_YARD -> patch < 0.25
                ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
            case NEON_CITY, NEON_SLUM -> patch < 0.3 ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
            case ASH_WASTE, SCORCHED_RUINS -> patch < 0.18 ? Blocks.BLACKSTONE.defaultBlockState()
                : patch < 0.55 ? Blocks.COARSE_DIRT.defaultBlockState() : patch < 0.8 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
            default -> Blocks.GRASS_BLOCK.defaultBlockState();
        };
    }

    /** 崖壁岩石：依地區換材質，混雜幾種讓岩面有紋理。 */
    private static BlockState rockBlock(RegionBiome biome, int wx, int wz, long seed) {
        double p = BRMapPresets.hash01(wx, wz, seed ^ 0x5C2L);
        double band = BRMapPresets.noise2D(wx * 0.05, wz * 0.05, seed ^ 0x5C3L);
        return switch (biome) {
            case DESERT_SAND -> p < 0.7 ? Blocks.SANDSTONE.defaultBlockState() : Blocks.CUT_SANDSTONE.defaultBlockState();
            case RED_CANYON -> band < 0.35 ? Blocks.RED_SANDSTONE.defaultBlockState()
                : band < 0.6 ? Blocks.TERRACOTTA.defaultBlockState() : Blocks.ORANGE_TERRACOTTA.defaultBlockState();
            case ARCTIC_SNOW -> p < 0.65 ? Blocks.STONE.defaultBlockState() : p < 0.85 ? Blocks.ANDESITE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            case NEON_CITY, NEON_SLUM -> p < 0.6 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.DEEPSLATE.defaultBlockState();
            case ASH_WASTE, SCORCHED_RUINS -> p < 0.5 ? Blocks.BLACKSTONE.defaultBlockState() : p < 0.8 ? Blocks.STONE.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
            default -> p < 0.55 ? Blocks.STONE.defaultBlockState() : p < 0.8 ? Blocks.ANDESITE.defaultBlockState()
                : p < 0.93 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        };
    }

    private static BlockState naturalSubBlock(RegionBiome biome) {
        return switch (biome) {
            case DESERT_SAND -> Blocks.SANDSTONE.defaultBlockState();
            case RED_CANYON -> Blocks.RED_SANDSTONE.defaultBlockState();
            case ARCTIC_SNOW -> Blocks.PACKED_ICE.defaultBlockState();
            case NEON_CITY, NEON_SLUM -> Blocks.DEEPSLATE.defaultBlockState();
            case ASH_WASTE, SCORCHED_RUINS -> Blocks.COARSE_DIRT.defaultBlockState();
            default -> Blocks.DIRT.defaultBlockState();
        };
    }

    private static BlockState naturalDeepBlock(RegionBiome biome, int y) {
        if (y >= 80 && biome == RegionBiome.RED_CANYON) return Blocks.RED_SANDSTONE.defaultBlockState();
        return Blocks.STONE.defaultBlockState();
    }

    // ── 小房區院牆、祭壇廣場與密集野外掩體 ────────────────────────────────────

    private static void buildCompoundLowWalls(ServerLevel level, CompoundBox c, long seed) {
        Block wallBlk = (c.biome() == RegionBiome.DESERT_SAND || c.biome() == RegionBiome.RED_CANYON)
            ? Blocks.SANDSTONE_WALL
            : (c.biome() == RegionBiome.ARCTIC_SNOW || c.biome() == RegionBiome.NEON_CITY || c.biome() == RegionBiome.NEON_SLUM
                ? Blocks.DEEPSLATE_BRICK_WALL : Blocks.STONE_BRICK_WALL);
        // 有的聚落沒有圍牆，有的是木柵欄，其餘用石牆
        double style = BRMapPresets.hash01(c.centerX(), c.centerZ(), seed ^ 0xD00L);
        if (style < 0.35) return;
        if (style < 0.60) wallBlk = c.biome() == RegionBiome.ARCTIC_SNOW ? Blocks.SPRUCE_FENCE : Blocks.OAK_FENCE;
        BlockState wall = wallBlk.defaultBlockState();
        int y = c.y() + 1;
        // 沿著聚落外緣放置不封死的轉角護欄掩體（保留大開口進出，提供庭院對槍遮蔽）
        for (int x = c.minX(); x <= c.maxX(); x++) {
            boolean cornerSegment = Math.abs(x - c.minX()) <= 7 || Math.abs(x - c.maxX()) <= 7;
            if (!cornerSegment) continue;
            if (BRMapPresets.hash01(x, c.minZ(), seed ^ 0xD01L) > 0.20) placeFreeAirWall(level, x, y, c.minZ(), wall);
            if (BRMapPresets.hash01(x, c.maxZ(), seed ^ 0xD02L) > 0.20) placeFreeAirWall(level, x, y, c.maxZ(), wall);
        }
        for (int z = c.minZ() + 1; z < c.maxZ(); z++) {
            boolean cornerSegment = Math.abs(z - c.minZ()) <= 7 || Math.abs(z - c.maxZ()) <= 7;
            if (!cornerSegment) continue;
            if (BRMapPresets.hash01(c.minX(), z, seed ^ 0xD03L) > 0.20) placeFreeAirWall(level, c.minX(), y, z, wall);
            if (BRMapPresets.hash01(c.maxX(), z, seed ^ 0xD04L) > 0.20) placeFreeAirWall(level, c.maxX(), y, z, wall);
        }
    }

    private static void placeFreeAirWall(ServerLevel level, int x, int y, int z, BlockState wall) {
        BlockPos p = new BlockPos(x, y, z);
        if (level.getBlockState(p).isAir()) {
            level.setBlock(p, wall, Block.UPDATE_ALL);
        }
    }

    private static void buildAltarPlaza(ServerLevel level, BlockPos altarPos, RegionBiome biome) {
        Block floorBlk = switch (biome) {
            case DESERT_SAND, RED_CANYON -> Blocks.SMOOTH_SANDSTONE;
            case ARCTIC_SNOW -> Blocks.QUARTZ_BLOCK;
            case SAKURA_HIGHLAND, MEDIEVAL_VALLEY, GOLDEN_HILLS -> Blocks.STONE_BRICKS;
            case NEON_CITY, NEON_SLUM -> Blocks.POLISHED_BLACKSTONE;
            default -> Blocks.POLISHED_DEEPSLATE;
        };
        Block pillarBlk = switch (biome) {
            case DESERT_SAND, RED_CANYON -> Blocks.CHISELED_SANDSTONE;
            case ARCTIC_SNOW -> Blocks.POLISHED_DIORITE;
            default -> Blocks.DEEPSLATE_BRICKS;
        };
        Block slabBlk = switch (biome) {
            case NEON_CITY, NEON_SLUM -> Blocks.POLISHED_BLACKSTONE_SLAB;
            case DESERT_SAND, RED_CANYON -> Blocks.SANDSTONE_SLAB;
            case ARCTIC_SNOW -> Blocks.SMOOTH_QUARTZ_SLAB;
            default -> Blocks.STONE_BRICK_SLAB;
        };

        int ax = altarPos.getX(), ay = altarPos.getY(), az = altarPos.getZ();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos fp = new BlockPos(ax + dx, ay - 1, az + dz);
                level.setBlock(fp, floorBlk.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                for (int clearY = 0; clearY <= 4; clearY++) {
                    level.setBlock(new BlockPos(ax + dx, ay + clearY, az + dz), Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        int[] signs = { -3, 3 };
        for (int sx : signs) {
            for (int sz : signs) {
                level.setBlock(new BlockPos(ax + sx, ay, az + sz), pillarBlk.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(new BlockPos(ax + sx, ay + 1, az + sz), Blocks.SEA_LANTERN.defaultBlockState(), Block.UPDATE_ALL);
                BlockPos cx1 = new BlockPos(ax + sx - Integer.signum(sx), ay, az + sz);
                BlockPos cx2 = new BlockPos(ax + sx, ay, az + sz - Integer.signum(sz));
                BlockState sb = slabBlk.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
                level.setBlock(cx1, sb, Block.UPDATE_ALL);
                level.setBlock(cx2, sb, Block.UPDATE_ALL);
            }
        }
        BlockState altarLower = PGBlocks.ALTAR.get().defaultBlockState()
            .setValue(AltarBlock.HALF, DoubleBlockHalf.LOWER)
            .setValue(AltarBlock.READY, true);
        BlockState altarUpper = PGBlocks.ALTAR.get().defaultBlockState()
            .setValue(AltarBlock.HALF, DoubleBlockHalf.UPPER)
            .setValue(AltarBlock.READY, true);
        level.setBlock(altarPos, altarLower, Block.UPDATE_ALL);
        level.setBlock(altarPos.above(), altarUpper, Block.UPDATE_ALL);
    }

    private static void buildOutdoorCover(ServerLevel level, Plan plan, CoverSpot c, long seed) {
        int wx = c.x(), wz = c.z();
        Direction dir = Direction.from2DDataValue((int) (BRMapPresets.hash01(wz, wx, seed ^ 0xE02L) * 4) % 4);
        BuildingCanvas canvas = new BuildingCanvas(level, new BlockPos(wx, plan.surfaceY(wx, wz), wz), dir);
        WildCovers.build(WildCovers.byId(c.kind()), canvas, c.biome(), BRMapPresets.hash01(wx, wz, seed ^ 0xE01L),
            p -> plan.surfaceY(p.getX(), p.getZ()));
        canvas.finalizeShapes();
    }

    private static void say(CommandSourceStack src, String msg, ChatFormatting color) {
        src.sendSuccess(() -> Component.literal(msg).withStyle(color), false);
    }
}
