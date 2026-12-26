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

    static boolean microEnabled() { return get(PGConfig.SERVER.brAiEnableMicro, true); }
    static boolean cqcEnabled() { return get(PGConfig.SERVER.brAiEnableCqc, true); }
    static boolean coverRoute() { return get(PGConfig.SERVER.brAiCoverRoute, true); }
    /** 依強度（0 弱～3 惡夢）取繞路上限比例；boost＝上提一級。 */
    static double coverRouteCap(int tier, boolean boost) {
        int t = Math.min(3, tier + (boost ? 1 : 0));
        int pct = switch (t) {
            case 0 -> get(PGConfig.SERVER.brAiCoverWeak, 15);
            case 1 -> get(PGConfig.SERVER.brAiCoverMedium, 35);
            case 2 -> get(PGConfig.SERVER.brAiCoverStrong, 50);
            default -> get(PGConfig.SERVER.brAiCoverNightmare, 60);
        };
        return Math.min(60, pct) / 100.0;
    }
    static boolean logIdle() { return get(PGConfig.SERVER.brAiLogIdle, false); }

    static boolean logTacticFlip() { return get(PGConfig.SERVER.brAiLogTacticFlip, false); }
    static boolean safeReviveEnabled() { return get(PGConfig.SERVER.brAiEnableSafeRevive, true); }

    // 小隊戰術與共享敵情
    static double advantageHealth() { return get(PGConfig.SERVER.brAiAdvantageHealth, 0.55); }
    static double advantageHearRange() { return get(PGConfig.SERVER.brAiAdvantageRange, 25.0); }
    static int advantageTicks() { return get(PGConfig.SERVER.brAiAdvantageTicks, 100); }
    static int roleTicks() { return get(PGConfig.SERVER.brAiRoleTicks, 100); }
    static double spacingDistance() { return get(PGConfig.SERVER.brAiSpacing, 3.5); }
    static int intelMemoryTicks() { return get(PGConfig.SERVER.brAiIntelMemory, 360); }
    static double intelDecay() { return get(PGConfig.SERVER.brAiIntelDecay, 0.055); }
    static double intelMinConfidence() { return get(PGConfig.SERVER.brAiIntelMinConfidence, 0.25); }
    static double coverThreatConfidence() { return get(PGConfig.SERVER.brAiCoverConfidence, 0.5); }

    // 救援
    static double reviveThreatRange() { return get(PGConfig.SERVER.brAiReviveThreatRange, 45.0); }
    static double reviveCoverRadius() { return get(PGConfig.SERVER.brAiReviveCoverRadius, 3.5); }
    static double reviveCloseThreat() { return get(PGConfig.SERVER.brAiReviveCloseThreat, 18.0); }
    static double reviveSmokeOffset() { return get(PGConfig.SERVER.brAiReviveSmokeOffset, 1.5); }
    static double reviveSmokeCenterRatio() { return get(PGConfig.SERVER.brAiSmokeCenterRatio, 0.75); }
    static double reviveSmokeRadiusRatio() { return get(PGConfig.SERVER.brAiSmokeRadiusRatio, 0.85); }
    static int reviveSmokeMinTicks() { return get(PGConfig.SERVER.brAiSmokeMinTicks, 100); }
    static int reviveSmokeExpandTicks() { return get(PGConfig.SERVER.brAiSmokeExpandTicks, 10); }
    static double pathExposedLimit() { return get(PGConfig.SERVER.brAiPathExposed, 4.0); }
    static int abortSmokeTicks() { return get(PGConfig.SERVER.brAiAbortSmoke, 30); }
    static int emergencyBleedTicks() { return get(PGConfig.SERVER.brAiEmergencyBleed, 100); }
    static double lightThrowRange() { return get(PGConfig.SERVER.brAiLightThrowRange, 12.0); }
    static double coverDownedHeight() { return get(PGConfig.SERVER.brAiCoverDownedHeight, 0.6); }
    static int reviveOverwatch() { return get(PGConfig.SERVER.brAiReviveOverwatch, 2); }
    static double forbiddenRadius() { return get(PGConfig.SERVER.brAiForbiddenRadius, 12.0); }
    static int forbiddenTicks() { return get(PGConfig.SERVER.brAiForbiddenSeconds, 15) * 20; }
    static double forbiddenReleaseRange() { return get(PGConfig.SERVER.brAiForbiddenRelease, 40.0); }
    static boolean autoExportStats() { return get(PGConfig.SERVER.brAiAutoExportStats, true); }

    /** 分析儀切換開關：寫回伺服器設定檔。 */
    static void setToggles(boolean micro, boolean cqc, boolean safeRevive) {
        try {
            PGConfig c = PGConfig.SERVER;
            c.brAiEnableMicro.set(micro);
            c.brAiEnableCqc.set(cqc);
            c.brAiEnableSafeRevive.set(safeRevive);
            c.brAiEnableSafeRevive.save();
        } catch (IllegalStateException ignored) {
            // 設定還沒載入：不處理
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
    static double dropExclusive() { return get(PGConfig.SERVER.brAiDropExclusive, 160.0); }
    static double dropLateralMin() { return get(PGConfig.SERVER.brAiDropLateralMin, 60.0); }
    static double dropLateralMax() { return get(PGConfig.SERVER.brAiDropLateralMax, 140.0); }
    static double dropMaxDistance() { return get(PGConfig.SERVER.brAiDropMaxDistance, 180.0); }
    static double dropDiveDistance() { return get(PGConfig.SERVER.brAiDropDive, 25.0); }
    static int dropSpacing() { return get(PGConfig.SERVER.brAiDropSpacing, 35); }
    static int indoorExitRadius() { return get(PGConfig.SERVER.brAiExitRadius, 28); }
    static int indoorExitUp() { return get(PGConfig.SERVER.brAiExitUp, 14); }
    static int indoorExitNodes() { return get(PGConfig.SERVER.brAiExitNodes, 8000); }
    static int deadEndTicks() { return get(PGConfig.SERVER.brAiDeadEndTicks, 100); }
    static int bigSquad() { return get(PGConfig.SERVER.brSquadBigSize, 4); }
    static int groupSize() { return get(PGConfig.SERVER.brSquadGroupSize, 4); }
    static double zoneSingle() { return get(PGConfig.SERVER.brAiZoneSingle, 25.0); }
    static double zoneWindow() { return get(PGConfig.SERVER.brAiZoneWindow, 30.0); }
    static double zoneHealth() { return get(PGConfig.SERVER.brAiZoneHealth, 50.0); }
    static double retreatHealth() { return get(PGConfig.SERVER.brAiRetreatHealth, 45.0); }
    static double pressHealth() { return get(PGConfig.SERVER.brAiPressHealth, 70.0); }
    static double loudError() { return get(PGConfig.SERVER.brAiLoudError, 6.0); }
    static double loudRadius() { return get(PGConfig.SERVER.brAiLoudRadius, 12.0); }
    static double silencedError() { return get(PGConfig.SERVER.brAiSilencedError, 14.0); }
    static double silencedRadius() { return get(PGConfig.SERVER.brAiSilencedRadius, 22.0); }
    static int zoneTicks() { return get(PGConfig.SERVER.brAiZoneSeconds, 8) * 20; }
    static int lockCooldownTicks() { return get(PGConfig.SERVER.brAiLockCooldown, 60); }
    static boolean playbook() { return get(PGConfig.SERVER.brAiPlaybook, true); }
    static int lockTicks() { return get(PGConfig.SERVER.brAiStateLock, 35); }
    static double emergencyHit() { return get(PGConfig.SERVER.brAiEmergencyHit, 25.0); }
    static double retreatRatio() { return get(PGConfig.SERVER.brAiRetreatRatio, 0.45); }
    static double pushRatio() { return get(PGConfig.SERVER.brAiPushRatio, 0.70); }
    static int fakeRetreatWeight() { return get(PGConfig.SERVER.brAiFakeRetreatWeight, 3); }
    static int smokeDivertWeight() { return get(PGConfig.SERVER.brAiSmokeDivertWeight, 3); }
    static int altCoverWeight() { return get(PGConfig.SERVER.brAiAltCoverWeight, 4); }
    static int peekSwapTicks() { return get(PGConfig.SERVER.brAiPeekSwapTicks, 70); }
    static int peekBurstTicks() { return get(PGConfig.SERVER.brAiPeekBurstTicks, 24); }
    static double coverCrouchHeight() { return get(PGConfig.SERVER.brAiCoverCrouchHeight, 1.27); }
    static int rayBudget() { return get(PGConfig.SERVER.brAiRayBudget, 12); }
    static int searchCacheTicks() { return get(PGConfig.SERVER.brAiSearchCache, 10); }
    static double coverFanOffset() { return get(PGConfig.SERVER.brAiFanOffset, 1.2); }
    static double coverInsetDepth() { return get(PGConfig.SERVER.brAiCoverInset, 0.55); }
    static double coverArriveRadius() { return get(PGConfig.SERVER.brAiCoverArrive, 0.75); }
    static int healTimeoutTicks() { return get(PGConfig.SERVER.brAiHealTimeout, 50); }
    static double healSafeDistance() { return get(PGConfig.SERVER.brAiHealSafeDistance, 18.0); }
    static double healBreachRange() { return get(PGConfig.SERVER.brAiHealBreach, 6.5); }
    static double cqcRange() { return get(PGConfig.SERVER.brAiCqcRange, 8.0); }
    static double cqcFlankAngle() { return get(PGConfig.SERVER.brAiCqcFlankAngle, 90.0); }
    static int cqcCooldown() { return get(PGConfig.SERVER.brAiCqcCooldown, 10); }
    static int cqcMemoryTicks() { return get(PGConfig.SERVER.brAiCqcMemory, 30); }
    static double cqcSwitchMargin() { return get(PGConfig.SERVER.brAiCqcSwitchMargin, 2.0); }
    static double crossfireAngle() { return get(PGConfig.SERVER.brAiCrossfireAngle, 30.0); }
    static double longBurstRange() { return get(PGConfig.SERVER.brAiLongBurstRange, 35.0); }
    static int verticalWeight() { return get(PGConfig.SERVER.brAiVerticalWeight, 4); }
    static int breachWeight() { return get(PGConfig.SERVER.brAiBreachWeight, 5); }
    static int smokeWallWeight() { return get(PGConfig.SERVER.brAiSmokeWallWeight, 4); }
    static double jiggleChance() { return get(PGConfig.SERVER.brAiJiggleChance, 0.35); }
    static double closeArcRange() { return get(PGConfig.SERVER.brAiCloseArcRange, 8.0); }
    static double reloadSwapRange() { return get(PGConfig.SERVER.brAiReloadSwapRange, 15.0); }
    static double longGunRange() { return get(PGConfig.SERVER.brAiLongGunRange, 32.0); }
    static double shortGunRange() { return get(PGConfig.SERVER.brAiShortGunRange, 22.0); }
    static boolean discipline() { return get(PGConfig.SERVER.brAiDiscipline, true); }
    static int disciplineStage() { return get(PGConfig.SERVER.brAiDisciplineStage, 4); }
    static double disciplineRadius() { return get(PGConfig.SERVER.brAiDisciplineRadius, 65.0); }
    static double disciplineRange() { return get(PGConfig.SERVER.brAiDisciplineRange, 35.0); }
}
