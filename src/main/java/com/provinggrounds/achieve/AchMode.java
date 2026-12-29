package com.provinggrounds.achieve;

import javax.annotation.Nullable;

/**
 * 檔案: AchMode.java
 * 目的: 成就的分頁（第 35 批）。每個模式分開計算、各一分頁，沒有通用分頁；三種競技再各自一分頁。
 *   競技場次的擊殺、死亡、助攻等照常算進該模式的一般分頁；競技分頁只算競技的勝場、連勝與零死亡獲勝。
 *   key 會寫進玩家存檔，不可改名。
 */
public enum AchMode {
    BR("br", "大逃殺"),
    TDM("tdm", "團隊死鬥"),
    DOM("dom", "佔點"),
    GK("gk", "槍王之王"),
    MINI("minidm", "迷你死鬥"),
    BR_RANKED("br_ranked", "競技大逃殺"),
    TDM_RANKED("tdm_ranked", "競技死鬥"),
    DOM_RANKED("dom_ranked", "競技佔點");

    public final String key, title;

    AchMode(String key, String title) {
        this.key = key;
        this.title = title;
    }

    /** 這個模式的競技分頁；沒有競技（槍王之王、迷你死鬥）回傳 null。 */
    @Nullable
    public AchMode ranked() {
        return switch (this) {
            case BR -> BR_RANKED;
            case TDM -> TDM_RANKED;
            case DOM -> DOM_RANKED;
            default -> null;
        };
    }
}
