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
 * 檔案: ReviveProgressPacket.java
 * 目的: 伺服器 → 客戶端。非大逃殺模式的扶起讀條（計畫書 V-04）：用和大逃殺同一個讀條畫法。
 *       kind 沿用 ClientBRState：0 清除、1 正在扶隊友、2 隊友正在扶你；progress 0～1。
 */
public record ReviveProgressPacket(byte kind, float progress) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ReviveProgressPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "revive_progress"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ReviveProgressPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ReviveProgressPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeFloat(progress);
    }

    public static ReviveProgressPacket decode(RegistryFriendlyByteBuf buf) {
        return new ReviveProgressPacket(buf.readByte(), buf.readFloat());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.client.ClientReviveState.set(kind, progress)));
}

    public static void handle(ReviveProgressPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
