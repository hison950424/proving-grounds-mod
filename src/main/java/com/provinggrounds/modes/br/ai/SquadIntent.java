package com.provinggrounds.modes.br.ai;

/**
 * 檔案: SquadIntent.java
 * 目的: 小隊指揮官寫在 TeamBlackboard 的戰略大方向。只是「建議」：每位隊員自己決定怎麼做，
 *       大方向只在手邊沒事時影響要往哪裡去，不會打斷開箱、打藥、換彈、掩體、撤退這些正在做的事。
 */
enum SquadIntent {
    DEVELOP("房區發育"),
    REGROUP("就地重整"),
    ADVANCE("推進安全區"),
    WATCH_FIGHT("關注交火區"),
    LEAVE_DANGER("撤離高危區"),
    AIRDROP("爭奪空投");

    final String label;

    SquadIntent(String label) { this.label = label; }
}
