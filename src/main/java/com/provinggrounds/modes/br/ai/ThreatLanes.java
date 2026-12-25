package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: ThreatLanes.java
 * 目的: 槍線記憶與威脅分類（每位 AI 一份，掛在 ThreatContext）。
 *   槍線只存「大概方向」（已套用依強度的誤差），不存敵人座標；10 秒過期，夾角小於 25 度視為同一條。
 *   數量上限：弱 1、中 2、強與惡夢 3。威脅分類只由「一個主要威脅」決定動作：
 *   爆炸 > 貼臉（8 格內霰彈、近戰）> 狙擊 > 一般槍；同級比累積傷害；鎖定 30 tick，只有更高優先序能打斷。
 *   弱不分類（全當一般槍）、中只認爆炸與狙擊、強與惡夢全認。
 */
final class ThreatLanes {

    enum Kind {
        /** 數字越小優先序越高。 */
        EXPLOSION(1), CLOSE(2), SNIPER(3), GUN(4);
        final int rank;
        Kind(int rank) { this.rank = rank; }
    }

    static final class Lane {
        Vec3 dir;
        Kind kind;
        long tick;
        float damage;
        Lane(Vec3 dir, Kind kind, long tick, float damage) {
            this.dir = dir;
            this.kind = kind;
            this.tick = tick;
            this.damage = damage;
        }
    }

    static final int EXPIRE = 200, LOCK = 30;
    static final double MERGE_DEG = 25;

    private final List<Lane> lanes = new ArrayList<>();
    private Kind locked;
    private long lockUntil;

    /** 純規則：槍線上限。 */
    static int cap(int tier) { return tier <= 0 ? 1 : tier == 1 ? 2 : 3; }

    /**
     * 純規則：依強度與來源分類。tier：0 弱、1 中、2 強、3 惡夢。
     * dist 是射手距離；gunType 取自 {@link AiItems#gunType}，近戰與空手傳 null。
     */
    static Kind classify(int tier, boolean explosion, boolean melee, String gunType, double dist) {
        if (tier <= 0) return Kind.GUN;
        if (explosion) return Kind.EXPLOSION;
        boolean sniper = "sniper".equals(gunType) || ("dmr".equals(gunType) && dist > 40);
        if (tier == 1) return sniper ? Kind.SNIPER : Kind.GUN;
        if (melee || ("shotgun".equals(gunType) && dist <= 8)) return Kind.CLOSE;
        return sniper ? Kind.SNIPER : Kind.GUN;
    }

    /** 純規則：新威脅能不能取代目前鎖定的（只有更高優先序）。 */
    static boolean canReplace(Kind current, Kind incoming) { return current == null || incoming.rank < current.rank; }

    static double angleDeg(Vec3 a, Vec3 b) {
        double d = a.normalize().dot(b.normalize());
        return Math.acos(Math.max(-1, Math.min(1, d))) * 180 / Math.PI;
    }

    /** 純規則：超過上限時要丟哪一條——優先序最低（rank 最大）者，同級取最舊的。 */
    static Lane dropCandidate(List<Lane> lanes) {
        Lane drop = lanes.get(0);
        for (Lane l : lanes) {
            if (l.kind.rank > drop.kind.rank || (l.kind.rank == drop.kind.rank && l.tick < drop.tick)) drop = l;
        }
        return drop;
    }

    /** 記一次威脅（命中給傷害量，只掠過給 0）。dir 是已套誤差的水平方向。 */
    void note(Vec3 dir, Kind kind, float damage, long now, int tier) {
        if (dir == null || dir.lengthSqr() < 1.0e-4) return;
        lanes.removeIf(l -> now - l.tick > EXPIRE);
        Lane hit = null;
        for (Lane l : lanes) if (angleDeg(l.dir, dir) < MERGE_DEG) { hit = l; break; }
        if (hit != null) {
            hit.dir = dir.normalize();
            hit.tick = now;
            hit.damage += damage;
            if (kind.rank < hit.kind.rank) hit.kind = kind;
        } else {
            lanes.add(new Lane(dir.normalize(), kind, now, damage));
            int cap = cap(tier);
            while (lanes.size() > cap) lanes.remove(dropCandidate(lanes)); // 超過上限：先丟優先序最低者，同級才丟最舊的
        }
        if (kind != Kind.GUN || locked == null || now >= lockUntil) {
            if (locked == null || now >= lockUntil || canReplace(locked, kind)) {
                locked = kind;
                lockUntil = now + LOCK;
            }
        }
    }

    /** 目前有效的槍線，主要威脅在最前面（優先序高者、同級累積傷害大者）。 */
    List<Lane> active(long now) {
        lanes.removeIf(l -> now - l.tick > EXPIRE);
        List<Lane> out = new ArrayList<>(lanes);
        out.sort((a, b) -> a.kind.rank != b.kind.rank ? Integer.compare(a.kind.rank, b.kind.rank) : Float.compare(b.damage, a.damage));
        return out;
    }

    int count(long now) { return active(now).size(); }

    /** 鎖定中的主要威脅類型；沒有回傳 null。 */
    Kind main(long now) {
        if (locked != null && now >= lockUntil) {
            List<Lane> a = active(now);
            locked = a.isEmpty() ? null : a.get(0).kind;
            lockUntil = now + LOCK;
        }
        return locked;
    }

    void clear() {
        lanes.clear();
        locked = null;
        lockUntil = 0;
    }
}
