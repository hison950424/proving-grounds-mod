package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: MatchTime.java
 * 目的: 大逃殺的對局時段（[battle_royale] match_time_of_day：0 白天、1 黃昏、2 晚上、3 隨機）。
 *   比賽開始時把時間設成選定時段並停止日夜循環（每 20 tick 校正）；比賽結束還原成白天與原本的日夜循環規則。
 *   晚上時 AI 的最大索敵距離打折（{@link #night()}）。執行者：伺服器。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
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
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        boolean running = BattleRoyaleMode.get().isRunning();
        if (running && active < 0) {
            int choice = setting();
            active = choice >= 0 && choice < TICKS.length ? choice : server.overworld().getRandom().nextInt(TICKS.length);
            GameRules rules = server.getGlobalGameRules();
            savedDaylight = rules.get(GameRules.ADVANCE_TIME);
            rules.set(GameRules.ADVANCE_TIME, false, server);
            setTime(server, TICKS[active]);
        } else if (!running && active >= 0) {
            active = -1;
            server.getGlobalGameRules().set(GameRules.ADVANCE_TIME, savedDaylight, server);
            setTime(server, LOBBY_TICKS);
        } else if (running && server.getTickCount() % 20 == 0) {
            setTime(server, TICKS[active]);
        }
    }

    private static void setTime(MinecraftServer server, long time) {
        if (PgServerCompat.getOverworldDayTime(server) % 24000 != time) PgServerCompat.setOverworldDayTime(server, time);
    }
}
