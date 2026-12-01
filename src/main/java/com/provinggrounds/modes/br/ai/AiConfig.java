package com.provinggrounds.modes.br.ai;

import com.provinggrounds.config.PGConfig;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 檔案: AiConfig.java
 * 目的: 讀伺服器設定 [battle_royale.ai] 的 AI 戰術開關與數值；設定還沒載入時用預設值。
 */
final class AiConfig {

    private AiConfig() {}

    static <T> T get(ForgeConfigSpec.ConfigValue<T> value, T fallback) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    static boolean crouchSpam() { return get(PGConfig.SERVER.brAiCrouchSpam, true); }
    static boolean velocityLead() { return get(PGConfig.SERVER.brAiVelocityLead, true); }
    static double jitter() { return get(PGConfig.SERVER.brAiAimJitter, 0.12); }
    static double peekDamageRatio() { return get(PGConfig.SERVER.brAiPeekRetreatDamage, 0.25); }
    static boolean cornerAim() { return get(PGConfig.SERVER.brAiCornerPreaim, true); }
    static double cornerRange() { return get(PGConfig.SERVER.brAiCornerRange, 12.0); }
    static boolean thirsting() { return get(PGConfig.SERVER.brAiThirsting, true); }
    static double thirstThreatRange() { return get(PGConfig.SERVER.brAiThirstThreatRange, 15.0); }
    static double baitRange() { return get(PGConfig.SERVER.brAiBaitRange, 18.0); }
    static boolean discipline() { return get(PGConfig.SERVER.brAiDiscipline, true); }
    static int disciplineStage() { return get(PGConfig.SERVER.brAiDisciplineStage, 4); }
    static double disciplineRadius() { return get(PGConfig.SERVER.brAiDisciplineRadius, 65.0); }
    static double disciplineRange() { return get(PGConfig.SERVER.brAiDisciplineRange, 35.0); }
}
