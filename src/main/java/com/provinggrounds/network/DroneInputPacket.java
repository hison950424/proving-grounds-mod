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
 * 檔案: DroneInputPacket.java
 * 目的: 客戶端 → 伺服器。遙控無人機時每 tick 回報視角與按鍵（位元：1 前、2 後、4 左、8 右、16 上升、32 潛行＝退出）。
 */
public record DroneInputPacket(float yaw, float pitch, int bits) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DroneInputPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "drone_input"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DroneInputPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), DroneInputPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeVarInt(bits);
    }

    public static DroneInputPacket decode(RegistryFriendlyByteBuf buf) {
        return new DroneInputPacket(buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
        ctx.enqueueWork(() -> {
            if (p != null) com.provinggrounds.special.PlanGSpecials.droneInput(p, yaw, pitch, bits);
        });
}

    public static void handle(DroneInputPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
