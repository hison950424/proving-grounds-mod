package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: MatchTime.java
 * 目的: 大逃殺的對局時段（[battle_royale] match_time_of_day：0 白天、1 黃昏、2 晚上、3 隨機）。
 *   比賽開始時把時間設成選定時段並停止日夜循環（每 20 tick 校正）；比賽結束還原成白天與原本的日夜循環規則。
 *   晚上時 AI 的最大索敵距離打折（{@link #night()}）。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MatchTime {

    public static final String[] NAMES = { "白天", "黃昏", "晚上", "隨機" };
    private static final long[] TICKS = { 1000, 12500, 18000 };
    private static final long LOBBY_TICKS = 1000;

    /** 進行中這一場的時段（-1 = 沒有套用中）。 */
    private static int active = -1;
    private static boolean savedDaylight = true;

    private MatchTime() {}

    /** 目前的設定值（0～3）。 */
    public static int setting() {
        try {
            return PGConfig.SERVER.brMatchTime.get();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    /** 這一場是不是晚上。 */
    public static boolean night() { return active == 2; }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        boolean running = BattleRoyaleMode.get().isRunning();
        if (running && active < 0) {
            int choice = setting();
            active = choice >= 0 && choice < TICKS.length ? choice : server.overworld().random.nextInt(TICKS.length);
            GameRules.BooleanValue rule = server.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
            savedDaylight = rule.get();
            rule.set(false, server);
            setTime(server, TICKS[active]);
        } else if (!running && active >= 0) {
            active = -1;
            server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(savedDaylight, server);
            setTime(server, LOBBY_TICKS);
        } else if (running && server.getTickCount() % 20 == 0) {
            setTime(server, TICKS[active]);
        }
    }

    private static void setTime(MinecraftServer server, long time) {
        ServerLevel level = server.overworld();
        if (level.getDayTime() % 24000 != time) level.setDayTime(time);
    }
}
