package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SkydiveKeyPacket.java
 * 目的: 客戶端 → 伺服器。跳傘期間玩家按下跳躍鍵（預設空白鍵）。
 *       跳出飛機後伺服器收不到空白鍵輸入，所以由客戶端偵測按下的瞬間送過來；
 *       伺服器依目前狀態決定是跳出、開傘還是收傘，並檢查冷卻（計畫書 B1）。
 */
public record SkydiveKeyPacket() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SkydiveKeyPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "skydive_key"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkydiveKeyPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SkydiveKeyPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {}

    public static SkydiveKeyPacket decode(RegistryFriendlyByteBuf buf) {
        return new SkydiveKeyPacket();
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null) return;
            if (BattleRoyaleMode.get().isInPlay() && BattleRoyaleMode.get().isAliveParticipant(p.getUUID())) {
                BattleRoyaleMode.get().onSkydiveKey(p);
            } else {
                com.provinggrounds.special.NewSpecials.onSkydiveKey(p);
            }
        });
}

    public static void handle(SkydiveKeyPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
