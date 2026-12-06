package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SpecialUsePacket.java
 * 目的: 客戶端 → 伺服器。玩家按下「使用特殊物品」鍵（預設 Q）或二段預瞄取消／確認施放封包。
 */
public record SpecialUsePacket(byte action) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpecialUsePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "special_use"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpecialUsePacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpecialUsePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final byte ACTION_KEY        = 0;
    public static final byte ACTION_CANCEL     = 1;
    public static final byte ACTION_CONFIRM    = 2;
    public static final byte ACTION_PIN_START  = 3;
    public static final byte ACTION_PIN_CANCEL = 4;

    public static SpecialUsePacket key() { return new SpecialUsePacket(ACTION_KEY); }
    public static SpecialUsePacket cancel() { return new SpecialUsePacket(ACTION_CANCEL); }
    public static SpecialUsePacket confirm() { return new SpecialUsePacket(ACTION_CONFIRM); }
    public static SpecialUsePacket pinStart() { return new SpecialUsePacket(ACTION_PIN_START); }
    public static SpecialUsePacket pinCancel() { return new SpecialUsePacket(ACTION_PIN_CANCEL); }

    public void encode(RegistryFriendlyByteBuf buf) { buf.writeByte(action); }

    public static SpecialUsePacket decode(RegistryFriendlyByteBuf buf) { return new SpecialUsePacket(buf.readByte()); }

    private void handleInst(IPayloadContext ctx) {
        ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
        ctx.enqueueWork(() -> {
            if (p != null) {
                com.provinggrounds.modes.BattleRoyaleMode.get().interruptProgress(p);
                com.provinggrounds.special.SpecialUse.onAction(p, action);
            }
        });
}

    public static void handle(SpecialUsePacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
