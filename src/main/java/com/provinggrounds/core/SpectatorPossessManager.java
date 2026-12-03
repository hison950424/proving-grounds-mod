package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PossessMenuPacket;
import com.provinggrounds.network.SyncPossessedTargetPacket;
import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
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
 *   Y-03：大逃殺陣亡後待在跑酷塔的玩家，用選單挑存活的同隊隊友進入附身（只在同隊內，不給自由飛行）；
 *         蹲下脫離（相機回到自己）或沒有隊友可看時，同一個 tick 內傳回原本的跑酷塔位置並恢復冒險模式。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class SpectatorPossessManager {

    private static final int SYNC_EVERY = 2;
    /** 觀戰者 → 目前綁定的目標（實體編號）。 */
    private static final Map<UUID, Integer> BOUND = new HashMap<>();
    /** 跑酷塔觀戰中的人 → 進入附身前的位置（脫離時傳回）。 */
    private record Tower(ServerLevel level, Vec3 pos, float yRot, float xRot) {}
    private static final Map<UUID, Tower> TOWER = new HashMap<>();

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
        if (!TOWER.isEmpty()) tickTower(server);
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
            loaded = TaczBot.loaded(held);
            reserve = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (TaczBot.isAmmoFor(held, s)) reserve += s.getCount();
            }
        }
        return new SyncPossessedTargetPacket(t.getId(), t.getGameProfile().getName(), hotbar, t.getOffhandItem().copy(), inv.selected,
            t.getHealth(), t.getMaxHealth(), t.getArmorValue(), loaded, reserve);
    }

    // ── Y-03 跑酷塔 ──────────────────────────────────────────────────────────

    /** 在大逃殺陣亡、現在待在跑酷塔的人。 */
    private static boolean inTower(ServerPlayer p) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isParticipant(p.getUUID()) || br.isAliveParticipant(p.getUUID())) return false;
        Venue v = VenueManager.current(p);
        return v != null && v.id().equals("parkour");
    }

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

    public static void onMenuPacket(@Nullable ServerPlayer p, PossessMenuPacket pkt) {
        if (p == null) return;
        boolean allowed = TOWER.containsKey(p.getUUID()) || inTower(p);
        switch (pkt.action()) {
            case PossessMenuPacket.REQUEST -> {
                List<PossessMenuPacket.Entry> list = new ArrayList<>();
                if (allowed) for (ServerPlayer m : aliveMates(p)) list.add(new PossessMenuPacket.Entry(m.getUUID(), m.getGameProfile().getName()));
                PGNetwork.sendTo(p, PossessMenuPacket.list(list));
            }
            case PossessMenuPacket.PICK -> {
                if (!allowed) return;
                for (ServerPlayer m : aliveMates(p)) {
                    if (m.getUUID().equals(pkt.target())) {
                        startTower(p, m);
                        return;
                    }
                }
                p.displayClientMessage(Component.literal("這位隊友已經不能觀戰了").withStyle(ChatFormatting.RED), true);
            }
            case PossessMenuPacket.EXIT -> {
                if (TOWER.containsKey(p.getUUID())) endTower(p);
            }
            default -> { }
        }
    }

    private static void startTower(ServerPlayer p, ServerPlayer mate) {
        TOWER.computeIfAbsent(p.getUUID(), k -> new Tower(p.serverLevel(), p.position(), p.getYRot(), p.getXRot()));
        p.setGameMode(GameType.SPECTATOR);
        p.setCamera(mate);
        p.displayClientMessage(Component.literal("正在觀看：" + mate.getGameProfile().getName() + "（按蹲下回到跑酷塔）").withStyle(ChatFormatting.AQUA), true);
    }

    /** 每 tick 檢查跑酷塔觀戰者：蹲下脫離、目標陣亡、被復活、對局結束。 */
    private static void tickTower(MinecraftServer server) {
        for (UUID id : new ArrayList<>(TOWER.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                TOWER.remove(id);
                continue;
            }
            BattleRoyaleMode br = BattleRoyaleMode.get();
            if (!br.isParticipant(id) || br.isAliveParticipant(id)) { // 對局結束或被祭壇復活：交給原本的流程
                TOWER.remove(id);
                if (p.getCamera() != p) p.setCamera(p);
                stopPossessing(p);
                continue;
            }
            Entity cam = p.getCamera();
            if (cam == p) { // 蹲下脫離：立刻傳回，不留自由飛行的空檔
                endTower(p);
                continue;
            }
            if (cam instanceof ServerPlayer t && t.isAlive() && br.isAliveParticipant(t.getUUID())) continue;
            List<ServerPlayer> mates = aliveMates(p);
            if (mates.isEmpty()) endTower(p);
            else startTower(p, mates.get(0));
        }
    }

    private static void endTower(ServerPlayer p) {
        Tower t = TOWER.remove(p.getUUID());
        if (p.getCamera() != p) p.setCamera(p);
        stopPossessing(p);
        p.setGameMode(GameType.ADVENTURE);
        if (t != null) p.teleportTo(t.level(), t.pos().x, t.pos().y, t.pos().z, t.yRot(), t.xRot());
        p.displayClientMessage(Component.literal("已回到跑酷塔").withStyle(ChatFormatting.GRAY), true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        BOUND.remove(id);
        TOWER.remove(id);
    }
}
