package com.provinggrounds.modes.br.ai;

import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiDifficultyResolver.java
 * 目的: 計畫書 M：AI 槍法強度（弱／中／強）。只決定瞄準部位（頭／身體／腳）的機率，
 *       不動血量、移速、反應與戰術；未中彈完全交給槍械原本的散布與後座力。
 *       優先級：單體覆寫 > 大廳指令書的全域設定（預設 MEDIUM）。
 *       單體覆寫在 AI 全部移除（對局結束／清空名單）或該 AI 被移出名單時清除。
 */
public final class AiDifficultyResolver {

    /** 順序固定（網路與選單用 ordinal）：弱 0、中 1、強 2。 */
    public enum Tier {
        WEAK("弱", 30, 49, 'a'),
        MEDIUM("中", 60, 28, 'e'),
        STRONG("強", 90, 7, 'c');

        public final String zh;
        /** 名稱後綴的顏色碼：弱綠、中黃、強紅。 */
        public final char color;
        /** 鎖頭機率（%）。 */
        public final int headPct;
        /** 鎖身體機率（%）；其餘是腳。 */
        public final int torsoPct;

        Tier(String zh, int headPct, int torsoPct, char color) {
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

    public static void setGlobal(Tier tier) { global = tier; }

    /** 單體覆寫；null = 跟隨全域。 */
    public static void setOverride(UUID id, @Nullable Tier tier) {
        if (tier == null) OVERRIDES.remove(id);
        else OVERRIDES.put(id, tier);
    }

    @Nullable
    public static Tier override(UUID id) { return OVERRIDES.get(id); }

    public static void clearOverride(UUID id) { OVERRIDES.remove(id); }

    public static void clearOverrides() { OVERRIDES.clear(); }

    public static Tier getEffectiveTier(UUID id) {
        Tier t = OVERRIDES.get(id);
        return t != null ? t : global;
    }

    public static Tier getEffectiveTier(AiPlayer ai) { return getEffectiveTier(ai.getUUID()); }

    /** 名稱格式化共用工具（伺服器端）：名字是場上 AI 時，後面附上目前生效強度的彩色標籤；不是 AI 原樣回傳。 */
    public static String decorate(String name) {
        for (AiRoster.Entry e : AiRoster.entries()) {
            if (e.name().equals(name)) return name + getEffectiveTier(e.id()).suffix();
        }
        return name;
    }

    /** 依強度抽一個瞄準部位。 */
    public static Part roll(Tier tier, RandomSource random) {
        int r = random.nextInt(100);
        if (r < tier.headPct) return Part.HEAD;
        return r < tier.headPct + tier.torsoPct ? Part.TORSO : Part.LEGS;
    }
}
