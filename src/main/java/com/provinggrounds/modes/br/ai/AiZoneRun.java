package com.provinggrounds.modes.br.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiZoneRun.java
 * 目的: 毒圈「先跑還是先打藥」的純計算：血量撐不撐得到安全區、站著打藥救不救得回來。
 */
final class AiZoneRun {

    /** 跑圈速度（格／秒，持刀奔跑約 5）與血量餘裕。 */
    static final double SPEED = 5.0, MARGIN = 4.0;

    /** 一個醫療品：讀條秒數、回復量。 */
    record Med(double seconds, double amount) {}

    private AiZoneRun() {}

    /** 還有 distance 格才進安全區要跑幾秒（多算 2 格）。 */
    static double seconds(double distance) { return (Math.max(0, distance) + 2) / SPEED; }

    /** 照目前血量，跑進安全區時剩不到餘裕：最高優先跑圈，不再做別的事。 */
    static boolean urgent(double health, double dps, double runSeconds) {
        return dps > 0 && health < runSeconds * dps + MARGIN;
    }

    /** 站在圈外依序把划算的藥打完，之後跑不跑得進安全區（不用打藥就到得了也算 true）。 */
    static boolean healSaves(double health, double max, double dps, double runSeconds, List<Med> medicines) {
        List<Med> left = new ArrayList<>(medicines);
        double hp = health;
        while (hp <= runSeconds * dps) {
            Med best = null;
            double after = hp;
            for (Med m : left) {
                double reading = m.seconds() * dps;
                if (reading >= hp) continue; // 讀完之前就倒了
                double result = Math.min(max, hp - reading + m.amount());
                if (result > after + 0.01) {
                    after = result;
                    best = m;
                }
            }
            if (best == null) return false;
            left.remove(best);
            hp = after;
        }
        return true;
    }
}
