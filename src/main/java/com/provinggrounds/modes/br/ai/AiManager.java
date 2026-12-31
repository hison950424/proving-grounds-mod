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
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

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
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AiManager {

    private static final Map<UUID, AiPlayer> ACTIVE = new LinkedHashMap<>();

    private AiManager() {}

    @Nullable
    public static AiPlayer get(UUID id) { return ACTIVE.get(id); }

    /** 目前場上的 AI。 */
    static java.util.Collection<AiPlayer> all() { return ACTIVE.values(); }

    /** 依名單生成全部 AI（BattleRoyaleMode.start 呼叫）。生成失敗的略過並記錄。 */
    public static List<ServerPlayer> spawnAll(MinecraftServer server, List<AiRoster.Entry> roster) {
        despawn(server); // 不清單體強度：大廳剛設定好的要帶進這一局
        List<ServerPlayer> out = new ArrayList<>();
        for (AiRoster.Entry e : roster) {
            try {
                out.add(spawn(server, e));
            } catch (RuntimeException ex) {
                ProvingGroundsMod.LOGGER.error("Failed to spawn AI {}", e.name(), ex);
            }
        }
        return out;
    }

    /**
     * 團隊模式（團隊死鬥、佔點）開局前呼叫：生成名單裡的 AI，不預先分隊（由 ArenaMode.assignTeams 與真人一起平均分到紅藍），
     * 並替每位 AI 抽一組隨機配槍（走真人同一份規則）。AI 已在玩家清單裡，所以隨後的 participants(server) 會包含它們。
     */
    public static List<ServerPlayer> spawnArena(MinecraftServer server, List<AiRoster.Entry> roster) {
        despawn(server);
        List<ServerPlayer> out = new ArrayList<>();
        for (AiRoster.Entry e : roster) {
            try {
                AiPlayer p = spawn(server, e, false);
                // 管理員在大廳指定了紅隊（1）或藍隊（2）：先放進去，ArenaMode.assignTeams 只會替沒隊的人補位
                if (e.team() == 1 || e.team() == 2) TeamManager.get().assignTeam(p, TeamManager.Team.of(e.team()));
                rollLoadout(p);
                resetDeathRoll(e.id());
                out.add(p);
            } catch (RuntimeException ex) {
                ProvingGroundsMod.LOGGER.error("Failed to spawn AI {}", e.name(), ex);
            }
        }
        return out;
    }

    /** 抽一組隨機配槍（一把大槍、一把小槍、兩種不同投擲物）。只用團隊死鬥槍庫裡的槍，配件用該槍的預設。 */
    public static void rollLoadout(ServerPlayer ai) {
        var rnd = ai.getRandom();
        com.provinggrounds.modes.arena.GunLoadout l = new com.provinggrounds.modes.arena.GunLoadout();
        var arsenal = com.provinggrounds.modes.arena.GunLoadouts.ARSENAL;
        List<String> large = new ArrayList<>(), small = new ArrayList<>();
        arsenal.guns(true).values().forEach(large::addAll);
        arsenal.guns(false).values().forEach(small::addAll);
        if (!large.isEmpty()) l.large = large.get(rnd.nextInt(large.size()));
        if (!small.isEmpty()) l.small = small.get(rnd.nextInt(small.size()));
        List<String> th = new ArrayList<>(com.provinggrounds.modes.arena.GunLoadout.THROWABLES);
        java.util.Collections.shuffle(th, new java.util.Random(rnd.nextLong()));
        l.setThrowable(true, th.get(0));
        l.setThrowable(false, th.get(1));
        for (String gun : new String[] { l.large, l.small }) { // 玩家的槍預設是裸槍；AI 仍裝整套預設配件
            if (gun.isEmpty()) continue;
            for (var en : arsenal.aiDefaults(gun).entrySet()) l.setAttachment(gun, en.getKey(), en.getValue(), arsenal);
        }
        com.provinggrounds.modes.arena.GunLoadouts.set(ai, l);
    }

    /** 每位 AI 還要死幾次才換一次槍（各自隨機 2～4 次；團隊死鬥、佔點、迷你死鬥共用）。 */
    private static final Map<UUID, Integer> DEATH_ROLL = new java.util.HashMap<>();

    /** 重抽「死幾次後換槍」的次數（生成時、換槍後呼叫）。 */
    static void resetDeathRoll(UUID id) {
        DEATH_ROLL.put(id, 2 + java.util.concurrent.ThreadLocalRandom.current().nextInt(3));
    }

    /** 這位 AI 又死了一次：到了該換槍的次數就回傳 true（並重抽下一輪的次數）；不是 AI 一律 false。 */
    public static boolean deathRollDue(UUID id) {
        if (!ACTIVE.containsKey(id)) return false;
        int left = DEATH_ROLL.getOrDefault(id, 2 + java.util.concurrent.ThreadLocalRandom.current().nextInt(3)) - 1;
        if (left > 0) {
            DEATH_ROLL.put(id, left);
            return false;
        }
        resetDeathRoll(id);
        return true;
    }

    /** 把 GunLoadouts 裡這位 AI 的配槍（一大一小）做成實體槍放進第 1、2 格（迷你死鬥用；團隊模式由各模式自己發）。 */
    public static void giveRolledGuns(ServerPlayer ai) {
        com.provinggrounds.modes.arena.GunLoadout l = com.provinggrounds.modes.arena.GunLoadouts.get(ai);
        var arsenal = com.provinggrounds.modes.arena.GunLoadouts.ARSENAL;
        var inv = ai.getInventory();
        inv.setItem(com.provinggrounds.modes.br.HotbarRules.LARGE_A, arsenal.build(l, l.large, true));
        inv.setItem(com.provinggrounds.modes.br.HotbarRules.LARGE_B, arsenal.build(l, l.small, true));
    }

    /** 迷你死鬥：生成一位孤狼 AI（不分隊、不加進大廳名單）。位置與裝備由 AiVenue 處理。 */
    static AiPlayer spawnVenue(MinecraftServer server, String name, UUID id) {
        return spawn(server, new AiRoster.Entry(id, name, 0), false);
    }

    /** 單獨移除一位 AI（迷你死鬥調整人數）。 */
    static void despawnOne(MinecraftServer server, UUID id) {
        AiPlayer p = ACTIVE.remove(id);
        AiVenue.forget(id);
        if (p != null) release(server, p);
    }

    /** 移除所有迷你死鬥 AI（正式遊戲開始、沒有真人）；不動別的 AI。 */
    static void despawnVenue(MinecraftServer server) {
        for (AiPlayer p : new ArrayList<>(ACTIVE.values())) {
            if (!AiVenue.isMember(p.getUUID())) continue;
            ACTIVE.remove(p.getUUID());
            release(server, p);
        }
        LobbyManager.get().broadcast();
    }

    private static void release(MinecraftServer server, AiPlayer p) {
        DEATH_ROLL.remove(p.getUUID());
        AiDifficultyResolver.clearOverride(p.getUUID());
        p.getInventory().clearContent();
        TeamManager.get().unassign(p);
        com.provinggrounds.core.EvoShieldSystem.resetPlayer(p.getUUID());
        com.provinggrounds.venue.VenueManager.leave(p);
        if (server.getPlayerList().getPlayer(p.getUUID()) == p) server.getPlayerList().remove(p);
    }

    private static AiPlayer spawn(MinecraftServer server, AiRoster.Entry e) {
        return spawn(server, e, true);
    }

    private static AiPlayer spawn(MinecraftServer server, AiRoster.Entry e, boolean assign) {
        AiIds.add(e.id());
        AiPlayer p = new AiPlayer(server, server.overworld(), new GameProfile(e.id(), e.name()));
        server.getPlayerList().placeNewPlayer(new AiConnection(), p);
        // 上一場留下的玩家存檔可能是旁觀模式：一律改回參賽狀態
        p.getPersistentData().remove(LobbyManager.SPECTATOR_TAG);
        p.getPersistentData().remove(LobbyManager.JOIN_AFTER_TAG);
        p.getPersistentData().remove(BattleRoyaleMode.RESTORE_TAG);
        p.stopRiding();
        p.setGameMode(GameType.ADVENTURE);
        if (assign) TeamManager.get().assignTeam(p, TeamManager.Team.of(e.team()));
        ACTIVE.put(e.id(), p);
        return p;
    }

    /** 移除全部 AI（對局結束）：單體強度與反應計時一併清空。 */
    public static void despawnAll(MinecraftServer server) {
        AiDifficultyResolver.clearOverrides();
        despawn(server);
    }

    private static void despawn(MinecraftServer server) {
        AiReactionHelper.clearAll();
        AiVenue.forgetAll();
        DEATH_ROLL.clear();
        if (ACTIVE.isEmpty()) return;
        List<AiPlayer> list = new ArrayList<>(ACTIVE.values());
        ACTIVE.clear();
        for (AiPlayer p : list) {
            p.getInventory().clearContent();
            TeamManager.get().unassign(p);
            com.provinggrounds.core.EvoShieldSystem.resetPlayer(p.getUUID());
            if (server.getPlayerList().getPlayer(p.getUUID()) == p) server.getPlayerList().remove(p);
        }
        LobbyManager.get().broadcast();
    }

    /** 線上有沒有真人。 */
    public static boolean anyHumanOnline(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().anyMatch(p -> !(p instanceof AiPlayer));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        MinecraftServer server = event.getServer();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        boolean arena = com.provinggrounds.modes.arena.ArenaManager.isRunning();
        if (!br.isRunning() && !arena) {
            if (AiVenue.active()) { // 迷你死鬥 AI：沒有真人在線就收掉，其餘照舊留在場上
                if (!anyHumanOnline(server)) AiVenue.removeAll(server);
                return;
            }
            despawnAll(server); // 保險：比賽已經結束
        } else if (AiVenue.active()) {
            AiVenue.removeAll(server); // 正式遊戲開始：迷你死鬥 AI 一律收掉
        } else if (!anyHumanOnline(server)) {
            ProvingGroundsMod.LOGGER.info("No human players online; stopping the AI match.");
            if (arena) com.provinggrounds.modes.arena.ArenaManager.forceStop();
            else br.forceStop(true);
            GameManager.get().reset();
        }
    }

    /** AI 丟出的投擲物：生成時照它真實的初速、重力、阻力解算，改成飛向預定落點（低拋煙幕約 8 tick 落地）。 */
    @SubscribeEvent
    public static void onThrowableSpawn(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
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

    /** AI 受傷：只告訴它傷害大約從哪個方向來。 */
    @SubscribeEvent
    public static void onDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof AiPlayer ai && event.getAmount() > 0) {
            ai.hurtBy(event.getSource(), event.getAmount(), ai.getHealth() - event.getAmount());
        }
    }

    /** 傷害全被護盾吃掉時沒有扣血事件，由 EvoShieldSystem 直接通知。 */
    public static void shieldHit(AiPlayer ai, net.minecraft.world.damagesource.DamageSource source, float amount) {
        ai.hurtBy(source, amount, ai.getHealth());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        despawnAll(event.getServer());
    }
}
