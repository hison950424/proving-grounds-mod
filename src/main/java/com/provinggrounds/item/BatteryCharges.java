package com.provinggrounds.item;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 檔案: BatteryCharges.java
 * 目的: 護甲電池的純數值與混合堆疊／分拆／三階段參數計算（不依賴 Minecraft Item 靜態註冊，方便伺服器與 JUnit 直接呼叫）。
 */
public final class BatteryCharges {

    public static final double MAX_CHARGE = 75.0;
    public static final int MAX_STACK = 2;
    public static final int PHASE1_TICKS = 15;
    public static final int PHASE2_TICKS = 47;
    public static final int PHASE3_TICKS = 8;
    public static final double CHARGE_PER_TICK = MAX_CHARGE / (double) PHASE2_TICKS;
    private static volatile boolean allowNextReleaseFlag;

    private BatteryCharges() {}

    /** 單擊右鍵自動讀條的放行旗標（二次點擊或手動切槽取消時放行 releaseUsingItem）。 */
    public static void allowNextRelease() {
        allowNextReleaseFlag = true;
    }

    public static boolean consumeAllowNextRelease() {
        boolean v = allowNextReleaseFlag;
        allowNextReleaseFlag = false;
        return v;
    }

    /**
     * 混合電量列表分拆：
     * - rightClick == false（左鍵）：拿取最低殘量電池
     * - rightClick == true （右鍵）：拿取最高電量（滿電）電池
     * 若雙滿電或非 2 顆則回傳 null（交由原版左鍵整疊／右鍵單顆處理）。
     */
    @Nullable
    public static double[] splitChargeList(List<Double> charges, boolean rightClick) {
        if (charges == null || charges.size() != 2) return null;
        List<Double> sorted = new ArrayList<>(charges);
        Collections.sort(sorted);
        boolean anyPartial = sorted.stream().anyMatch(v -> v < MAX_CHARGE - 1e-4);
        if (!anyPartial) return null;
        double taken = rightClick ? sorted.remove(sorted.size() - 1) : sorted.remove(0);
        return new double[] { taken, sorted.get(0) };
    }

    /** 從電量清單優先消耗最低殘量（index 0），用罄自動移除並無縫推升下一顆；回傳實際扣除量。 */
    public static double consumeFromChargeList(List<Double> charges, double used) {
        if (used <= 1e-6 || charges == null || charges.isEmpty()) return 0.0;
        Collections.sort(charges);
        double cur = charges.get(0);
        double spent = Math.min(cur, used);
        double remain = cur - spent;
        if (remain <= 1e-3) {
            charges.remove(0);
        } else {
            charges.set(0, remain);
        }
        return spent;
    }
}
