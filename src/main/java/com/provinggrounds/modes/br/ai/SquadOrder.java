package com.provinggrounds.modes.br.ai;

/**
 * 檔案: SquadOrder.java
 * 目的: 小隊指揮官發給全隊的總指令（寫在 TeamBlackboard，隊員照著做）。
 */
enum SquadOrder {
    MOVE_TO("轉點搜刮"),
    ROTATE("進圈"),
    FOCUS_TARGET("集火"),
    FLANK("側翼包抄"),
    THIRD_PARTY("勸架"),
    RETREAT("全隊撤退"),
    LOOT_GUARD("舔包警戒"),
    REVIVE("復活／救援");

    final String label;

    SquadOrder(String label) { this.label = label; }
}
