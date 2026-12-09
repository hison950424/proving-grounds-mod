package com.provinggrounds.gun;

/**
 * 檔案: AdsKeyExclusivity.java
 * 目的: 「按住開鏡」與「點一下開鏡」兩個按鍵只能二選一（純邏輯，可單元測試）。
 *   兩個都有綁定時：玩家剛改的那一個保留、另一個清成未綁定；
 *   兩個同時被改或都沒改（例如手動改設定檔）時，保留「按住開鏡」（預設模式），清掉「點一下開鏡」。
 *   兩個都未綁定是允許的。
 */
public final class AdsKeyExclusivity {

    /** 要清空哪一個綁定。 */
    public enum Clear { NONE, HOLD, TOGGLE }

    private AdsKeyExclusivity() {}

    public static Clear resolve(boolean holdBound, boolean toggleBound, boolean holdChanged, boolean toggleChanged) {
        if (!holdBound || !toggleBound) return Clear.NONE;
        if (toggleChanged && !holdChanged) return Clear.HOLD;
        return Clear.TOGGLE;
    }

    /**
     * 記住上一次看到的兩個綁定，用來判斷玩家剛改的是哪一個。
     * 鍵值用字串（按鍵名稱＋修飾鍵）表示，與 Minecraft 類別無關。
     */
    public static final class Tracker {
        private String lastHold;
        private String lastToggle;

        /**
         * @return 要清空的綁定；呼叫端清空後要呼叫 {@link #accept} 記下清空後的狀態
         */
        public Clear update(String hold, boolean holdBound, String toggle, boolean toggleBound) {
            boolean first = lastHold == null && lastToggle == null;
            boolean holdChanged = !first && !hold.equals(lastHold);
            boolean toggleChanged = !first && !toggle.equals(lastToggle);
            Clear clear = resolve(holdBound, toggleBound, holdChanged, toggleChanged);
            if (clear == Clear.NONE) accept(hold, toggle);
            return clear;
        }

        public void accept(String hold, String toggle) {
            lastHold = hold;
            lastToggle = toggle;
        }
    }
}
