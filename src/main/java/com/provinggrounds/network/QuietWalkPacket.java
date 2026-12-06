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
 * 檔案: QuietWalkPacket.java
 * 目的: 客戶端 → 伺服器。玩家開始／停止靜走（按住「靜走」鍵，預設 Shift）。伺服器用來決定別人聽到的腳步聲大小。
 */
public record QuietWalkPacket(boolean quiet) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<QuietWalkPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "quiet_walk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, QuietWalkPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), QuietWalkPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) { buf.writeBoolean(quiet); }

    public static QuietWalkPacket decode(RegistryFriendlyByteBuf buf) { return new QuietWalkPacket(buf.readBoolean()); }

    private void handleInst(IPayloadContext ctx) {
        ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
        ctx.enqueueWork(() -> {
            if (p == null) return;
            boolean prone = !p.isInWater() && (com.provinggrounds.core.ProneManager.isProne(p.getUUID())
                || p.getPose() == net.minecraft.world.entity.Pose.SWIMMING);
            boolean effective = quiet && !prone;
            com.provinggrounds.core.Footsteps.setQuiet(p.getUUID(), effective);
            if (effective && p.isSprinting()) p.setSprinting(false);
        });
}

    public static void handle(QuietWalkPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
