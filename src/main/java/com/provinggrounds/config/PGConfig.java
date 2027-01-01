package com.provinggrounds.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * 檔案: PGConfig.java
 * 目的: 伺服器端設定（world/serverconfig/provinggrounds-server.toml）。
 *       可透過 /pg reload 熱重載，不需重啟伺服器。
 *       標「占位」的數值是尚未定案的暫定值。
 */
public class PGConfig {

    public static final ForgeConfigSpec SERVER_SPEC;
    public static final PGConfig SERVER;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        SERVER = new PGConfig(builder);
        SERVER_SPEC = builder.build();
    }

    /** 原版疾跑速度（格/秒），用來推算 BR 內的疾跑速度與縮圈速度上限。 */
    public static final double VANILLA_SPRINT_SPEED = 5.612;

    // ── 大廳 ──────────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue lobbyCountdownSeconds;
    public final ForgeConfigSpec.IntValue minPlayersToStart;
    public final ForgeConfigSpec.IntValue forceStartSeconds;
    public final ForgeConfigSpec.DoubleValue endSoundVolume;
    public final ForgeConfigSpec.BooleanValue friendlyFireDefault;

    // ── BR：縮圈 ──────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue brGameDurationSeconds;
    public final ForgeConfigSpec.IntValue brCircleWarnSeconds;
    public final ForgeConfigSpec.DoubleValue brAiKiteHpRatio;
    public final ForgeConfigSpec.IntValue brAiDangerZoneSeconds;
    public final ForgeConfigSpec.BooleanValue brAiCrouchSpam, brAiVelocityLead, brAiCornerPreaim, brAiThirsting, brAiDiscipline;
    public final ForgeConfigSpec.DoubleValue brAiAimJitter, brAiPeekRetreatDamage, brAiCornerRange, brAiThirstThreatRange,
        brAiBaitRange, brAiDisciplineRadius, brAiDisciplineRange;
    public final ForgeConfigSpec.IntValue brAiDisciplineStage;
    public final ForgeConfigSpec.IntValue brAiCorpseLootTicks;
    public final ForgeConfigSpec.DoubleValue brAiViewCore, brAiViewTotal, brAiViewAlertCore, brAiSilencedRange, brAiWhizRadius;
    // AI 跳傘與室內找出口
    public final ForgeConfigSpec.DoubleValue brAiDropExclusive, brAiDropLateralMin, brAiDropLateralMax, brAiDropMaxDistance, brAiDropDive;
    public final ForgeConfigSpec.IntValue brAiDropSpacing, brAiExitRadius, brAiExitUp, brAiExitNodes, brAiDeadEndTicks;
    public final ForgeConfigSpec.BooleanValue brAiPlaybook;
    public final ForgeConfigSpec.DoubleValue brAiZoneSingle, brAiZoneWindow, brAiZoneHealth, brAiRetreatHealth, brAiPressHealth,
        brAiLoudError, brAiLoudRadius, brAiSilencedError, brAiSilencedRadius;
    public final ForgeConfigSpec.IntValue brAiZoneSeconds;
    public final ForgeConfigSpec.IntValue brAiLockCooldown;
    public final ForgeConfigSpec.BooleanValue brAiEnableMicro, brAiEnableCqc, brAiEnableSafeRevive, brAiAutoExportStats, brAiLogTacticFlip, brAiLogIdle, brAiCoverRoute;
    public final ForgeConfigSpec.IntValue brAiCoverWeak, brAiCoverMedium, brAiCoverStrong, brAiCoverNightmare;
    public final ForgeConfigSpec.IntValue brAiStateLock, brAiFakeRetreatWeight, brAiSmokeDivertWeight, brAiAltCoverWeight,
        brAiPeekSwapTicks, brAiPeekBurstTicks, brAiVerticalWeight, brAiBreachWeight, brAiSmokeWallWeight;
    public final ForgeConfigSpec.IntValue brAiRayBudget, brAiSearchCache, brAiHealTimeout, brAiCqcCooldown, brAiCqcMemory;
    // 救援、小隊敵情與小隊戰術
    public final ForgeConfigSpec.DoubleValue brAiReviveThreatRange, brAiReviveCoverRadius, brAiReviveCloseThreat, brAiReviveSmokeOffset,
        brAiForbiddenRadius, brAiForbiddenRelease, brAiSmokeRadiusRatio, brAiSmokeCenterRatio, brAiLightThrowRange, brAiCoverDownedHeight,
        brAiIntelDecay, brAiIntelMinConfidence, brAiCoverConfidence, brAiAdvantageHealth, brAiAdvantageRange, brAiSpacing, brAiPathExposed;
    public final ForgeConfigSpec.IntValue brAiReviveOverwatch, brAiForbiddenSeconds, brAiSmokeMinTicks, brAiSmokeExpandTicks,
        brAiIntelMemory, brAiAdvantageTicks, brAiRoleTicks, brAiAbortSmoke, brAiEmergencyBleed;
    public final ForgeConfigSpec.DoubleValue brAiCoverCrouchHeight, brAiFanOffset, brAiCoverInset, brAiCoverArrive,
        brAiHealSafeDistance, brAiHealBreach, brAiCqcRange, brAiCqcFlankAngle, brAiCqcSwitchMargin;
    public final ForgeConfigSpec.DoubleValue brAiEmergencyHit, brAiRetreatRatio, brAiPushRatio, brAiCrossfireAngle, brAiLongBurstRange;
    public final ForgeConfigSpec.DoubleValue brAiJiggleChance, brAiCloseArcRange, brAiReloadSwapRange, brAiLongGunRange, brAiShortGunRange;
    public final ForgeConfigSpec.IntValue preloadChunksPerTick, boardPerTick;
    public final ForgeConfigSpec.IntValue airdropAi2, airdropSurv, airdropAmmoMin, airdropAmmoMax;
    public final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> airdropScopes;
    public final ForgeConfigSpec.DoubleValue dmrDamageMultiplier, dmrHeadMultiplier, boltHeadMultiplier;
    public final ForgeConfigSpec.IntValue brSquadMaxAi, brSquadBigSize, brSquadGroupSize, glassRestoreSeconds;
    public final ForgeConfigSpec.DoubleValue smokeFuseSeconds, smokeExtraSeconds, smokeExtraRadius;
    public final ForgeConfigSpec.DoubleValue flashRadius, flashFov, flashAspect, flashEdge;
    public final ForgeConfigSpec.IntValue flashBlindMax, flashBlindMin, flashTinnitusExtra;
    public final ForgeConfigSpec.DoubleValue brFastSpeed, brStandardSpeed, brSlowSpeed;
    public final ForgeConfigSpec.IntValue brFastFirstWait, brStandardFirstWait, brSlowFirstWait;
    public final ForgeConfigSpec.IntValue brFastFinalHold, brStandardFinalHold, brSlowFinalHold, brCustomFinalHold;
    public final ForgeConfigSpec.ConfigValue<List<? extends Double>> brFastRatios;
    public final ForgeConfigSpec.ConfigValue<List<? extends Double>> brStandardRatios;
    public final ForgeConfigSpec.ConfigValue<List<? extends Double>> brSlowRatios;
    public final ForgeConfigSpec.IntValue brFastInterval;
    public final ForgeConfigSpec.IntValue brStandardInterval;
    public final ForgeConfigSpec.IntValue brSlowInterval;
    public final ForgeConfigSpec.DoubleValue brDamageBase;
    public final ForgeConfigSpec.DoubleValue brDamagePerStage;

    // ── BR：飛機與跳傘 ─────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue brPlaneHeight;
    public final ForgeConfigSpec.DoubleValue brPlaneSpeed;
    public final ForgeConfigSpec.IntValue boardLockSeconds;
    public final ForgeConfigSpec.IntValue jumpInvisibleSeconds;
    // 跳傘（計畫書 B1）
    public final ForgeConfigSpec.DoubleValue skydiveAutoChuteHeight, chuteSink, chuteHorizontal, glidePitchUpMax, chuteDrift, glideMaxSpeed, glideMaxHorizontal;
    public final ForgeConfigSpec.BooleanValue hotbarRulesEnabled;
    public final ForgeConfigSpec.DoubleValue wheelHoldSeconds;
    public final ForgeConfigSpec.BooleanValue uiWalkAllowed;
    public final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> randomMelee;
    public final ForgeConfigSpec.DoubleValue mvpKill, mvpAssist, mvpDamagePerPoint, mvpRevive, mvpAltar, mvpWinBonus;
    public final ForgeConfigSpec.DoubleValue adminTextDeleteRange, adminSpawnViewRange;
    public final ForgeConfigSpec.IntValue adminTextUndoMax;
    public final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> respawnKitItems;

    // ── BR：移動 ──────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.DoubleValue brSpeedMultiplier, brMeleeSpeedMultiplier;
    public final ForgeConfigSpec.IntValue brExplosionBlockDamage;
    /** 大逃殺開局的天色：0 白天、1 晚霞、2 晚上（競技玩法每場隨機，不吃這個設定）。 */
    public final ForgeConfigSpec.IntValue brTimeOfDay;
    public final ForgeConfigSpec.IntValue brCustomStages, brCustomInterval, brCustomFirstWait, brCustomFinal;
    public final ForgeConfigSpec.DoubleValue brCustomSpeed;
    public final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> meleeDrawTicks;
    public final ForgeConfigSpec.IntValue meleeDrawTicksDefault;
    public final ForgeConfigSpec.DoubleValue brJumpHeight;

    // ── BR：戰利品 ────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.DoubleValue lootSpawnChance;
    public final ForgeConfigSpec.IntValue lootWeightLow;
    public final ForgeConfigSpec.IntValue lootWeightMid;
    public final ForgeConfigSpec.IntValue lootWeightHigh;
    public final ForgeConfigSpec.BooleanValue hotZonesEnabled;
    public final ForgeConfigSpec.BooleanValue hotZonesHandmade;
    public final ForgeConfigSpec.DoubleValue hotSpawnMultiplier;
    public final ForgeConfigSpec.DoubleValue hotSpawnMultiplierDense;
    public final ForgeConfigSpec.DoubleValue hotPointMultiplier;
    public final ForgeConfigSpec.DoubleValue hotHighWeightMultiplier;
    public final ForgeConfigSpec.DoubleValue wastelandSpawnMultiplier;
    public final ForgeConfigSpec.IntValue lootPointsPerTick;

    // BR 空投
    public final ForgeConfigSpec.DoubleValue brAirdropTwoChance;
    public final ForgeConfigSpec.IntValue brAirdropMinGapSeconds;
    public final ForgeConfigSpec.DoubleValue brAirdropPhaseChance, brAirdropPhaseStep;
    public final ForgeConfigSpec.DoubleValue brAirdropRadiusFactor;
    public final ForgeConfigSpec.IntValue brAirdropHeight;
    public final ForgeConfigSpec.DoubleValue brAirdropFallSpeed;

    // BR 倒地 / 扶起
    public enum DownedStyle { CRAWL, SIT }
    public final ForgeConfigSpec.EnumValue<DownedStyle> brDownedStyle;
    public final ForgeConfigSpec.DoubleValue brBleedPerSecond;
    public final ForgeConfigSpec.DoubleValue brDownedHealth;
    public final ForgeConfigSpec.DoubleValue brDownedSpeedPenalty;
    public final ForgeConfigSpec.IntValue brReviveSeconds;
    public final ForgeConfigSpec.DoubleValue brReviveRange;
    public final ForgeConfigSpec.DoubleValue brReviveHealth;
    public final ForgeConfigSpec.DoubleValue brMaxHealth;
    public final ForgeConfigSpec.BooleanValue brNaturalRegen;

    // ── BR：地圖環境危害（焦土廢城毒水、腐蝕之地酸雨、赤砂帝國流沙）──────────────────
    public final ForgeConfigSpec.BooleanValue hazardsEnabled;
    public final ForgeConfigSpec.DoubleValue hazardToxicWaterDamage, hazardAcidRainDamage;
    public final ForgeConfigSpec.IntValue hazardAcidFirstDelay, hazardAcidIntervalMin, hazardAcidIntervalMax, hazardAcidDuration, hazardAcidWarning;
    public final ForgeConfigSpec.IntValue hazardQuicksandSlowLevel;
    public final ForgeConfigSpec.DoubleValue hazardBlizzardDamage;
    public final ForgeConfigSpec.IntValue hazardBlizzardFirstDelay, hazardBlizzardIntervalMin, hazardBlizzardIntervalMax, hazardBlizzardDuration, hazardBlizzardWarning, hazardBlizzardSlowLevel;
    public final ForgeConfigSpec.IntValue hazardBellCount, hazardBellGlowSeconds;
    public final ForgeConfigSpec.IntValue castleCloseSeconds, castleCooldownSeconds;
    public final ForgeConfigSpec.DoubleValue castleClosedChance;
    public final ForgeConfigSpec.IntValue cargoFirstDelay, cargoIntervalSeconds, cargoSailSeconds, cargoStaySeconds, cargoContainers;
    public final ForgeConfigSpec.IntValue balloonStations, balloonRiseSeconds, balloonHeight, balloonRange, balloonExposeSeconds, balloonCooldownSeconds;
    public final ForgeConfigSpec.DoubleValue balloonHealth;

    // BR 復活牌 / 祭壇
    public final ForgeConfigSpec.IntValue brCardGroundSeconds;
    public final ForgeConfigSpec.IntValue brAltarCooldownSeconds;
    public final ForgeConfigSpec.IntValue brAltarActivateSeconds;
    public final ForgeConfigSpec.DoubleValue brAltarRange;
    public final ForgeConfigSpec.IntValue brAltarRespawnHeight;

    // ── 等級 / XP ─────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue xpWin;
    public final ForgeConfigSpec.IntValue xpKill;
    public final ForgeConfigSpec.IntValue xpAssist;
    public final ForgeConfigSpec.DoubleValue xpCompetitiveMultiplier;
    /** 團隊死鬥、佔點的對局經驗（結算時一次發；競技再乘 xpCompetitiveMultiplier）。 */
    public final ForgeConfigSpec.IntValue xpArenaKill, xpArenaAssist, xpArenaWin, xpArenaDraw;
    public final ForgeConfigSpec.IntValue levelBaseXp;
    public final ForgeConfigSpec.IntValue levelStepXp, levelGrowXp;

    // ── TDM ──────────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue tdmKillsToWin;
    public final ForgeConfigSpec.IntValue tdmTimeLimitSeconds;

    // ── DOM ──────────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue domScoreToWin;
    public final ForgeConfigSpec.IntValue domCaptureTimeSeconds;

    // ── GK ──────────────────────────────────────────────────────────────────
    public final ForgeConfigSpec.IntValue gkRoundTimeSeconds;

    // ── 彈藥分類（所有模式通用） ─────────────────────────────────────────────────
    public final ForgeConfigSpec.BooleanValue ammoEnabled;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> ammoLight, ammoMedium, ammoHeavy, ammoShotgun, ammoHeavyWeapon;

    // ── 中彈效果（所有模式通用） ─────────────────────────────────────────────────
    public final ForgeConfigSpec.BooleanValue bulletKnockback, attackKnockback;
    public final ForgeConfigSpec.BooleanValue bulletHurtShake;

    // ── 趴下（所有模式通用） ─────────────────────────────────────────────────────
    public final ForgeConfigSpec.BooleanValue proneEnabled;
    public final ForgeConfigSpec.DoubleValue proneCooldownSeconds;

    // ── 移動方式與腳步聲（所有模式通用） ─────────────────────────────────────
    public final ForgeConfigSpec.BooleanValue autoSprint;
    public final ForgeConfigSpec.DoubleValue spotRange, spotRangeCrouch, spotRangeProne, spotAngle, spotCloseRange, spotCloseAngle;
    public final ForgeConfigSpec.IntValue spotDelayTicks;
    public final ForgeConfigSpec.BooleanValue preciseHitbox;
    public final ForgeConfigSpec.DoubleValue hitboxTolerance;
    public final ForgeConfigSpec.DoubleValue elevatorSpeed, elevatorStopSeconds;
    public final ForgeConfigSpec.DoubleValue quietWalkSpeed, stepVolumeSprint, stepVolumeWalk, stepVolumeQuiet, stepMaterialContrast;

    // ── 防彈（所有模式通用） ───────────────────────────────────────────────────
    public final ForgeConfigSpec.DoubleValue armorDurabilityMultiplier;
    /** 特殊物品的設定（[special] 區段）。 */
    public final com.provinggrounds.special.SpecialConfig special;
    public final ForgeConfigSpec.BooleanValue bulletproofEnabled;
    public final ForgeConfigSpec.BooleanValue bulletproofHeadBodySplit;
    public final ForgeConfigSpec.DoubleValue bulletproofLeather;
    public final ForgeConfigSpec.DoubleValue bulletproofChainmail;
    public final ForgeConfigSpec.DoubleValue bulletproofIron;
    public final ForgeConfigSpec.DoubleValue bulletproofGold;
    public final ForgeConfigSpec.DoubleValue bulletproofDiamond;
    public final ForgeConfigSpec.DoubleValue bulletproofNetherite;
    public final ForgeConfigSpec.DoubleValue bulletproofTurtle;

    // ── 槍械平衡（所有模式通用，GunBalance） ─────────────────────────────────
    public final ForgeConfigSpec.BooleanValue gunBalanceEnabled, gunDistanceFalloff;
    public final ForgeConfigSpec.DoubleValue meleeReach, meleeLightDamage, meleeHeavyDamage, meleeBackstabMultiplier;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> venueList;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> blockBreakCategories, blockBreakOverrides;
    public final ForgeConfigSpec.DoubleValue blockMeleeDamageRatio;
    public final ForgeConfigSpec.DoubleValue venueMaxHealth;
    public final ForgeConfigSpec.ConfigValue<String> venueAmmoBox;
    public final ForgeConfigSpec.BooleanValue venueSpecialDrops;
    public final ForgeConfigSpec.IntValue venueArmor;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> weaponModeThrowables;
    public final ForgeConfigSpec.DoubleValue rifleTtk, smgTtk, mgTtk, autoTtk, pistolTtk, shotgunShotDamage, sniperHeadMultiplier;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> pistolShots;
    public final ForgeConfigSpec.DoubleValue cz75HipSpread, cz75AimSpread;
    public final ForgeConfigSpec.DoubleValue medicalSoundRange, throwableSoundRange, dropSoundRange;
    public final ForgeConfigSpec.IntValue sniperBodyShots, sniperBoltRpm;
    public final ForgeConfigSpec.DoubleValue rifleFalloffStart, rifleFalloffEnd, rifleFalloffMin;
    public final ForgeConfigSpec.DoubleValue smgFalloffStart, smgFalloffEnd, smgFalloffMin;
    public final ForgeConfigSpec.DoubleValue shotgunFalloffStart, shotgunFalloffEnd, shotgunFalloffMin;
    public final ForgeConfigSpec.DoubleValue pistolFalloffStart, pistolFalloffEnd, pistolFalloffMin;
    public final ForgeConfigSpec.DoubleValue mgFalloffStart, mgFalloffEnd, mgFalloffMin;
    public final ForgeConfigSpec.BooleanValue bulletIgnoresVanillaArmor;
    public final com.provinggrounds.modes.arena.ArenaConfig arena; // 團隊死鬥／佔點／槍王之王

    private PGConfig(ForgeConfigSpec.Builder builder) {
        builder.push("lobby");
        uiWalkAllowed = builder.comment("是否允許玩家開著介面（物品欄、箱子、地圖…）時用移動鍵走動（預設允許）。設成 false 是緊急關閉：所有玩家都不能（不管各自的客戶端設定）。",
                "（原本的鍵 ui_walk_allowed 預設關閉、已停用；改名是為了讓舊設定檔自動換成新的預設值）")
            .define("ui_walk_allowed_v2", true);
        lobbyCountdownSeconds = builder.comment("（計畫書 7 A3 起不再使用：大逃殺開局後固定 10 秒倒數登機）")
            .defineInRange("countdown_seconds", 10, 5, 300);
        forceStartSeconds = builder.comment("管理員按「強制開始」後，全體提示並倒數的秒數")
            .defineInRange("force_start_seconds", 10, 1, 60);
        endSoundVolume = builder.comment("遊戲結束音效的音量（1.0 = 原本音量，0.5 = 一半）")
            .defineInRange("end_sound_volume", 0.5, 0.0, 1.0);
        minPlayersToStart = builder.comment("最少開始人數（1 = 方便單人測試）")
            .defineInRange("min_players", 1, 1, 100);
        friendlyFireDefault = builder.comment("所有模式的友軍誤傷預設值（只影響槍械子彈；投擲物與爆炸物永遠強制有友軍傷害與自傷；大廳可切換）")
            .define("friendly_fire_v1", false);
        builder.pop();

        builder.push("battle_royale");

        builder.push("circle");
        brGameDurationSeconds = builder.comment("BR 最長局時（秒）。目前未使用，保留給之後的超時規則")
            .defineInRange("game_duration_seconds", 600, 60, 3600);
        brCircleWarnSeconds = builder.comment("縮圈開始前幾秒發出預警")
            .defineInRange("circle_warn_seconds", 30, 5, 120);
        // 縮圈：每種模式各自設定（2026-11-23：快速約 5 分、標準約 12 分、慢速約 20 分；鍵名 _v3，舊設定檔的數值不會蓋掉新預設）
        // 管理員也可以在遊戲裡用 /pg circle 指令查看、修改（會寫回這個設定檔）
        brFastRatios = builder.comment("快速方案：各階段半徑 ÷ 地圖半徑（最後一個是 0 = 最終圈縮到一個點）")
            .defineList("fast_ratios_v4", List.of(0.52, 0.24, 0.09, 0.0), PGConfig::isRatio);
        brFastInterval = builder.comment("快速方案：每階段的等待時間與最短縮圈時間（秒）")
            .defineInRange("fast_interval_seconds_v3", 30, 5, 600);
        brFastSpeed = builder.comment("快速方案：圈移動速度上限 = BR 疾跑速度 × 此倍率（1.0 以下都追不上全速疾跑的玩家）")
            .defineInRange("fast_speed_factor_v3", 0.95, 0.1, 2.0);
        brFastFirstWait = builder.comment("快速方案：開場第一次縮圈前額外多等幾秒")
            .defineInRange("fast_first_wait_seconds_v3", 45, 0, 600);
        brStandardRatios = builder.comment("標準方案：各階段半徑 ÷ 地圖半徑")
            .defineList("standard_ratios_v4", List.of(0.62, 0.36, 0.18, 0.07, 0.0), PGConfig::isRatio);
        brStandardInterval = builder.comment("標準方案：每階段的等待時間與最短縮圈時間（秒）")
            .defineInRange("standard_interval_seconds_v3", 75, 5, 600);
        brStandardSpeed = builder.comment("標準方案：圈移動速度上限 = BR 疾跑速度 × 此倍率")
            .defineInRange("standard_speed_factor_v3", 0.6, 0.1, 2.0);
        brStandardFirstWait = builder.comment("標準方案：開場第一次縮圈前額外多等幾秒")
            .defineInRange("standard_first_wait_seconds_v3", 90, 0, 600);
        brSlowRatios = builder.comment("慢速方案：各階段半徑 ÷ 地圖半徑")
            .defineList("slow_ratios_v4", List.of(0.72, 0.50, 0.32, 0.17, 0.07, 0.0), PGConfig::isRatio);
        brSlowInterval = builder.comment("慢速方案：每階段的等待時間與最短縮圈時間（秒）")
            .defineInRange("slow_interval_seconds_v3", 112, 5, 600);
        brSlowSpeed = builder.comment("慢速方案：圈移動速度上限 = BR 疾跑速度 × 此倍率")
            .defineInRange("slow_speed_factor_v3", 0.5, 0.1, 2.0);
        brSlowFirstWait = builder.comment("慢速方案：開場第一次縮圈前額外多等幾秒")
            .defineInRange("slow_first_wait_seconds_v3", 90, 0, 600);
        // 自訂方案（計畫書 6 D2）：管理員在大廳選「自訂」後可以直接調整
        brCustomStages = builder.comment("自訂方案：縮圈階段數").defineInRange("custom_stages_v1", 4, 2, 8);
        brCustomInterval = builder.comment("自訂方案：每階段的等待時間與最短縮圈時間（秒）").defineInRange("custom_interval_seconds_v1", 90, 15, 600);
        brCustomSpeed = builder.comment("自訂方案：圈移動速度上限 = BR 疾跑速度 × 此倍率").defineInRange("custom_speed_factor_v1", 0.6, 0.1, 2.0);
        brCustomFirstWait = builder.comment("自訂方案：開場第一次縮圈前額外多等幾秒").defineInRange("custom_first_wait_seconds_v1", 60, 0, 600);
        brCustomFinal = builder.comment("自訂方案：最後一圈的半徑 = 地圖半徑的幾 %（0 = 縮到一個點）").defineInRange("custom_final_percent_v1", 0, 0, 50);
        // 決賽圈（計畫書 7 B）：最後一階段縮到半徑 11.5 格後，停留這麼多秒，再縮到 0
        brFastFinalHold = builder.comment("快速方案：決賽圈（半徑 11.5 格）停留幾秒後再縮到 0").defineInRange("fast_final_hold_seconds_v1", 30, 0, 600);
        brStandardFinalHold = builder.comment("標準方案：決賽圈停留秒數").defineInRange("standard_final_hold_seconds_v1", 45, 0, 600);
        brSlowFinalHold = builder.comment("慢速方案：決賽圈停留秒數").defineInRange("slow_final_hold_seconds_v1", 60, 0, 600);
        brCustomFinalHold = builder.comment("自訂方案：決賽圈停留秒數（大廳可調）").defineInRange("custom_final_hold_seconds_v1", 45, 0, 600);
        brDamageBase = builder.comment("圈外傷害基礎值（HP/秒）。BR 最大血量 100：預設第 1~4 階段每秒 1、2.5、4、5.5")
            .defineInRange("damage_base", 1.0, 0.0, 100.0);
        brDamagePerStage = builder.comment("圈外傷害每階段增加量（HP/秒）。傷害 = 基礎 + 每階段 × 階段索引(0 起算)")
            .defineInRange("damage_per_stage", 1.5, 0.0, 100.0);
        builder.pop();

        builder.push("plane");
        brPlaneHeight = builder.comment("飛機飛行高度（Y）。0＝依地圖大小自動（半徑 250 以下 220、400 以上 260、其間 230；極光要塞與山吹城再 +30）；大於 0＝全部地圖固定用這個值")
            .defineInRange("height_v2", 0, 0, 310);
        brPlaneSpeed = builder.comment("飛機速度（格/秒）")
            .defineInRange("speed", 25.0, 5.0, 100.0);
        boardLockSeconds = builder.comment("登機後幾秒內不能跳傘（避免誤觸）")
            .defineInRange("board_lock_seconds", 5, 0, 60);
        jumpInvisibleSeconds = builder.comment("跳出飛機後維持隱形與無敵幾秒")
            .defineInRange("jump_invisible_seconds", 2, 0, 30);
        builder.pop();

        builder.comment("跳傘：空白鍵跳出飛機後用原版鞘翅滑翔；按空白鍵或離地夠近時開傘。開傘後按空白鍵自由落體、再按開傘，可以反覆切換（回不到鞘翅）。").push("skydive");
        skydiveAutoChuteHeight = builder.comment("離地面幾格時自動開傘")
            .defineInRange("auto_chute_height", 50.0, 5.0, 300.0);
        glidePitchUpMax = builder.comment("鞘翅滑翔的物理俯仰角下限（水平線下幾度）。視角不受限，但滑翔計算時視線抬得再高也只當成這個角度（30 = 最多算到水平線下 30 度，拉不高；0 = 可算到水平；90 = 一律垂直往下）")
            .defineInRange("glide_physics_min_down_v1", 30.0, 0.0, 90.0);
        glideMaxHorizontal = builder.comment("大逃殺鞘翅滑翔的水平速度上限（格/秒）。垂直速度不受此限（仍受 glide_max_speed_v1 總速限制），讓玩家想去哪區就得在附近跳傘")
            .defineInRange("glide_max_horizontal_v1", 35.0, 5.0, 200.0);
        glideMaxSpeed = builder.comment("大逃殺鞘翅滑翔的最高飛行速度（格/秒）。原版俯衝極速約 78.4，預設 73.4（降低 5）")
            .defineInRange("glide_max_speed_v1", 73.4, 10.0, 200.0);
        chuteSink = builder.comment("開傘後的下降速度（格/秒）")
            .defineInRange("chute_sink", 5.0, 0.5, 50.0);
        chuteHorizontal = builder.comment("開傘後用移動鍵操控的最大水平速度（格/秒）")
            .defineInRange("chute_horizontal", 12.0, 0.0, 50.0);
        chuteDrift = builder.comment("開傘後不按方向鍵時，自動往面向的方向前進的速度（格/秒；按後退可以抵銷）")
            .defineInRange("chute_drift", 4.0, 0.0, 50.0);
        builder.pop();

        builder.comment("旁人聽得到的動作聲音（使用者本人聽原本的聲音）").push("action_sounds");
        medicalSoundRange = builder.comment("使用醫療用品的聲音傳多遠（格）；0 = 別人聽不到").defineInRange("medical_range_v1", 12.0, 0.0, 64.0);
        throwableSoundRange = builder.comment("投擲物預備（拉插銷）的聲音傳多遠（格）；0 = 別人聽不到").defineInRange("throwable_range_v1", 16.0, 0.0, 64.0);
        dropSoundRange = builder.comment("丟棄物品的聲音傳多遠（格，所有模式；有方向感、音調偏高不用重低音，AI 也聽得到）；0 = 沒有聲音").defineInRange("drop_range_v1", 16.0, 0.0, 48.0);
        builder.pop();


        builder.comment("快捷欄規則：第 1、2 格大型槍，第 3 格手槍，第 4 格補品，第 5 格投擲物（只對 BR 進行中的參賽者生效）。").push("hotbar");
        hotbarRulesEnabled = builder.comment("是否啟用快捷欄規則")
            .define("hotbar_rules_enabled", true);
        wheelHoldSeconds = builder.comment("長按快捷欄 4、5 開啟補品／投擲物輪盤的門檻（秒），短按維持原版選格")
            .defineInRange("wheel_hold_seconds", 0.25, 0.05, 2.0);
        randomMelee = builder.comment("開局時沒有自己帶近戰武器的玩家，從這個清單隨機給一把（放第 3 格）。格式同 /give：物品ID{NBT}",
                "預設：lrtactical 的 3 把與 CS2 刀具包的 10 把")
            .defineListAllowEmpty("random_melee", java.util.List.of(
                "lrtactical:melee{MeleeWeaponId:\"lrtactical:dagger\"}", "lrtactical:melee{MeleeWeaponId:\"lrtactical:karambit\"}",
                "lrtactical:melee{MeleeWeaponId:\"lrtactical:baseball_bat\"}", "lrtactical:melee{MeleeWeaponId:\"cs2_wt:bayonet\"}",
                "lrtactical:melee{MeleeWeaponId:\"cs2_wt:butterfly\"}", "lrtactical:melee{MeleeWeaponId:\"cs2_wt:css\"}",
                "lrtactical:melee{MeleeWeaponId:\"cs2_wt:karambit\"}", "lrtactical:melee{MeleeWeaponId:\"cs2_wt:m9\"}",
                "lrtactical:melee{MeleeWeaponId:\"cs2_wt:push\"}", "lrtactical:melee{MeleeWeaponId:\"cs2_wt:skeleton\"}",
                "lrtactical:melee{MeleeWeaponId:\"cs2_wt:stiletto\"}", "lrtactical:melee{MeleeWeaponId:\"cs2_wt:tactical\"}",
                "lrtactical:melee{MeleeWeaponId:\"cs2_wt:talon\"}"), o -> o instanceof String);
        builder.pop();

        builder.comment("背包：每級解鎖一整列：一級最下列（9 格）、二級加中間列（18 格）、三級加最上列（27 格）（沒有背包 = 全鎖，只對 BR 參賽者生效）。").push("backpack");
        builder.pop();

        builder.comment("本場數據：MVP 分數 = 擊殺×kill ＋ 助攻×assist ＋ 傷害÷damage_per_point ＋ 扶起×revive ＋ 祭壇復活×altar ＋（獲勝 ＋ win_bonus）").push("result");
        mvpKill = builder.defineInRange("mvp_kill", 3.0, 0.0, 100.0);
        mvpAssist = builder.defineInRange("mvp_assist", 1.5, 0.0, 100.0);
        mvpDamagePerPoint = builder.comment("每多少傷害算 1 分").defineInRange("mvp_damage_per_point", 100.0, 1.0, 100000.0);
        mvpRevive = builder.defineInRange("mvp_revive", 2.0, 0.0, 100.0);
        mvpAltar = builder.defineInRange("mvp_altar", 3.0, 0.0, 100.0);
        mvpWinBonus = builder.defineInRange("mvp_win_bonus", 5.0, 0.0, 100.0);
        builder.pop();

        builder.comment("祭壇復活落地後發的物品（皮革全套之外）。格式同 /give：物品ID{NBT} 數量。槍會自動附一份它用的子彈。",
            "物品依快捷欄規則放置（手槍第 3 格、補品第 4 格）。日後換成自製物品時只改這裡。").push("respawn_kit");
        respawnKitItems = builder.defineListAllowEmpty("items",
            java.util.List.of("tacz:modern_kinetic_gun{GunId:\"tacz:p320\",GunFireMode:\"SEMI\"} 1", "provinggrounds:medical_bandage 2"),
            o -> o instanceof String);
        builder.pop();

        builder.push("movement");
        brSpeedMultiplier = builder.comment("BR／團隊死鬥內移動速度倍率（走路與疾跑都套用；速度藥水照原版相乘；v2 預設改為原版 85%）")
            .defineInRange("speed_multiplier_v2", 0.85, 0.1, 2.0);
        brTimeOfDay = builder.comment("大逃殺開局的天色（0 = 白天、1 = 晚霞、2 = 晚上）；比賽期間時間固定不流動，結束後還原原本的日夜循環。競技玩法每場隨機挑一個、不吃這個設定。")
            .defineInRange("time_of_day_v1", 0, 0, 2);
        brExplosionBlockDamage = builder.comment("大逃殺：爆炸會不會炸毀方塊（只在這場地圖範圍內；祭壇、墓碑不會被炸掉；被炸掉的方塊不掉落；比賽結束自動還原，物資箱除外）。",
                "0 = 關、1 = 全部、2 = 只有槍械（爆炸彈、火箭、榴彈）、3 = 只有投擲物（手榴彈等）。大廳選單可以切換（計畫書 6 D3）")
            .defineInRange("explosion_block_damage_mode_v1", 1, 0, 3);
        brMeleeSpeedMultiplier = builder.comment("BR 內手上拿著近戰武器（lrtactical 近戰）時的移動速度倍率（1.0 = 原版速度）")
            .defineInRange("melee_speed_multiplier", 1.0, 0.1, 2.0);
        meleeDrawTicks = builder.comment("拿出近戰武器後，拔刀動畫播完才有跑速加成（所有模式）：每把武器的拔刀動畫長度（tick，20 = 1 秒）。",
                "格式：武器ID=tick（武器ID 是 NBT 的 MeleeWeaponId）；沒列到的用 melee_draw_ticks_default。預設值取自各武器拔刀動畫的長度")
            .defineListAllowEmpty("melee_draw_ticks", java.util.List.of(
                "lrtactical:dagger=11", "lrtactical:karambit=21", "lrtactical:baseball_bat=25", "cs2_wt:bayonet=23"), o -> o instanceof String);
        meleeDrawTicksDefault = builder.comment("沒在 melee_draw_ticks 裡的近戰武器，拔刀後多久才有跑速加成（tick；CS2 刀具包的刀都是 20）")
            .defineInRange("melee_draw_ticks_default", 20, 0, 200);
        brJumpHeight = builder.comment("BR 內無藥水時的跳躍高度（格）。原版約 1.25；跳躍藥水依同比例縮小")
            .defineInRange("jump_height", 1.10, 0.5, 3.0);
        builder.pop();

        builder.push("loot");
        lootSpawnChance = builder.comment("每個點位生成箱子的機率（0.65 = 65% 的生成點會有箱子）")
            .defineInRange("spawn_chance", 0.65, 0.0, 1.0);
        lootWeightLow = builder.comment("生成時抽中低階箱的權重（占位）")
            .defineInRange("weight_low", 60, 0, 1000);
        lootWeightMid = builder.comment("生成時抽中中階箱的權重（占位）")
            .defineInRange("weight_mid", 30, 0, 1000);
        lootWeightHigh = builder.comment("生成時抽中高階箱的權重（占位）")
            .defineInRange("weight_high", 10, 0, 1000);
        hotZonesEnabled = builder.comment("熱點大區域（第 21 批）：每張生成地圖由點位最密的地方選 2～3 個熱點，熱點內箱子較多、高階箱機率較高，大地圖上畫出範圍")
            .define("hot_zones_enabled_v1", true);
        hotZonesHandmade = builder.comment("手工匯入的地圖（經典、腐蝕之地等，名稱不是生成主題）是否也套用熱點；預設只有生成主題地圖")
            .define("hot_zones_handmade_maps_v1", false);
        hotSpawnMultiplier = builder.comment("還沒用第 34 批之後的版本重製過的舊地圖：熱點內每個點位生成箱子的機率倍率（乘在 spawn_chance 上，最多 100%）")
            .defineInRange("hot_spawn_multiplier_v1", 1.35, 1.0, 3.0);
        hotPointMultiplier = builder.comment("重製地圖時，熱點內的物資點數量加密到原本的幾倍（改了要重製地圖才生效；空間不夠時會少一點）")
            .defineInRange("hot_point_multiplier_v1", 2.0, 1.0, 3.0);
        hotSpawnMultiplierDense = builder.comment("物資點已加密的地圖：熱點內每個點位生成箱子的機率倍率（1＝與一般區域相同）")
            .defineInRange("hot_dense_spawn_multiplier_v1", 1.0, 0.1, 3.0);
        hotHighWeightMultiplier = builder.comment("熱點內高階箱的權重倍率（預設 3 倍：10/100 → 約 25%，不是必出）")
            .defineInRange("hot_high_weight_multiplier_v1", 3.0, 1.0, 20.0);
        wastelandSpawnMultiplier = builder.comment("焦土廢城整張圖的箱子生成機率倍率（物資稀少地圖，乘在 spawn_chance 上）")
            .defineInRange("wasteland_spawn_multiplier_v1", 0.75, 0.1, 1.0);
        lootPointsPerTick = builder.comment("清理/刷新時每 tick 處理的點位數（避免卡頓）")
            .defineInRange("points_per_tick", 50, 1, 1000);
        builder.pop();

        builder.push("airdrop");
        brAirdropPhaseChance = builder.comment("第 1 階段縮圈結束時投下空投的機率")
            .defineInRange("phase1_end_airdrop_chance", 0.65, 0.0, 1.0);
        brAirdropPhaseStep = builder.comment("之後每過一個階段，投放機率增加多少")
            .defineInRange("phase_chance_step", 0.1, 0.0, 1.0);
        brAirdropTwoChance = builder.comment("（已停用：改為每個階段結束各抽一次）")
            .defineInRange("two_chance", 0.5, 0.0, 1.0);
        brAirdropMinGapSeconds = builder.comment("任何兩個空投（階段、信號槍、假信號槍、管理員指令）開始掉落的最短間隔（秒）；太近的會排隊延後")
            .defineInRange("min_interval_seconds", 90, 0, 600);
        brAirdropRadiusFactor = builder.comment("落點範圍：當前圈半徑的幾倍以內（占位 0.7）")
            .defineInRange("radius_factor", 0.7, 0.0, 1.0);
        brAirdropHeight = builder.comment("空投開始掉落的高度（Y）")
            .defineInRange("spawn_height", 260, 100, 318);
        brAirdropFallSpeed = builder.comment("空投下降速度（格/秒）")
            .defineInRange("fall_speed", 8.0, 1.0, 60.0);
        airdropAi2 = builder.comment("空投箱保底 AI-2 數量").defineInRange("guaranteed_ai2", 4, 0, 16);
        airdropSurv = builder.comment("空投箱保底 Surv12 手術包數量").defineInRange("guaranteed_surv12", 1, 0, 4);
        airdropAmmoMin = builder.comment("空投槍最少附幾組子彈").defineInRange("gun_ammo_stacks_min", 2, 0, 6);
        airdropAmmoMax = builder.comment("空投槍最多附幾組子彈").defineInRange("gun_ammo_stacks_max", 3, 0, 6);
        airdropScopes = builder.comment("空投保底高倍鏡抽選清單（配件 ID）").defineList("high_power_scopes",
            java.util.List.of("tacz:scope_standard_8x", "tacz:scope_elcan_4x", "suffuse:scope_acogta01", "tacz:scope_vudu"),
            o -> o instanceof String);
        builder.pop();

        builder.push("health");
        brMaxHealth = builder.comment("BR 中玩家的最大血量（原版是 20）。開局、祭壇復活都會補滿到這個值；回大廳恢復原本血量。")
            .defineInRange("max_health", 100.0, 1.0, 1024.0);
        brNaturalRegen = builder.comment("BR 中是否自然回血。BR 不使用飢餓度（飽食度固定、飢餓條隱藏），回血只靠補血道具時設 false")
            .define("natural_regen", false);
        builder.pop();

        builder.push("map_hazards");
        hazardsEnabled = builder.comment("大逃殺地圖環境危害總開關（焦土廢城毒水、腐蝕之地酸雨、赤砂帝國流沙）。經典地圖與其他地圖沒有機制；非大逃殺模式不受影響")
            .define("enabled_v1", true);
        hazardToxicWaterDamage = builder.comment("焦土廢城：站在水裡每秒扣的血量（HP/秒，真實傷害，護盾不擋；BR 最大血量 100）")
            .defineInRange("toxic_water_damage_per_second_v1", 2.0, 0.0, 100.0);
        hazardAcidRainDamage = builder.comment("腐蝕之地：酸雨期間頭上沒有遮蔽的人每秒扣的血量（HP/秒，真實傷害，護盾不擋）")
            .defineInRange("acid_rain_damage_per_second_v1", 1.0, 0.0, 100.0);
        hazardAcidFirstDelay = builder.comment("腐蝕之地：進入第一階段後多久（秒）才下第一場酸雨（再加 0～60 秒隨機）")
            .defineInRange("acid_rain_first_delay_seconds_v1", 180, 0, 3600);
        hazardAcidIntervalMin = builder.comment("腐蝕之地：兩場酸雨之間最短間隔（秒，從雨停算起）")
            .defineInRange("acid_rain_interval_min_seconds_v1", 120, 10, 3600);
        hazardAcidIntervalMax = builder.comment("腐蝕之地：兩場酸雨之間最長間隔（秒）")
            .defineInRange("acid_rain_interval_max_seconds_v1", 240, 10, 3600);
        hazardAcidDuration = builder.comment("腐蝕之地：每場酸雨持續秒數（實際為此值的 80%～120%）")
            .defineInRange("acid_rain_duration_seconds_v1", 30, 5, 600);
        hazardAcidWarning = builder.comment("腐蝕之地：酸雨降下前幾秒先提示")
            .defineInRange("acid_rain_warning_seconds_v1", 8, 0, 60);
        hazardQuicksandSlowLevel = builder.comment("赤砂帝國：站在流沙上的緩速等級（原版緩速效果的等級：1＝-15%、2＝-30%、3＝-45%、4＝-60%；0＝不減速）")
            .defineInRange("quicksand_slow_level_v1", 2, 0, 5);
        hazardBlizzardFirstDelay = builder.comment("極光要塞暴風雪：進入第一階段後多久（秒）才下第一場（再加 0～60 秒隨機）")
            .defineInRange("blizzard_first_delay_seconds_v1", 180, 0, 3600);
        hazardBlizzardIntervalMin = builder.comment("極光要塞暴風雪：兩場之間最短間隔（秒，從停止算起）")
            .defineInRange("blizzard_interval_min_seconds_v1", 120, 10, 3600);
        hazardBlizzardIntervalMax = builder.comment("極光要塞暴風雪：兩場之間最長間隔（秒）")
            .defineInRange("blizzard_interval_max_seconds_v1", 240, 10, 3600);
        hazardBlizzardDuration = builder.comment("極光要塞暴風雪：每場持續秒數（實際為此值的 80%～120%）")
            .defineInRange("blizzard_duration_seconds_v1", 30, 5, 600);
        hazardBlizzardWarning = builder.comment("極光要塞暴風雪：降下前幾秒先提示")
            .defineInRange("blizzard_warning_seconds_v1", 8, 0, 60);
        hazardBlizzardDamage = builder.comment("極光要塞暴風雪：頭上沒有遮蔽的人每秒凍傷血量（預設比照酸雨）（HP/秒，真實傷害，護盾不擋；0＝只減速不扣血）")
            .defineInRange("blizzard_damage_per_second_v1", 1.0, 0.0, 100.0);
        hazardBlizzardSlowLevel = builder.comment("極光要塞暴風雪：頭上沒有遮蔽的人的緩速等級（1＝-15%、2＝-30%；0＝不減速）")
            .defineInRange("blizzard_slow_level_v1", 0, 0, 5);
        hazardBellCount = builder.comment("緋櫻古城：開局時在地圖上蓋幾座鐘樓（對局結束還原；0＝不蓋）")
            .defineInRange("bell_tower_count_v1", 3, 0, 8);
        hazardBellGlowSeconds = builder.comment("緋櫻古城：敲鐘後，全圖所有存活的敵人對敲鐘者整隊發光幾秒（外框穿牆看得到，不顯示在地圖；每座鐘只能敲一次，敲了就損壞）")
            .defineInRange("bell_expose_seconds_v1", 8, 1, 60);
        castleCloseSeconds = builder.comment("山吹城機關：拉機關台關上橋或門之後，幾秒後自動打開")
            .defineInRange("castle_close_seconds_v1", 30, 5, 600);
        castleCooldownSeconds = builder.comment("山吹城機關：重新打開之後，冷卻幾秒才能再關")
            .defineInRange("castle_cooldown_seconds_v1", 60, 0, 600);
        castleClosedChance = builder.comment("山吹城機關：每局開場每座機關是關閉狀態的機率（0＝全開、1＝全關；開場關閉的拉一下就打開）")
            .defineInRange("castle_start_closed_chance_v1", 0.5, 0.0, 1.0);
        cargoFirstDelay = builder.comment("鐵灣港城貨輪：進入第一階段後幾秒第一次進港（碼頭不在下一圈內、縮圈前來不及卸貨時會自動提早）")
            .defineInRange("cargo_first_delay_seconds_v1", 30, 0, 3600);
        cargoIntervalSeconds = builder.comment("鐵灣港城貨輪：離港後幾秒再來下一趟（碼頭在圈外或決賽圈就不再來）")
            .defineInRange("cargo_interval_seconds_v1", 150, 10, 3600);
        cargoSailSeconds = builder.comment("鐵灣港城貨輪：進港（從廣播到靠妥）與離港各航行幾秒")
            .defineInRange("cargo_sail_seconds_v1", 30, 10, 120);
        cargoStaySeconds = builder.comment("鐵灣港城貨輪：卸完貨後停靠幾秒才離港（離港前 10 秒會廣播）")
            .defineInRange("cargo_stay_seconds_v1", 45, 10, 600);
        cargoContainers = builder.comment("鐵灣港城貨輪：每趟卸下幾個物資貨櫃（每個約 8 秒；內容是戰利品表 br:crates/cargo＝高階箱的內容抽 5～9 次）")
            .defineInRange("cargo_containers_v1", 3, 1, 4);
        balloonStations = builder.comment("萬象大陸偵查氣球：開局放幾座氣球站（位置每局隨機，對局結束還原；0＝不放）")
            .defineInRange("balloon_station_count_v1", 6, 0, 12);
        balloonRiseSeconds = builder.comment("萬象大陸偵查氣球：啟動後幾秒升到頂、開始偵查")
            .defineInRange("balloon_rise_seconds_v1", 10, 1, 60);
        balloonHeight = builder.comment("萬象大陸偵查氣球：升到站台上方幾格")
            .defineInRange("balloon_height_v1", 30, 5, 80);
        balloonRange = builder.comment("萬象大陸偵查氣球：偵查半徑（格，以站台為中心的水平距離）")
            .defineInRange("balloon_range_v1", 120, 10, 1000);
        balloonExposeSeconds = builder.comment("萬象大陸偵查氣球：到頂後偵查幾秒（範圍內的敵人對啟動者整隊發光，氣球被打下就立刻停止）")
            .defineInRange("balloon_expose_seconds_v1", 10, 1, 120);
        balloonHealth = builder.comment("萬象大陸偵查氣球：耐久（被打掉這麼多傷害就墜毀）")
            .defineInRange("balloon_health_v1", 60.0, 1.0, 1000.0);
        balloonCooldownSeconds = builder.comment("萬象大陸偵查氣球：氣球結束或被打下後，該站幾秒後才能再用")
            .defineInRange("balloon_cooldown_seconds_v1", 90, 0, 1800);
        builder.pop();

        builder.push("downed");
        brDownedStyle = builder.comment("倒地姿勢：CRAWL = 趴下且緩速移動（預設）；SIT = 坐下且不能移動")
            .defineEnum("downed_style", DownedStyle.CRAWL);
        brBleedPerSecond = builder.comment("倒地後每秒流失的血量，扣到 0 就死亡（有人正在扶時暫停）。預設 50 血、每秒 0.5 血 = 100 秒")
            .defineInRange("bleed_per_second_v2", 0.5, 0.05, 100.0);
        brDownedHealth = builder.comment("倒地時的血量（所有模式共用，預設 50 HP）。會隨時間流血，敵人也可以直接打掉")
            .defineInRange("downed_health_v2", 50.0, 1.0, 1024.0);
        brDownedSpeedPenalty = builder.comment("倒地時移動速度減少的比例（0.4 = 減少 40%，剩原本的 60%；負數代表加快）。v4：目前（剩 60%）再變成 2 倍＝原本的 120%，所以是 -0.2")
            .defineInRange("speed_penalty_v4", -0.2, -1.0, 1.0);
        brReviveSeconds = builder.comment("隊友蹲下扶起需要的秒數")
            .defineInRange("revive_seconds", 10, 1, 60);
        brReviveRange = builder.comment("扶起距離（格）")
            .defineInRange("revive_range", 2.0, 1.0, 6.0);
        brReviveHealth = builder.comment("被隊友扶起後的血量（超過最大血量時以最大血量為準）")
            .defineInRange("revive_health", 30.0, 1.0, 1024.0);
        builder.pop();

        builder.push("revive");
        brCardGroundSeconds = builder.comment("死者屍體旁掉落的復活牌可以被撿的秒數（revive_card_ground_seconds）")
            .defineInRange("revive_card_ground_seconds", 300, 10, 3600);
        brAltarCooldownSeconds = builder.comment("祭壇使用後的冷卻秒數（占位，沿用舊版 90 秒）")
            .defineInRange("altar_cooldown_seconds", 90, 0, 3600);
        brAltarActivateSeconds = builder.comment("啟動祭壇需要蹲下或按住右鍵的秒數")
            .defineInRange("altar_activate_seconds", 10, 1, 60);
        brAltarRange = builder.comment("啟動祭壇的距離（格）")
            .defineInRange("altar_range", 3.0, 1.0, 8.0);
        brAltarRespawnHeight = builder.comment("祭壇復活後重新跳傘的高度（Y）（占位）")
            .defineInRange("altar_respawn_height", 250, 100, 318);
        builder.pop();

        builder.comment("煙幕彈（lrtactical）").push("smoke_grenade");
        smokeFuseSeconds = builder.comment("丟出後幾秒開始冒煙").defineInRange("fuse_seconds", 0.5, 0.0, 2.0);
        smokeExtraSeconds = builder.comment("濃煙比原本多持續幾秒").defineInRange("extra_duration_seconds", 3.0, 0.0, 60.0);
        smokeExtraRadius = builder.comment("濃煙半徑比原本多幾格").defineInRange("extra_radius", 2.0, 0.0, 8.0);
        builder.pop();

        builder.comment("自製閃光彈（數值照 lrtactical 閃光彈）").push("flash_grenade");
        flashRadius = builder.comment("最大影響範圍（格）").defineInRange("radius", 48.0, 1.0, 128.0);
        flashBlindMax = builder.comment("致盲最長時間（tick，貼臉；0.88.33 由 100 改 120＝6 秒，改名 _v2 讓舊設定檔不蓋掉新值）；依距離在最長與最短之間線性遞減").defineInRange("blind_max_ticks_v2", 120, 1, 2400);
        flashBlindMin = builder.comment("致盲最短時間（tick，範圍邊緣）").defineInRange("blind_min_ticks", 2, 1, 2400);
        flashFov = builder.comment("判斷「閃光彈有沒有在螢幕上」用的垂直視野（度）（遊戲固定 90）").defineInRange("screen_fov", 90.0, 30.0, 150.0);
        flashAspect = builder.comment("判斷「閃光彈有沒有在螢幕上」用的螢幕寬高比").defineInRange("screen_aspect", 1.78, 1.0, 4.0);
        flashEdge = builder.comment("爆點落在螢幕邊緣（距中心超過這個比例，0～1）時，致盲時間減半；沒在螢幕上不致盲（仍會耳鳴）").defineInRange("edge_start", 0.75, 0.0, 1.0);
        flashTinnitusExtra = builder.comment("耳鳴比致盲多幾 tick（預設 20＝1 秒）").defineInRange("tinnitus_extra_ticks", 20, 0, 600);
        builder.pop();

        builder.comment("大逃殺 AI 敵人").push("ai");
        brAiKiteHpRatio = builder.comment("AI 交戰中剩餘血量低於這個比例（且身上有醫療品）時，改成邊打邊退到掩體補血，再換角度反打")
            .defineInRange("kite_hp_threshold_ratio", 0.5, 0.10, 0.90);
        brAiDangerZoneSeconds = builder.comment("AI 被打跑或劣勢交火後，那一帶（半徑 28 格）幾秒內不再回去")
            .defineInRange("danger_zone_cooldown_seconds", 45, 5, 600);
        brAiCrouchSpam = builder.comment("AI 在開闊處對槍時快速蹲起閃避").define("combat_crouch_spam", true);
        brAiVelocityLead = builder.comment("AI 瞄準移動目標時加提前量（依子彈實際飛行時間，變向有 4～6 tick 慣性延遲）").define("aim_velocity_lead", true);
        brAiAimJitter = builder.comment("AI 30 格處的瞄準隨機偏移（格），越遠越大；0 = 沒有偏移").defineInRange("aim_jitter", 0.12, 0.0, 1.0);
        brAiPeekRetreatDamage = builder.comment("AI 探頭射擊時單次掉血超過最大血量這個比例就立刻縮回")
            .defineInRange("peek_retreat_damage_ratio", 0.25, 0.05, 1.0);
        brAiCornerPreaim = builder.comment("AI 聽到近處動靜時預瞄轉角").define("corner_preaim", true);
        brAiCornerRange = builder.comment("預瞄轉角的聽聲距離（格）").defineInRange("corner_preaim_range", 12.0, 4.0, 32.0);
        brAiThirsting = builder.comment("AI 會補殺倒地敵人，或架著倒地敵人等救援者").define("thirsting", true);
        brAiThirstThreatRange = builder.comment("這麼近有站著的敵人正對自己時不補殺").defineInRange("thirst_threat_range", 15.0, 4.0, 64.0);
        brAiBaitRange = builder.comment("這麼近有倒地者的隊友動靜時改成架屍釣魚").defineInRange("bait_range", 18.0, 4.0, 64.0);
        brAiDiscipline = builder.comment("決賽圈忍耐不開火（等勸架時機）").define("final_circle_discipline", true);
        brAiDisciplineStage = builder.comment("縮完幾個階段後開始忍耐").defineInRange("discipline_after_stage", 4, 1, 20);
        brAiDisciplineRadius = builder.comment("或安全區半徑小於這個值就開始忍耐").defineInRange("discipline_radius", 65.0, 10.0, 500.0);
        brAiDisciplineRange = builder.comment("只忍耐超過這個距離的敵人（格）").defineInRange("discipline_hold_range", 35.0, 10.0, 128.0);
        brAiCorpseLootTicks = builder.comment("AI 搜一個墓碑最多幾 tick").defineInRange("corpse_loot_ticks", 80, 20, 600);
        brAiViewCore = builder.comment("AI 主視錐全角（度）：全距離偵測").defineInRange("view_core_degrees", 80.0, 30.0, 180.0);
        brAiViewTotal = builder.comment("AI 總視野全角（度）：主視錐以外是餘光（近距或跑動、開火的目標才會注意到）")
            .defineInRange("view_total_degrees", 150.0, 60.0, 360.0);
        brAiViewAlertCore = builder.comment("交戰或遭冷槍時的主視錐全角（度）").defineInRange("view_alert_core_degrees", 100.0, 30.0, 180.0);
        brAiSilencedRange = builder.comment("裝消音器的槍聲 AI 聽得到的距離（格）").defineInRange("silenced_hearing_range", 20.0, 4.0, 64.0);
        brAiWhizRadius = builder.comment("子彈從 AI 身邊幾格內掠過會讓它警覺").defineInRange("bullet_whiz_radius", 2.5, 0.5, 8.0);
        brAiDropExclusive = builder.comment("AI 跳傘：別隊已登記的落點幾格內不能再選").defineInRange("drop_exclusive_distance", 160.0, 48.0, 400.0);
        brAiDropLateralMin = builder.comment("AI 跳傘：優先挑航線兩側橫向至少幾格的房區").defineInRange("drop_lateral_min", 60.0, 0.0, 180.0);
        brAiDropLateralMax = builder.comment("AI 跳傘：優先挑航線兩側橫向最多幾格的房區").defineInRange("drop_lateral_max", 140.0, 20.0, 300.0);
        brAiDropMaxDistance = builder.comment("AI 跳傘：選點時落點離飛機最遠幾格").defineInRange("drop_max_distance", 180.0, 60.0, 400.0);
        brAiDropDive = builder.comment("AI 跳傘：水平距離落點幾格內改成快速下降").defineInRange("drop_dive_distance", 25.0, 5.0, 80.0);
        brAiDropSpacing = builder.comment("AI 跳傘：兩支小隊跳機至少隔幾 tick（隊伍太多時自動縮短）").defineInRange("drop_squad_spacing_ticks", 35, 0, 100);
        brAiExitRadius = builder.comment("AI 室內找出口：搜尋半徑（格）").defineInRange("indoor_exit_radius", 28, 8, 48);
        brAiExitUp = builder.comment("AI 室內找出口：出口最多比自己高幾格").defineInRange("indoor_exit_up", 14, 4, 32);
        brAiExitNodes = builder.comment("AI 室內找出口：尋路節點上限").defineInRange("indoor_exit_max_nodes", 8000, 2000, 20000);
        brAiDeadEndTicks = builder.comment("AI 室內找出口：貼牆磨不動的方向封鎖幾 tick").defineInRange("indoor_dead_end_ticks", 100, 20, 600);
        brAiPlaybook = builder.comment("AI 小隊使用進攻戰術（夾擊、破點、煙幕、假攻）").define("offense_playbook", true);
        brAiZoneSingle = builder.comment("AI 受擊區域鎖定：單次扣血門檻（實際血量，滿血 100）").defineInRange("zone_single_damage_hp", 25.0, 1.0, 100.0);
        brAiZoneWindow = builder.comment("AI 受擊區域鎖定：3 秒內累計扣血門檻").defineInRange("zone_window_damage_hp", 30.0, 1.0, 200.0);
        brAiZoneHealth = builder.comment("AI 受擊區域鎖定：剩餘血量跌到這個值以下").defineInRange("zone_low_health_hp", 50.0, 1.0, 100.0);
        brAiLockCooldown = builder.comment("AI 受創鎖敵後幾 tick 內不重新選策略").defineInRange("damage_lock_cooldown_ticks", 60, 10, 600);
        brAiRetreatHealth = builder.comment("剩餘血量低於這個值時選撤退打藥").defineInRange("zone_retreat_health_hp", 45.0, 1.0, 100.0);
        brAiPressHealth = builder.comment("剩餘血量高於這個值且沒有掩體時正面壓制").defineInRange("zone_press_health_hp", 70.0, 1.0, 100.0);
        brAiLoudError = builder.comment("沒消音：懷疑區域中心偏移最多幾格").defineInRange("zone_loud_error", 6.0, 0.0, 40.0);
        brAiLoudRadius = builder.comment("沒消音：懷疑區域半徑").defineInRange("zone_loud_radius", 12.0, 2.0, 64.0);
        brAiSilencedError = builder.comment("有消音：懷疑區域中心偏移最多幾格").defineInRange("zone_silenced_error", 14.0, 0.0, 60.0);
        brAiSilencedRadius = builder.comment("有消音：懷疑區域半徑").defineInRange("zone_silenced_radius", 22.0, 2.0, 96.0);
        brAiZoneSeconds = builder.comment("懷疑區域維持幾秒").defineInRange("zone_seconds", 8, 2, 60);
        brAiEnableMicro = builder.comment("AI 微操層開關（蛇行、弧形繞背、閃身騙槍等）。AI 戰術除錯分析儀蹲下右鍵可切換")
            .define("enableMicroOverlays", true);
        brAiEnableCqc = builder.comment("AI 貼臉應變開關：5 格內出現敵人或腳步聲就中斷搜刮、打藥與祭壇；近距離突然冒出敵人就解除戰鬥狀態鎖定並反打")
            .define("enableCqcLockBreak", true);
        brAiEnableSafeRevive = builder.comment("AI 安全救援開關：已知敵人看不到倒地處、旁邊有掩體或煙遮住、2.5 秒沒中彈才扶，救援者倒下的地方列為禁區。關掉就不檢查遮蔽與禁區")
            .define("enableSafeRevive", true);
        brAiLogTacticFlip = builder.comment("除錯：同一隻 AI 1 秒內戰術切換超過 3 次就寫一筆日誌（只收統計，不影響決策）")
            .define("logTacticFlipping", false);
        brAiCoverRoute = builder.comment("計畫書 46：AI 平靜轉點、跑圈（時間充裕）時沿掩體走（尋路加暴露代價），預設開")
            .define("coverRoute", true);
        brAiCoverWeak = builder.comment("沿掩體走的繞路上限（%），弱").defineInRange("coverRouteWeak", 15, 0, 100);
        brAiCoverMedium = builder.comment("沿掩體走的繞路上限（%），中").defineInRange("coverRouteMedium", 35, 0, 100);
        brAiCoverStrong = builder.comment("沿掩體走的繞路上限（%），強").defineInRange("coverRouteStrong", 50, 0, 100);
        brAiCoverNightmare = builder.comment("沿掩體走的繞路上限（%），惡夢；決賽圈與剛被打過時各強度上提一級").defineInRange("coverRouteNightmare", 60, 0, 100);
        brAiLogIdle = builder.comment("除錯：AI 有敵情卻連續 40 tick 沒開槍也沒移動時寫一行日誌（附最後沒開槍的原因，計畫書 43）")
            .define("logIdleInCombat", false);
        brAiAutoExportStats = builder.comment("對局結束自動匯出 AI 統計到 logs/provinggrounds/ai_stats/").define("autoExportStatsJson", true);
        brAiStateLock = builder.comment("AI 戰鬥主狀態切換後至少鎖定幾 tick（實際在這個值 ±5 之間）")
            .defineInRange("combat_state_lock_ticks", 35, 30, 100);
        brAiEmergencyHit = builder.comment("單次扣血達到這個值可以打破主狀態鎖定（實際血量，滿血 100）")
            .defineInRange("emergency_hit_hp", 25.0, 1.0, 100.0);
        brAiRetreatRatio = builder.comment("血量低於這個比例（且有藥）進入撤退打藥狀態；跌破的瞬間打破鎖定")
            .defineInRange("retreat_state_health_ratio", 0.45, 0.05, 0.95);
        brAiPushRatio = builder.comment("全隊血量都高於這個比例才主動進攻").defineInRange("push_health_ratio", 0.70, 0.30, 1.0);
        brAiFakeRetreatWeight = builder.comment("撤退變體權重：假撤退反殺（0 = 不用）").defineInRange("variant_fake_retreat_weight", 3, 0, 100);
        brAiSmokeDivertWeight = builder.comment("撤退變體權重：聲東擊西煙霧轉向").defineInRange("variant_smoke_divert_weight", 3, 0, 100);
        brAiAltCoverWeight = builder.comment("撤退變體權重：交替掩護撤退").defineInRange("variant_alt_cover_weight", 4, 0, 100);
        brAiPeekSwapTicks = builder.comment("同一側掩體對槍累積幾 tick 就換位（實際在這個值到 +10 之間）")
            .defineInRange("peek_swap_ticks", 70, 40, 200);
        brAiPeekBurstTicks = builder.comment("AI 掩體探頭一次連射幾 tick（實際在這個值到 +8 之間；24 = 1.2～1.6 秒）")
            .defineInRange("peek_burst_ticks", 24, 10, 100);
        brAiCoverCrouchHeight = builder.comment("掩體判定：蹲著要遮住的高度（格）。調低會讓一格高的矮牆也算蹲姿掩體，但實際上頭會露出來")
            .defineInRange("cover_crouch_protect_height", 1.27, 0.5, 1.62);
        brAiRayBudget = builder.comment("AI 分幀：每位 AI 每 tick 找掩體最多用幾條射線，用完順延下一 tick")
            .defineInRange("cover_ray_budget_per_tick", 12, 4, 200);
        brAiSearchCache = builder.comment("AI 掩體搜尋的結果快取幾 tick").defineInRange("cover_search_cache_ticks", 10, 1, 60);
        brAiFanOffset = builder.comment("撤退／打藥掩體：敵人左右橫移幾格也要看不到（扇形三射線的偏移；0 = 只看正中）")
            .defineInRange("cover_fan_offset", 1.2, 0.0, 3.0);
        brAiCoverInset = builder.comment("掩體停靠點往掩體內側縮幾格（後面站不下就不縮）").defineInRange("cover_inset_depth", 0.55, 0.0, 1.2);
        brAiCoverArrive = builder.comment("走到掩體停靠點幾格內算到位").defineInRange("cover_arrive_radius", 0.75, 0.3, 1.5);
        brAiHealTimeout = builder.comment("撤退找掩體超過幾 tick 就改在安全的原地打藥（50 = 2.5 秒）")
            .defineInRange("retreat_heal_timeout_ticks", 50, 10, 400);
        brAiHealSafeDistance = builder.comment("原地打藥：最近的已知威脅超過這個距離，就算沒遮蔽也開始打")
            .defineInRange("heal_safe_distance", 18.0, 4.0, 64.0);
        brAiHealBreach = builder.comment("打藥讀條中這麼近出現看得到的敵人就中斷反打（0 = 關閉）")
            .defineInRange("heal_breach_cancel_range", 6.5, 0.0, 16.0);
        brAiAdvantageHealth = builder.comment("優勢窗口：全隊平均血量與個人血量至少這個比例才壓上")
            .defineInRange("advantage_min_health_ratio", 0.55, 0.2, 1.0);
        brAiAdvantageRange = builder.comment("優勢窗口：多近聽到敵人倒地、打藥、換彈算破綻").defineInRange("advantage_hear_range", 25.0, 5.0, 64.0);
        brAiAdvantageTicks = builder.comment("優勢窗口持續幾 tick").defineInRange("advantage_ticks", 100, 20, 600);
        brAiRoleTicks = builder.comment("小隊角色分配鎖定幾 tick").defineInRange("role_lock_ticks", 100, 20, 600);
        brAiSpacing = builder.comment("戰鬥中隊友間距小於幾格就側向推開（0 = 關閉）").defineInRange("squad_spacing_distance", 3.5, 0.0, 8.0);
        brAiPathExposed = builder.comment("救援路徑連續暴露超過幾格就先遮蔽").defineInRange("revive_path_exposed_limit", 4.0, 1.0, 32.0);
        brAiAbortSmoke = builder.comment("讀條中：煙剩不到幾 tick 視為快散（剩餘讀條比這短就撐完）")
            .defineInRange("revive_abort_smoke_ticks", 30, 0, 200);
        brAiEmergencyBleed = builder.comment("倒地者剩幾 tick 流血死亡時放寬救援條件").defineInRange("revive_emergency_bleed_ticks", 100, 0, 600);
        brAiReviveThreatRange = builder.comment("AI 救援安全檢查：倒地點多遠內的已知敵人與懷疑區域算威脅")
            .defineInRange("revive_threat_range", 45.0, 10.0, 128.0);
        brAiReviveCoverRadius = builder.comment("AI 救援安全檢查：倒地點幾格內要有掩體或煙擋住威脅方向")
            .defineInRange("revive_cover_radius", 3.5, 1.0, 12.0);
        brAiReviveCloseThreat = builder.comment("這麼近有直接看得到的敵人時，一律先打再救")
            .defineInRange("revive_close_threat_range", 18.0, 4.0, 64.0);
        brAiReviveSmokeOffset = builder.comment("掩護煙丟在倒地隊友往威脅方向幾格")
            .defineInRange("revive_smoke_offset_v2", 1.5, 0.0, 8.0);
        brAiSmokeCenterRatio = builder.comment("救援用煙要真的罩住人：煙中心與倒地者的水平距離不超過半徑 × 這個比例")
            .defineInRange("revive_smoke_center_ratio", 0.75, 0.2, 1.0);
        brAiLightThrowRange = builder.comment("AI 丟煙：這個距離內用輕拋（初速低、不亂彈）")
            .defineInRange("smoke_light_throw_range", 12.0, 2.0, 32.0);
        brAiCoverDownedHeight = builder.comment("掩體判定：倒地爬行要遮住的高度（格）")
            .defineInRange("cover_downed_protect_height", 0.6, 0.2, 1.2);
        brAiIntelMemory = builder.comment("小隊敵情最多記幾 tick（360 = 18 秒）").defineInRange("intel_memory_ticks", 360, 300, 400);
        brAiIntelDecay = builder.comment("敵情信心值每秒下降多少").defineInRange("intel_decay_per_second", 0.055, 0.01, 0.2);
        brAiIntelMinConfidence = builder.comment("信心值至少多少的敵情才拿來判斷威脅與救援安全")
            .defineInRange("intel_min_confidence", 0.25, 0.1, 1.0);
        brAiReviveOverwatch = builder.comment("大編制隊伍（超過 group_size 人）最多幾人留在旁邊架槍掩護救援")
            .defineInRange("revive_overwatch_count", 2, 0, 10);
        brAiForbiddenRadius = builder.comment("防下水餃：救援者在趕路或讀條時倒下，周圍幾格列為救援禁區")
            .defineInRange("revive_forbidden_radius", 12.0, 2.0, 32.0);
        brAiForbiddenSeconds = builder.comment("救援禁區持續幾秒").defineInRange("revive_forbidden_seconds", 15, 1, 120);
        brAiForbiddenRelease = builder.comment("禁區周圍這麼近已經沒有已知威脅就提前解除")
            .defineInRange("revive_forbidden_release_range", 40.0, 5.0, 128.0);
        brAiCoverConfidence = builder.comment("掩體與打藥安全檢查：敵情表信心值高於這個值的威脅才算")
            .defineInRange("cover_threat_min_confidence", 0.5, 0.0, 1.0);
        brAiSmokeRadiusRatio = builder.comment("救援判定用的煙霧半徑 = 實際半徑 × 這個比例（邊緣太薄不算）")
            .defineInRange("revive_smoke_radius_ratio", 0.85, 0.3, 1.0);
        brAiSmokeMinTicks = builder.comment("煙還要能維持幾 tick 以上才算遮得住（100 = 5 秒，夠拉完人）")
            .defineInRange("revive_smoke_min_remaining_ticks", 100, 0, 600);
        brAiSmokeExpandTicks = builder.comment("煙引爆後幾 tick 才算展開完成").defineInRange("revive_smoke_expand_ticks", 10, 0, 100);
        brAiCqcRange = builder.comment("貼臉豁免：這麼近出現看得到的敵人（或原本的敵人繞到背後）就立刻解除戰鬥狀態鎖定（0 = 關閉）")
            .defineInRange("cqc_override_range", 8.0, 0.0, 24.0);
        brAiCqcFlankAngle = builder.comment("貼臉豁免：敵人相對朝向的夾角瞬間增加超過幾度算繞背")
            .defineInRange("cqc_flank_angle", 90.0, 30.0, 180.0);
        brAiCqcCooldown = builder.comment("貼臉豁免觸發後幾 tick 內不再觸發").defineInRange("cqc_override_cooldown_ticks", 10, 0, 100);
        brAiCqcMemory = builder.comment("貼臉豁免：近距敵人記住幾 tick；記得的人不會再觸發（30 = 1.5 秒）")
            .defineInRange("cqc_threat_memory_ticks", 30, 0, 200);
        brAiCqcSwitchMargin = builder.comment("近距內換目標：新敵人要比目前目標近幾格以上")
            .defineInRange("cqc_target_switch_margin", 2.0, 0.0, 8.0);
        brAiCrossfireAngle = builder.comment("兩名掩體對槍員與目標的夾角小於幾度時，一人橫移到側翼")
            .defineInRange("crossfire_min_angle", 30.0, 0.0, 90.0);
        brAiLongBurstRange = builder.comment("超過這個距離改打 3～5 發短點射，敵人剛縮回補 2～3 發")
            .defineInRange("long_burst_range", 35.0, 20.0, 128.0);
        brAiVerticalWeight = builder.comment("進攻打法權重：立體夾擊（要有高點）").defineInRange("variant_vertical_weight", 4, 0, 100);
        brAiBreachWeight = builder.comment("進攻打法權重：閃震破點（目標在屋內且有投擲物）").defineInRange("variant_breach_weight", 5, 0, 100);
        brAiSmokeWallWeight = builder.comment("進攻打法權重：煙牆隔離（開闊地且有煙）").defineInRange("variant_smoke_wall_weight", 4, 0, 100);
        brAiJiggleChance = builder.comment("微操：面對架著轉角的敵人時，每 5 秒有這個機率做一次閃身騙槍（0 = 不做）")
            .defineInRange("micro_jiggle_peek_chance", 0.35, 0.0, 1.0);
        brAiCloseArcRange = builder.comment("微操：這個距離內交火時弧形繞背＋瞬蹲（0 = 不做）")
            .defineInRange("micro_close_arc_range", 8.0, 0.0, 16.0);
        brAiReloadSwapRange = builder.comment("微操：主武器打空且敵人在這麼近且正對自己時，立刻切手槍／衝鋒槍／近戰")
            .defineInRange("micro_reload_swap_range", 15.0, 6.0, 40.0);
        brAiLongGunRange = builder.comment("微操：超過這個距離偏好狙擊／裝瞄準鏡的步槍").defineInRange("micro_long_gun_range", 32.0, 20.0, 128.0);
        brAiShortGunRange = builder.comment("微操：這個距離內偏好衝鋒槍／低倍步槍（近距霰彈）").defineInRange("micro_short_gun_range", 22.0, 5.0, 40.0);
        builder.pop();

        builder.comment("大廳分隊與大編制 AI 隊").push("squad");
        brSquadMaxAi = builder.comment("大廳最多可加入幾位 AI（單一隊伍人數不另外設限）").defineInRange("max_ai", 40, 1, 100);
        brSquadBigSize = builder.comment("AI 隊人數超過這個值時啟用分組落地與路線分流").defineInRange("big_squad_size", 4, 2, 100);
        brSquadGroupSize = builder.comment("大編制 AI 隊每組幾人").defineInRange("group_size", 4, 2, 10);
        builder.pop();

        builder.pop(); // battle_royale

        builder.comment("伺服器效能").push("server");
        builder.push("performance");
        preloadChunksPerTick = builder.comment("大逃殺開局倒數時每 tick 最多預熱幾個區塊（0 = 不預熱）").defineInRange("preload_chunks_per_tick", 20, 0, 64);
        boardPerTick = builder.comment("倒數結束後每 tick 傳送幾位上飛機").defineInRange("board_per_tick", 3, 1, 100);
        builder.pop();
        builder.pop();

        builder.comment("武器調整").push("weapons");
        builder.comment("狙擊槍與射手步槍（槍械平衡啟用時）").push("sniper");
        dmrDamageMultiplier = builder.comment("半自動狙擊／射手步槍的身體傷害倍率").defineInRange("dmr_damage_multiplier", 1.2, 0.5, 3.0);
        dmrHeadMultiplier = builder.comment("半自動狙擊／射手步槍的爆頭倍率至少多少").defineInRange("dmr_head_multiplier", 2.4, 1.0, 10.0);
        boltHeadMultiplier = builder.comment("栓動狙擊的爆頭倍率至少多少").defineInRange("bolt_head_multiplier", 2.4, 1.0, 10.0);
        builder.pop();
        builder.pop();

        builder.comment("方塊破壞設定表：哪些類別的方塊，在哪些模式能被子彈與近戰打壞（子彈能的近戰也能，共用耐久）。",
                "模式：br 大逃殺、tdm 團隊死鬥、dom 佔點、gk 槍王之王，all 全部、none 都不可。迷你死鬥、訓練場、大廳不開放。",
                "類別：reinforced_glass、iron_bars、wood、earth（泥土沙礫）、leaves、soft（羊毛南瓜等）、light（海晶燈等）、plant（植物火把）、snow_ice。",
                "沒列在類別也沒寫在 overrides 的方塊（含其他模組）一律不可。打壞的方塊：大逃殺賽後還原、團隊死鬥幾秒後還原、佔點每回合還原。").push("block_break");
        blockBreakCategories = builder.comment("每行「類別=模式」，沒寫的類別用預設").defineListAllowEmpty(List.of("categories_v1"),
                () -> com.provinggrounds.core.BlockBreakRules.defaultCategoryLines(), o -> o instanceof String);
        blockBreakOverrides = builder.comment("單一方塊或標籤的例外，每行「方塊ID或#標籤=模式[:耐久]」，例 minecraft:stone=br:300、#minecraft:logs=none；耐久省略就沿用（沒有則 100）")
                .defineListAllowEmpty(List.of("overrides_v1"), () -> List.<String>of(), o -> o instanceof String);
        blockMeleeDamageRatio = builder.comment("近戰打方塊的傷害倍率（相對打人的顯示傷害；耐久表方塊與道具臨時掩體共用，一般玻璃不受影響）。v1 鍵已淘汰（舊設定檔存了 0.25 會蓋掉新預設）").defineInRange("melee_damage_ratio_v2", 0.5, 0.01, 4.0);
        builder.pop();

        builder.comment("槍王之王").push("gun_game");
        glassRestoreSeconds = builder.comment("破掉的玻璃幾秒後復原（槍王之王與團隊死鬥共用）").defineInRange("glass_restore_seconds", 15, 1, 600);
        builder.pop();

        builder.push("progression");
        xpWin = builder.comment("勝場 XP").defineInRange("xp_win", 50, 0, 10000);
        xpKill = builder.comment("擊殺 XP").defineInRange("xp_kill", 10, 0, 10000);
        xpAssist = builder.comment("助攻 XP").defineInRange("xp_assist", 5, 0, 10000);
        xpCompetitiveMultiplier = builder.comment("競技模式 XP 倍率（四捨五入為整數；使用者定案 2 倍，舊鍵 xp_competitive_multiplier 已淘汰）")
            .defineInRange("xp_competitive_multiplier_v2", 2.0, 1.0, 10.0);
        xpArenaKill = builder.comment("團隊死鬥／佔點：每個擊殺 XP（結算時發；重生制、擊殺數多，所以比大逃殺低）").defineInRange("xp_arena_kill_v1", 3, 0, 10000);
        xpArenaAssist = builder.comment("團隊死鬥／佔點：每個擊殺助攻 XP").defineInRange("xp_arena_assist_v1", 1, 0, 10000);
        xpArenaWin = builder.comment("團隊死鬥／佔點：勝利 XP").defineInRange("xp_arena_win_v1", 30, 0, 10000);
        xpArenaDraw = builder.comment("團隊死鬥／佔點：平手 XP").defineInRange("xp_arena_draw_v1", 10, 0, 10000);
        levelBaseXp = builder.comment("升到 Lv2 所需累計 XP")
            .defineInRange("level_base_xp", 100, 1, 1000000);
        levelStepXp = builder.comment("Lv2→Lv3 需要的 XP；之後每級再多 level_growth_xp_v1（遞增曲線）")
            .defineInRange("level_step_xp", 50, 1, 1000000);
        levelGrowXp = builder.comment("之後每升一級，升下一級所需 XP 多出的量（Lv N 門檻 = base + step×k + grow×k×(k−1)/2，k = N−2；0＝每級固定）")
            .defineInRange("level_growth_xp_v1", 5, 0, 100000);
        builder.pop();

        builder.push("tdm");
        tdmKillsToWin = builder.comment("TDM 勝利所需擊殺數").defineInRange("kills_to_win", 30, 5, 200);
        tdmTimeLimitSeconds = builder.comment("TDM 時間限制（秒）").defineInRange("time_limit_seconds", 300, 60, 1800);
        builder.pop();

        builder.push("dom");
        domScoreToWin = builder.comment("DOM 勝利分數").defineInRange("score_to_win", 200, 50, 1000);
        domCaptureTimeSeconds = builder.comment("佔點所需秒數").defineInRange("capture_time_seconds", 10, 3, 60);
        builder.pop();

        builder.push("gk");
        gkRoundTimeSeconds = builder.comment("GK 每回合時間（秒）").defineInRange("round_time_seconds", 120, 30, 600);
        builder.pop();

        builder.comment("防彈：被 TACZ 子彈打中時，依身上原版防具額外減傷。",
                "數值是「穿全套」的減傷比例。只減子彈的一般部分，穿甲部分（依每把槍的穿甲率）不減。",
                "爆頭只看頭盔；身體中彈看胸甲、護腿、靴子（每件 1/3）。",
                "原版護甲值本來就會再擋一次一般部分（TACZ 原本的行為）。")
            .push("bulletproof");
        // 2026-11-23：槍械平衡後子彈不再吃原版護甲值，防彈係數重新設定（鍵名 _v3，舊設定檔的數值不會蓋掉新預設）
        bulletIgnoresVanillaArmor = builder.comment("子彈傷害不吃原版護甲值（只算下面的防彈係數），穿什麼甲慢多少對每把槍都一致。改了要重開伺服器").define("bullet_ignores_vanilla_armor", true);
        bulletproofEnabled = builder.comment("是否啟用防彈").define("enabled", true);
        armorDurabilityMultiplier = builder.comment("所有防具的最大耐久度倍率（2.0 = 原版兩倍，例如鐵頭盔 165 → 330）。登入時同步到客戶端")
            .defineInRange("armor_durability_multiplier", 2.0, 0.1, 10.0);
        bulletproofHeadBodySplit = builder.comment("（已不使用：現在一律只算被打中部位的那一件防具）")
            .define("head_body_split", true);
        bulletproofLeather = builder.comment("皮革單件防彈減傷").defineInRange("leather_v5", 0.08, 0.0, 0.95);
        bulletproofChainmail = builder.comment("鎖鏈單件防彈減傷（占位）").defineInRange("chainmail_v5", 0.12, 0.0, 0.95);
        bulletproofIron = builder.comment("鐵甲單件防彈減傷").defineInRange("iron_v5", 0.18, 0.0, 0.95);
        bulletproofGold = builder.comment("金甲單件防彈減傷（占位）").defineInRange("gold_v5", 0.12, 0.0, 0.95);
        bulletproofDiamond = builder.comment("鑽石甲單件防彈減傷").defineInRange("diamond_v5", 0.28, 0.0, 0.95);
        bulletproofNetherite = builder.comment("獄髓甲單件防彈減傷").defineInRange("netherite_v5", 0.36, 0.0, 0.95);
        bulletproofTurtle = builder.comment("海龜殼單件防彈減傷（占位）").defineInRange("turtle_v5", 0.08, 0.0, 0.95);
        builder.pop();

        builder.comment("槍械平衡：不改槍械包，依每把槍的射速重新決定每發傷害，讓同類型的槍打死人的時間差不多。",
                "目標 TTK（秒）= 沒穿甲、近距離、全部打身體；穿全套鐵甲約再慢 25%（例：2.0 → 2.5 秒）。").push("gun_balance");
        gunBalanceEnabled = builder.comment("是否啟用槍械平衡（false = 照槍械包原本的數值）").define("enabled", true);
        gunDistanceFalloff = builder.comment("距離減傷（使用者回饋：改成兩段：門檻內全額、超過門檻固定一個比例；槍械包自己的距離減傷一律取消）").define("distance_falloff_v2", true);
        meleeLightDamage = builder.comment("刀子左鍵（輕擊）每刀傷害（使用者回饋平衡：原本 40 = 3 刀死；20 = 5 刀約 2.5 秒，跟槍差不多）").defineInRange("melee_light_damage_v1", 20.0, 0.0, 1000.0);
        meleeHeavyDamage = builder.comment("刀子右鍵（重擊）每刀傷害（原本 400 = 一刀死；55 = 兩刀死）").defineInRange("melee_heavy_damage_v1", 55.0, 0.0, 1000.0);
        meleeBackstabMultiplier = builder.comment("刀子打背後的傷害倍率（使用者回饋：雙倍）。背後 = 對方面向的反方向左右各 60 度內").defineInRange("melee_backstab_multiplier_v1", 2.0, 1.0, 10.0);
        meleeReach = builder.comment("刀子（lrtactical 近戰）的最遠攻擊距離（格，從眼睛量到對方身體）。打人與打方塊（挖方塊聲、破玻璃、扣耐久）共用這個距離。曾改成 1.75，使用者回饋整體再加 0.25＝2.0（v2 起），lrtactical 自己的上限也是 2").defineInRange("melee_reach_v2", 2.0, 0.5, 6.0);
        weaponModeThrowables = builder.comment("槍械模式「投擲物」：槍換成這些投擲物（格式同 /give）")
            .defineListAllowEmpty(List.of("weapon_mode_throwables_v2"), () -> List.of(
                "provinggrounds:frag_grenade", "provinggrounds:impact_grenade", "provinggrounds:incendiary_grenade",
                "provinggrounds:flash_grenade", "provinggrounds:smoke_grenade"), o -> o instanceof String);
        rifleTtk = builder.comment("步槍的目標 TTK（秒）").defineInRange("rifle_ttk_v3", 1.5, 0.2, 20.0);
        smgTtk = builder.comment("衝鋒槍的目標 TTK（秒）").defineInRange("smg_ttk_v3", 1.3, 0.2, 20.0);
        mgTtk = builder.comment("機槍的目標 TTK（秒）").defineInRange("mg_ttk_v3", 1.55, 0.2, 20.0);
        autoTtk = builder.comment("射手步槍（TACZ dmr）、半自動狙擊槍與未分類槍種的目標 TTK（秒）").defineInRange("auto_ttk_v2", 2.2, 0.2, 20.0); // 防彈減半後重新平衡（原本 2.0）
        pistolTtk = builder.comment("手槍的目標 TTK（秒）").defineInRange("pistol_ttk_v2", 2.6, 0.2, 20.0); // 防彈減半後重新平衡（原本 2.4）
        pistolShots = builder.comment("指定手槍「沒穿甲打身體幾發死」（槍ID=發數），讓初始手槍最弱、商店手槍一把比一把強；沒列到的手槍照 pistol_ttk")
            .defineList("pistol_shots_v3", java.util.List.of("tacz:cz75=15", "tacz:glock_17=13", "tacz:rhino357=5", "tacz:p320=8", "tacz:b93r=14", "tacz:deagle=4", "tacz:tec_9=28"),
                o -> o instanceof String);
        cz75HipSpread = builder.comment("CZ75 腰射（站、走、蹲、趴）散布倍率；1 = 原本，越大越不準").defineInRange("cz75_hip_spread_v1", 1.3, 0.1, 10.0);
        cz75AimSpread = builder.comment("CZ75 開鏡散布倍率；1 = 原本，越大越不準").defineInRange("cz75_aim_spread_v1", 1.5, 0.1, 10.0);
        shotgunShotDamage = builder.comment("霰彈槍每一發（所有彈丸加起來、近距離）的傷害；50 = 近距離 2 發").defineInRange("shotgun_shot_damage", 50.0, 1.0, 1000.0);
        sniperBoltRpm = builder.comment("（已不使用：現在照 TACZ 分類，sniper 且 bolt＝manual_action 才算栓動狙擊）").defineInRange("sniper_bolt_rpm", 200, 1, 2000);
        sniperBodyShots = builder.comment("栓動狙擊打身體幾發死（沒穿甲）").defineInRange("sniper_body_shots", 2, 1, 20);
        sniperHeadMultiplier = builder.comment("栓動狙擊的爆頭倍率至少多少（2.0 = 沒穿甲一發爆頭）").defineInRange("sniper_head_multiplier", 2.0, 1.0, 10.0);
        // 槍械有效距離（計劃書 42）：不限最遠射程，全額距離內 100%，之後線性遞減到結束距離，再遠維持最低比例。狙擊槍、爆炸性不遞減。
        shotgunFalloffStart = builder.comment("霰彈槍：幾格內全額傷害").defineInRange("shotgun_falloff_start_v3", 10.0, 0.0, 500.0);
        shotgunFalloffEnd = builder.comment("霰彈槍：到幾格時降到最低").defineInRange("shotgun_falloff_end_v3", 30.0, 0.0, 500.0);
        shotgunFalloffMin = builder.comment("霰彈槍：最遠的傷害比例").defineInRange("shotgun_falloff_min_v3", 0.15, 0.0, 1.0);
        pistolFalloffStart = builder.comment("手槍：幾格內全額傷害").defineInRange("pistol_falloff_start_v3", 20.0, 0.0, 500.0);
        pistolFalloffEnd = builder.comment("手槍：到幾格時降到最低").defineInRange("pistol_falloff_end_v3", 60.0, 0.0, 500.0);
        pistolFalloffMin = builder.comment("手槍：最遠的傷害比例").defineInRange("pistol_falloff_min_v3", 0.4, 0.0, 1.0);
        smgFalloffStart = builder.comment("衝鋒槍：幾格內全額傷害").defineInRange("smg_falloff_start_v3", 30.0, 0.0, 500.0);
        smgFalloffEnd = builder.comment("衝鋒槍：到幾格時降到最低").defineInRange("smg_falloff_end_v3", 80.0, 0.0, 500.0);
        smgFalloffMin = builder.comment("衝鋒槍：最遠的傷害比例").defineInRange("smg_falloff_min_v3", 0.45, 0.0, 1.0);
        rifleFalloffStart = builder.comment("步槍（與未分類槍種）：幾格內全額傷害").defineInRange("rifle_falloff_start_v3", 50.0, 0.0, 500.0);
        rifleFalloffEnd = builder.comment("步槍（與未分類槍種）：到幾格時降到最低").defineInRange("rifle_falloff_end_v3", 150.0, 0.0, 500.0);
        rifleFalloffMin = builder.comment("步槍（與未分類槍種）：最遠的傷害比例").defineInRange("rifle_falloff_min_v3", 0.6, 0.0, 1.0);
        mgFalloffStart = builder.comment("機槍：幾格內全額傷害").defineInRange("mg_falloff_start_v3", 60.0, 0.0, 500.0);
        mgFalloffEnd = builder.comment("機槍：到幾格時降到最低").defineInRange("mg_falloff_end_v3", 160.0, 0.0, 500.0);
        mgFalloffMin = builder.comment("機槍：最遠的傷害比例").defineInRange("mg_falloff_min_v3", 0.6, 0.0, 1.0);
        builder.pop();

        builder.comment("場地選擇（M 選單 →「場地選擇」）。一行一個場地：ID|名稱|旗標|x y z; x y z; …（多個座標隨機選一個）",
                "旗標：safe 安全區（玩家打不到彼此）、pvp 可以互打、ammo 給無限彈藥箱、clear 清槍與配件、clear_all 清所有戰鬥物品、respawn 死掉在場內重生、hidden 不顯示在選單",
                "預設值是舊版資料包的座標（大廳、訓練場、迷你死鬥 13 個出生點、跑庫塔）").push("venues");
        venueList = builder.defineListAllowEmpty(List.of("list"), () -> List.of(
                "lobby|大廳|safe,clear_all|-3.51 32 -0.17",
                "training|訓練場|safe,ammo|61.49 14 18.63",
                "minidm|迷你死鬥|pvp,ammo,respawn|123.36 14 15.68; 117.42 16 0.59; 123.63 16 0.61; 147.39 14 9.37; 158.35 14 0.67; 166.58 14 5.55; "
                    + "170.63 14 14.61; 128.32 14 24.36; 151.47 14 29.44; 175.62 14 23.38; 140.59 14 38.43; 132.37 14 33.41; 181.62 16 38.38",
                "parkour|跑庫塔|clear|-27.43 -62 416.55"), o -> o instanceof String s && s.contains("|"));
        venueMaxHealth = builder.comment("在場地裡的最大血量（舊版是 100）").defineInRange("max_health", 100.0, 1.0, 1024.0);
        venueSpecialDrops = builder.comment("迷你死鬥：玩家死亡時除了補血包再掉一個隨機特殊道具（管理員可用 /pg minidm_special on|off 切換）").define("minidm_special_drops", false);
        venueArmor = builder.comment("迷你死鬥全員護甲等級：0 無甲、1 白、2 藍、3 紫、4 紅（管理員也可以在大廳選單改）").defineInRange("minidm_armor", 0, 0, 4);
        venueAmmoBox = builder.comment("旗標 ammo 給的無限彈藥箱（格式同 /give）").define("ammo_box", "tacz:ammo_box{AllTypeCreative:1b}");
        builder.pop();

        builder.comment("管理員工具物品（浮空文字、箱子生成點）").push("admin_tools");
        adminTextDeleteRange = builder.comment("清除浮空文字：找最近一個的範圍（格）").defineInRange("text_delete_range", 16.0, 1.0, 256.0);
        adminTextUndoMax = builder.comment("復原刪除文字：最多保留幾筆刪除紀錄").defineInRange("text_undo_max", 10, 1, 100);
        adminSpawnViewRange = builder.comment("顯示箱子生成點：只畫玩家周圍幾格內的點").defineInRange("spawn_view_range", 64.0, 8.0, 512.0);
        builder.pop();

        builder.comment("中彈效果：被 TACZ 子彈打中時的擊退與畫面抖動。").push("combat");
        bulletKnockback = builder.comment("被子彈打中會不會被擊退（false = 完全不擊退）")
            .define("bullet_knockback", false);
        attackKnockback = builder.comment("被任何攻擊打中（子彈、近戰、爆炸、手榴彈…）會不會被擊退（false = 都不擊退；衝擊波、擊退盾、彈簧鞋照舊會推人）")
            .define("attack_knockback", false);
        bulletHurtShake = builder.comment("被子彈打中畫面會不會晃動（false = 不晃；玩家端在登入後才會讀到這個設定）")
            .define("bullet_hurt_shake", false);
        builder.pop();

        builder.comment("趴下：玩家按鍵（預設 C）趴下／站起來。").push("prone");
        proneEnabled = builder.comment("是否允許玩家自己趴下").define("enabled", true);
        proneCooldownSeconds = builder.comment("趴下後多久才能站起來、站起來後多久才能再趴下（秒；已由 1.0 減半為 0.5）")
            .defineInRange("cooldown_seconds_v2", 0.5, 0.0, 10.0);
        builder.pop();

        builder.comment("移動方式：按方向鍵自動奔跑；按「靜走」鍵（預設 Shift）慢慢走、腳步聲小；蹲下（預設 Ctrl）。按鍵都可以在按鍵設定改。",
            "腳步聲：奔跑比原版大聲（也傳得比較遠），靜走比較小聲；不同材質的地面聲音差異加大，比較好分辨。").push("movement");
        autoSprint = builder.comment("按方向鍵（往前）時自動奔跑").define("auto_sprint", true);
        preciseHitbox = builder.comment("精準命中：子彈要打到人物模型（頭、身體、手、腳）才算數，不再是比模型大的方柱").define("precise_hitbox", true);
        hitboxTolerance = builder.comment("精準命中：每個部位往外放寬幾格（護甲厚度、網路延遲；0.06 約 1 像素）").defineInRange("hitbox_tolerance", 0.06, 0.0, 0.5);
        elevatorSpeed = builder.comment("電梯平台最高速度（格/秒；起步與停靠會加減速；v2 起預設 4.5，舊鍵 v1 淘汰）").defineInRange("elevator_speed_v2", 4.5, 1.0, 20.0);
        elevatorStopSeconds = builder.comment("電梯每站停靠幾秒後才會再出發（車門開著的時間，到了自動關門；v2 起預設 7 秒，舊鍵 v1 淘汰）").defineInRange("elevator_stop_seconds_v2", 7.0, 0.5, 15.0);
        quietWalkSpeed = builder.comment("靜走速度：一般走路速度的幾倍").defineInRange("quiet_walk_speed", 0.6, 0.1, 1.0);
        stepVolumeSprint = builder.comment("奔跑腳步聲音量倍率（大於 1 也會傳得比較遠；原版 = 1）").defineInRange("step_volume_sprint", 2.0, 0.0, 8.0);
        stepVolumeWalk = builder.comment("一般走路腳步聲音量倍率").defineInRange("step_volume_walk", 1.0, 0.0, 8.0);
        stepVolumeQuiet = builder.comment("靜走腳步聲音量倍率").defineInRange("step_volume_quiet", 0.3, 0.0, 8.0);
        stepMaterialContrast = builder.comment("不同材質地面的聲音差異（0 = 原版，1 = 預設加強，越大差越多）").defineInRange("step_material_contrast", 1.0, 0.0, 3.0);
        builder.pop();

        builder.comment("小地圖發現敵人：要「真的看到」才會標在小地圖上（BR）").push("spotting");
        spotRange = builder.comment("幾格內看得到站著的敵人").defineInRange("spot_range", 64.0, 1.0, 512.0);
        spotRangeCrouch = builder.comment("幾格內看得到蹲著的敵人").defineInRange("spot_range_crouch", 40.0, 1.0, 512.0);
        spotRangeProne = builder.comment("幾格內看得到趴下或倒地的敵人").defineInRange("spot_range_prone", 24.0, 1.0, 512.0);
        spotAngle = builder.comment("敵人要在準星幾度以內").defineInRange("spot_angle", 25.0, 1.0, 90.0);
        spotCloseRange = builder.comment("近距離（幾格內）角度放寬").defineInRange("spot_close_range", 16.0, 0.0, 512.0);
        spotCloseAngle = builder.comment("近距離時敵人要在準星幾度以內").defineInRange("spot_close_angle", 45.0, 1.0, 90.0);
        spotDelayTicks = builder.comment("要連續看到幾 tick 才標記（20 tick = 1 秒；檢查每 5 tick 一次）").defineInRange("spot_delay_ticks", 10, 0, 200);
        builder.pop();

        builder.comment("彈藥分類：把各槍械包的子彈歸成 5 大類，槍改吃對應的大類彈藥。",
                "大類彈藥由槍械包 provinggrounds_ammo 提供（伺服器與玩家的 tacz 資料夾都要放）。",
                "清單裡是原本的子彈 ID（命名空間:名稱）；不在任何清單裡的子彈維持原樣。",
                "修改後要重新進入伺服器才會在玩家端生效。")
            .push("ammo");
        ammoEnabled = builder.comment("是否啟用彈藥分類").define("enabled", true);
        ammoLight = ammoList(builder, "light", "輕型彈藥（手槍、衝鋒槍）",
            "tacz:9mm", "tacz:45acp", "tacz:57x28", "tacz:762x25", "tacz:46x30", "tacz:22wmr", "suffuse:.22wmr",
            "suffuse:7.65x20mm", "suffuse:6x35mm", "tacz:357mag", "suffuse:44mag", "tacz:50ae", "tacz:500mag");
        ammoMedium = ammoList(builder, "medium", "中型彈藥（突擊步槍、輕機槍）",
            "tacz:556x45", "tacz:545x39", "suffuse:545x39", "tacz:762x39", "tacz:58x42", "suffuse:6.8tvcm", "tacz:68x51fury", "tacz:300blk");
        ammoHeavy = ammoList(builder, "heavy", "重型彈藥（戰鬥步槍、精確射手步槍、狙擊槍）",
            "tacz:308", "tacz:30_06", "tacz:338", "suffuse:338nm", "suffuse:.408ct", "tacz:50bmg", "tacz:762x54",
            "tacz:792x57", "tacz:45_70", "suffuse:14.5x114mm", "suffuse:12.7x55");
        ammoShotgun = ammoList(builder, "shotgun", "霰彈",
            "tacz:12g", "suffuse:23mm", "suffuse:boomstickshot");
        ammoHeavyWeapon = ammoList(builder, "heavy_weapon", "重火力彈藥（榴彈、火箭）",
            "tacz:40mm", "suffuse:35x32mm", "tacz:rpg_rocket", "suffuse:120mm");
        builder.pop();

        special = new com.provinggrounds.special.SpecialConfig(builder); // 特殊物品（計畫書 4）
        arena = new com.provinggrounds.modes.arena.ArenaConfig(builder); // 團隊死鬥／佔點／槍王之王
    }

    private static ForgeConfigSpec.ConfigValue<List<? extends String>> ammoList(
            ForgeConfigSpec.Builder builder, String key, String comment, String... defaults) {
        return builder.comment(comment + " → provinggrounds:" + key)
            .defineListAllowEmpty(List.of(key), () -> List.of(defaults), o -> o instanceof String s && s.contains(":"));
    }

    private static boolean isRatio(Object o) {
        return o instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() < 1; // 0 = 縮到一個點（最終圈）
    }

    /** BR 內疾跑速度（格/秒）。 */
    public double brSprintSpeed() {
        return VANILLA_SPRINT_SPEED * brSpeedMultiplier.get();
    }
}
