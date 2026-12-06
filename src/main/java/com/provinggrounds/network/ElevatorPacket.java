package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.block.ElevatorEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ElevatorPacket.java
 * 目的: 客戶端 → 伺服器（計畫書 7 A5）。玩家站在電梯方塊上「剛按下」跳躍鍵（up = true）或蹲下鍵（up = false）。
 *   以前伺服器用「離地往上移動」猜跳躍、用蹲下狀態判斷，會被傳送後的位置回報、自動跳躍、走上台階誤觸發；
 *   改成客戶端只在按鍵按下的那一下送一次，伺服器再確認站在電梯上與冷卻。
 */
public record ElevatorPacket(boolean up) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ElevatorPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "elevator"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ElevatorPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ElevatorPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) { buf.writeBoolean(up); }

    public static ElevatorPacket decode(RegistryFriendlyByteBuf buf) { return new ElevatorPacket(buf.readBoolean()); }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p != null) ElevatorEvents.onKey(p, up);
        });
}

    public static void handle(ElevatorPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
