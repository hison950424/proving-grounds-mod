package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientMenuData;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: MenuDataPacket.java
 * 目的: 伺服器 → 客戶端。主選單需要的資料：玩家戰績、等級、地圖清單、是否為管理員、遊戲狀態。
 */
public record MenuDataPacket(
    int kills, int deaths, int assists, int wins,
    long xp, int level, long nextLevelXp,
    boolean isOp, boolean inLobby, String status,
    List<MapEntry> maps,
    List<String> venues, // 場地選擇（名稱，順序同 VenueManager.visible）
    List<ArenaMapEntry> arenaMaps // 團隊模式場地（順序同 LobbyManager.arenaMapChoices）
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MenuDataPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "menu_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MenuDataPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MenuDataPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public record MapEntry(int id, String name, int lootPoints, double cx, double cz, double radius) {}
    public record ArenaMapEntry(String id, String name) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(kills);
        buf.writeVarInt(deaths);
        buf.writeVarInt(assists);
        buf.writeVarInt(wins);
        buf.writeVarLong(xp);
        buf.writeVarInt(level);
        buf.writeVarLong(nextLevelXp);
        buf.writeBoolean(isOp);
        buf.writeBoolean(inLobby);
        buf.writeUtf(status, 128);
        buf.writeVarInt(maps.size());
        for (MapEntry m : maps) {
            buf.writeVarInt(m.id());
            buf.writeUtf(m.name(), 64);
            buf.writeVarInt(m.lootPoints());
            buf.writeDouble(m.cx());
            buf.writeDouble(m.cz());
            buf.writeDouble(m.radius());
        }
        buf.writeVarInt(venues.size());
        for (String v : venues) buf.writeUtf(v, 64);
        buf.writeVarInt(arenaMaps.size());
        for (ArenaMapEntry a : arenaMaps) {
            buf.writeUtf(a.id(), 64);
            buf.writeUtf(a.name(), 64);
        }
    }

    public static MenuDataPacket decode(RegistryFriendlyByteBuf buf) {
        int kills = buf.readVarInt(), deaths = buf.readVarInt(), assists = buf.readVarInt(), wins = buf.readVarInt();
        long xp = buf.readVarLong();
        int level = buf.readVarInt();
        long next = buf.readVarLong();
        boolean isOp = buf.readBoolean(), inLobby = buf.readBoolean();
        String status = buf.readUtf(128);
        int n = Math.min(buf.readVarInt(), 256);
        List<MapEntry> maps = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            maps.add(new MapEntry(buf.readVarInt(), buf.readUtf(64), buf.readVarInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        int vn = Math.min(buf.readVarInt(), 64);
        List<String> venues = new ArrayList<>(vn);
        for (int i = 0; i < vn; i++) venues.add(buf.readUtf(64));
        int an = Math.min(buf.readVarInt(), 64);
        List<ArenaMapEntry> arenaMaps = new ArrayList<>(an);
        for (int i = 0; i < an; i++) arenaMaps.add(new ArenaMapEntry(buf.readUtf(64), buf.readUtf(64)));
        return new MenuDataPacket(kills, deaths, assists, wins, xp, level, next, isOp, inLobby, status, maps, venues, arenaMaps);
    }

    public double kd() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientMenuData.set(this));
}

    public static void handle(MenuDataPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
