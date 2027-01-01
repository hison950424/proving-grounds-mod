package com.provinggrounds.modes.br.ai;

import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.Lifts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: AiMapSkills.java
 * 目的: AI 的「地圖技能包」開關：只有這張圖（這個位置附近）真的有該機制，對應的 AI 行為才啟用、才花運算。
 *   經典等沒有電梯的地圖不會碰電梯程式；手動放置的電梯（有滑門）一樣會被偵測到，所以同樣啟用。
 *   新的地圖機制技能（滑索改版後、氣球、鐘樓等）照 {@link #elevator} 加一個查詢，行為類別開頭先問它。
 *   各行為自己以 {@link #PROBE_TICKS} 為間隔快取結果，不要每 tick 問。
 */
final class AiMapSkills {

    /** 重新查詢的間隔。 */
    static final int PROBE_TICKS = 100;
    /** 附近多少格內有電梯才啟用電梯技能。 */
    static final double LIFT_RANGE = 70;

    private AiMapSkills() {}

    /** 這個位置附近有沒有裝好滑門、可以搭的電梯。 */
    static boolean elevator(ServerLevel level, Vec3 at) {
        for (Lift l : Lifts.all(level)) {
            if (l.removed() || l.rows().isEmpty()) continue;
            Vec3 c = Lifts.aiCenter(l);
            if (Math.hypot(c.x - at.x, c.z - at.z) <= LIFT_RANGE) return true;
        }
        return false;
    }
}
