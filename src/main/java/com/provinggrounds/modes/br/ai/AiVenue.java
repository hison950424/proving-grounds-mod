package com.provinggrounds.modes.br.ai;

import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueCombat;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiVenue.java
 * 目的: 大廳「迷你死鬥」場地裡的 AI（第 11 批）。管理員在大廳選單指定人數，伺服器就生成這麼多 AI 放進迷你死鬥場地，
 *       全部是孤狼（跟所有人互打）。它們不是任何對局的參賽者：沒有對局時才存在，正式遊戲開始（大逃殺、團隊模式）一律收掉。
 *       AI 的大腦問比賽狀況走 {@link AiMatch}（Kind.VENUE）；死亡規則、配裝還原由 VenueCombat 處理，這裡只管生成、移除、
 *       「死幾次換槍」的計數與就地復活。
 *       場地裡沒有真人的時候 AI 不動（不白白消耗伺服器）。
 * 執行者：伺服器。
 */
public final class AiVenue {

    /** 目前場上的迷你死鬥 AI（依生成順序）。 */
    private static final Set<UUID> IDS = new LinkedHashSet<>();
    /** 換場識別碼：每次名單重建就加一，讓小隊黑板等場次資料作廢。 */
    private static long epoch = 1;
    /** 「有真人在迷你死鬥」的快取（每 tick 算一次）。 */
    private static long humansCheckedAt = -1;
    private static boolean humansCached;

    private AiVenue() {}

    // ── 查詢 ────────────────────────────────────────────────────────────────

    /** 場上有迷你死鬥 AI。 */
    public static boolean active() { return !IDS.isEmpty(); }

    public static int count() { return IDS.size(); }

    public static boolean isMember(UUID id) { return IDS.contains(id); }

    static long epoch() { return epoch; }

    @Nullable
    private static ServerPlayer find(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList().getPlayer(id);
    }

    /** 人在迷你死鬥場地裡（真人或 AI 都一樣；不在對局中）。 */
    static boolean inDeathmatch(UUID id) {
        ServerPlayer p = find(id);
        return p != null && VenueCombat.inDeathmatch(p);
    }

    /** 在迷你死鬥裡而且活著、能打（不是旁觀）。 */
    static boolean fighting(UUID id) {
        ServerPlayer p = find(id);
        return p != null && p.isAlive() && !p.isSpectator() && VenueCombat.inDeathmatch(p);
    }

    /** 迷你死鬥場地裡有沒有真人（沒有就讓 AI 待命）。每 tick 只算一次。 */
    static boolean humansPresent() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return false;
        long now = server.getTickCount();
        if (now == humansCheckedAt) return humansCached;
        humansCheckedAt = now;
        humansCached = false;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof AiPlayer) && p.isAlive() && !p.isSpectator() && VenueCombat.inDeathmatch(p)) {
                humansCached = true;
                break;
            }
        }
        return humansCached;
    }

    /** 迷你死鬥場地（旗標 pvp 的第一個）；沒設定回傳 null。 */
    @Nullable
    public static Venue venue() {
        for (Venue v : VenueManager.venues()) if (v.has("pvp")) return v;
        return null;
    }

    // ── 人數管理（管理員從大廳選單）─────────────────────────────────────────

    /** 把迷你死鬥 AI 調成 want 位。成功回傳 null，否則回傳原因。 */
    @Nullable
    public static String setCount(MinecraftServer server, int want) {
        want = Math.max(0, Math.min(AiRoster.maxAi(), want));
        if (want > 0 && venue() == null) return "找不到迷你死鬥場地（伺服器設定的場地沒有 pvp 旗標）。";
        if (want > IDS.size() && !com.provinggrounds.core.GameManager.get().isInLobby()) return "遊戲進行中不能新增迷你死鬥 AI。";
        List<UUID> order = new ArrayList<>(IDS);
        while (order.size() > want) {
            UUID last = order.remove(order.size() - 1);
            AiManager.despawnOne(server, last);
        }
        while (order.size() < want) {
            UUID id = spawnOne(server);
            if (id == null) break;
            order.add(id);
        }
        epoch++;
        return null;
    }

    @Nullable
    private static UUID spawnOne(MinecraftServer server) {
        Venue v = venue();
        if (v == null) return null;
        String name = null;
        for (int n = 1; n < 1000; n++) { // 名字取最小的空編號；同名永遠同一個 UUID（玩家存檔不會越積越多）
            String cand = String.format("DM%02d", n);
            UUID cid = idOf(cand);
            if (!IDS.contains(cid)) { name = cand; break; }
        }
        if (name == null) return null;
        UUID id = idOf(name);
        AiPlayer p;
        try {
            p = AiManager.spawnVenue(server, name, id);
        } catch (RuntimeException ex) {
            com.provinggrounds.ProvingGroundsMod.LOGGER.error("Failed to spawn venue AI {}", name, ex);
            return null;
        }
        IDS.add(id);
        VenueManager.enter(p, v, false); // 傳到場內、記成目前場地、套血量加成
        AiManager.rollLoadout(p);
        AiManager.giveRolledGuns(p);
        AiManager.resetDeathRoll(id);
        return id;
    }

    private static UUID idOf(String name) {
        return UUID.nameUUIDFromBytes(("ProvingGroundsAI:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** 全部收掉（正式遊戲開始、沒有真人在線）。 */
    public static void removeAll(MinecraftServer server) {
        if (IDS.isEmpty()) return;
        AiManager.despawnVenue(server);
        IDS.clear();
        epoch++;
    }

    /** AiManager 整批移除時呼叫：忘記名單。 */
    static void forgetAll() {
        if (IDS.isEmpty()) return;
        IDS.clear();
        epoch++;
    }

    /** AiManager 單獨移除一位時呼叫。 */
    static void forget(UUID id) { IDS.remove(id); }

    // ── 死亡就地復活 ────────────────────────────────────────────────────────

    /**
     * AI 在迷你死鬥陣亡：AI 沒有客戶端按不了「重生」，所以取消死亡、補滿血、清狀態，再補發重生事件，
     * 讓場地重生（VenueManager.onRespawn）與配裝還原（VenueCombat.onRespawn）照真人同一套流程跑。
     */
    public static void revive(ServerPlayer ai) {
        ai.setHealth(ai.getMaxHealth());
        ai.removeAllEffects();
        ai.clearFire();
        ai.fallDistance = 0;
        ai.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        ai.setPose(Pose.STANDING);
        ai.deathTime = 0;
        ai.invulnerableTime = 0;
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(ai, false));
    }
}
