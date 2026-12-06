package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.ProneManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ProneTogglePacket.java
 * 目的: 客戶端 → 伺服器。玩家按下趴下鍵（切換趴下／站起）；toCrouch＝趴著按蹲下鍵（計畫書 AJ-02：只做趴下→蹲下，不會趴下）。能不能趴、冷卻都由伺服器判斷。
 */
public record ProneTogglePacket(boolean toCrouch, boolean moving, double dx, double dz, double speed) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ProneTogglePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "prone_toggle"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ProneTogglePacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ProneTogglePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 獨立趴下鍵（沒有移動資訊）。 */
    public ProneTogglePacket() { this(false, false, 0, 0, 0); }

    /** 趴著按蹲下鍵（AJ-02）。 */
    public ProneTogglePacket(boolean toCrouch) { this(toCrouch, false, 0, 0, 0); }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(toCrouch);
        buf.writeBoolean(moving);
        buf.writeDouble(dx);
        buf.writeDouble(dz);
        buf.writeDouble(speed);
    }

    public static ProneTogglePacket decode(RegistryFriendlyByteBuf buf) {
        return new ProneTogglePacket(buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p != null) ProneManager.toggle(p, toCrouch, new ProneManager.MoveHint(moving, dx, dz, speed));
        });
}

    public static void handle(ProneTogglePacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
