package com.provinggrounds.core;

import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.CloseScreenPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.server.level.ServerPlayer;

/**
 * 檔案: ScreenCloser.java
 * 目的: 任何模式開始遊戲時，強制關閉玩家開著的任何介面：伺服器端容器（背包、箱子、商店容器）與客戶端畫面（主選單、大地圖、設定等）。
 *   AI 是假玩家，沒有連線，略過。新增遊戲模式的開局流程要對每位參賽者呼叫一次。
 */
public final class ScreenCloser {

    private ScreenCloser() {}

    public static void closeAll(ServerPlayer p) {
        if (p instanceof AiPlayer || p.connection == null) return;
        if (p.containerMenu != p.inventoryMenu) p.closeContainer();
        PGNetwork.sendTo(p, new CloseScreenPacket());
    }
}
