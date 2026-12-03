package com.provinggrounds.client;

import javax.annotation.Nullable;

/**
 * 檔案: ClientDiveData.java
 * 目的: 計畫書 AM：伺服器下發的「空中趴下」狀態（純資料，專用伺服器載入也不會崩潰）。
 *   dive＝移動方向飛撲（鎖定方向、水平 3.0x）；否則是原地跳趴（空中操控 2.0x）。兩者都套 2.0x 重力。
 */
public final class ClientDiveData {

    public record State(boolean dive, double dx, double dz, double base) {}

    private static volatile State pending;
    private static volatile boolean stop;

    private ClientDiveData() {}

    public static void start(State s) { pending = s; stop = false; }

    public static void stop() { pending = null; stop = true; }

    @Nullable
    public static State takePending() {
        State s = pending;
        pending = null;
        return s;
    }

    public static boolean takeStop() {
        boolean s = stop;
        stop = false;
        return s;
    }
}
