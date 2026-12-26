package com.provinggrounds.modes.br.ai;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiReactionHelper.java
 * 目的: 計畫書 AA：全系統唯一的 AI 即時戰術決策反應時間入口。
 *   四檔階梯（tick，含頭尾，20 tick = 1 秒）：惡夢 0～1、強 15～20、中 30～35、弱 45～50。
 *   每個反應通道（破玻璃、隊友倒地通報、受擊轉向、手榴彈閃避、切換目標、保命道具；首發開火由 AiCombat 每次發現敵人抽一次）
 *   各有獨立的非重置計時器：
 *     - 刺激第一次出現而且通道閒置：依這隻 AI 目前的強度抽一次延遲（抽到 0 就當 tick 放行）；
 *     - 讀秒期間重複呼叫（連續受擊、每 tick 掃描）只比較時間，不重新抽樣、不歸零；
 *     - 時間到之後持續放行，直到刺激消失（{@link #release}），或超過 {@link #GAP} tick 沒有人再呼叫（視為刺激結束），下次才重新抽樣。
 *   不套用在毒圈撤離、卡牆脫困、縮小化結束防窒息推擠與倒地讀條進度本身（那些維持 0 tick）。
 *   對局結束、AI 死亡或移出名單時清空（{@link #clear}／{@link #clearAll}）。
 */
public final class AiReactionHelper {

    /** 四檔區間，唯一的數值來源（AiDifficultyResolver.Tier 引用這裡）。 */
    public static final int NIGHTMARE_MIN = 0, NIGHTMARE_MAX = 1;
    public static final int STRONG_MIN = 15, STRONG_MAX = 20;
    public static final int MEDIUM_MIN = 30, MEDIUM_MAX = 35;
    public static final int WEAK_MIN = 45, WEAK_MAX = 50;
    /** 超過這麼多 tick 沒有再被呼叫，視為刺激已經結束。 */
    static final int GAP = 10;
    /** 任何一檔最長的反應時間（給「訊號有效期」設計用）。 */
    public static final int MAX_DELAY = WEAK_MAX;

    /** 反應通道：彼此獨立，「等著破玻璃」不會擋住「背後受擊的轉向」。 */
    enum Channel { SQUAD_CALLOUT, HIT_TURN, GRENADE_DODGE, TARGET_SWITCH, AIM_SWITCH, GADGET_DEFENSE, ANTI_SNIPER, WALL_BREACH, FINISH_DOWNED }

    private static final class Slot {
        long due;
        long last;
    }

    private static final Map<UUID, Map<Channel, Slot>> STATE = new HashMap<>();

    private AiReactionHelper() {}

    /** 保命反應基準（tick）：弱 14、中 9、強 5、惡夢 1；每次抽樣 ±2，最少 1。躲雷這類來不及就受傷的通道用。 */
    static int survivalBase(AiDifficultyResolver.Tier tier) {
        return tier.survival;
    }

    /** 保命反應抽樣：基準 ±2（惡夢固定 1）。 */
    static int survivalDelay(AiPlayer ai) {
        AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(ai);
        return AiDifficultyResolver.around(tier, survivalBase(tier), ai.getRandom());
    }

    /** 瞄準首發延遲抽樣：弱 16、中 11、強 6、惡夢 1（±2）。 */
    static int firstShotDelay(AiPlayer ai) {
        AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(ai);
        return AiDifficultyResolver.around(tier, tier.firstShot, ai.getRandom());
    }

    /** 保命通道：躲雷、躲狙、受擊轉向。 */
    static boolean isSurvival(Channel c) { return c == Channel.GRENADE_DODGE || c == Channel.ANTI_SNIPER || c == Channel.HIT_TURN; }

    /** 這隻 AI 目前強度的延遲抽樣（含頭尾）。 */
    public static int sampleDelay(AiPlayer ai) {
        return AiDifficultyResolver.sampleReactionTicks(AiDifficultyResolver.getEffectiveTier(ai), ai.getRandom());
    }

    /**
     * 通道查詢：刺激存在時每 tick 呼叫一次。回傳 true＝反應時間已到，可以執行動作。
     * stimulusActive=false 立即把通道歸回閒置並回傳 false。
     */
    static boolean check(AiPlayer ai, Channel channel, boolean stimulusActive, long now) {
        if (!stimulusActive) {
            release(ai, channel);
            return false;
        }
        Map<Channel, Slot> slots = STATE.computeIfAbsent(ai.getUUID(), k -> new EnumMap<>(Channel.class));
        Slot s = slots.get(channel);
        if (s == null || now - s.last > GAP) {
            s = new Slot();
            s.due = now + (isSurvival(channel) ? survivalDelay(ai) : channel == Channel.AIM_SWITCH ? Math.max(1, firstShotDelay(ai) / 2) : sampleDelay(ai));
            slots.put(channel, s);
        }
        s.last = now;
        return now >= s.due;
    }

    /** 動作已執行或刺激消失：通道回到閒置，下一次新事件才重新抽樣。 */
    static void release(AiPlayer ai, Channel channel) {
        Map<Channel, Slot> slots = STATE.get(ai.getUUID());
        if (slots != null) slots.remove(channel);
    }

    /** AI 死亡、重生或被移出名單：清空這隻 AI 的所有通道。 */
    static void clear(AiPlayer ai) { STATE.remove(ai.getUUID()); }

    /** 對局結束或重置。 */
    public static void clearAll() { STATE.clear(); }
}
