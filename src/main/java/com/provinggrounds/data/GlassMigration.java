package com.provinggrounds.data;

import com.provinggrounds.block.PgTacticalGlassBlock;
import com.provinggrounds.block.PgTacticalGlassPaneBlock;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.core.PgGlassHelper;
import com.provinggrounds.modes.arena.ArenaMapRegistry;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 檔案: GlassMigration.java
 * 目的: 計畫書 AZ-03 管理員地圖方塊無損遷移工具（/pg migrate_glass <radius | region>）：
 *   1. 使用 ChunkSection 調色盤預篩（maybeHas）快速掃描指定半徑或地圖區域內的原版玻璃方塊。
 *   2. 依 PgGlassHelper.mapBlockIdToVariant 純字串規則對應轉換為 provinggrounds:tactical_*_glass。
 *   3. 回傳轉換總數與統計摘要，零外部模組程式碼與資源依賴。
 */
public final class GlassMigration {

    public record Result(
        int convertedCount,
        int chunksScanned,
        Map<TacticalGlassVariant, Integer> perVariant,
        Map<String, Integer> unmatchedExternal
    ) {}

    private GlassMigration() {}

    /** 依半徑或區域名稱解析掃描邊界並執行批次替換。 */
    @Nullable
    public static Result migrateByArg(ServerLevel level, Vec3 origin, String targetArg) {
        String arg = targetArg.trim();
        if (arg.isEmpty()) return null;

        int minY = level.getMinY();
        int maxY = level.getMaxY() - 1;

        if ("loaded".equalsIgnoreCase(arg)) {
            int cx = (int) Math.floor(origin.x) >> 4;
            int cz = (int) Math.floor(origin.z) >> 4;
            return scanBox(level, (cx - 16) * 16, minY, (cz - 16) * 16, (cx + 16) * 16 + 15, maxY, (cz + 16) * 16 + 15, null, false);
        }

        String lower = arg.toLowerCase(Locale.ROOT);
        if (lower.startsWith("br:") || lower.startsWith("map:")) {
            int colon = arg.indexOf(':');
            try {
                int mapId = Integer.parseInt(arg.substring(colon + 1).trim());
                return migrateBrMap(level, mapId);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (lower.startsWith("arena:")) {
            String arenaId = arg.substring("arena:".length()).trim();
            ArenaMapRegistry.ArenaMapDef def = ArenaMapRegistry.get(level.getServer()).getMap(arenaId);
            if (def == null) return null;
            BlockPos o = def.origin();
            int y0 = Math.max(minY, o.getY() - 2);
            int y1 = Math.min(maxY, o.getY() + def.sizeY() + 2);
            return scanBox(level, o.getX(), y0, o.getZ(), o.getX() + def.sizeX(), y1, o.getZ() + def.sizeZ(), null, true);
        }

        // 數字半徑：以指令發起位置為中心掃描方塊半徑（上限 512 格確保安全）
        try {
            int radius = Integer.parseInt(arg);
            if (radius < 1) return null;
            int clamped = Math.min(512, radius);
            int cx = (int) Math.floor(origin.x);
            int cz = (int) Math.floor(origin.z);
            double rSq = (double) clamped * clamped;
            return scanBox(level, cx - clamped, minY, cz - clamped, cx + clamped, maxY, cz + clamped,
                pos -> {
                    double dx = pos.getX() - cx;
                    double dz = pos.getZ() - cz;
                    return dx * dx + dz * dz <= rSq;
                }, false);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Nullable
    public static Result migrateBrMap(ServerLevel level, int mapId) {
        MapRegistry.BRMap map = MapRegistry.get(level.getServer()).getMap(mapId);
        if (map == null) return null;
        int minY = level.getMinY();
        int maxY = level.getMaxY() - 1;
        int r = (int) Math.ceil(map.radius) + 4;
        int cx = (int) Math.round(map.centerX);
        int cz = (int) Math.round(map.centerZ);
        double rSq = (double) r * r;
        return scanBox(level, cx - r, minY, cz - r, cx + r, maxY, cz + r,
            pos -> {
                double dx = pos.getX() - map.centerX;
                double dz = pos.getZ() - map.centerZ;
                return dx * dx + dz * dz <= rSq;
            }, false);
    }

    private static Result scanBox(ServerLevel level, int minX, int minY, int minZ,
                                  int maxX, int maxY, int maxZ,
                                  @Nullable Predicate<BlockPos> filter, boolean forceLoadChunks) {
        Map<TacticalGlassVariant, Integer> counts = new EnumMap<>(TacticalGlassVariant.class);
        Map<String, Integer> unmatched = new LinkedHashMap<>();
        int converted = 0;
        int chunksScanned = 0;

        Predicate<BlockState> candidatePred = st ->
            PgGlassHelper.isMigratableExternalGlass(st) || PgGlassHelper.isLegacyExternalGlass(st);

        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int cMinX = minX >> 4, cMaxX = maxX >> 4;
        int cMinZ = minZ >> 4, cMaxZ = maxZ >> 4;

        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                LevelChunk chunk = forceLoadChunks
                    ? level.getChunk(cx, cz)
                    : level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunksScanned++;

                LevelChunkSection[] sections = chunk.getSections();
                for (int si = 0; si < sections.length; si++) {
                    LevelChunkSection sec = sections[si];
                    if (sec.hasOnlyAir() || !sec.maybeHas(candidatePred)) continue;

                    int baseY = level.getSectionYFromSectionIndex(si) << 4;
                    int yStart = Math.max(0, minY - baseY);
                    int yEnd = Math.min(15, maxY - baseY);
                    if (yStart > yEnd) continue;

                    int xStart = Math.max(0, minX - (cx << 4));
                    int xEnd = Math.min(15, maxX - (cx << 4));
                    int zStart = Math.max(0, minZ - (cz << 4));
                    int zEnd = Math.min(15, maxZ - (cz << 4));

                    for (int y = yStart; y <= yEnd; y++) {
                        int wy = baseY + y;
                        for (int z = zStart; z <= zEnd; z++) {
                            int wz = (cz << 4) + z;
                            for (int x = xStart; x <= xEnd; x++) {
                                int wx = (cx << 4) + x;
                                BlockState st = sec.getBlockState(x, y, z);
                                if (st.isAir()
                                        || st.getBlock() instanceof PgTacticalGlassBlock
                                        || st.getBlock() instanceof PgTacticalGlassPaneBlock) {
                                    continue;
                                }

                                Identifier id = BuiltInRegistries.BLOCK.getKey(st.getBlock());
                                TacticalGlassVariant target = PgGlassHelper.mapBlockIdToVariant(id);
                                TacticalGlassVariant paneTarget = target == null ? PgGlassHelper.mapPaneBlockIdToVariant(id) : null;
                                if (target != null) {
                                    mp.set(wx, wy, wz);
                                    if (filter != null && !filter.test(mp)) continue;
                                    BlockState replacement = PGBlocks.tacticalGlass(target).defaultBlockState();
                                    level.setBlock(mp, replacement, Block.UPDATE_ALL);
                                    converted++;
                                    counts.merge(target, 1, Integer::sum);
                                } else if (paneTarget != null) {
                                    mp.set(wx, wy, wz);
                                    if (filter != null && !filter.test(mp)) continue;
                                    PgTacticalGlassPaneBlock paneBlk = PGBlocks.tacticalGlassPane(paneTarget);
                                    BlockState replacement = paneBlk.defaultBlockState();
                                    if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
                                        replacement = replacement.setValue(
                                            net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,
                                            st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED));
                                    }
                                    level.setBlock(mp, replacement, Block.UPDATE_ALL);
                                    converted++;
                                    counts.merge(paneTarget, 1, Integer::sum);
                                } else if (PgGlassHelper.isLegacyExternalGlass(st) && id != null) {
                                    mp.set(wx, wy, wz);
                                    if (filter != null && !filter.test(mp)) continue;
                                    unmatched.merge(id.toString(), 1, Integer::sum);
                                }
                            }
                        }
                    }
                }
            }
        }
        return new Result(converted, chunksScanned, counts, unmatched);
    }
}
