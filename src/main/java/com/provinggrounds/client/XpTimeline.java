package com.provinggrounds.client;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: XpTimeline.java
 * 目的: 對局經驗結算動畫的時間表（純計算，不碰 Minecraft，有單元測試；畫面在 ui/ClientXpResult）。
 *   節奏與排位動畫（RankTimeline）一致：等待 → 淡入並停在原本的經驗 → 加經驗（跨級時先跑到底、換等級、再從 0 繼續）→ 停留 → 淡出。
 *   thresholds[i]＝達到第 (startLevel + i) 級所需的累計經驗，最後一項是「最後一級的下一級」門檻；
 *   所以第 startLevel+i 級的讀條範圍是 [thresholds[i], thresholds[i+1])。
 */
public final class XpTimeline {

    /** 單位：秒。與排位動畫相同的開頭與收尾。 */
    public static final double DELAY = 1.0, FADE_IN = 0.4, HOLD_BEFORE = 0.6, HOLD_AFTER = 2.0, FADE_OUT = 0.4;
    /** 升一級的換級動畫。 */
    public static final double CHANGE = 0.8;

    private record Seg(boolean change, double start, double dur, long from, long to, int index) {}

    /**
     * 某一刻的畫面。xpInLevel／need＝目前這一級的進度與總量；bar＝讀條位置（0～1）；mark＝本場開始前的位置（只在起始那一級有意義，之後是 0）；
     * change＝升級動畫進度（0～1，沒在升是 -1），過了 0.5 顯示的就是新等級；gained＝到這一刻為止已經加了多少。
     */
    public record State(float alpha, int level, long xpInLevel, long need, float bar, float mark, float change, long gained) {}

    public final long before, after;
    public final int startLevel;
    private final long[] thr;
    private final List<Seg> segs = new ArrayList<>();
    private final double countEnd, end;

    /** thresholds 至少兩項；before 會被夾進起始等級的範圍內，after 不可低於 before。 */
    public XpTimeline(long before, long after, int startLevel, long[] thresholds) {
        this.thr = thresholds.clone();
        this.startLevel = startLevel;
        this.before = Math.max(thr[0], before);
        this.after = Math.max(this.before, Math.min(after, thr[thr.length - 1] - 1));
        long total = this.after - this.before;
        double t = DELAY + FADE_IN + HOLD_BEFORE;
        double countTime = Math.min(2.6, 0.7 + total * 0.012); // 經驗越多跑越久，但有上限
        long xp = this.before;
        int i = 0;
        while (i + 2 < thr.length && xp >= thr[i + 1]) i++; // 起始等級
        while (true) {
            boolean last = i + 2 >= thr.length || this.after < thr[i + 1];
            long to = last ? this.after : thr[i + 1];
            if (to != xp) {
                double dur = Math.max(0.3, countTime * (to - xp) / Math.max(1, total));
                segs.add(new Seg(false, t, dur, xp, to, i));
                t += dur;
            }
            if (last) break;
            segs.add(new Seg(true, t, CHANGE, to, to, i));
            t += CHANGE;
            xp = to;
            i++;
        }
        countEnd = t;
        end = t + HOLD_AFTER + FADE_OUT;
    }

    public double end() { return end; }

    /** 經驗已經跑完（可以顯示本場總共加了多少）。 */
    public boolean settled(double t) { return t >= countEnd; }

    /** 一共升了幾級。 */
    public int levelsGained() {
        int n = 0;
        for (Seg s : segs) if (s.change) n++;
        return n;
    }

    public State at(double t) {
        double a = Math.min((t - DELAY) / FADE_IN, (end - t) / FADE_OUT);
        float alpha = (float) Math.max(0, Math.min(1, a));
        for (Seg s : segs) {
            if (t >= s.start + s.dur) continue;
            if (t < s.start) break; // 只會發生在第一段之前
            double p = (t - s.start) / s.dur;
            if (s.change) {
                int shown = p < 0.5 ? s.index : s.index + 1;
                long xp = p < 0.5 ? s.from : thr[s.index + 1];
                return state(alpha, shown, xp, (float) p, s.from - before);
            }
            double e = p * p * (3 - 2 * p);
            long xp = s.from + Math.round((s.to - s.from) * e);
            return state(alpha, s.index, xp, -1f, xp - before);
        }
        if (t < countEnd) return state(alpha, indexOf(before), before, -1f, 0);
        return state(alpha, indexOf(after), after, -1f, after - before);
    }

    private int indexOf(long xp) {
        int i = 0;
        while (i + 2 < thr.length && xp >= thr[i + 1]) i++;
        return i;
    }

    private State state(float alpha, int index, long xp, float change, long gained) {
        long start = thr[index], need = Math.max(1, thr[index + 1] - start);
        long inLevel = Math.max(0, Math.min(need, xp - start));
        float bar = (float) inLevel / need;
        int firstIndex = indexOf(before);
        float mark = index == firstIndex ? clamp((double) (before - thr[firstIndex]) / need) : 0f;
        return new State(alpha, startLevel + index, inLevel, need, bar, mark, change, Math.max(0, gained));
    }

    private static float clamp(double v) { return (float) Math.max(0, Math.min(1, v)); }
}
