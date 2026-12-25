package com.provinggrounds.modes.br.ai;

import net.minecraft.util.RandomSource;

/**
 * 檔案: SideSwitch.java
 * 目的: 左右換邊的隨機節拍工具。取代 (now / N) % 2 這種固定週期（觀戰時會看出整齊的左右節拍）：
 *   每一段的長度在基準 ±50% 內隨機，只在換邊時抽一次（存下一次換邊的 tick，不是每 tick 抽）。
 */
final class SideSwitch {

    private final int base;
    private int sign = 1;
    private long nextAt = -1;

    SideSwitch(int base) { this.base = Math.max(2, base); }

    /** 純規則：一段的長度（tick），基準 ±50%，至少 2。 */
    static int span(int base, RandomSource random) {
        return Math.max(2, base / 2 + random.nextInt(base + 1));
    }

    /** 目前這一邊：+1 或 -1。 */
    int sign(long now, RandomSource random) {
        if (nextAt < 0) nextAt = now + span(base, random);
        if (now >= nextAt) {
            sign = -sign;
            nextAt = now + span(base, random);
        }
        return sign;
    }

    boolean positive(long now, RandomSource random) { return sign(now, random) > 0; }
}
