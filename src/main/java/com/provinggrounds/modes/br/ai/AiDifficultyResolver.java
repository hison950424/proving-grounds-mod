package com.provinggrounds.modes.br.ai;

import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiDifficultyResolver.java
 * 目的: AI 強度（弱／中／強／惡夢）。決定瞄準部位的機率與反應時間（AiReactionHelper），
 *       不動血量與移速；有沒有打中完全交給槍械原本的散布與後座力。
 *       優先級：單體覆寫 > 大廳指令書的全域設定（預設 MEDIUM）。
 *       單體覆寫在 AI 全部移除（對局結束／清空名單）或該 AI 被移出名單時清除。
 */
public final class AiDifficultyResolver {

    /** 順序固定（網路與選單用 ordinal）：弱 0、中 1、強 2、惡夢 3。 */
    public enum Tier {
        //                      瞄頭% 鎖身% 色  反應(舊通道)                                  保命 首發 抖動倍率 每tick最大轉角 目標變速落後 認知係數
        WEAK("弱", 30, 49, 'a', AiReactionHelper.WEAK_MIN, AiReactionHelper.WEAK_MAX, 14, 16, 2.0, 15f, 8, 1.4),
        MEDIUM("中", 60, 28, 'e', AiReactionHelper.MEDIUM_MIN, AiReactionHelper.MEDIUM_MAX, 9, 11, 1.3, 25f, 6, 1.0),
        STRONG("強", 90, 7, 'c', AiReactionHelper.STRONG_MIN, AiReactionHelper.STRONG_MAX, 5, 6, 0.7, 40f, 4, 0.8),
        /** 計畫書 O：最高難度，100% 鎖頭、反應 1 tick；放最後（網路與選單用 ordinal）。 */
        NIGHTMARE("惡夢", 100, 0, '5', AiReactionHelper.NIGHTMARE_MIN, AiReactionHelper.NIGHTMARE_MAX, 1, 1, 0.0, 70f, 2, 0.6);

        public final String zh;
        /** 名稱後綴的顏色碼：弱綠、中黃、強紅、惡夢紫。 */
        public final char color;
        /** 即時戰術決策的反應時間（tick，含頭尾；數值來源 AiReactionHelper）：首發開火、狙擊應變、破玻璃、倒地通報等共用。 */
        public final int reactMin, reactMax;
        /** 鎖頭機率（%）。 */
        public final int headPct;
        /** 鎖身體機率（%）；其餘是腳。 */
        public final int torsoPct;

        /** 保命反應（躲雷、躲狙、受擊轉向）與瞄準首發延遲（tick，基準值，每次抽樣 ±2）。 */
        public final int survival, firstShot;
        /** 瞄準抖動倍率（乘 aim_jitter）、每 tick 最大轉角（度）、目標變速後多少 tick 才跟上、認知累積時間係數。 */
        public final double jitterMul, awareMul;
        public final float maxTurn;
        public final int leadLag;

        Tier(String zh, int headPct, int torsoPct, char color, int reactMin, int reactMax,
             int survival, int firstShot, double jitterMul, float maxTurn, int leadLag, double awareMul) {
            this.survival = survival;
            this.firstShot = firstShot;
            this.jitterMul = jitterMul;
            this.maxTurn = maxTurn;
            this.leadLag = leadLag;
            this.awareMul = awareMul;
            this.reactMin = reactMin;
            this.reactMax = reactMax;
            this.zh = zh;
            this.color = color;
            this.headPct = headPct;
            this.torsoPct = torsoPct;
        }

        /** 帶色碼的後綴，例如「 §c[強]§r」（§r 之後回到呼叫端原本的顏色）。 */
        public String suffix() { return " §" + color + "[" + zh + "]§r"; }

        public static Tier byOrdinal(int i) { return values()[Math.max(0, Math.min(values().length - 1, i))]; }
    }

    public enum Part { HEAD, TORSO, LEGS }

    private static Tier global = Tier.MEDIUM;
    private static final Map<UUID, Tier> OVERRIDES = new HashMap<>();

    private AiDifficultyResolver() {}

    public static Tier global() { return global; }

    /** 全場統一強度（改選任一檔就離開「每個 AI 單獨設定」）。 */
    public static void setGlobal(Tier tier) {
        global = tier;
        perAi = false;
    }

    /** 預設：每個 AI 單獨設定（沒有單獨設定的 AI 用「中」）；選了全場統一強度才變 false。 */
    private static boolean perAi = true;

    public static boolean perAi() { return perAi; }

    public static void setPerAi(boolean value) { perAi = value; }

    /** 大廳狀態封包用的全場強度代碼：0＝每個 AI 單獨設定，1～4＝弱／中／強／惡夢。 */
    public static int lobbyCode() { return perAi ? 0 : global.ordinal() + 1; }

    /** 單體覆寫；null = 跟隨全域。 */
    public static void setOverride(UUID id, @Nullable Tier tier) {
        if (tier == null) OVERRIDES.remove(id);
        else OVERRIDES.put(id, tier);
    }

    @Nullable
    public static Tier override(UUID id) { return OVERRIDES.get(id); }

    public static void clearOverride(UUID id) { OVERRIDES.remove(id); }

    public static void clearOverrides() { OVERRIDES.clear(); }

    /** 競技對局進行中（由 CompetitiveRules.install 接上；單元測試沒接＝永遠 false）。 */
    private static java.util.function.BooleanSupplier competitiveCheck = () -> false;

    public static void setCompetitiveCheck(java.util.function.BooleanSupplier check) { competitiveCheck = check; }

    public static Tier getEffectiveTier(UUID id) {
        if (competitiveCheck.getAsBoolean()) return Tier.NIGHTMARE; // 競技模式的 AI 一律惡夢，不看單獨或全場設定
        Tier t = OVERRIDES.get(id);
        return t != null ? t : perAi ? Tier.MEDIUM : global;
    }

    public static Tier getEffectiveTier(AiPlayer ai) { return getEffectiveTier(ai.getUUID()); }

    /** 名稱格式化共用工具（伺服器端）：名字是場上 AI 時，後面附上目前生效強度的彩色標籤；不是 AI 原樣回傳。 */
    public static String decorate(String name) {
        for (AiRoster.Entry e : AiRoster.entries()) {
            if (e.name().equals(name)) return name + getEffectiveTier(e.id()).suffix();
        }
        return name;
    }

    /** 反應時間抽樣（tick，含頭尾）。 */
    public static int sampleReactionTicks(Tier tier, RandomSource random) {
        return tier.reactMin + (tier.reactMax > tier.reactMin ? random.nextInt(tier.reactMax - tier.reactMin + 1) : 0);
    }

    /** 基準值 ±2 的抽樣（最少 1；惡夢固定基準值）。 */
    public static int around(Tier tier, int base, RandomSource random) {
        if (tier == Tier.NIGHTMARE) return base;
        return Math.max(1, base + random.nextInt(5) - 2);
    }

    /** 依強度抽一個瞄準部位。 */
    public static Part roll(Tier tier, RandomSource random) {
        int r = random.nextInt(100);
        if (r < tier.headPct) return Part.HEAD;
        return r < tier.headPct + tier.torsoPct ? Part.TORSO : Part.LEGS;
    }
}
