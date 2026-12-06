package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: StatsLeaderboardPacket.java
 * 目的: 伺服器 → 客戶端。全服大逃殺排行（計畫書 B5），伺服器算一次、所有看板共用；
 *       只送給站在看板附近的玩家，最多每 10 秒一次（資料有變動才送）。客戶端依玩家選的欄位排序、顯示前 10 名。
 */
public record StatsLeaderboardPacket(List<Entry> entries) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<StatsLeaderboardPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "stats_leaderboard"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatsLeaderboardPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), StatsLeaderboardPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** ranks：競技四排位（單、雙、三、四）各 3 個數字：積分、場數、勝場。 */
    public record Entry(UUID id, String name, int wins, int games, int kills, int deaths, int assists, int level, int[] ranks) {
        public double kd() { return deaths == 0 ? kills : (double) kills / deaths; }
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeUUID(e.id()); buf.writeUtf(e.name());
            buf.writeVarInt(e.wins()); buf.writeVarInt(e.games()); buf.writeVarInt(e.kills());
            buf.writeVarInt(e.deaths()); buf.writeVarInt(e.assists()); buf.writeVarInt(e.level());
            buf.writeVarIntArray(e.ranks());
        }
    }

    public static StatsLeaderboardPacket decode(RegistryFriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Entry(buf.readUUID(), buf.readUtf(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarIntArray(12)));
        }
        return new StatsLeaderboardPacket(list);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.ClientStatsBoard.setLeaderboard(entries)));
}

    public static void handle(StatsLeaderboardPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
