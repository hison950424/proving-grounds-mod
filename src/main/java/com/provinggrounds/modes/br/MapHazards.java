package com.provinggrounds.modes.br;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.BRQuicksand;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: MapHazards.java
 * 目的: 大逃殺的地圖環境危害（第 20 批）。一張地圖最多一種，只在大逃殺進行中（第一階段起）生效：
 *   焦土廢城＝輻射毒水（站在水裡每秒扣血，真實傷害，護盾不擋）；
 *   腐蝕之地＝酸雨（隔一段時間下一場，頭上沒有遮蔽的人每秒扣血，真實傷害；用原版天氣當畫面）；
 *   赤砂帝國＝流沙（站在 {@link BRQuicksand#block()} 上緩速）；
 *   極光要塞＝暴風雪（排程；頭上沒遮蔽的人每秒凍傷（可選減速），沿用酸雨的天氣與避雨判定）；
 *   緋櫻古城＝鐘樓（開局蓋幾座鐘樓，敲鐘讓周圍敵人對敲鐘者整隊發光，細節在 {@link MapBells}）。
 *   山吹城＝機關城（橋、山道、城門可開關，細節在 {@link CastleMechanisms}；只有新版生成地形才有）。
 *   鐵灣港城＝貨輪定時靠港（細節在 {@link CargoShip}）；萬象大陸＝無人偵查熱氣球（細節在 {@link ReconBalloons}）。
 *   經典等其他地圖沒有機制；非大逃殺模式完全不呼叫這裡。
 * 傷害一律用原版圈外傷害（OUTSIDE_BORDER）：護盾引擎不接管、不震動畫面、不打斷祭壇讀條，與毒圈同一套規則。
 * 辨識地圖靠名稱（與預設地圖的顯示名稱一致）；數值全在設定 [battle_royale.map_hazards]。
 * AI 讀這裡的靜態查詢（{@link #inToxicWater}、{@link #acidRaining}、{@link #exposedAt}、{@link #toxicWaterOn}、{@link #quicksandOn}）避開危害，
 * 只看方塊與天氣，不碰任何敵人資訊。
 */
public final class MapHazards {

    private MapHazards() {}

    public enum Kind { NONE, TOXIC_WATER, ACID_RAIN, QUICKSAND, BLIZZARD, BELL, CASTLE, CARGO, BALLOON }

    private static volatile Kind active = Kind.NONE;
    private static volatile boolean raining;

    /** 累計的遊戲 tick（只在第一階段起、每次 tick() 加上 period）。 */
    private static long ticks;
    private static long nextRain;
    private static long rainEnd;
    private static boolean warned;
    @Nullable private static Boolean savedWeatherCycle;
    private static final Map<UUID, Long> LAST_HINT = new HashMap<>();

    /** 依地圖名稱決定這張圖的機制（名稱與預設地圖的顯示名稱一致；手工匯入的腐蝕之地也靠名稱）。 */
    public static Kind kindOf(@Nullable String mapName) {
        if (mapName == null) return Kind.NONE;
        return switch (mapName.trim()) {
            case "焦土廢城" -> Kind.TOXIC_WATER;
            case "腐蝕之地" -> Kind.ACID_RAIN;
            case "赤砂帝國" -> Kind.QUICKSAND;
            case "極光要塞" -> Kind.BLIZZARD;
            case "緋櫻古城" -> Kind.BELL;
            case "山吹城" -> Kind.CASTLE;
            case "鐵灣港城" -> Kind.CARGO;
            case "萬象大陸" -> Kind.BALLOON;
            default -> Kind.NONE;
        };
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 生命週期
    // ═════════════════════════════════════════════════════════════════════════

    /** 開局呼叫（BattleRoyaleMode.start）。 */
    public static void begin(ServerLevel level, MapRegistry.BRMap map) {
        reset();
        if (!PGConfig.SERVER.hazardsEnabled.get()) return;
        active = kindOf(map.name);
        if (isWeather(active)) {
            GameRules rules = level.getServer().getGameRules();
            savedWeatherCycle = rules.getBoolean(GameRules.RULE_WEATHER_CYCLE);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
            level.setWeatherParameters(24000, 0, false, false); // 開局先放晴，雨只由這裡排程
            nextRain = (firstDelay() + level.getRandom().nextInt(61)) * 20L;
        }
        if (active == Kind.BELL) MapBells.place(level, map);
    }

    /** 對局結束或強制停止（BattleRoyaleMode.clearState）。可重複呼叫。 */
    public static void stop(@Nullable net.minecraft.server.MinecraftServer server) {
        if (active == Kind.BELL) MapBells.restore();
        if (isWeather(active) && server != null) {
            if (savedWeatherCycle != null) server.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(savedWeatherCycle, server);
            ServerLevel level = server.overworld();
            if (level != null && raining) level.setWeatherParameters(24000, 0, false, false);
        }
        reset();
    }

    private static void reset() {
        active = Kind.NONE;
        raining = false;
        ticks = 0;
        nextRain = 0;
        rainEnd = 0;
        warned = false;
        savedWeatherCycle = null;
        LAST_HINT.clear();
    }

    public static Kind kind() { return active; }

    /** 這張圖有機制時，BattleRoyaleMode 每幾 tick 呼叫一次 {@link #tick}（0＝不用呼叫）。 */
    public static int period() {
        return switch (active) {
            case TOXIC_WATER, ACID_RAIN, BLIZZARD -> 20;
            case QUICKSAND -> 5;
            default -> 0;
        };
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每次呼叫（第一階段起，targets＝活著、站在地面、在線的參賽者含 AI）
    // ═════════════════════════════════════════════════════════════════════════

    public static void tick(ServerLevel level, List<ServerPlayer> targets) {
        int period = period();
        if (period <= 0) return;
        ticks += period;
        switch (active) {
            case TOXIC_WATER -> {
                float dmg = PGConfig.SERVER.hazardToxicWaterDamage.get().floatValue();
                for (ServerPlayer p : targets) {
                    if (!inToxicWater(p)) continue;
                    hurt(p, dmg);
                    hint(p, "☣ 輻射毒水！快離開水裡", ChatFormatting.GREEN);
                }
            }
            case ACID_RAIN, BLIZZARD -> tickRain(level, targets);
            case QUICKSAND -> {
                int level1 = PGConfig.SERVER.hazardQuicksandSlowLevel.get();
                if (level1 <= 0) return;
                for (ServerPlayer p : targets) {
                    if (!onQuicksand(p)) continue;
                    p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 12, level1 - 1, false, false, false));
                    hint(p, "陷進流沙了，移動變慢", ChatFormatting.GOLD);
                }
            }
            default -> {}
        }
    }

    private static void tickRain(ServerLevel level, List<ServerPlayer> targets) {
        PGConfig c = PGConfig.SERVER;
        if (!raining) {
            long warn = warningSec() * 20L;
            if (!warned && warn > 0 && ticks >= nextRain - warn && ticks < nextRain) {
                warned = true;
                broadcast(targets, active == Kind.BLIZZARD ? "⚠ 暴風雪逼近，即將來襲，趕快找屋頂" : "⚠ 烏雲聚集，酸雨即將降下，趕快找屋頂", ChatFormatting.YELLOW);
            }
            if (ticks >= nextRain) startRain(level, targets);
            return;
        }
        if (ticks >= rainEnd) {
            stopRain(level, targets);
            return;
        }
        boolean blizzard = active == Kind.BLIZZARD;
        float dmg = (blizzard ? c.hazardBlizzardDamage.get() : c.hazardAcidRainDamage.get()).floatValue();
        int slow = blizzard ? c.hazardBlizzardSlowLevel.get() : 0;
        for (ServerPlayer p : targets) {
            if (!exposedTo(level, p)) continue;
            hurt(p, dmg);
            if (slow > 0) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, slow - 1, false, false, false));
            if (blizzard) hint(p, "❄ 暴風雪凍傷中！快找屋頂", ChatFormatting.AQUA);
            else hint(p, "☣ 酸雨腐蝕中！快找屋頂", ChatFormatting.GREEN);
        }
    }

    private static void startRain(ServerLevel level, List<ServerPlayer> targets) {
        PGConfig c = PGConfig.SERVER;
        long len = Math.round(durationSec() * 20L * (0.8 + level.getRandom().nextDouble() * 0.4));
        raining = true;
        rainEnd = ticks + len;
        warned = false;
        level.setWeatherParameters(0, (int) len + 100, true, false);
        if (active == Kind.BLIZZARD) broadcast(targets, "❄ 暴風雪來襲！頭上沒有遮蔽的人會持續凍傷", ChatFormatting.AQUA);
        else broadcast(targets, "☣ 酸雨降下了！頭上沒有遮蔽的人會持續受傷", ChatFormatting.GREEN);
        for (ServerPlayer p : targets) p.playNotifySound(SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.6f, 1.2f);
    }

    private static void stopRain(ServerLevel level, List<ServerPlayer> targets) {
        PGConfig c = PGConfig.SERVER;
        raining = false;
        level.setWeatherParameters(24000, 0, false, false);
        int min = intervalMin(), max = Math.max(min, intervalMax());
        nextRain = ticks + (min + level.getRandom().nextInt(max - min + 1)) * 20L;
        broadcast(targets, active == Kind.BLIZZARD ? "暴風雪停了" : "酸雨停了", ChatFormatting.GRAY);
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 查詢（玩家與 AI 共用）
    // ═════════════════════════════════════════════════════════════════════════

    /** 焦土廢城進行中（AI 尋路加權用，取值很便宜）。 */
    public static boolean toxicWaterOn() {
        return active == Kind.TOXIC_WATER && BattleRoyaleMode.get().isRunning();
    }

    /** 赤砂帝國進行中（AI 尋路加權用）。 */
    public static boolean quicksandOn() {
        return active == Kind.QUICKSAND && BattleRoyaleMode.get().isRunning();
    }

    /** 酸雨正在下。 */
    public static boolean acidRaining() {
        return raining && active == Kind.ACID_RAIN && BattleRoyaleMode.get().isRunning();
    }

    /** 暴風雪正在下（極光要塞）。 */
    public static boolean blizzardRaging() {
        return raining && active == Kind.BLIZZARD && BattleRoyaleMode.get().isRunning();
    }

    /** 酸雨或暴風雪正在下（頭上沒遮蔽的人會受傷，AI 找屋頂躲用這個）。 */
    public static boolean harmfulWeather() {
        return raining && isWeather(active) && BattleRoyaleMode.get().isRunning();
    }

    /** 預警已發出、酸雨或暴風雪還沒開始（AI 提早找屋頂用；預警本來就對全體玩家廣播）。 */
    public static boolean weatherIncoming() {
        return warned && !raining && isWeather(active) && BattleRoyaleMode.get().isRunning();
    }

    /** 身體泡在毒水裡（只在焦土廢城進行中成立；任何水都算）。 */
    public static boolean inToxicWater(Entity e) {
        if (!toxicWaterOn()) return false;
        return e.isInWater() || e.level().getFluidState(e.blockPosition()).is(FluidTags.WATER);
    }

    /** 站在流沙上（腳下那格是流沙方塊）。 */
    public static boolean onQuicksand(Entity e) {
        if (!quicksandOn()) return false;
        BlockPos below = BlockPos.containing(e.getX(), e.getY() - 0.1, e.getZ());
        return e.level().getBlockState(below).is(BRQuicksand.block());
    }

    /** 酸雨正在下而且這個人頭上沒有遮蔽。 */
    public static boolean exposedTo(Level level, Entity e) {
        return harmfulWeather() && exposedAt(level, e.getX(), e.getEyeY(), e.getZ());
    }

    /** 這個位置（眼睛高度）頭上沒有任何擋雨的方塊（與原版降雨同一套：第一個會擋動作或有流體的方塊以上才淋得到）。 */
    public static boolean exposedAt(Level level, double x, double eyeY, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        return Mth.floor(eyeY) >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 內部
    // ═════════════════════════════════════════════════════════════════════════

    private static boolean isWeather(Kind k) { return k == Kind.ACID_RAIN || k == Kind.BLIZZARD; }

    private static int firstDelay() { return active == Kind.BLIZZARD ? PGConfig.SERVER.hazardBlizzardFirstDelay.get() : PGConfig.SERVER.hazardAcidFirstDelay.get(); }
    private static int warningSec() { return active == Kind.BLIZZARD ? PGConfig.SERVER.hazardBlizzardWarning.get() : PGConfig.SERVER.hazardAcidWarning.get(); }
    private static int durationSec() { return active == Kind.BLIZZARD ? PGConfig.SERVER.hazardBlizzardDuration.get() : PGConfig.SERVER.hazardAcidDuration.get(); }
    private static int intervalMin() { return active == Kind.BLIZZARD ? PGConfig.SERVER.hazardBlizzardIntervalMin.get() : PGConfig.SERVER.hazardAcidIntervalMin.get(); }
    private static int intervalMax() { return active == Kind.BLIZZARD ? PGConfig.SERVER.hazardBlizzardIntervalMax.get() : PGConfig.SERVER.hazardAcidIntervalMax.get(); }

    private static void hurt(ServerPlayer p, float amount) {
        if (amount <= 0) return;
        p.hurt(p.damageSources().outOfBorder(), amount);
        p.hurtMarked = false; // 與毒圈一樣：不把位置送回客戶端，免得每秒像被推一下
    }

    /** 動作列提示：每位玩家至少隔 3 秒才提示一次，免得蓋掉別的讀條提示。 */
    private static void hint(ServerPlayer p, String text, ChatFormatting color) {
        long now = ticks;
        Long last = LAST_HINT.get(p.getUUID());
        if (last != null && now - last < 60) return;
        LAST_HINT.put(p.getUUID(), now);
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    private static void broadcast(List<ServerPlayer> targets, String text, ChatFormatting color) {
        Component msg = Component.literal(text).withStyle(color, ChatFormatting.BOLD);
        for (ServerPlayer p : targets) p.sendSystemMessage(msg);
    }
}
