package com.provinggrounds.modes.br.ai;

import com.provinggrounds.config.PGConfig;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: TeamDangerZoneMap.java
 * 目的: 小隊共享的交戰熱區記憶：被打跑或劣勢交火過的地方（半徑 28 格）在冷卻時間內避開——
 *       不搜那裡的箱子與掉落物、尋路加重成本、不去那裡的高點與祭壇。
 *       冷卻秒數在設定 [battle_royale.ai] danger_zone_cooldown_seconds。
 */
final class TeamDangerZoneMap {

    static final double RADIUS = 28;

    static final class Zone {
        final Vec3 center;
        /** 這一區的半徑（一般交戰熱區 28 格；Z-04 倒地危險區域 12 格）。 */
        double radius;
        long expires;
        /** 最後一次在這一區看到敵人或聽到槍聲的時間。 */
        long lastActivity;

        Zone(Vec3 center, double radius, long expires, long now) {
            this.center = center;
            this.radius = radius;
            this.expires = expires;
            this.lastActivity = now;
        }
    }

    private final List<Zone> zones = new ArrayList<>();

    private static long duration() {
        try {
            return PGConfig.SERVER.brAiDangerZoneSeconds.get() * 20L;
        } catch (IllegalStateException e) {
            return 900;
        }
    }

    void add(Vec3 center, long now) {
        add(center, now, RADIUS, duration());
    }

    /** Z-04：指定半徑與持續時間的區域（例如隊友倒地後的敵人位置：半徑 12 格、200 tick）。 */
    void add(Vec3 center, long now, double radius, long ticks) {
        prune(now);
        for (Zone z : zones) {
            if (flatSqr(z.center, center.x, center.z) < 14 * 14) { // 同一個地方：延長冷卻
                z.expires = Math.max(z.expires, now + ticks);
                z.radius = Math.max(z.radius, radius);
                z.lastActivity = now;
                return;
            }
        }
        if (zones.size() >= 12) zones.remove(0);
        zones.add(new Zone(center, radius, now + ticks, now));
    }

    /** 這個座標所在的熱區；沒有回傳 null。 */
    @Nullable
    Zone at(double x, double z, long now) {
        prune(now);
        for (Zone zone : zones) {
            if (flatSqr(zone.center, x, z) <= zone.radius * zone.radius) return zone;
        }
        return null;
    }

    boolean inside(double x, double z, long now) { return at(x, z, now) != null; }

    /** 熱區裡又有敵蹤。 */
    void activity(Vec3 pos, long now) {
        Zone z = at(pos.x, pos.z, now);
        if (z != null) z.lastActivity = Math.max(z.lastActivity, now);
    }

    List<Vec3> centers(long now) {
        prune(now);
        List<Vec3> out = new ArrayList<>(zones.size());
        for (Zone z : zones) out.add(z.center);
        return out;
    }

    private void prune(long now) {
        zones.removeIf(z -> z.expires <= now);
    }

    private static double flatSqr(Vec3 c, double x, double z) {
        double dx = c.x - x, dz = c.z - z;
        return dx * dx + dz * dz;
    }
}
