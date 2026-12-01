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
    static int corpseLootTicks() { return get(PGConfig.SERVER.brAiCorpseLootTicks, 80); }
    static double viewCore() { return get(PGConfig.SERVER.brAiViewCore, 80.0); }
    static double viewTotal() { return get(PGConfig.SERVER.brAiViewTotal, 150.0); }
    static double viewAlertCore() { return get(PGConfig.SERVER.brAiViewAlertCore, 100.0); }
    static double silencedRange() { return get(PGConfig.SERVER.brAiSilencedRange, 20.0); }
    static double whizRadius() { return get(PGConfig.SERVER.brAiWhizRadius, 2.5); }
    static double dropRadius() { return get(PGConfig.SERVER.brAiDropRadius, 240.0); }
    static int bigSquad() { return get(PGConfig.SERVER.brSquadBigSize, 4); }
    static int groupSize() { return get(PGConfig.SERVER.brSquadGroupSize, 4); }
    static double lockSingle() { return get(PGConfig.SERVER.brAiLockSingle, 6.0); }
    static double lockWindow() { return get(PGConfig.SERVER.brAiLockWindow, 8.0); }
    static double lockHealthRatio() { return get(PGConfig.SERVER.brAiLockHealth, 0.5); }
    static int lockCooldownTicks() { return get(PGConfig.SERVER.brAiLockCooldown, 60); }
    static double retreatRatio() { return get(PGConfig.SERVER.brAiRetreatRatio, 0.45); }
    static double pressRatio() { return get(PGConfig.SERVER.brAiPressRatio, 0.65); }
    static boolean playbook() { return get(PGConfig.SERVER.brAiPlaybook, true); }
    static boolean discipline() { return get(PGConfig.SERVER.brAiDiscipline, true); }
    static int disciplineStage() { return get(PGConfig.SERVER.brAiDisciplineStage, 4); }
    static double disciplineRadius() { return get(PGConfig.SERVER.brAiDisciplineRadius, 65.0); }
    static double disciplineRange() { return get(PGConfig.SERVER.brAiDisciplineRange, 35.0); }
}
