package com.provinggrounds.core;

/**
 * 檔案: SquadValidator.java
 * 目的: 大廳分隊的陣營隔離規則：真人只能進玩家隊（含孤狼、未分隊），AI 只能進 AI 隊（含 AI 孤狼）。
 *   伺服器處理分隊操作與客戶端拖移分配都用這裡判斷。隊伍本身沒有人數上限。
 */
public final class SquadValidator {

    private SquadValidator() {}

    /** 這個隊伍編號是不是 AI 專用隊。 */
    public static boolean isAiSquad(int team) { return team >= TeamManager.Team.AI_BASE; }

    /** 成員能不能放進這一隊。編號 -1（未分隊）、0（孤狼）兩邊都有各自的意思，由呼叫端分開處理。 */
    public static boolean allowed(int team, boolean memberIsAi) {
        if (team <= 0) return true;
        return isAiSquad(team) == memberIsAi;
    }
}
