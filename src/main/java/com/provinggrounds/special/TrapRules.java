package com.provinggrounds.special;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * 檔案: TrapRules.java
 * 目的: 靜電線圈與絆線的共用規則：
 *   - 單一發現者永久顯形名單：用逗號隔開的 UUID 字串存在實體同步資料裡，兩端都能查；
 *   - 連續碰撞檢測：目標「上一 tick 到這一 tick」的水平移動線段到陷阱的最短距離，高速衝刺也不會漏判。
 */
public final class TrapRules {

    /** 部署後這麼多 tick 內對所有人可見，之後才隱形。 */
    public static final int VISIBLE_TICKS = 20;

    /** 名單寫成這樣代表所有人都看得到。 */
    public static final String EVERYONE = "*";

    private TrapRules() {}

    public static boolean revealedTo(String csv, UUID id) {
        return csv.equals(EVERYONE) || csv.contains(id.toString());
    }

    public static String add(String csv, UUID id) {
        return revealedTo(csv, id) ? csv : csv.isEmpty() ? id.toString() : csv + "," + id;
    }

    /** 目標這一 tick 的水平移動線段（上一 tick 位置 → 現在位置）到 point 的最短水平距離。 */
    public static double sweepDistance(Entity e, Vec3 point) {
        return segmentDistance(point.x, point.z, e.xOld, e.zOld, e.getX(), e.getZ());
    }

    /** 3D 點到線段 a-b 的最短距離（閃光絆線用）。 */
    public static double pointSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double len2 = ab.lengthSqr();
        double t = len2 < 1.0e-9 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / len2));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    /** 實體這一 tick 移動路徑上的幾個身體採樣點（腳、腰、頭）到線段 a-b 的最短距離。 */
    public static double bodyToSegment(Entity e, Vec3 a, Vec3 b) {
        double h = e.getBbHeight();
        double best = Double.MAX_VALUE;
        for (int s = 0; s <= 3; s++) {
            double f = s / 3.0;
            double x = e.xOld + (e.getX() - e.xOld) * f, y = e.yOld + (e.getY() - e.yOld) * f, z = e.zOld + (e.getZ() - e.zOld) * f;
            for (double k : new double[] { 0.1, 0.5, 0.9 }) best = Math.min(best, pointSegment(new Vec3(x, y + h * k, z), a, b));
        }
        return best;
    }

    /** 點 (px, pz) 到線段 (ax, az)-(bx, bz) 的最短距離。 */
    public static double segmentDistance(double px, double pz, double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az;
        double len2 = dx * dx + dz * dz;
        double t = len2 < 1.0e-9 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (pz - az) * dz) / len2));
        double cx = ax + dx * t - px, cz = az + dz * t - pz;
        return Math.sqrt(cx * cx + cz * cz);
    }
}
