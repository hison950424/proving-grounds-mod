package com.provinggrounds.gun;

/**
 * 檔案: AdsTickTrigger.java
 * 目的: 決定「開鏡瞬間金屬輕碰」（weapon.ads_tick）何時播放（純邏輯，可單元測試）。
 *   只有玩家這一刻親手開鏡才響一次：同一個 tick 內「開鏡按鍵意圖」從沒有變成有（按下按住開鏡、或點一下開鏡切成開），
 *   而且實際開鏡狀態也從 false 變成 true。
 *   因此以下情況都不會響：
 *   - 換彈／拉栓／抬槍結束後自動回鏡（按鍵一直按著，意圖沒有新的上升邊緣）；
 *   - 按下時被換彈、選單、定身等擋住，之後才自動開鏡；
 *   - 連射或維持開鏡期間（狀態沒有變化）。
 */
public final class AdsTickTrigger {

    private boolean prevIntent;
    private boolean prevAds;

    /**
     * 每個客戶端 tick 呼叫一次。
     *
     * @param intent 玩家此刻的開鏡按鍵意圖（按住開鏡按著，或點一下開鏡處於開啟）
     * @param ads    此刻實際是否開鏡（意圖再加上換彈、選單等限制之後的結果）
     * @return 本 tick 是否播放開鏡喀噠聲
     */
    public boolean update(boolean intent, boolean ads) {
        boolean fire = intent && !prevIntent && ads && !prevAds;
        prevIntent = intent;
        prevAds = ads;
        return fire;
    }

    public void reset() {
        prevIntent = false;
        prevAds = false;
    }
}
