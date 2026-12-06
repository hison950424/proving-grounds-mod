package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.special.Plan9Specials;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: IceSkateCrashPacket.java
 * 目的: 客戶端 → 伺服器。溜冰鞋高速滑行撞到方塊牆壁時回報撞擊速度，由伺服器依速度比例給予傷害。
 */
public record IceSkateCrashPacket(float speed) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<IceSkateCrashPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "ice_skate_crash"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IceSkateCrashPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), IceSkateCrashPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeFloat(speed);
    }

    public static IceSkateCrashPacket decode(RegistryFriendlyByteBuf buf) {
        return new IceSkateCrashPacket(buf.readFloat());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p != null) Plan9Specials.onIceSkateCrash(p, speed);
        });
}

    public static void handle(IceSkateCrashPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
