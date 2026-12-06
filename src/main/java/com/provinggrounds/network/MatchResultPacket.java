package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.modes.br.MatchResult;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: MatchResultPacket.java
 * 目的: 伺服器 → 客戶端。一場 BR 的結算數據（計畫書 B4）。結算時送給所有線上玩家（open = true 會開啟畫面），
 *       /pg result 也用這個封包把最近一場再送一次。客戶端會保留最近一場。
 */
public record MatchResultPacket(MatchResult result, boolean open) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MatchResultPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "match_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MatchResultPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MatchResultPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        result.encode(buf);
        buf.writeBoolean(open);
    }

    public static MatchResultPacket decode(RegistryFriendlyByteBuf buf) {
        return new MatchResultPacket(MatchResult.decode(buf), buf.readBoolean());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.MatchResultScreen.receive(result, open)));
}

    public static void handle(MatchResultPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
