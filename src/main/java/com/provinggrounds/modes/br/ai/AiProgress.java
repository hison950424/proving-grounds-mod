package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiProgress.java
 * 目的: 目標進展看門狗（非戰鬥移動共用）。每個移動目標各自記「最近距離」與「沒有進展的 tick」；
 *   只累計真的朝它走的 tick，被打斷再切回來會接著算（所以來回切換也抓得到）。
 *   進展 = 直線距離比最佳值少 1.5 格，或剩餘路線少 1.5 格而且走到了沒踩過的新位置（繞路不算原地打轉）。
 */
final class AiProgress {

    private static final int LIMIT = 60, FORGET = 200, ANCHORS = 6;
    private static final double GAIN = 1.5;

    private static final class Record {
        Vec3 goal;
        double bestStraight, basePath;
        int stalled;
        long seen;
        final List<Vec3> anchors = new ArrayList<>();
    }

    private final List<Record> records = new ArrayList<>();

    /**
     * 這 tick 朝 goal 走了一步。pathLeft = 沿目前路線還要走幾格（沒有路線傳 NaN）。
     * 回傳 true = 連續 3 秒沒有進展，這個目標應該放棄。
     */
    boolean stalled(Vec3 goal, Vec3 at, double pathLeft, long now) {
        records.removeIf(r -> now - r.seen > FORGET);
        double straight = distance(at, goal);
        Record record = null;
        for (Record r : records) {
            if (distance(r.goal, goal) <= 2) {
                record = r;
                break;
            }
        }
        if (record == null) {
            record = new Record();
            record.goal = goal;
            record.bestStraight = straight;
            record.basePath = pathLeft;
            record.anchors.add(at);
            record.seen = now;
            records.add(record);
            return false;
        }
        record.seen = now;
        boolean progress = straight <= record.bestStraight - GAIN;
        if (!progress && !Double.isNaN(pathLeft) && !Double.isNaN(record.basePath) && pathLeft <= record.basePath - GAIN) {
            progress = record.anchors.stream().allMatch(a -> a.distanceToSqr(at) >= GAIN * GAIN);
        }
        // 重新找路後路線變長：換基準，但不算進展
        if (!Double.isNaN(pathLeft) && (Double.isNaN(record.basePath) || pathLeft > record.basePath + 3)) record.basePath = pathLeft;
        if (progress) {
            record.stalled = 0;
            record.bestStraight = Math.min(record.bestStraight, straight);
            record.basePath = pathLeft;
            record.anchors.add(at);
            if (record.anchors.size() > ANCHORS) record.anchors.remove(0);
            return false;
        }
        if (++record.stalled < LIMIT) return false;
        records.remove(record);
        return true;
    }

    /** 到了：忘掉這個目標。 */
    void arrived(Vec3 goal) {
        records.removeIf(r -> distance(r.goal, goal) <= 2);
    }

    void clear() { records.clear(); }

    /** 水平距離為主，高度差超過一層才算進去。 */
    private static double distance(Vec3 a, Vec3 b) {
        double dy = Math.max(0, Math.abs(a.y - b.y) - 1);
        return Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z) + dy * dy);
    }
}
