package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: StatsPersonalPacket.java
 * 目的: 伺服器 → 客戶端。玩家自己的大逃殺累計數據（計畫書 B5）。登入、打完一場、升級時各送一次給本人，
 *       客戶端存起來，所有數據看板的「個人數據」畫面都用這份，看板再多也不增加封包。
 */
public record StatsPersonalPacket(String name, int level, long xp, long xpToNext, int games, int wins, int kills, int deaths,
                                  int assists, int bestKills, int rankWins, int rankKills) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<StatsPersonalPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "stats_personal"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatsPersonalPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), StatsPersonalPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(name);
        buf.writeVarInt(level);
        buf.writeVarLong(xp);
        buf.writeVarLong(xpToNext);
        buf.writeVarInt(games); buf.writeVarInt(wins); buf.writeVarInt(kills); buf.writeVarInt(deaths);
        buf.writeVarInt(assists); buf.writeVarInt(bestKills); buf.writeVarInt(rankWins); buf.writeVarInt(rankKills);
    }

    public static StatsPersonalPacket decode(RegistryFriendlyByteBuf buf) {
        return new StatsPersonalPacket(buf.readUtf(), buf.readVarInt(), buf.readVarLong(), buf.readVarLong(),
            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.ClientStatsBoard.setPersonal(this)));
}

    public double kd() { return deaths == 0 ? kills : (double) kills / deaths; }

    public static void handle(StatsPersonalPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
