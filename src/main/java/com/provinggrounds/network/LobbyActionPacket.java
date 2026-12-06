package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.LobbyManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: LobbyActionPacket.java
 * 目的: 客戶端 → 伺服器。玩家在大廳選單上的操作（換隊、準備、管理員設定、開始…）。
 *       權限一律在伺服器端（LobbyManager.handle）檢查，客戶端無法繞過。
 */
public record LobbyActionPacket(LobbyManager.Action action, int arg, @Nullable UUID target) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<LobbyActionPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "lobby_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LobbyActionPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), LobbyActionPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public LobbyActionPacket(LobbyManager.Action action, int arg) {
        this(action, arg, null);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeEnum(action);
        buf.writeVarInt(arg);
        buf.writeBoolean(target != null);
        if (target != null) buf.writeUUID(target);
    }

    public static LobbyActionPacket decode(RegistryFriendlyByteBuf buf) {
        LobbyManager.Action action = buf.readEnum(LobbyManager.Action.class);
        int arg = buf.readVarInt();
        UUID target = buf.readBoolean() ? buf.readUUID() : null;
        return new LobbyActionPacket(action, arg, target);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (player != null) LobbyManager.get().handle(player, action, arg, target);
        });
}

    public static void handle(LobbyActionPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
