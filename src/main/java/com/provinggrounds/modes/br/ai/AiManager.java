package com.provinggrounds.modes.br.ai;

import com.mojang.authlib.GameProfile;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.LobbyManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiManager.java
 * 目的: AI 敵人的生成與移除。開局時依大廳名單（AiRoster）生成、加入玩家清單與隊伍；
 *       比賽結束、強制停止、伺服器關閉時移除。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AiManager {

    private static final Map<UUID, AiPlayer> ACTIVE = new LinkedHashMap<>();

    private AiManager() {}

    @Nullable
    public static AiPlayer get(UUID id) { return ACTIVE.get(id); }

    /** 目前場上的 AI。 */
    static java.util.Collection<AiPlayer> all() { return ACTIVE.values(); }

    /** 依名單生成全部 AI（BattleRoyaleMode.start 呼叫）。生成失敗的略過並記錄。 */
    public static List<ServerPlayer> spawnAll(MinecraftServer server, List<AiRoster.Entry> roster) {
        despawn(server);
        List<ServerPlayer> out = new ArrayList<>();
        for (AiRoster.Entry e : roster) {
            try {
                out.add(spawn(server, e));
            } catch (RuntimeException ex) {
                ProvingGroundsMod.LOGGER.error("Failed to spawn AI {}", e.name(), ex);
            }
        }
        ProvingGroundsMod.LOGGER.info("Spawned {} / {} AI players for Battle Royale.", out.size(), roster.size());
        return out;
    }

    private static AiPlayer spawn(MinecraftServer server, AiRoster.Entry e) {
        AiIds.add(e.id());
        AiPlayer p = new AiPlayer(server, server.overworld(), new GameProfile(e.id(), e.name()));
        server.getPlayerList().placeNewPlayer(new AiConnection(), p, net.minecraft.server.network.CommonListenerCookie.createInitial(p.getGameProfile(), false));
        p.connection.markClientLoaded();
        // 上一場留下的玩家存檔可能是旁觀模式：一律改回參賽狀態
        p.getPersistentData().remove(LobbyManager.SPECTATOR_TAG);
        p.getPersistentData().remove(LobbyManager.JOIN_AFTER_TAG);
        p.getPersistentData().remove(BattleRoyaleMode.RESTORE_TAG);
        p.stopRiding();
        p.setGameMode(GameType.ADVENTURE);
        TeamManager.get().assignTeam(p, TeamManager.Team.of(e.team()));
        ACTIVE.put(e.id(), p);
        AiFrameCache.invalidate();
        return p;
    }

    /** 移除全部 AI（對局結束）：單體強度覆寫一併清空。 */
    public static void despawnAll(MinecraftServer server) {
        AiDifficultyResolver.clearOverrides();
        despawn(server);
    }

    private static void despawn(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        List<AiPlayer> list = new ArrayList<>(ACTIVE.values());
        ACTIVE.clear();
        AiFrameCache.invalidate();
        for (AiPlayer p : list) {
            p.getInventory().clearContent();
            TeamManager.get().unassign(p);
            if (server.getPlayerList().getPlayer(p.getUUID()) == p) server.getPlayerList().remove(p);
        }
        LobbyManager.get().broadcast();
    }

    /** 線上有沒有真人。 */
    public static boolean anyHumanOnline(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().anyMatch(p -> !(p instanceof AiPlayer));
    }

    @SubscribeEvent
    public static void onServerTickPre(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre event) {
        if (!ACTIVE.isEmpty()) { // tick 開頭：重建煙幕與小隊名單快取
            AiFrameCache.refresh(ACTIVE.values().iterator().next().level());
        }
    }

    @SubscribeEvent
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        MinecraftServer server = event.getServer();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isRunning()) {
            despawnAll(server); // 保險：比賽已經結束
        } else if (!anyHumanOnline(server)) {
            ProvingGroundsMod.LOGGER.info("No human players online; stopping the AI match.");
            br.forceStop(true);
            GameManager.get().reset();
        }
    }

    /** AI 丟出的投擲物：生成時照它真實的初速、重力、阻力解算，改成飛向預定落點（低拋煙幕約 8 tick 落地）。 */
    @SubscribeEvent
    public static void onThrowableSpawn(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) || !AiBallistics.isThrowable(event.getEntity())
            || !(event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile thrown)
            || !(thrown.getOwner() instanceof AiPlayer ai) || thrown.tickCount > 40) return;
        AiCombat.Toss toss = ai.takeToss();
        if (toss == null) return;
        net.minecraft.world.phys.Vec3 to = toss.to().add(0, 0.15, 0);
        double speed = thrown.getDeltaMovement().length();
        if (toss.low()) {
            // 近距離輕拋：飛久一點、初速低，落地才不會彈飛十幾格
            double h = Math.hypot(to.x - thrown.getX(), to.z - thrown.getZ());
            int flight = h <= AiConfig.lightThrowRange() ? net.minecraft.util.Mth.clamp((int) Math.round(h * 1.4), 10, 16) : 16;
            thrown.setDeltaMovement(AiBallistics.lob(thrown.position(), to, AiBallistics.gravity(thrown), flight));
        } else if (speed > 0.1) {
            thrown.setDeltaMovement(AiBallistics.solve(level, thrown, to, speed, toss.high()));
        }
    }

    /** 閃光彈引爆（原生閃光彈引爆瞬間呼叫）：每位 AI 依距離、遮擋與夾角判定致盲。 */
    public static void notifyFlashDetonated(net.minecraft.world.level.Level level, net.minecraft.world.phys.Vec3 pos) {
        if (ACTIVE.isEmpty() || level.isClientSide()) return;
        for (AiPlayer ai : ACTIVE.values()) {
            if (ai.level() == level) ai.flashed(pos);
        }
    }

    /** AI 受傷：只告訴它傷害大約從哪個方向來。 */
    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof AiPlayer ai && event.getInflictedDamage() > 0) {
            ai.hurtBy(event.getSource(), event.getInflictedDamage(), ai.getHealth());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        despawnAll(event.getServer());
    }
}
