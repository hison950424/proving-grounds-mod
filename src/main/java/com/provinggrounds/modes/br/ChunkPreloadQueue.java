package com.provinggrounds.modes.br;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 檔案: ChunkPreloadQueue.java
 * 目的: 開局倒數時分批把航線與物資點的區塊載入記憶體（每 tick 限量），對局結束時釋放。執行者：伺服器。
 */
public final class ChunkPreloadQueue {

    private static final TicketType<ChunkPos> TICKET = TicketType.create("pg_br_preload", Comparator.comparingLong(ChunkPos::toLong));
    /** 最多預熱幾個區塊（避免超大地圖吃光記憶體）。 */
    private static final int LIMIT = 3000;

    private final Deque<ChunkPos> pending = new ArrayDeque<>();
    private final List<ChunkPos> held = new ArrayList<>();
    private ServerLevel level;

    /** 排入：航線（兩側各 2 個區塊）優先，再來是物資點所在區塊。 */
    public void start(ServerLevel level, Vec3 from, Vec3 to, Collection<BlockPos> points) {
        release();
        this.level = level;
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        double length = from.distanceTo(to);
        for (double d = 0; d <= length; d += 16) {
            Vec3 at = from.lerp(to, length < 1 ? 0 : d / length);
            int cx = (int) Math.floor(at.x) >> 4, cz = (int) Math.floor(at.z) >> 4;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) chunks.add(new ChunkPos(cx + dx, cz + dz));
            }
        }
        for (BlockPos p : points) chunks.add(new ChunkPos(p));
        for (ChunkPos c : chunks) {
            if (pending.size() >= LIMIT) break;
            pending.add(c);
        }
    }

    public void tick(int budget) {
        while (level != null && budget-- > 0 && !pending.isEmpty()) {
            ChunkPos c = pending.poll();
            level.getChunkSource().addRegionTicket(TICKET, c, 0, c);
            held.add(c);
        }
    }

    /** 排入的區塊都已送出載入票。 */
    public boolean allQueued() { return pending.isEmpty(); }

    /** 已載入完成的比例（0～1）；沒有要預熱的區塊視為 1。 */
    public double loadedRatio() {
        if (level == null || held.isEmpty()) return 1.0;
        int ok = 0;
        for (ChunkPos c : held) if (level.hasChunk(c.x, c.z)) ok++;
        return (double) ok / held.size();
    }

    public void release() {
        if (level != null) {
            for (ChunkPos c : held) level.getChunkSource().removeRegionTicket(TICKET, c, 0, c);
        }
        held.clear();
        pending.clear();
        level = null;
    }
}
