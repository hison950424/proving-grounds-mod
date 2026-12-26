package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: AiExposure.java（計畫書 46）
 * 目的: 尋路用的「暴露度」：這一格離掩體多遠。不用射線，只讀方塊：室內（頭上有蓋）一律不暴露；露天則找最近一個「高過腰部」
 *   的實心方塊（含樹葉）；4 格內有＝有掩護（0），8 格外都沒有＝完全暴露（1），中間線性。結果按 3×3 格區塊快取、數秒過期。
 *   只看地形與方塊，不讀任何敵人資訊。
 */
final class AiExposure {
    private static final int NEAR = 4, FAR = 8;
    private static final long TTL = 400; // tick
    private record Entry(float value, long until) {}
    private static final Map<Long, Entry> CACHE = new HashMap<>();
    private static long lastSweep;

    private AiExposure() {}

    /** 新局或換世界時清掉。 */
    static synchronized void clear() { CACHE.clear(); }

    /** 0＝有掩護／室內，1＝完全暴露。 */
    static synchronized float of(ServerLevel level, BlockPos p) {
        long now = level.getGameTime();
        if (now - lastSweep > 1200) { CACHE.values().removeIf(e -> e.until < now); lastSweep = now; }
        long key = BlockPos.asLong(Math.floorDiv(p.getX(), 3), p.getY(), Math.floorDiv(p.getZ(), 3));
        Entry e = CACHE.get(key);
        if (e != null && e.until >= now) return e.value;
        BlockPos center = new BlockPos(Math.floorDiv(p.getX(), 3) * 3 + 1, p.getY(), Math.floorDiv(p.getZ(), 3) * 3 + 1);
        float v = compute(level, center);
        CACHE.put(key, new Entry(v, now + TTL + (key & 63))); // 過期時間錯開，避免同時失效
        return v;
    }

    private static float compute(ServerLevel level, BlockPos c) {
        if (!AiPathfinder.openSky(level, c)) return 0f; // 室內或有屋頂
        for (int r = 1; r <= FAR; r++) {
            if (ringHasCover(level, c, r)) return r <= NEAR ? 0f : (float) (r - NEAR) / (FAR - NEAR);
        }
        return 1f;
    }

    private static boolean ringHasCover(ServerLevel level, BlockPos c, int r) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                m.set(c.getX() + dx, c.getY() + 1, c.getZ() + dz); // 腰部以上
                BlockState s = level.getBlockState(m);
                if (s.isAir()) continue;
                if (s.is(BlockTags.LEAVES) || !s.getCollisionShape(level, m).isEmpty()) return true;
            }
        }
        return false;
    }
}
