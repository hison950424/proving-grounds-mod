package com.provinggrounds.gun;

/**
 * 檔案: AdsInputState.java
 * 目的: 開鏡按鍵的兩種模式（純邏輯，可單元測試）：
 *   按住開鏡：按著就開鏡、放開立刻收鏡。
 *   點一下開鏡：按一下進入持續開鏡、再按一下收鏡；衝刺、換彈、切槍時自動解除。
 *   兩個按鍵由 {@link AdsKeyExclusivity} 保證最多一個有綁定，這裡兩者取「或」。
 */
public final class AdsInputState {

    private boolean toggled;

    /**
     * 每個客戶端 tick 呼叫一次。
     *
     * @param holdDown     「按住開鏡」此刻是否按著
     * @param toggleClicks 上次呼叫後「點一下開鏡」被按下的次數
     * @param cancel       本 tick 是否開始衝刺、正在換彈或切槍（解除點一下開鏡；同 tick 的點擊一併丟掉）
     * @return 玩家此刻要不要開鏡（其他限制，例如抬槍中、選單開著，由呼叫端另外判斷）
     */
    public boolean update(boolean holdDown, int toggleClicks, boolean cancel) {
        if (cancel) {
            toggled = false;
        } else if ((toggleClicks & 1) == 1) {
            toggled = !toggled;
        }
        return holdDown || toggled;
    }

    public boolean toggled() {
        return toggled;
    }

    public void reset() {
        toggled = false;
    }
}
