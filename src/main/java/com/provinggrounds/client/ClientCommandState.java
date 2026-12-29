package com.provinggrounds.client;

import com.provinggrounds.network.CommandStatePacket;

import java.util.List;

/**
 * 檔案: ClientCommandState.java
 * 目的: 客戶端保存的 AI 指揮狀態（團隊死鬥、佔點）：自己指揮哪些 AI、手上的指令、可交付的隊友、場地範圍。
 *   由 {@link CommandStatePacket} 更新（伺服器只在有變化時送）；畫面在 ui/CommandWheelScreen、ui/ClientCommandRender、ui/BigMapScreen。
 */
public final class ClientCommandState {

    private static volatile CommandStatePacket state = CommandStatePacket.NONE;

    private ClientCommandState() {}

    public static void receive(CommandStatePacket p) { state = p; }

    public static void clear() { state = CommandStatePacket.NONE; }

    public static CommandStatePacket get() { return state; }

    /** 正在團隊死鬥或佔點裡（伺服器說了算）。 */
    public static boolean active() { return state.active(); }

    /** 現在有 AI 可以下令（站著、有指揮權）：這時長按 X 開輪盤。 */
    public static boolean canCommand() { return state.canCommand(); }

    public static List<CommandStatePacket.Ai> ais() { return state.ais(); }

    public static List<CommandStatePacket.Mate> mates() { return state.mates(); }

    /** 場地範圍 {minX, minZ, maxX, maxZ}；沒有回傳 null。 */
    public static double[] bounds() {
        List<Double> b = state.bounds();
        return b.size() == 4 ? new double[] { b.get(0), b.get(1), b.get(2), b.get(3) } : null;
    }
}
