package com.provinggrounds.ui;

import net.minecraft.client.Minecraft;

/** 檔案: ClientScreenCloser.java（只在客戶端）　目的: 遊戲開始時強制關閉玩家開著的任何介面（含游標上的東西一併放回）。 */
public final class ClientScreenCloser {

    private ClientScreenCloser() {}

    public static void closeAll() {
        ClientRankResult.clear(); // 上一場的排位動畫還沒播完就開新的一場：取消
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen == null) return;
        if (mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.player.closeContainer(); // 同時通知伺服器關閉容器
        else mc.setScreen(null);
    }
}
