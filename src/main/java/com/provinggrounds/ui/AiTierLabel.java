package com.provinggrounds.ui;

import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.modes.br.ai.AiDifficultyResolver;
import com.provinggrounds.network.LobbyStatePacket;

/**
 * 檔案: AiTierLabel.java
 * 目的: 計畫書 N：客戶端名稱格式化共用工具。名字是名單裡的 AI 時，後面附上目前生效強度的彩色標籤
 *       （[惡夢] 紫、[強] 紅、[中] 黃、[弱] 綠）。只用在「顯示」；隊伍、選取等比對一律用原始名稱。
 *       資料來自大廳狀態封包（切換強度時伺服器會廣播），所以名條、擊殺播報、記分板、選單同步更新。
 */
public final class AiTierLabel {

    private AiTierLabel() {}

    /** 這個名字是 AI 的話回傳後綴（含開頭空白與色碼），否則空字串。 */
    public static String suffix(String name) {
        LobbyStatePacket d = ClientLobbyData.get();
        if (d == null || name == null) return "";
        for (LobbyStatePacket.AiEntry a : d.ais()) {
            if (a.name().equals(name)) {
                return (a.tier() >= 0 ? AiDifficultyResolver.Tier.byOrdinal(a.tier())
                    : d.aiTier() <= 0 ? AiDifficultyResolver.Tier.MEDIUM : AiDifficultyResolver.Tier.byOrdinal(d.aiTier() - 1)).suffix(); // aiTier 0＝單獨設定，沒設的 AI 用「中」
            }
        }
        return "";
    }

    public static String decorate(String name) { return name + suffix(name); }

    /** 限寬版本：名字太長時只截名字，標籤一定完整。 */
    public static String fit(net.minecraft.client.gui.Font font, String name, int width) {
        String tag = suffix(name);
        return font.plainSubstrByWidth(name, width - font.width(tag)) + tag;
    }
}
