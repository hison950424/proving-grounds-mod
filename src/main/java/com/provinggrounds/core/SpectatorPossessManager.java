package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PossessMenuPacket;
import com.provinggrounds.network.SyncPossessedTargetPacket;
import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: SpectatorPossessManager.java
 * 目的: 觀戰附身（計畫書 Y-01、Y-03）。
 *   Y-01：任何模式只要觀戰者的相機（ServerPlayer#getCamera）鎖在另一位玩家或 AI 身上，就自動建立「觀戰者 → 目標」綁定，
 *         每 2 tick 只對這位觀戰者單點送出目標的快捷欄、副手、選中格、血量、護甲、槍膛與備彈（SyncPossessedTargetPacket）。
 *         沒人附身的目標零封包。相機放開、目標消失或對局結束就解除並通知客戶端清空。
 *   Y-03：大逃殺陣亡時隊友還活著 → 直接附身隊友（M 選單可換人或去跑酷塔）；全隊團滅才進跑酷塔。
 *         蹲下脫離（相機回到自己）同一個 tick 內送進跑酷塔，任何路徑都不會停在自由飛行。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class SpectatorPossessManager {

    private static final int SYNC_EVERY = 2;
    /** 觀戰者 → 目前綁定的目標（實體編號）。 */
    private static final Map<UUID, Integer> BOUND = new HashMap<>();

    private SpectatorPossessManager() {}

    // ── 公開入口 ─────────────────────────────────────────────────────────────

    /** 解除附身：伺服器綁定、客戶端快照一併清掉（所有退出觀戰的場合統一走這裡）。 */
    public static void stopPossessing(ServerPlayer p) {
        if (BOUND.remove(p.getUUID()) != null) PGNetwork.sendTo(p, SyncPossessedTargetPacket.clear());
    }

    public static boolean isPossessing(UUID spectator) {
        return BOUND.containsKey(spectator);
    }

    // ── 同步 ────────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (!SESSIONS.isEmpty()) tickSessions(server);
        if (server.getTickCount() % SYNC_EVERY != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ServerPlayer target = p.isSpectator() && p.getCamera() instanceof ServerPlayer t && t != p && t.isAlive() ? t : null;
            if (target == null) {
                stopPossessing(p);
                continue;
            }
            BOUND.put(p.getUUID(), target.getId());
            PGNetwork.sendTo(p, snapshot(target));
        }
        BOUND.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static SyncPossessedTargetPacket snapshot(ServerPlayer t) {
        Inventory inv = t.getInventory();
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) hotbar.add(inv.getItem(i).copy());
        ItemStack held = t.getMainHandItem();
        int loaded = -1, reserve = -1;
        if (com.provinggrounds.compat.GunCompat.classify(held) != com.provinggrounds.compat.GunClass.NONE) {
            loaded = PgGunOps.loaded(held);
            reserve = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (PgGunOps.isAmmoFor(held, s)) reserve += s.getCount();
            }
        }
        boolean gun = loaded >= 0;
        float aimP = gun ? Math.max(0f, Math.min(1f, com.provinggrounds.compat.GunCompat.aimProgress(t))) : 0f;
        boolean aiming = aimP > 0.02f;
        boolean reloading = gun && com.provinggrounds.compat.GunCompat.isReloading(t);
        return new SyncPossessedTargetPacket(t.getId(), t.getGameProfile().getName(), hotbar, t.getOffhandItem().copy(), inv.selected,
            t.getHealth(), t.getMaxHealth(), t.getArmorValue(), loaded, reserve, aiming, aimP, reloading);
    }

    // ── Y-03 大逃殺陣亡：自動附身隊友／跑酷塔 ─────────────────────────────────

    public static final byte STATE_NONE = 0, STATE_WATCH = 1, STATE_TOWER = 2;
    /** 大逃殺陣亡者目前的狀態（只有這個 Map 裡的人受本管理器控制，不給自由飛行）。 */
    private static final Map<UUID, Byte> SESSIONS = new HashMap<>();

    public static boolean hasSession(UUID id) { return SESSIONS.containsKey(id); }

    /** 可以觀戰的同隊存活隊友（排除自己、敵隊、已陣亡者）。 */
    private static List<ServerPlayer> aliveMates(ServerPlayer p) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
            if (o == p || !o.isAlive() || !br.isAliveParticipant(o.getUUID())) continue;
            if (TeamManager.get().isSameTeam(p.getUUID(), o.getUUID())) out.add(o);
        }
        return out;
    }

    /** 陣亡瞬間：還有存活隊友就直接附身他（不傳跑酷塔）；沒有就什麼都不做，由全隊團滅流程送進跑酷塔。 */
    public static void beginDeathWatch(ServerPlayer p) {
        List<ServerPlayer> mates = aliveMates(p);
        if (mates.isEmpty()) return;
        watch(p, mates.get(0));
    }

    private static void watch(ServerPlayer p, ServerPlayer mate) {
        SESSIONS.put(p.getUUID(), STATE_WATCH);
        p.setGameMode(GameType.SPECTATOR);
        p.setCamera(mate);
        notifyState(p, STATE_WATCH);
        p.displayClientMessage(Component.literal("正在觀看：" + mate.getGameProfile().getName() + "（按 M 切換隊友或前往跑酷塔）").withStyle(ChatFormatting.AQUA), true);
    }

    /**
     * 統一的跑酷塔入口（全隊團滅、選單「前往跑酷塔」、蹲下脫離都走這裡）：
     * 先放開附身、清客戶端快照，再切冒險模式傳進跑酷塔。找不到跑酷塔時不放開相機（寧可不離開也不讓人自由飛行）。
     */
    public static boolean sendPlayerToParkourTower(ServerPlayer p) {
        Venue parkour = VenueManager.byId("parkour");
        if (parkour == null) return false;
        if (p.getCamera() != p) p.setCamera(p);
        stopPossessing(p);
        VenueManager.enter(p, parkour, false); // 內含傳送與冒險模式
        SESSIONS.put(p.getUUID(), STATE_TOWER);
        notifyState(p, STATE_TOWER);
        p.displayClientMessage(Component.literal("已回到跑酷塔").withStyle(ChatFormatting.GRAY), true);
        return true;
    }

    /** 全隊團滅走原本流程送進跑酷塔之後，記錄成「在跑酷塔」（選單才知道要不要顯示按鈕）。 */
    public static void markTower(ServerPlayer p) {
        SESSIONS.put(p.getUUID(), STATE_TOWER);
        notifyState(p, STATE_TOWER);
    }

    /** 復活、對局結束、全隊團滅走原本流程時：放開相機並忘記這位的狀態（不傳送、不改遊戲模式）。 */
    public static void release(ServerPlayer p) {
        if (SESSIONS.remove(p.getUUID()) == null) return;
        if (p.getCamera() != p) p.setCamera(p);
        stopPossessing(p);
        notifyState(p, STATE_NONE);
    }

    private static void notifyState(ServerPlayer p, byte state) {
        List<PossessMenuPacket.Entry> list = new ArrayList<>();
        if (state != STATE_NONE) for (ServerPlayer m : aliveMates(p)) list.add(new PossessMenuPacket.Entry(m.getUUID(), m.getGameProfile().getName()));
        PGNetwork.sendTo(p, PossessMenuPacket.list(state, list));
    }

    public static void onMenuPacket(@Nullable ServerPlayer p, PossessMenuPacket pkt) {
        if (p == null) return;
        Byte state = SESSIONS.get(p.getUUID());
        if (state == null) {
            PGNetwork.sendTo(p, PossessMenuPacket.list(STATE_NONE, List.of()));
            return;
        }
        switch (pkt.action()) {
            case PossessMenuPacket.REQUEST -> notifyState(p, state);
            case PossessMenuPacket.PICK -> {
                for (ServerPlayer m : aliveMates(p)) {
                    if (m.getUUID().equals(pkt.target())) {
                        watch(p, m);
                        return;
                    }
                }
                p.displayClientMessage(Component.literal("這位隊友已經不能觀戰了").withStyle(ChatFormatting.RED), true);
                notifyState(p, state);
            }
            case PossessMenuPacket.EXIT -> {
                if (state == STATE_WATCH) sendPlayerToParkourTower(p);
            }
            default -> { }
        }
    }

    /** 每 tick：蹲下脫離→立即傳進跑酷塔；目標陣亡→換下一位；沒有隊友→跑酷塔；被復活或對局結束→放開。 */
    private static void tickSessions(MinecraftServer server) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        for (UUID id : new ArrayList<>(SESSIONS.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                SESSIONS.remove(id);
                continue;
            }
            if (!br.isParticipant(id) || br.isAliveParticipant(id)) {
                release(p);
                continue;
            }
            if (SESSIONS.get(id) != STATE_WATCH) continue;
            Entity cam = p.getCamera();
            if (cam == p) { // 蹲下脫離：同一個 tick 內送進跑酷塔，沒有自由飛行的空檔
                if (!sendPlayerToParkourTower(p)) {
                    List<ServerPlayer> mates = aliveMates(p);
                    if (!mates.isEmpty()) p.setCamera(mates.get(0));
                }
                continue;
            }
            if (cam instanceof ServerPlayer t && t.isAlive() && br.isAliveParticipant(t.getUUID())) continue;
            List<ServerPlayer> mates = aliveMates(p);
            if (!mates.isEmpty()) watch(p, mates.get(0));
            else if (!sendPlayerToParkourTower(p)) release(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        BOUND.remove(id);
        SESSIONS.remove(id);
    }
}
