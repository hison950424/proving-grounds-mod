package com.provinggrounds.client;

import com.provinggrounds.modes.br.RankLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: RankTimeline.java
 * 目的: 排位結算動畫的時間表（純計算，不碰 Minecraft，有單元測試；畫面在 ui/ClientRankResult）。
 *   流程：等待 → 淡入並停留在原本的分數 → 加扣分（跨過小階時先跑到底、換勳章、再從 0 或 99 繼續）→ 停留 → 淡出。
 */
public final class RankTimeline {

    /** 比賽結果標題先露出一下才開始；單位都是秒。 */
    public static final double DELAY = 1.5, FADE_IN = 0.4, HOLD_BEFORE = 0.8, HOLD_AFTER = 2.2, FADE_OUT = 0.4;
    /** 換小階、換大段位的時間。 */
    public static final double CHANGE = 0.8, CHANGE_TIER = 1.2;

    /** change＝換勳章（from、to 是分界的 RP，不動）；否則是分數由 from 跑到 to，全程停在 level 這一階。 */
    private record Seg(boolean change, double start, double dur, int from, int to, RankLevel level, RankLevel next) {}

    /**
     * 某一刻的畫面。number＝顯示的分數；bar＝讀條現在位置（0～1）；mark＝原本位置（bar 與 mark 之間是增加或扣掉的那段）；
     * change＝換勳章進度（0～1，沒在換是 -1），換到一半（0.5）勳章變成 level，在那之前畫的是舊的。
     */
    public record State(float alpha, RankLevel level, int number, float bar, float mark, float change, boolean tierChange) {}

    public final int before, after;
    public final boolean up;
    private final List<Seg> segs = new ArrayList<>();
    private final double countEnd, end;

    public RankTimeline(int before, int after) {
        this.before = Math.max(0, before);
        this.after = Math.max(0, after);
        this.up = this.after >= this.before;
        double t = DELAY + FADE_IN + HOLD_BEFORE;
        int total = Math.abs(this.after - this.before);
        double countTime = Math.min(2.6, 0.7 + total * 0.014); // 分數越多跑越久，但有上限
        int rp = this.before;
        RankLevel level = RankLevel.forRp(rp), goal = RankLevel.forRp(this.after);
        while (true) {
            boolean last = level.index() == goal.index();
            int to = last ? this.after : up ? level.minRp() + level.size() : level.minRp();
            if (to != rp) {
                double dur = Math.max(0.35, countTime * Math.abs(to - rp) / total);
                segs.add(new Seg(false, t, dur, rp, to, level, level));
                t += dur;
            }
            if (last) break;
            RankLevel next = RankLevel.forRp(up ? to : to - 1);
            double dur = next.tier() != level.tier() ? CHANGE_TIER : CHANGE;
            segs.add(new Seg(true, t, dur, to, to, level, next));
            t += dur;
            rp = to;
            level = next;
        }
        countEnd = t;
        end = t + HOLD_AFTER + FADE_OUT;
    }

    public double end() { return end; }

    /** 分數已經跑完（可以顯示加減總分與降段保護）。 */
    public boolean settled(double t) { return t >= countEnd; }

    public State at(double t) {
        double a = Math.min((t - DELAY) / FADE_IN, (end - t) / FADE_OUT);
        float alpha = (float) Math.max(0, Math.min(1, a));
        for (Seg s : segs) {
            if (t >= s.start + s.dur) continue;
            if (t < s.start) break; // 只會發生在第一段之前
            double p = (t - s.start) / s.dur;
            if (s.change) {
                RankLevel shown = p < 0.5 ? s.level : s.next;
                return state(alpha, shown, s.from, (float) p, s.level.tier() != s.next.tier());
            }
            double e = p * p * (3 - 2 * p);
            return state(alpha, s.level, s.from + (s.to - s.from) * e, -1f, false);
        }
        return t < countEnd ? state(alpha, RankLevel.forRp(before), before, -1f, false)
            : state(alpha, RankLevel.forRp(after), after, -1f, false);
    }

    private State state(float alpha, RankLevel level, double rp, float change, boolean tierChange) {
        int size = level.size(), number;
        double base; // 讀條這一格的起點
        if (level.endless()) {
            base = Math.floor(rp / size) * size; // 戰神：每 100 分讀條重跑一圈
            number = (int) Math.floor(rp + 1e-6);
        } else {
            base = level.minRp();
            // 換算成 0～99；往下掉進這一階時從 99 開始扣，往上滿格的那一刻顯示 100
            int points = (int) Math.floor((rp - base) * RankLevel.FULL / size + 1e-6);
            number = Math.max(0, Math.min(up ? RankLevel.FULL : RankLevel.FULL - 1, points));
        }
        float bar = clamp((rp - base) / size), mark = clamp((before - base) / size);
        return new State(alpha, level, number, bar, mark, change, tierChange);
    }

    private static float clamp(double v) { return (float) Math.max(0, Math.min(1, v)); }
}
