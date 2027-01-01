package com.provinggrounds.ui;

import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientLobbyData;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * 檔案: LobbyMenuHint.java
 * 目的: 大廳左下角的「按下 [M] 打開選單」提示（只在客戶端；按鍵名稱讀玩家目前的綁定）。
 *   只在純大廳閒置時顯示：沒有開任何介面、沒有參與進行中的對局、也不是淘汰後等結算。
 */
public final class LobbyMenuHint {

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.options.renderDebug || mc.player == null || mc.screen != null) return;
        if (ClientLobbyData.get() == null) return; // 沒收到大廳資料（不是本模組伺服器）
        if (ClientBRState.isInActiveMatch() || (ClientBRState.isEliminatedWaitingResult() && !ClientForgeEvents.isAdminClient(mc))) return;
        if (ClientModEvents.OPEN_MENU.isUnbound()) return;
        String text = "按下 [" + ClientModEvents.OPEN_MENU.getTranslatedKeyMessage().getString() + "] 打開選單";
        int w = mc.font.width(text);
        int x = 4, y = height - 18;
        g.fill(x, y, x + w + 10, y + 14, 0x90000000);
        g.drawString(mc.font, text, x + 5, y + 3, 0xFFFFFFFF);
    };

    private LobbyMenuHint() {}
}
