package com.provinggrounds.modes.br.ai;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: AiBallistics.java
 * 目的: AI 投擲物的彈道解算（伺服器端）。投擲物生成時讀它自己的初速、重力與引信，逐 tick 模擬反推出手角度。
 *   lrtactical ThrowableItemEntity 每 tick：先照速度移動，再把速度乘 0.99（空氣阻力），y 減重力。
 *   只用反射與類別名稱，不 import 模組類別。
 */
final class AiBallistics {

    private static final double DRAG = 0.99;
    private static final int MAX_TICKS = 200;

    private AiBallistics() {}

    /** 一條解：仰角（弧度）、飛行 tick。 */
    private record Arc(double angle, int ticks) {}

    static boolean isThrowable(Entity e) {
        for (Class<?> k = e.getClass(); k != null; k = k.getSuperclass()) {
            if (k.getName().equals("me.xjqsh.lrtactical.entity.ThrowableItemEntity")) return true;
        }
        return false;
    }

    private static double number(Entity e, String method, double fallback) {
        try {
            return ((Number) e.getClass().getMethod(method).invoke(e)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return fallback;
        }
    }

    static double gravity(Entity e) { return number(e, "getGravity", 0.07); }

    /** 引信：實體存活 tick 上限。 */
    private static int life(Entity e) {
        int life = (int) number(e, "getLife", MAX_TICKS);
        return life > 0 ? life - e.tickCount : MAX_TICKS;
    }

    /** 低拋：固定 n tick 落到 to 的初速。 */
    static Vec3 lob(Vec3 from, Vec3 to, double g, int n) {
        double sum = 0, fall = 0, k = 1;
        for (int i = 0; i < n; i++) { // sum = 速度倍率總和；fall = 重力造成的總下墜
            fall += g * (1 - k) / (1 - DRAG);
            sum += k;
            k *= DRAG;
        }
        return new Vec3((to.x - from.x) / sum, (to.y - from.y + fall) / sum, (to.z - from.z) / sum);
    }

    /** 用投擲物原本的出手速度，解出打中 to 的速度向量。打不到時回傳最接近的角度。high = 優先走高拋弧線。 */
    static Vec3 solve(ServerLevel level, Entity e, Vec3 to, double speed, boolean high) {
        Vec3 from = e.position();
        double g = gravity(e);
        double dx = to.x - from.x, dz = to.z - from.z, dy = to.y - from.y, h = Math.sqrt(dx * dx + dz * dz);
        if (h < 0.3) return new Vec3(0, dy > 0 ? speed : -speed, 0);
        double ux = dx / h, uz = dz / h;

        List<Arc> arcs = new ArrayList<>();
        double bestAngle = Math.toRadians(40), bestError = Double.MAX_VALUE;
        double prevAngle = 0, prevError = Double.NaN;
        for (int deg = -85; deg <= 85; deg++) {
            double a = Math.toRadians(deg);
            double[] r = miss(a, speed, g, h, dy);
            double error = r == null ? Double.NaN : r[0];
            if (!Double.isNaN(error)) {
                if (Math.abs(error) < bestError) {
                    bestError = Math.abs(error);
                    bestAngle = a;
                }
                if (!Double.isNaN(prevError) && (prevError < 0) != (error < 0)) {
                    double lo = prevAngle, hi = a;
                    for (int i = 0; i < 30; i++) { // 二分逼近
                        double mid = (lo + hi) / 2;
                        double[] m = miss(mid, speed, g, h, dy);
                        if (m == null) break;
                        if ((m[0] < 0) == (prevError < 0)) lo = mid;
                        else hi = mid;
                    }
                    double root = (lo + hi) / 2;
                    double[] m = miss(root, speed, g, h, dy);
                    if (m != null && Math.abs(m[0]) < 0.5) arcs.add(new Arc(root, (int) m[1]));
                }
            }
            prevAngle = a;
            prevError = error;
        }
        arcs.sort(Comparator.comparingInt(Arc::ticks)); // 低平的先試
        if (high) java.util.Collections.reverse(arcs);

        int fuse = life(e);
        Arc pick = null;
        for (Arc arc : arcs) {
            if (!clear(level, e, from, to, velocity(arc.angle(), speed, ux, uz), g)) continue;
            if (arc.ticks() <= fuse) {
                pick = arc;
                break;
            }
            if (pick == null) pick = arc;
        }
        if (pick == null && !arcs.isEmpty()) pick = arcs.get(0);
        return velocity(pick != null ? pick.angle() : bestAngle, speed, ux, uz);
    }

    /**
     * 估算沿拋物線飛到 to 要幾 tick（掐雷用，跟 {@link #solve} 同一套彈道）。
     * 低平弧線飛行時間短、高拋弧線長；打不到回傳 -1。
     */
    static int flightTicks(Vec3 from, Vec3 to, double speed, double g, boolean high) {
        double dx = to.x - from.x, dz = to.z - from.z, dy = to.y - from.y, h = Math.sqrt(dx * dx + dz * dz);
        if (h < 0.3) return 0;
        List<Integer> ticks = new ArrayList<>();
        double prevAngle = 0, prevError = Double.NaN;
        for (int deg = -85; deg <= 85; deg++) {
            double a = Math.toRadians(deg);
            double[] r = miss(a, speed, g, h, dy);
            double error = r == null ? Double.NaN : r[0];
            if (!Double.isNaN(error) && !Double.isNaN(prevError) && (prevError < 0) != (error < 0)) {
                double lo = prevAngle, hi = a;
                for (int i = 0; i < 30; i++) {
                    double mid = (lo + hi) / 2;
                    double[] m = miss(mid, speed, g, h, dy);
                    if (m == null) break;
                    if ((m[0] < 0) == (prevError < 0)) lo = mid;
                    else hi = mid;
                }
                double[] m = miss((lo + hi) / 2, speed, g, h, dy);
                if (m != null && Math.abs(m[0]) < 0.5) ticks.add((int) m[1]);
            }
            prevAngle = a;
            prevError = error;
        }
        if (ticks.isEmpty()) return -1;
        java.util.Collections.sort(ticks);
        return high ? ticks.get(ticks.size() - 1) : ticks.get(0);
    }

    private static Vec3 velocity(double angle, double speed, double ux, double uz) {
        double flat = Math.cos(angle) * speed;
        return new Vec3(ux * flat, Math.sin(angle) * speed, uz * flat);
    }

    /** 飛到水平距離 h 時比目標高多少 { 誤差, tick }；到不了回傳 null。 */
    private static double[] miss(double angle, double speed, double g, double h, double dy) {
        double x = 0, y = 0, vx = Math.cos(angle) * speed, vy = Math.sin(angle) * speed;
        for (int t = 1; t <= MAX_TICKS && vx > 1.0e-3; t++) {
            if (x + vx >= h) return new double[] { y + vy * ((h - x) / vx) - dy, t };
            x += vx;
            y += vy;
            vx *= DRAG;
            vy = vy * DRAG - g;
        }
        return null;
    }

    /** 整條軌跡到目標附近之前有沒有撞到方塊（能穿過門洞、窗戶）。 */
    private static boolean clear(ServerLevel level, Entity e, Vec3 from, Vec3 to, Vec3 v, double g) {
        Vec3 p = from;
        for (int t = 0; t < MAX_TICKS; t++) {
            Vec3 next = p.add(v);
            BlockHitResult hit = level.clip(new ClipContext(p, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
            if (hit.getType() != HitResult.Type.MISS) return hit.getLocation().distanceToSqr(to) <= 1.5 * 1.5;
            double beforeX = to.x - p.x, beforeZ = to.z - p.z;
            if (beforeX * (to.x - next.x) + beforeZ * (to.z - next.z) <= 0) return true; // 已經飛到目標上方
            p = next;
            v = new Vec3(v.x * DRAG, v.y * DRAG - g, v.z * DRAG);
        }
        return false;
    }
}
