package com.provinggrounds.modes.br.ai;

/**
 * 檔案: SquadMode.java
 * 目的: 依小隊目前站著的人數決定的戰術性格。
 *   FULL（3～4 人）：主動勸架、交叉火力、投擲物壓迫、一人扶隊友其他人架槍。
 *   DUO（2 人）：兩人不超過約 13 格、不單獨追擊、遇滿編隊先守或交替煙幕撤退、更早拉扯補血。
 *   SOLO（1 人）：不隨意開火、蹲走與繞邊、優先偷牌復活隊友、殘血或被多人發現就脫離。
 */
enum SquadMode {
    FULL("滿編壓制"),
    DUO("雙人協同"),
    SOLO("獨狼潛行");

    final String label;

    SquadMode(String label) { this.label = label; }
}
