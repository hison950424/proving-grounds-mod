package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.GameManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: MenuRequestPacket.java
 * 目的: 客戶端 → 伺服器。玩家打開主選單時送出，伺服器回傳 {@link MenuDataPacket}
 *       （戰績、地圖清單、是否為管理員、目前遊戲狀態）。
 */
public record MenuRequestPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MenuRequestPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "menu_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MenuRequestPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MenuRequestPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {}

    public static MenuRequestPacket decode(RegistryFriendlyByteBuf buf) {
        return new MenuRequestPacket();
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (player == null) return;
            PGNetwork.sendTo(player, build(player));
            PGNetwork.sendTo(player, com.provinggrounds.core.LobbyManager.get().buildPacket(player.level().getServer()));
            com.provinggrounds.core.LobbyManager.get().sendLobbyMapImage(player);
        });
}

    static MenuDataPacket build(ServerPlayer player) {
        PlayerDataManager.PlayerStats s = PlayerDataManager.get().getStats(player);
        int level = s.getLevel();
        List<MenuDataPacket.MapEntry> maps = new ArrayList<>();
        for (MapRegistry.BRMap m : MapRegistry.get(player.level().getServer()).all()) {
            maps.add(new MenuDataPacket.MapEntry(m.id, m.name, m.lootPoints.size(), m.centerX, m.centerZ, m.radius));
        }
        String status;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isRunning() && br.getMap() != null) {
            status = "BR 進行中（地圖 #" + br.getMap().id + "）";
        } else if (com.provinggrounds.modes.arena.ArenaManager.current() != null) {
            status = com.provinggrounds.modes.arena.ArenaManager.current().title() + " 進行中";
        } else if (GameManager.get().isInLobby()) {
            status = "大廳";
        } else {
            status = GameManager.get().getMode() + " 進行中";
        }
        return new MenuDataPacket(s.kills, s.deaths, s.assists, s.wins, s.xp, level,
            PlayerDataManager.xpForNextLevel(level), com.provinggrounds.core.PgServerCompat.hasOp(player),
            GameManager.get().isInLobby(), status, maps,
            com.provinggrounds.venue.VenueManager.visible().stream().map(com.provinggrounds.venue.Venue::name).toList(),
            com.provinggrounds.core.LobbyManager.arenaMapChoices(player.level().getServer()).stream()
                .map(a -> new MenuDataPacket.ArenaMapEntry(a[0], a[1])).toList());
    }

    /** 場地清單等資料變動時（例如新生成團隊地圖），主動推送最新選單資料給所有線上玩家。 */
    public static void sendToAll(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PGNetwork.sendTo(p, build(p));
        }
    }

    public static void handle(MenuRequestPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
