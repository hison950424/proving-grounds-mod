package com.provinggrounds.special;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * 檔案: TrapRules.java
 * 目的: 陷阱類道具（地雷、閃光絆線）共用規則（計畫書 G 第三章）：
 *   - 單一發現者永久顯形名單：用逗號隔開的 UUID 字串存在實體同步資料裡，兩端都能查；
 *   - 連續碰撞檢測：目標「上一 tick 到這一 tick」的水平移動線段到陷阱的最短距離，高速衝刺也不會漏判。
 */
public final class TrapRules {

    /** 部署後這麼多 tick 內對所有人可見，之後才隱形。 */
    public static final int VISIBLE_TICKS = 20;

    private TrapRules() {}

    public static boolean revealedTo(String csv, UUID id) {
        return !csv.isEmpty() && csv.contains(id.toString());
    }

    public static String add(String csv, UUID id) {
        return revealedTo(csv, id) ? csv : csv.isEmpty() ? id.toString() : csv + "," + id;
    }

    /** 目標這一 tick 的水平移動線段（上一 tick 位置 → 現在位置）到 point 的最短水平距離。 */
    public static double sweepDistance(Entity e, Vec3 point) {
        return segmentDistance(point.x, point.z, e.xOld, e.zOld, e.getX(), e.getZ());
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
