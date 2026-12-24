package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ModeStatsEvents.java
 * 目的: 迷你死鬥（場地旗標 pvp）的累計數據：擊殺、死亡、傷害。對局中的參賽者不算。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ModeStatsEvents {

    public static final String MINI_DM = "minidm";

    private ModeStatsEvents() {}

    private static boolean inMiniDm(ServerPlayer p) {
        Venue v = VenueManager.current(p);
        return v != null && v.has("pvp") && !ArenaManager.isParticipant(p.getUUID())
            && !com.provinggrounds.modes.BattleRoyaleMode.get().isAliveParticipant(p.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim)
                || !(event.getSource().getEntity() instanceof ServerPlayer attacker) || attacker == victim) return;
        if (!inMiniDm(victim) || !inMiniDm(attacker)) return;
        PlayerDataManager.get().addFreeStats(attacker, MINI_DM, 0, 0, Math.min(event.getAmount(), victim.getHealth()));
    }

    /** 打在護盾上的傷害（EvoShieldSystem 呼叫）。 */
    public static void addDamage(ServerPlayer attacker, ServerPlayer victim, float amount) {
        if (inMiniDm(victim) && inMiniDm(attacker)) PlayerDataManager.get().addFreeStats(attacker, MINI_DM, 0, 0, amount);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim) || !inMiniDm(victim)) return;
        PlayerDataManager.get().addFreeStats(victim, MINI_DM, 0, 1, 0);
        if (event.getSource().getEntity() instanceof ServerPlayer killer && killer != victim && inMiniDm(killer)) {
            PlayerDataManager.get().addFreeStats(killer, MINI_DM, 1, 0, 0);
        }
    }
}
