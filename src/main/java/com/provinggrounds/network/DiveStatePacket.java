package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientDiveData;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: DiveStatePacket.java
 * 目的: 伺服器 → 客戶端（只送本人）。計畫書 AM：開始／結束空中趴下的移動規則，由客戶端自己逐 tick 套用（玩家移動以客戶端為準，不會被回拉）。
 */
public record DiveStatePacket(boolean active, boolean dive, double dx, double dz, double base) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DiveStatePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "dive_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DiveStatePacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), DiveStatePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeBoolean(dive);
        buf.writeDouble(dx);
        buf.writeDouble(dz);
        buf.writeDouble(base);
    }

    public static DiveStatePacket decode(RegistryFriendlyByteBuf buf) {
        return new DiveStatePacket(buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (active) ClientDiveData.start(new ClientDiveData.State(dive, dx, dz, base));
            else ClientDiveData.stop();
        });
}

    public static void handle(DiveStatePacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
