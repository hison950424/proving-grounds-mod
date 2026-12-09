package com.provinggrounds.gun;

/**
 * 檔案: M416ReloadCues.java
 * 目的: M416 換彈逐段音效的關鍵幀進度（純資料，雙端共用、可單元測試）。
 *   本人客戶端依第一人稱換彈動畫進度跨過這些比例時逐段播放（ui/ClientGunAnim），聲音與畫面嚴格同步；
 *   伺服器只把完整音軌（m416_reload_tactical／empty）播給旁人聽。
 *   段落順序：退匣 out → 從彈匣袋抽新匣 pouch → 碰井口外緣＋沿井壁滑入＋magwell_scrape insert → 插匣鎖定 lock
 *   → （空倉）拍卡榫＋槍機雙層閉鎖 bolt。比例與 scripts/m416_acoustics.py 的切段一致（assets_src/m416_audio_cues.json）。
 */
public final class M416ReloadCues {

    public static final String WEAPON_ID = "m416";
    /** 從彈匣袋抽新匣的進度比例（m416_acoustics.POUCH_RATIO）。 */
    public static final float POUCH_TACTICAL = 0.27f, POUCH_EMPTY = 0.28f;

    private static final String[] TACTICAL = {"out", "pouch", "insert", "lock"};
    private static final String[] EMPTY = {"out", "pouch", "insert", "lock", "bolt"};

    private M416ReloadCues() {}

    public static boolean handlesLocally(WeaponDefinition def) {
        return def != null && WEAPON_ID.equals(def.id());
    }

    public static String[] segments(boolean empty) {
        return (empty ? EMPTY : TACTICAL).clone();
    }

    /** 各段觸發的換彈進度（0～1）。 */
    public static float[] ratios(boolean empty) {
        return empty
            ? new float[] {ReloadTimeline.MAG_RELEASE, POUCH_EMPTY, ReloadTimeline.magInsert(true), ReloadTimeline.MAG_SLAP,
                ReloadTimeline.SLIDE_SLAM}
            : new float[] {ReloadTimeline.MAG_RELEASE, POUCH_TACTICAL, ReloadTimeline.magInsert(false), ReloadTimeline.MAG_SLAP};
    }

    /** 音效事件路徑（sounds.json 的鍵），例如 weapon.m416_reload_empty_bolt。 */
    public static String soundKey(boolean empty, String segment) {
        return "weapon.m416_reload_" + (empty ? "empty" : "tactical") + "_" + segment;
    }

    /**
     * 進度由 prev 推進到now 時跨過的段落索引（依序）；prev &gt; now（重新開始）視為從 0 起算。
     */
    public static int[] crossed(boolean empty, float prev, float now) {
        float[] r = ratios(empty);
        float from = prev > now ? -1.0f : prev;
        int count = 0;
        int[] tmp = new int[r.length];
        for (int i = 0; i < r.length; i++) {
            if (r[i] > from && r[i] <= now) tmp[count++] = i;
        }
        return java.util.Arrays.copyOf(tmp, count);
    }
}
