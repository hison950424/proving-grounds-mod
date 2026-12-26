package com.provinggrounds.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: FireSpread.java（雙端共用）
 * 目的: 燃燒彈火場的蔓延範圍：從落點那一格往外一格一格算（8 方向、水平半徑 4 格內），
 *   沿路的地面高度只能「持平或往下」，一旦往下就不能再往上（比目前這格高 {@link #TOL} 以上＝擋住，牆也是這樣被擋下）。
 *   往下一步最多 3 格、整體最多比落點低 4 格。結果是「欄位（方塊 x,z）→ 地面頂面高度」。
 *   伺服器（傷害判定、AI 避開）與客戶端（火焰貼片、站進去的畫面邊緣）用同一套規則，所以看到有火的地方才會受傷。
 */
public final class FireSpread {
    public static final double TOL = 0.1, STEP_DROP = 3.0, TOTAL_DROP = 4.0;

    private FireSpread() {}

    public static long key(int bx, int bz) { return ((long) bx << 32) ^ (bz & 0xffffffffL); }

    /** 這一欄（x,z）在 refY 附近（上 2 格到下 3 格）的地面頂面高度；找不到回傳 null。 */
    public static Double groundY(Level level, int bx, int bz, double refY) {
        for (int dy = 2; dy >= -3; dy--) {
            BlockPos below = BlockPos.containing(bx + 0.5, refY + dy - 0.05, bz + 0.5);
            var shape = level.getBlockState(below).getCollisionShape(level, below);
            if (!shape.isEmpty() && level.getBlockState(below.above()).getCollisionShape(level, below.above()).isEmpty()) {
                return below.getY() + shape.max(Direction.Axis.Y);
            }
        }
        return null;
    }

    public static Map<Long, Double> compute(Level level, Vec3 c, double radius) {
        Map<Long, Double> out = new HashMap<>();
        int sx = (int) Math.floor(c.x), sz = (int) Math.floor(c.z);
        Double h0 = groundY(level, sx, sz, c.y);
        double start = h0 == null ? c.y : h0;
        out.put(key(sx, sz), start);
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { sx, sz });
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            double ch = out.get(key(cur[0], cur[1]));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    int nx = cur[0] + dx, nz = cur[1] + dz;
                    if (out.containsKey(key(nx, nz))) continue;
                    if (Math.hypot(nx + 0.5 - c.x, nz + 0.5 - c.z) > radius) continue;
                    Double gy = groundY(level, nx, nz, ch);
                    if (gy == null || gy > ch + TOL || gy < ch - STEP_DROP || gy < start - TOTAL_DROP) continue; // 只往同高或低處
                    out.put(key(nx, nz), gy);
                    q.add(new int[] { nx, nz });
                }
            }
        }
        return out;
    }

    /** 這個實體站的位置有沒有在火場裡（欄位在範圍內、腳離地面不超過 1.3 格、不低於地面 1 格）。 */
    public static boolean covers(Map<Long, Double> reach, Entity e) {
        Double h = reach.get(key((int) Math.floor(e.getX()), (int) Math.floor(e.getZ())));
        return h != null && e.getY() <= h + 1.3 && e.getY() >= h - 1.0;
    }
}
