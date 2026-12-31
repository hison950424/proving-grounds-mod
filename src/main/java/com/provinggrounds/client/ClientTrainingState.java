package com.provinggrounds.client;

/**
 * 檔案: ClientTrainingState.java
 * 目的: 客戶端記錄「自己現在是不是在訓練場」（伺服器用 TrainingPacket 同步）。
 *       訓練場按 M 開選槍畫面、進迷你死鬥或離開就不能開，都看這個；另記是否在迷你死鬥（投擲物輪盤）。純資料，專用伺服器載入也不會崩潰。
 */
public final class ClientTrainingState {

    private static volatile boolean in;
    private static volatile boolean dm;

    private ClientTrainingState() {}

    public static boolean in() { return in; }

    public static void set(boolean value) { in = value; }

    /** 自己現在是不是在迷你死鬥（投擲物輪盤用；訓練場 {@link #in()} 與它互斥）。 */
    public static boolean deathmatch() { return dm; }

    public static void setDeathmatch(boolean value) { dm = value; }

    public static void clear() { in = false; dm = false; }
}
